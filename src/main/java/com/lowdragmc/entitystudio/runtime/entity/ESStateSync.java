package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.state.ESStateShadow;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Gets each entity's component state to the clients watching it — <b>only what moved, and in one
 * message per player per tick.</b>
 *
 * <h2>Three filters, each cutting a different thing</h2>
 * <ol>
 *   <li><b>Did any component of this entity declare a change?</b> One boolean per replicating
 *       component. The alternative — encoding every component's state every tick and comparing the
 *       bytes — is exact and needs no discipline, and it was <b>measured at 4.04 µs per entity per
 *       tick</b>: 6.9 ms of server tick at seventeen hundred entities, 14% of the budget, to
 *       discover that 99.98% of them had not changed.</li>
 *   <li><b>Which fields of the ones that did?</b> Each is compared against
 *       its {@code ESStateShadow}, so a component with forty fields that moves one sends one.
 *       This is where the design departs from what it replaced, which sent every field of every
 *       component of the entity whenever any of them changed — a movement mode change re-sent the
 *       animation blueprint reference, the playback speed, the overlay list and the whole variable
 *       table, eighty-nine bytes to say ten.</li>
 *   <li><b>Who is watching?</b> {@code getPlayersWatching} is the chunk map's own {@code seenBy}
 *       set — the same players vanilla's entity tracker sends to — so an entity nobody has loaded
 *       costs one flag check.</li>
 * </ol>
 *
 * <p>What the flag in step 1 costs is that forgetting one is silent, so a slice of entities is
 * compared anyway each tick and a difference nobody declared is logged <b>by field name</b>. See
 * {@link #AUDIT_PERIOD}. Note that the flag only ever costs latency: which fields are sent is
 * measured, never declared, so a missing {@code markStateDirty} makes a change late rather than
 * wrong, and a spurious one costs nothing at all.
 *
 * <h2>Why the sending is deferred to the end of the level tick</h2>
 * A mod payload is dispatched by name — see {@link ESStatePayload} — so every packet spends
 * twenty-nine bytes saying which channel it is before a byte of ours. Per-entity packets pay that
 * per entity per watcher and can never reach the compression threshold. Collecting the tick's
 * changes and sending one message per player pays it once.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ESStateSync {

    /**
     * One entity in this many is fully re-compared each tick, whatever it declared.
     *
     * <p>The safety net under the dirty flag, and the whole reason a flag is affordable. Staggered by
     * entity id against the tick, so every entity is audited eventually and no tick audits more than
     * a fraction. At 64 the cost is 1.6% of what comparing everything would be, and a component that
     * changes without saying so is found within a few seconds rather than never.
     */
    private static final int AUDIT_PERIOD = 64;

    /**
     * Reused for encoding, per thread.
     *
     * <p>Per thread rather than one static, because a single-player world runs the integrated server
     * and its client in one process — and a scratch buffer shared between them is the kind of fault
     * that only ever appears there.
     */
    private static final ThreadLocal<ESStateBytes> SCRATCH =
            ThreadLocal.withInitial(() -> new ESStateBytes(64));

    private ESStateSync() {
    }

    /**
     * This tick's messages for one level, back to back in one buffer.
     *
     * <p>Offsets rather than a {@code byte[]} per entity: the bodies are consumed synchronously in
     * {@link #flush}, on the same thread that wrote them, so copying each one out would be an
     * allocation per changed entity per tick to hand a value to the next statement. What cannot be
     * avoided is the copy <i>per player</i> — {@code Connection.send} hands the packet to the netty
     * event loop and it is encoded there, so a payload pointing into a buffer we reuse next tick is
     * a race rather than a saving.
     */
    static final class Pending {
        private final ESStateBytes buffer = new ESStateBytes(256);
        private final List<Entity> entities = new ArrayList<>();
        private final it.unimi.dsi.fastutil.ints.IntArrayList offsets =
                new it.unimi.dsi.fastutil.ints.IntArrayList();
        private final it.unimi.dsi.fastutil.ints.IntArrayList lengths =
                new it.unimi.dsi.fastutil.ints.IntArrayList();
        /** The owner-only messages — in the same buffer, each for one player. */
        private final List<Entity> ownedEntities = new ArrayList<>();
        private final List<ServerPlayer> owners = new ArrayList<>();
        private final it.unimi.dsi.fastutil.ints.IntArrayList ownedOffsets =
                new it.unimi.dsi.fastutil.ints.IntArrayList();
        private final it.unimi.dsi.fastutil.ints.IntArrayList ownedLengths =
                new it.unimi.dsi.fastutil.ints.IntArrayList();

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
     * Everyone who has to be told about {@code entity} — <b>including the entity, when it is a
     * player.</b>
     *
     * <p>A player is never in its own tracking set: {@code ChunkMap.TrackedEntity.updatePlayer}
     * starts with {@code if (player != this.entity)}, and {@code ServerEntity} is constructed with
     * {@code this::broadcast} rather than {@code broadcastAndSend}. That is right for vanilla, whose
     * per-entity channel carries a position the player already owns. It is <b>wrong</b> for this
     * one: what travels here is what the server <i>decided</i> — which blueprint you are playing,
     * what a variable was set to — and the player is the one who most needs to know.
     *
     * <p>Not hypothetical and not waiting on a player controller: a prefab can be mounted on a
     * player today, and its animation blueprint reference would have reached everyone except the
     * person playing them.
     *
     * <p>Nothing extra is needed for the <i>first</i> such message. A freshly built component starts
     * dirty and its shadow starts unknown, so the tick after the tree is built publishes everything
     * — to this list, which now has the owner in it.
     */
    public static List<ServerPlayer> recipients(ServerLevel level, Entity entity) {
        List<ServerPlayer> watching = level.getChunkSource().chunkMap.getPlayersWatching(entity);
        if (!(entity instanceof ServerPlayer self) || watching.contains(self)) {
            // and NOT by adding to it: getPlayersWatching hands back an immutable empty list for an
            // entity the tracker has never heard of, so appending is a crash on exactly the entity
            // that has nothing to lose
            return watching;
        }
        List<ServerPlayer> withSelf = new ArrayList<>(watching.size() + 1);
        withSelf.addAll(watching);
        withSelf.add(self);
        return withSelf;
    }

    /** Whether {@code watcher} is told about {@code entity} — see {@link #recipients}. Tests. */
    public static boolean isTold(ServerLevel level, Entity entity, ServerPlayer watcher) {
        return recipients(level, entity).contains(watcher);
    }

    /** Bodies for one player, and how many entities they describe. */
    private static final class Outbox {
        private final ESStateBytes bodies = new ESStateBytes(128);
        private int count;
    }

    /**
     * Works out what changed about {@code entity} and queues it. Called from the entity tick,
     * server side.
     */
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
        // NOT "only when nothing was declared": an entity carrying a mover declares a change every
        // tick, so tying the audit to a quiet entity would make it blind to every other component on
        // every entity that moves — which is the common case and the one worth auditing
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
            ESStateShadow shadow = component.stateShadow(schema);
            long changed = schema.capture(component, schema.netMask(), shadow, scratch);
            // only while somebody owns it: an unowned change stays unsent, and whoever comes to own
            // it is told everything anyway (stateOwner)
            long ownedChanged = owner == null ? 0L
                    : schema.capture(component, schema.ownerMask(), shadow, scratch);
            masks[i] = changed;
            ownerMasks[i] = ownedChanged;
            component.clearStateDirty();
            if (changed == 0L && ownedChanged == 0L) {
                continue;
            }
            any |= changed != 0L;
            anyOwned |= ownedChanged != 0L;
            if (!componentDeclared && component.declaresEveryStateChange()) {
                // nobody said anything changed and something did: a missing markStateDirty.
                // Reported rather than merely fixed, because the same omission means every other
                // change to that component is late by however long the audit takes to come round
                EntityStudio.LOGGER.error("[es] {} on entity {} changed {} without declaring it — "
                                + "something is missing a markStateDirty()", component.type(),
                        entity.getId(), names(schema, changed | ownedChanged));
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
            // the same framing, a second message for the same entity: the receiver applies it like
            // any other, and flush puts it after everything else that player is told this tick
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
     * Who is told this entity's owner-only fields — and, when that changed hands, forgetting what
     * the last owner was told so the new one hears all of it. {@link ESEntityRuntime#owningPlayer},
     * the same player a remote call is addressed to.
     */
    @org.jetbrains.annotations.Nullable
    private static ServerPlayer stateOwner(Entity entity, ESEntityRuntime handle, List<ESComponent> slots) {
        ServerPlayer owner = ESEntityRuntime.owningPlayer(entity) instanceof ServerPlayer player ? player : null;
        java.util.UUID id = owner == null ? null : owner.getUUID();
        if (!java.util.Objects.equals(id, handle.stateOwner())) {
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
     * Sends the tick's changes, one message per player — and a message to <b>every</b> player in the
     * level, whether anything changed for them or not. Called at the end of the level tick, before
     * anything sweeps the handles.
     *
     * <p>⭐ Every message carries the frame it is true at (the level's game time), and the empty ones
     * are the point: a watching client draws other bodies on one timeline that runs a fixed number of
     * frames behind the newest frame it has heard of ({@code ProxyTimeline}), and a tick in which
     * nothing it watches changed is still a frame it has to hear of. Without it the timeline stalls
     * through every quiet spell and resumes that much further behind — Unreal's interpolation asks
     * for "consistent replication rate" for the same reason
     * ({@code NetworkPredictionService_Interpolate.inl:17}).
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

    private static void send(ServerPlayer player, long frame, int count,
                             @org.jetbrains.annotations.Nullable ESStateBytes bodies, ESStateBytes message) {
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
            for (ServerPlayer watcher : recipients(serverLevel, entity)) {
                Outbox outbox = outboxes.computeIfAbsent(watcher, key -> new Outbox());
                outbox.bodies.writeSlice(pending.buffer, pending.offsets.getInt(i),
                        pending.lengths.getInt(i));
                outbox.count++;
            }
        }
        // ⚠️ After every shared message, so an owner-only field is applied after the state it is
        // about — Unreal declares its prediction acknowledgements last for the same reason
        // (AbilitySystemComponent.h:1951–1953)
        for (int i = 0; i < pending.ownedEntities.size(); i++) {
            ServerPlayer owner = pending.owners.get(i);
            // a client that cannot see the entity has nothing to apply this to; it is told with the
            // snapshot when it starts watching (sendFull)
            if (!recipients(serverLevel, pending.ownedEntities.get(i)).contains(owner)) {
                continue;
            }
            Outbox outbox = outboxes.computeIfAbsent(owner, key -> new Outbox());
            outbox.bodies.writeSlice(pending.buffer, pending.ownedOffsets.getInt(i),
                    pending.ownedLengths.getInt(i));
            outbox.count++;
        }
        pending.clear();
    }

    /**
     * What would be sent about {@code entity} this tick, or null if nothing.
     *
     * <p>Exists for the tests, and deliberately so: "only the field that moved was sent" is a claim
     * about the bytes, and a test that only checked the value on the far end would pass just as well
     * against a channel that re-sent the whole entity every time — which is what this replaced.
     */
    public static byte @org.jetbrains.annotations.Nullable [] queued(Entity entity) {
        ESLevelRuntime runtime = ESLevelRuntime.existing(entity.level());
        Pending pending = runtime == null ? null : runtime.pendingOrNull();
        if (pending == null) {
            return null;
        }
        for (int i = pending.entities.size() - 1; i >= 0; i--) {
            if (pending.entities.get(i) == entity) {
                ESStateBytes copy = new ESStateBytes(pending.lengths.getInt(i));
                copy.writeSlice(pending.buffer, pending.offsets.getInt(i),
                        pending.lengths.getInt(i));
                return copy.toByteArray();
            }
        }
        return null;
    }

    /** What would be sent to {@code entity}'s owner alone this tick, or null — {@link #queued}'s twin. Tests. */
    public static byte @org.jetbrains.annotations.Nullable [] queuedForOwner(Entity entity) {
        ESLevelRuntime runtime = ESLevelRuntime.existing(entity.level());
        Pending pending = runtime == null ? null : runtime.pendingOrNull();
        if (pending == null) {
            return null;
        }
        for (int i = pending.ownedEntities.size() - 1; i >= 0; i--) {
            if (pending.ownedEntities.get(i) == entity) {
                ESStateBytes copy = new ESStateBytes(pending.ownedLengths.getInt(i));
                copy.writeSlice(pending.buffer, pending.ownedOffsets.getInt(i),
                        pending.ownedLengths.getInt(i));
                return copy.toByteArray();
            }
        }
        return null;
    }

    /**
     * A player who just started watching gets everything outright.
     *
     * <p>Without this, everything decided before they arrived is invisible to them for as long as it
     * stays decided — a boss that chose its blueprint on spawn would be drawn with the prefab's own
     * for the rest of the fight. It is also what makes a delta channel possible at all: every
     * recipient's first message describes the whole state, so every later one can describe only a
     * difference.
     *
     * <p>{@code ServerEntity.addPairing} sends the spawn bundle and <i>then</i> fires this, so the
     * entity always exists on the receiving side by the time this arrives.
     */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer watcher) {
            sendFull(watcher, event.getTarget());
        }
    }

    /** Everything about one entity, with the schema fingerprints a stranger needs. */
    static void sendFull(ServerPlayer watcher, Entity target) {
        byte[] message = fullMessage(target, watcher);
        if (message != null) {
            // ⚠️ Through ESPackets, which is what stops a connection that cannot take our channels
            // from taking the server down from inside a world tick — see there.
            ESPackets.sendTo(watcher, new ESStatePayload(message));
        }
    }

    /**
     * The whole of one entity's replicated state, as the message a joining client is sent.
     *
     * <p>Separate from the sending so it can be asserted without a client: what a player who arrives
     * <b>after</b> everything was decided receives is the half of the lifecycle that a
     * change-driven channel cannot demonstrate, and it is the half nobody notices is broken until a
     * boss is drawn with the wrong blueprint for a whole fight.
     *
     * @return null when there is nothing to say
     */
    public static byte @org.jetbrains.annotations.Nullable [] fullMessage(Entity target) {
        return fullMessage(target, null);
    }

    /**
     * The same, for one watcher — who, when they own {@code target}, is also told its owner-only
     * fields, in a second message after the shared one (see {@link #flush}).
     */
    public static byte @org.jetbrains.annotations.Nullable [] fullMessage(
            Entity target, @org.jetbrains.annotations.Nullable ServerPlayer watcher) {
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
        boolean owner = watcher != null && handle.hasOwnerFields()
                && ESEntityRuntime.owningPlayer(target) == watcher;
        boolean any = false;
        boolean anyOwned = false;
        for (int i = 0; i < slots.size(); i++) {
            masks[i] = slots.get(i).stateSchema().netMask();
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
     * Everything these components persist, as the tag an entity's save data holds.
     *
     * <p><b>Same schema, different sink.</b> The wire is a positional byte stream because both ends
     * run the same build; a save outlives the build that wrote it, so it is named — see
     * {@link com.lowdragmc.entitystudio.core.state.ESStateValues}. What that buys is that a renamed
     * or reordered field costs one value instead of the whole component, and that
     * {@code /data get entity} shows what is in there.
     *
     * <p>The component's {@code type()} rides along per slot. A slot is still a position, because
     * there is nothing else a component can be addressed by; the type is what stops a prefab that
     * has since been re-authored from pouring one component's saved values into another.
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
     * Puts a saved tag back.
     *
     * <p>Deliberately <b>not</b> recorded in the shadows: what was saved omits every field that does
     * not persist, so calling it "already sent" would suppress the first send of everything left
     * out. Everything is left dirty, and the next tick publishes the real thing.
     *
     * @return whether every slot in the tag found a component of the right type, so a caller
     *         restoring onto a tree that is still being built knows to try again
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
                // the prefab was re-authored since this was written; those values belong to a
                // component that is no longer here, and pouring them into this one would be worse
                // than losing them
                complete = false;
                continue;
            }
            ESStateSchema<ESComponent> schema = component.stateSchema();
            try {
                schema.load(component, schema.saveMask(), new ESStateNbt(slot));
            } catch (RuntimeException unreadable) {
                // Written by a build whose format this one does not read — state formats are not
                // kept compatible (R10 appended tags to every layered move and modifier). Dropped,
                // not retried: the next tick would read the same bytes, and this runs from the tick.
                EntityStudio.LOGGER.warn("[es] the saved state of '{}' could not be read and was dropped: {}",
                        component.type(), unreadable.toString());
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
