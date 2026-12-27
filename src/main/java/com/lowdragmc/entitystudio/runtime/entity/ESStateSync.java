package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.state.ESStateShadow;
import com.lowdragmc.entitystudio.runtime.far.FarBodies;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Gets each entity's component state to the clients watching it: only what moved, in one message per player per tick.
 *
 * <p>Three filters, each cutting a different thing:
 *
 * <ol>
 *   <li>Did any component of this entity declare a change? One boolean per replicating component. Encoding every
 *       component every tick and comparing bytes is exact and needs no discipline, but measured 4.04 µs per entity per
 *       tick (6.9 ms of server tick at 1,700 entities) to find that 99.98% had not changed.
 *   <li>Which fields of those that did? Each is compared against its {@code ESStateShadow}, so a component with forty
 *       fields that moves one sends one (what this replaced re-sent every field of the entity whenever any changed).
 *   <li>Who is watching? {@code getPlayersWatching} is the chunk map's own {@code seenBy}, the players vanilla's
 *       tracker sends to, so an entity nobody has loaded costs one check.
 * </ol>
 *
 * <p>The flag in step 1 is silent when forgotten, so a slice of entities is compared anyway each tick and an
 * undeclared difference is logged by field name ({@link #AUDIT_PERIOD}). The flag only ever costs latency: which fields
 * are sent is measured, never declared, so a missing {@code markStateDirty} makes a change late rather than wrong, and
 * a spurious one costs nothing.
 *
 * <p>Sending waits for the end of the level tick: a mod payload is dispatched by name ({@link ESStatePayload}), about
 * thirty bytes per packet before ours, and per-entity packets would pay that per entity per watcher and never reach the
 * compression threshold. One message per player pays it once.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ESStateSync {

    /**
     * One entity in this many is fully re-compared each tick, whatever it declared: the safety net that makes the dirty
     * flag affordable. Staggered by entity id against the tick, so every entity is audited within a few seconds at
     * 1.6% of the cost of comparing everything.
     */
    private static final int AUDIT_PERIOD = 64;

    /**
     * Reused for encoding, per thread: a single-player world runs the integrated server and its client in one process,
     * and a shared scratch buffer would fail only there.
     */
    private static final ThreadLocal<ESStateBytes> SCRATCH = ThreadLocal.withInitial(() -> new ESStateBytes(64));

    private ESStateSync() {}

    /**
     * This tick's messages for one level, back to back in one buffer. Offsets rather than a {@code byte[]} per entity:
     * {@link #flush} consumes them on the thread that wrote them. The copy per player cannot be avoided:
     * {@code Connection.send} encodes on the netty event loop, so a payload pointing into a buffer reused next tick
     * would be a race.
     */
    static final class Pending {
        private final ESStateBytes buffer = new ESStateBytes(256);
        private final List<Entity> entities = new ArrayList<>();
        private final IntArrayList offsets = new IntArrayList();
        private final IntArrayList lengths = new IntArrayList();
        /** The owner-only messages — in the same buffer, each for one player. */
        private final List<Entity> ownedEntities = new ArrayList<>();

        private final List<ServerPlayer> owners = new ArrayList<>();
        private final IntArrayList ownedOffsets = new IntArrayList();
        private final IntArrayList ownedLengths = new IntArrayList();

        void clear() {
            buffer.clear();
            entities.clear();
            offsets.clear();
            lengths.clear();
            ownedEntities.clear();
            owners.clear();
            ownedOffsets.clear();
            ownedLengths.clear();
        }
    }

    /**
     * Everyone who has to be told about {@code entity}, including the entity when it is a player.
     *
     * <p>A player is never in its own tracking set ({@code ChunkMap.TrackedEntity.updatePlayer} skips it, and
     * {@code ServerEntity} broadcasts with {@code broadcast}, not {@code broadcastAndSend}). Right for vanilla, whose
     * channel carries a position the player already owns; wrong here, where what travels is what the server decided (the
     * blueprint you play, a variable's value), and the player most needs to know.
     *
     * <p>The first message needs nothing extra: a freshly built component starts dirty with an unknown shadow, so the
     * tick after the tree is built publishes everything, to this list.
     */
    public static List<ServerPlayer> recipients(ServerLevel level, Entity entity) {
        List<ServerPlayer> watching = level.getChunkSource().chunkMap.getPlayersWatching(entity);
        if (!(entity instanceof ServerPlayer self) || watching.contains(self)) {
            // not by adding to it: getPlayersWatching returns an immutable empty list for an entity the tracker has
            // never heard of
            return watching;
        }
        List<ServerPlayer> withSelf = new ArrayList<>(watching.size() + 1);
        withSelf.addAll(watching);
        withSelf.add(self);
        return withSelf;
    }

    /**
     * {@link #recipients}, and the players who see {@code entity} from afar ({@link FarBodies}): all who are told its
     * components' state and its remote calls, whose clients have trees for them.
     */
    public static List<ServerPlayer> watchers(ServerLevel level, Entity entity) {
        List<ServerPlayer> near = recipients(level, entity);
        List<ServerPlayer> far = FarBodies.watching(level, entity);
        if (far.isEmpty()) {
            return near;
        }
        List<ServerPlayer> all = new ArrayList<>(near.size() + far.size());
        all.addAll(near);
        all.addAll(far);
        return all;
    }

    /** Whether {@code watcher} is told {@code entity}'s state — see {@link #watchers}. */
    public static boolean isTold(ServerLevel level, Entity entity, ServerPlayer watcher) {
        return watchers(level, entity).contains(watcher);
    }

    /** Bodies for one player, and how many entities they describe. */
    private static final class Outbox {
        private final ESStateBytes bodies = new ESStateBytes(128);
        private int count;
    }

    /** Works out what changed about {@code entity} and queues it. Called from the entity tick, server side. */
    public static void tick(Entity entity, ESEntityRuntime handle) {
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        List<ESComponent> slots = handle.replicating();
        if (slots.isEmpty()) {
            return;
        }
        // before the dirty check, because a change of hands is itself something to send
        ServerPlayer owner = handle.hasOwnerFields() ? stateOwner(entity, handle, slots) : null;
        boolean declared = handle.anyStateDirty();
        // not only when nothing was declared: an entity with a mover declares a change every tick, and the audit would
        // be blind to every other component on every entity that moves
        boolean audit = (entity.getId() + level.getGameTime()) % AUDIT_PERIOD == 0;
        if (!declared && !audit) {
            return;
        }

        long[] masks = handle.masks();
        long[] ownerMasks = handle.ownerMasks();
        ESStateBytes scratch = SCRATCH.get();
        boolean any = false;
        boolean anyOwned = false;
        for (int i = 0; i < slots.size(); i++) {
            ESComponent component = slots.get(i);
            boolean componentDeclared = component.isStateDirty();
            if (!componentDeclared && !audit) {
                masks[i] = 0L;
                ownerMasks[i] = 0L;
                continue;
            }
            component.settleState();
            ESStateSchema<ESComponent> schema = component.stateSchema();
            // a shadow made new — the first, or after a mover block registered late — reads every field as changed:
            // a full resend, not a change nobody declared
            boolean compared = component.hasStateShadow(schema);
            ESStateShadow shadow = component.stateShadow(schema);
            long changed = schema.capture(component, component.watcherMask(schema), shadow, scratch);
            // only while somebody owns it: an unowned change stays unsent, and whoever comes to own
            // it is told everything anyway (stateOwner)
            long ownedChanged = owner == null ? 0L : schema.capture(component, schema.ownerMask(), shadow, scratch);
            masks[i] = changed;
            ownerMasks[i] = ownedChanged;
            component.clearStateDirty();
            if (changed == 0L && ownedChanged == 0L) {
                continue;
            }
            any |= changed != 0L;
            anyOwned |= ownedChanged != 0L;
            if (!componentDeclared && compared && component.declaresEveryStateChange()) {
                // a missing markStateDirty. Reported, not just sent: the same omission makes every other change to that
                // component late until the audit comes round
                EntityStudio.LOGGER.error(
                        "[es] {} on entity {} changed {} without declaring it — "
                                + "something is missing a markStateDirty()",
                        component.type(),
                        entity.getId(),
                        names(schema, changed | ownedChanged));
            }
        }
        if (!any && !anyOwned) {
            return;
        }

        Pending pending = ESLevelRuntime.of(level).pending();
        if (any) {
            int start = pending.buffer.size();
            pending.buffer.varInt(entity.getId());
            // the shape the slot numbers below are numbered against — see ESEntityRuntime.shapeHash
            pending.buffer.i16(handle.shapeHash());
            ESStateWire.write(slots, masks, false, pending.buffer);
            pending.entities.add(entity);
            pending.offsets.add(start);
            pending.lengths.add(pending.buffer.size() - start);
        }
        if (anyOwned) {
            // a second message for the same entity, same framing; flush puts it after everything else that player is
            // told this tick
            int start = pending.buffer.size();
            pending.buffer.varInt(entity.getId());
            pending.buffer.i16(handle.shapeHash());
            ESStateWire.write(slots, ownerMasks, false, pending.buffer);
            pending.ownedEntities.add(entity);
            pending.owners.add(owner);
            pending.ownedOffsets.add(start);
            pending.ownedLengths.add(pending.buffer.size() - start);
        }
    }

    /**
     * Who is told this entity's owner-only fields: {@link ESEntityRuntime#owningPlayer}, the player a remote call is
     * addressed to. When that changes hands, what the last owner was told is forgotten so the new one hears all of it.
     */
    @Nullable
    private static ServerPlayer stateOwner(Entity entity, ESEntityRuntime handle, List<ESComponent> slots) {
        ServerPlayer owner = ESEntityRuntime.owningPlayer(entity) instanceof ServerPlayer player ? player : null;
        UUID id = owner == null ? null : owner.getUUID();
        if (!Objects.equals(id, handle.stateOwner())) {
            handle.stateOwner(id);
            for (int i = 0; i < slots.size(); i++) {
                ESComponent component = slots.get(i);
                ESStateSchema<ESComponent> schema = component.stateSchema();
                if (schema.ownerMask() != 0L) {
                    component.stateShadow(schema).forget(schema.ownerMask());
                    component.markStateDirty();
                }
            }
        }
        return owner;
    }

    /**
     * Sends the tick's changes, one message per player, and a message to every player in the level whether anything
     * changed for them or not. Called at the end of the level tick, before anything sweeps the handles.
     *
     * <p>Every message carries the frame it is true at (the level's game time), and the empty ones matter: a client
     * draws watched bodies on a timeline a fixed number of frames behind the newest frame heard ({@link ProxyTimeline}),
     * and a quiet tick is still a frame it must hear of, or the timeline stalls and resumes further behind. Unreal's
     * interpolation asks for a "consistent replication rate" for the same reason.
     */
    public static void flush(Level level) {
        ESLevelRuntime runtime = ESLevelRuntime.existing(level);
        Pending pending = runtime == null ? null : runtime.pendingOrNull();
        if (!(level instanceof ServerLevel serverLevel)) {
            if (pending != null) {
                pending.clear();
            }
            return;
        }
        Map<ServerPlayer, Outbox> outboxes = new HashMap<>();
        if (pending != null) {
            collect(serverLevel, pending, outboxes);
        }
        long frame = level.getGameTime();
        ESStateBytes message = SCRATCH.get();
        for (Map.Entry<ServerPlayer, Outbox> entry : outboxes.entrySet()) {
            send(entry.getKey(), frame, entry.getValue().count, entry.getValue().bodies, message);
        }
        for (ServerPlayer player : serverLevel.players()) {
            if (!outboxes.containsKey(player)) {
                send(player, frame, 0, null, message);
            }
        }
    }

    private static void send(
            ServerPlayer player, long frame, int count, @Nullable ESStateBytes bodies, ESStateBytes message) {
        message.clear();
        message.varLong(frame);
        message.varInt(count);
        if (bodies != null) {
            message.writeAll(bodies);
        }
        ESPackets.sendTo(player, new ESStatePayload(message.toByteArray()));
    }

    /** Sorts the tick's messages into one outbox per player who is told them, and empties {@code pending}. */
    private static void collect(ServerLevel serverLevel, Pending pending, Map<ServerPlayer, Outbox> outboxes) {
        for (int i = 0; i < pending.entities.size(); i++) {
            Entity entity = pending.entities.get(i);
            for (ServerPlayer watcher : watchers(serverLevel, entity)) {
                Outbox outbox = outboxes.computeIfAbsent(watcher, key -> new Outbox());
                outbox.bodies.writeSlice(pending.buffer, pending.offsets.getInt(i), pending.lengths.getInt(i));
                outbox.count++;
            }
        }
        // after every shared message, so an owner-only field is applied after the state it is about; Unreal declares
        // its prediction acknowledgements last for the same reason
        for (int i = 0; i < pending.ownedEntities.size(); i++) {
            ServerPlayer owner = pending.owners.get(i);
            // a client that cannot see the entity has nothing to apply this to; it is told with the
            // snapshot when it starts watching (sendFull)
            if (!isTold(serverLevel, pending.ownedEntities.get(i), owner)) {
                continue;
            }
            Outbox outbox = outboxes.computeIfAbsent(owner, key -> new Outbox());
            outbox.bodies.writeSlice(pending.buffer, pending.ownedOffsets.getInt(i), pending.ownedLengths.getInt(i));
            outbox.count++;
        }
        pending.clear();
    }

    /**
     * What would be sent about {@code entity} this tick, or null. For tests: "only the field that moved was sent" is a
     * claim about the bytes, and checking the value on the far end would pass against a channel that re-sent
     * everything.
     */
    public static byte @Nullable [] queued(Entity entity) {
        ESLevelRuntime runtime = ESLevelRuntime.existing(entity.level());
        Pending pending = runtime == null ? null : runtime.pendingOrNull();
        if (pending == null) {
            return null;
        }
        for (int i = pending.entities.size() - 1; i >= 0; i--) {
            if (pending.entities.get(i) == entity) {
                ESStateBytes copy = new ESStateBytes(pending.lengths.getInt(i));
                copy.writeSlice(pending.buffer, pending.offsets.getInt(i), pending.lengths.getInt(i));
                return copy.toByteArray();
            }
        }
        return null;
    }

    /** What would be sent to {@code entity}'s owner alone this tick, or null — {@link #queued}'s twin. Tests. */
    public static byte @Nullable [] queuedForOwner(Entity entity) {
        ESLevelRuntime runtime = ESLevelRuntime.existing(entity.level());
        Pending pending = runtime == null ? null : runtime.pendingOrNull();
        if (pending == null) {
            return null;
        }
        for (int i = pending.ownedEntities.size() - 1; i >= 0; i--) {
            if (pending.ownedEntities.get(i) == entity) {
                ESStateBytes copy = new ESStateBytes(pending.ownedLengths.getInt(i));
                copy.writeSlice(pending.buffer, pending.ownedOffsets.getInt(i), pending.ownedLengths.getInt(i));
                return copy.toByteArray();
            }
        }
        return null;
    }

    /**
     * A player who just started watching gets everything outright. Otherwise what was decided before they arrived stays
     * invisible to them (a boss that chose its blueprint on spawn drawn with the prefab's own all fight); and a delta
     * channel needs every recipient's first message to be the whole state.
     *
     * <p>{@code ServerEntity.addPairing} sends the spawn bundle before firing this, so the entity exists on the
     * receiving side when this arrives.
     */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer watcher) {
            sendFull(watcher, event.getTarget());
        }
    }

    /** Everything about one entity, with the schema fingerprints a stranger needs. */
    public static void sendFull(ServerPlayer watcher, Entity target) {
        byte[] message = fullMessage(target, watcher);
        if (message != null) {
            // through ESPackets, so a connection that cannot take our channels does not take the server down from
            // inside a world tick
            ESPackets.sendTo(watcher, new ESStatePayload(message));
        }
    }

    /**
     * The whole of one entity's replicated state, as the message a joining client is sent. Separate from the sending so
     * a test can assert, without a client, what a player arriving after everything was decided receives.
     *
     * @return null when there is nothing to say
     */
    public static byte @Nullable [] fullMessage(Entity target) {
        return fullMessage(target, null);
    }

    /**
     * The same, for one watcher — who, when they own {@code target}, is also told its owner-only
     * fields, in a second message after the shared one (see {@link #flush}).
     */
    public static byte @Nullable [] fullMessage(Entity target, @Nullable ServerPlayer watcher) {
        ESEntityRuntime handle = ESEntityRuntime.of(target);
        if (handle == null) {
            return null;
        }
        List<ESComponent> slots = handle.replicating();
        if (slots.isEmpty()) {
            return null;
        }
        long[] masks = new long[slots.size()];
        long[] ownerMasks = new long[slots.size()];
        boolean owner = watcher != null && handle.hasOwnerFields() && ESEntityRuntime.owningPlayer(target) == watcher;
        boolean any = false;
        boolean anyOwned = false;
        for (int i = 0; i < slots.size(); i++) {
            if (slots.get(i).isStandingBy()) {
                continue; // its prefab's values, which the client's own copy has; all of it is sent once it ticks
            }
            masks[i] = slots.get(i).watcherMask(slots.get(i).stateSchema());
            any |= masks[i] != 0L;
            if (owner) {
                ownerMasks[i] = slots.get(i).stateSchema().ownerMask();
                anyOwned |= ownerMasks[i] != 0L;
            }
        }
        if (!any && !anyOwned) {
            return null;
        }
        ESStateBytes message = new ESStateBytes(128);
        // the frame it is true at, as every message is — see flush
        message.varLong(target.level().getGameTime());
        message.varInt((any ? 1 : 0) + (anyOwned ? 1 : 0));
        if (any) {
            message.varInt(target.getId());
            message.i16(handle.shapeHash());
            ESStateWire.write(slots, masks, true, message);
        }
        if (anyOwned) {
            message.varInt(target.getId());
            message.i16(handle.shapeHash());
            ESStateWire.write(slots, ownerMasks, true, message);
        }
        return message.toByteArray();
    }

    /**
     * All that {@code trees} tell their watchers, as one entity's part of a message is after its id, for
     * {@link ESStateReceiver#applyWhole}: a body that is going, or in no level, whose trees may only stand by with what
     * it was saved with. Null when they tell nothing.
     */
    public static byte @Nullable [] wholeState(ESEntityRuntime trees) {
        List<ESComponent> slots = trees.replicating();
        long[] masks = new long[slots.size()];
        long any = 0L;
        for (int i = 0; i < slots.size(); i++) {
            masks[i] = slots.get(i).watcherMask(slots.get(i).stateSchema());
            any |= masks[i];
        }
        if (any == 0L) {
            return null;
        }
        ESStateBytes state = new ESStateBytes(128);
        state.i16(trees.shapeHash());
        ESStateWire.write(slots, masks, true, state);
        return state.toByteArray();
    }

    /**
     * Everything these components persist, as the tag an entity's save data holds for their mount. Same schema as the
     * wire, different sink: the wire is positional because both ends run the same build, but a save outlives its build,
     * so it is named ({@link com.lowdragmc.entitystudio.core.state.ESStateValues}). A renamed or reordered field then
     * costs one value, not the whole component.
     *
     * <p>A slot is still a position (nothing else addresses a component), so each slot records its component's
     * {@code type()}: a prefab re-authored since does not get one component's values poured into another.
     */
    public static CompoundTag capture(List<ESComponent> slots) {
        CompoundTag out = new CompoundTag();
        for (int i = 0; i < slots.size(); i++) {
            ESComponent component = slots.get(i);
            ESStateSchema<ESComponent> schema = component.stateSchema();
            if (schema.saveMask() == 0L) {
                continue;
            }
            component.settleState();
            CompoundTag slot = new CompoundTag();
            slot.putString(TYPE_KEY, component.type());
            schema.save(component, schema.saveMask(), new ESStateNbt(slot));
            out.put(String.valueOf(i), slot);
        }
        return out;
    }

    /**
     * Puts a saved tag back. Not recorded in the shadows: a save omits every field that does not persist, and calling it
     * "already sent" would suppress the first send of those. Everything is left dirty for the next tick to publish.
     *
     * @return whether every slot in the tag found a component of the right type
     */
    public static boolean restore(List<ESComponent> slots, CompoundTag saved) {
        if (saved.isEmpty()) {
            return true;
        }
        boolean complete = true;
        for (String key : saved.getAllKeys()) {
            int index;
            try {
                index = Integer.parseInt(key);
            } catch (NumberFormatException malformed) {
                continue;
            }
            if (index < 0 || index >= slots.size()) {
                complete = false;
                continue;
            }
            ESComponent component = slots.get(index);
            CompoundTag slot = saved.getCompound(key);
            if (!component.type().equals(slot.getString(TYPE_KEY))) {
                // re-authored since: those values belong to a component no longer here, and losing them is better than
                // pouring them into this one
                complete = false;
                continue;
            }
            ESStateSchema<ESComponent> schema = component.stateSchema();
            try {
                schema.load(component, schema.saveMask(), new ESStateNbt(slot));
            } catch (RuntimeException unreadable) {
                // written by a build whose format this one does not read (state formats are not kept compatible).
                // Dropped, not retried: the next tick would read the same bytes
                EntityStudio.LOGGER.warn(
                        "[es] the saved state of '{}' could not be read and was dropped: {}",
                        component.type(),
                        unreadable.toString());
            }
        }
        for (int i = 0; i < slots.size(); i++) {
            slots.get(i).markStateDirty();
        }
        return complete;
    }

    /** Where a slot records which component wrote it. */
    private static final String TYPE_KEY = "t";

    private static String names(ESStateSchema<ESComponent> schema, long mask) {
        StringBuilder out = new StringBuilder();
        long remaining = mask;
        while (remaining != 0L) {
            int index = Long.numberOfTrailingZeros(remaining);
            remaining &= remaining - 1;
            if (!out.isEmpty()) {
                out.append(", ");
            }
            out.append(schema.field(index).name());
        }
        return out.toString();
    }
}
