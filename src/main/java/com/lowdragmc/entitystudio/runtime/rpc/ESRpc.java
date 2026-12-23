package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcInvocation;
import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Remote calls between the copies of a component — doc 24 §6, Unreal's RPC rules as one class:
 *
 * <ul>
 *   <li>{@code SERVER}: called on the client that owns the entity, runs on the server. Called on the server it runs
 *       there; on any other client it is absorbed.
 *   <li>{@code CLIENT}: called on the server, runs on the client of the player who owns the entity; with no owning
 *       player it runs on the server.
 *   <li>{@code MULTICAST}: called on the server, runs there and on every client told about the entity — the state
 *       channel's recipients.
 * </ul>
 *
 * <p>Addressed as {@code entityId · rpcShapeHash · slot · rpcIndex · args}. The slot numbers the components that
 * declare calls, in tree order across every mount ({@link ESEntityRuntime#rpcSlots()}), and the hash folds their
 * types and their schemas' digests, so a message from a copy whose trees or scripts differ is dropped rather than
 * delivered to the wrong handler.
 *
 * <p>Authorisation is a property of the message. The server accepts a call only from the connection whose player owns
 * the entity ({@link ESEntityRuntime#owningPlayer}: Unreal's {@code GetNetOwningPlayer}, walked over the relationships
 * Minecraft has), and only for a component on a mount with {@code CONTROL}, the rule the movement channel applies to
 * an input packet ({@code MoveNetwork.input}). Unreal's {@code ShouldCallRemoteFunction} requires {@code bNetOwner};
 * this is what owner means here. A validator that says no drops the call with a log line and does not disconnect.
 *
 * <p>Owning is not being: a player may act through the body they drive and the entity they own, so a rideable
 * scripted entity hands its rider the right to make its server calls. Whether a body should be ownable is the body's
 * business, not this layer's.
 *
 * <p>No reliable / unreliable axis (TCP), and no validator on a script's calls, so an argument a client chose (an
 * {@code entity}, say) is a target a client chose, and a handler that acts on one is trusting it.
 */
public final class ESRpc {

    private ESRpc() {}

    /** Logs a warning once per key — the layer's way of saying something without saying it per tick. */
    public static void warnOnce(String key, String message, Object... args) {
        WarnOnce.warn(key, message, args);
    }

    /** For tests: the next warning with a key already seen is logged again. */
    public static void forgetWarnings() {
        WarnOnce.forget();
    }

    // ---- calling ----

    /**
     * Calls {@code name} on {@code component}, routed by its kind — the one entry point a Java
     * component uses ({@code ESComponent.rpc}) and a script's call nodes go through.
     *
     * @return whether the call ran or was sent; false when it was absorbed, dropped or unknown
     */
    public static boolean call(ESComponent component, String name, Object... args) {
        ESRpcSchema<ESComponent> schema = component.rpcSchema();
        int index = schema.indexOf(name);
        if (index < 0) {
            warnOnce(
                    "unknown:" + component.type() + ":" + name,
                    "component {} declares no rpc named '{}'",
                    component.type(),
                    name);
            return false;
        }
        return call(component, index, args);
    }

    public static boolean call(ESComponent component, int index, Object[] args) {
        ESRpcSchema<ESComponent> schema = component.rpcSchema();
        if (index < 0 || index >= schema.size()) {
            return false;
        }
        ESRpcSchema.Definition<ESComponent> definition = schema.get(index);
        Entity host = hostOf(component);
        if (host == null) {
            // no entity behind the tree (the editor, a test's stub, a tree put in the level by itself) is replicated
            // nowhere: every kind runs here. Unreal's AActor::GetFunctionCallspace for an actor with no remote role and
            // no owner: a multicast runs locally only, a call to its own side is local, and an authority with no owner
            // runs the rest where it is called
            return execute(
                    component,
                    definition,
                    definition.args().read(encodeArgs(definition, args)),
                    RpcInvocation.local(definition.kind()));
        }
        boolean client = host.level().isClientSide();
        switch (definition.kind()) {
            case SERVER -> {
                if (!client) {
                    return execute(component, definition, copy(definition, args), RpcInvocation.local(RpcKind.SERVER));
                }
                if (!(ESEntityRuntime.owningPlayer(host) instanceof Player owner && owner.isLocalPlayer())) {
                    // absorbed, as Unreal absorbs a call with no owning connection: not an error, the normal fate of a
                    // server call made on a simulated copy. The same question the server asks of the sender, and it
                    // must stay the same: a client refusing to send what the server would accept makes an owned
                    // body's calls vanish with no warning on either side.
                    return false;
                }
                byte[] message = encode(component, host, index, definition, args);
                if (message == null) {
                    return false;
                }
                sendToServer(message);
                return true;
            }
            case CLIENT -> {
                if (client) {
                    // the same question the server asks before it picks a connection: whose is
                    // this body, and is it this client's
                    if (ESEntityRuntime.owningPlayer(host) instanceof Player owner && owner.isLocalPlayer()) {
                        return execute(
                                component, definition, copy(definition, args), RpcInvocation.local(RpcKind.CLIENT));
                    }
                    return false;
                }
                if (!(ESEntityRuntime.owningPlayer(host) instanceof ServerPlayer player)) {
                    // no player owns it (a mob, a thing the server spawned): runs here, on the server, as Unreal's
                    // GetFunctionCallspace has an authority call a client RPC locally ("ie AI owned objects"). It was
                    // dropped with a warning, which is stricter than Unreal
                    return execute(component, definition, copy(definition, args), RpcInvocation.local(RpcKind.CLIENT));
                }
                byte[] message = encode(component, host, index, definition, args);
                if (message == null) {
                    return false;
                }
                ESPackets.sendTo(player, new ESRpcPayload(message));
                return true;
            }
            case MULTICAST -> {
                if (client) {
                    return execute(
                            component, definition, copy(definition, args), RpcInvocation.local(RpcKind.MULTICAST));
                }
                byte[] message = encode(component, host, index, definition, args);
                Object[] values = copy(definition, args);
                Outcome ran = run(component, definition, values, RpcInvocation.local(RpcKind.MULTICAST));
                if (ran == Outcome.REFUSED) {
                    return false; // the validator said no: nothing happened, so nobody is told
                }
                // a handler that threw is still broadcast: the server has decided the event happened, and the
                // copies' handlers are not the one that failed
                if (message == null) {
                    return false; // ran here, but nobody else was told — which is what "sent" asks
                }
                if (host.level() instanceof ServerLevel level) {
                    ESRpcPayload payload = new ESRpcPayload(message);
                    for (ServerPlayer watcher : ESStateSync.recipients(level, host)) {
                        ESPackets.sendTo(watcher, payload);
                    }
                }
                return true;
            }
        }
        return false;
    }

    // ---- a client's calls made in one go ----

    /** How deep this client is in {@link #batch} scopes; its server calls wait in {@link #BATCHED} while above 0. */
    private static int batching;

    private static final List<byte[]> BATCHED = new ArrayList<>();
    private static int batchedBytes;

    private static final Batch BATCH = ESRpc::endBatch;

    /** A {@link #batch} scope; closing it sends what was held. */
    public interface Batch extends AutoCloseable {
        @Override
        void close();
    }

    /**
     * Holds this client's server calls until the scope closes, then sends them as one payload, which the server runs
     * in one go, in the order they were made: what one press does — an ability started, and the facing it turns the
     * body to — lands in one of the server's ticks, never split by one, and its watchers are told of it in one
     * message. Scopes nest; the outermost sends. Calls made on the server, or to a client, are not held.
     *
     * <p>Only these calls wait: whatever else the client sends inside the scope — a movement request, a vanilla packet —
     * goes as it is made, and so reaches the server ahead of the calls held here.
     *
     * @implNote Unreal sends everything a client called in a frame in that frame's packet, and its server reads a
     *     client's packets before its world ticks, so one frame's calls always land in one server frame; the
     *     ability system's own {@code FScopedServerAbilityRPCBatcher} folds an activation's calls into one besides.
     */
    public static Batch batch() {
        batching++;
        return BATCH;
    }

    private static void endBatch() {
        if (batching <= 0) {
            return;
        }
        batching--;
        if (batching == 0) {
            flushBatch();
        }
    }

    private static void sendToServer(byte[] message) {
        if (batching <= 0) {
            PacketDistributor.sendToServer(new ESRpcPayload(message));
            return;
        }
        if (BATCHED.size() >= ESRpcPayload.MAX_CALLS || batchedBytes + message.length > ESRpcPayload.MAX_MESSAGE) {
            flushBatch();
        }
        BATCHED.add(message);
        batchedBytes += message.length;
    }

    private static void flushBatch() {
        if (BATCHED.isEmpty()) {
            return;
        }
        ESRpcPayload payload = new ESRpcPayload(BATCHED);
        BATCHED.clear();
        batchedBytes = 0;
        PacketDistributor.sendToServer(payload);
    }

    // ---- receiving ----

    // ---- calls that arrived before this side had a tree to land them on ----

    /**
     * One call, waiting for the entity's tree.
     *
     * <p>Packets are handled before the entity tick, and the tree a call addresses is built by the entity tick — the
     * fact the state channel's inbox is built around ({@code ESEntityRuntime.inbox}). The two sides build their trees
     * independently from the replicated mount list, so a client whose tick lands first runs its {@code Begin Play},
     * sends a Server RPC, and the server would drop it for want of a tree it is about to build. Not a theory: the
     * multi-process suite lost a call this way in about one run in three.
     *
     * <p>Held for {@link #PENDING_ATTEMPTS} of the entity's own ticks, then dropped with a warning.
     */
    private record Pending(
            byte[] message, @Nullable ServerPlayer sender, Level level, int attemptsLeft, int ticksLeft) {}

    /** Two of the entity's ticks: the tree is built by the first one after the call arrives. */
    private static final int PENDING_ATTEMPTS = 2;
    /** Small on purpose — this is a one-tick gap, not a queue. Oldest goes first, as the inbox does. */
    private static final int MAX_PENDING = 32;

    /**
     * How many level ticks a held call may wait for its entity's tree. A tree is built on the
     * entity's next tick; an entity that never ticks with a tree — a player with no mounts who
     * sent a call anyway — would otherwise hold its message, and its sender, for good.
     */
    private static final int PENDING_TTL_TICKS = 40;

    // insertion-ordered, so "the oldest" below is the oldest, not whichever hashes first
    private static final Map<Integer, List<Pending>> PENDING_SERVER = new LinkedHashMap<>();
    private static final Map<Integer, List<Pending>> PENDING_CLIENT = new LinkedHashMap<>();

    private static Map<Integer, List<Pending>> pendingFor(boolean clientSide) {
        return clientSide ? PENDING_CLIENT : PENDING_SERVER;
    }

    private static void hold(Entity entity, byte[] message, @Nullable ServerPlayer sender) {
        var pending = pendingFor(entity.level().isClientSide);
        int total = 0;
        for (var list : pending.values()) {
            total += list.size();
        }
        if (total >= MAX_PENDING) {
            warnOnce(
                    "rpc-pending-full", "more than {} rpcs are waiting for trees; the oldest are dropped", MAX_PENDING);
            var oldest = pending.entrySet().iterator();
            if (oldest.hasNext()) {
                oldest.next();
                oldest.remove();
            }
        }
        pending.computeIfAbsent(entity.getId(), id -> new ArrayList<>(1))
                .add(new Pending(message, sender, entity.level(), PENDING_ATTEMPTS, PENDING_TTL_TICKS));
    }

    /**
     * Ages what is held on one side by a level tick and drops what has waited too long — the
     * entity's own tick delivers a call whose tree arrived; this is for the tree that never does.
     */
    public static void expirePending(boolean clientSide) {
        var pending = pendingFor(clientSide);
        if (pending.isEmpty()) {
            return;
        }
        var byEntity = pending.entrySet().iterator();
        while (byEntity.hasNext()) {
            var entry = byEntity.next();
            var list = entry.getValue();
            for (int i = list.size() - 1; i >= 0; i--) {
                Pending call = list.get(i);
                if (call.ticksLeft() <= 1) {
                    list.remove(i);
                    warnOnce(
                            "rpc-pending-expired:" + (clientSide ? "client" : "server"),
                            "an rpc for entity {} waited {} ticks for a tree that never came and was dropped",
                            entry.getKey(),
                            PENDING_TTL_TICKS);
                } else {
                    list.set(
                            i,
                            new Pending(
                                    call.message(),
                                    call.sender(),
                                    call.level(),
                                    call.attemptsLeft(),
                                    call.ticksLeft() - 1));
                }
            }
            if (list.isEmpty()) {
                byEntity.remove();
            }
        }
    }

    /**
     * Runs whatever was waiting for this entity's tree, now that the tick has built it. Called from
     * {@code ESLevelRuntime.tick} on the side that ticked, where and when the state inbox is drained, so a call is late
     * by nothing an author could see.
     */
    public static void deliverPending(Entity entity) {
        var pending = pendingFor(entity.level().isClientSide);
        if (pending.isEmpty()) {
            return;
        }
        List<Pending> waiting = pending.remove(entity.getId());
        if (waiting == null) {
            return;
        }
        for (Pending call : waiting) {
            if (call.sender() != null) {
                receiveOnServer(call.message(), call.sender(), call.attemptsLeft() - 1);
            } else {
                receiveOnClient(call.message(), entity.level(), call.attemptsLeft() - 1);
            }
        }
    }

    /** Forgets everything held on one side. */
    public static void clearPending(boolean clientSide) {
        pendingFor(clientSide).clear();
    }

    /**
     * Forgets what was held for a level that is going away — that level's alone: a server unloads one at runtime
     * (a simulation's sandbox, doc 63) while its other levels' calls still wait for their trees.
     */
    public static void clearPending(Level level) {
        var byEntity = pendingFor(level.isClientSide).values().iterator();
        while (byEntity.hasNext()) {
            var list = byEntity.next();
            list.removeIf(call -> call.level() == level);
            if (list.isEmpty()) {
                byEntity.remove();
            }
        }
    }

    /**
     * A call that came up from a client. Accepted only from the player who owns the entity
     * ({@link ESEntityRuntime#owningPlayer}), on a component of any of its mounts; everything else is dropped with one
     * warning. Unreal's rule: a client may call a server RPC on any actor it owns, and on its components. Which mount
     * drives the body is not asked — a skin's ability system (the built-in player's) takes its owner's calls too.
     */
    public static void receiveOnServer(byte[] message, ServerPlayer sender) {
        receiveOnServer(message, sender, PENDING_ATTEMPTS);
    }

    /**
     * The calls of one arrival, in order, on the side it arrived on — the server's when {@code receiver} is the player
     * who sent them there, else this client's. Each on its own: one that cannot be read is dropped with a warning and
     * the rest still run, as a call arriving by itself was (NeoForge logs a handler that throws and keeps the
     * connection, and so does this; a validator saying no does not disconnect either).
     *
     * <p>Minecraft's {@code rate-limit} (off unless the server sets it) counts packets, so the calls of one payload
     * count once: what bounds a payload is its own caps ({@link ESRpcPayload#MAX_CALLS} calls,
     * {@link ESRpcPayload#MAX_MESSAGE} bytes).
     */
    public static void receiveAll(List<byte[]> messages, Player receiver) {
        for (byte[] message : messages) {
            try {
                if (receiver instanceof ServerPlayer sender) {
                    receiveOnServer(message, sender);
                } else {
                    receiveOnClient(message, receiver.level());
                }
            } catch (RuntimeException e) {
                warnOnce(
                        "rpc-unreadable:" + receiver.getName().getString(),
                        "an rpc {} could not be read and was dropped: {}",
                        receiver instanceof ServerPlayer
                                ? "from " + receiver.getName().getString()
                                : "from the server",
                        e.toString());
            }
        }
    }

    private static void receiveOnServer(byte[] message, ServerPlayer sender, int attemptsLeft) {
        ESStateBytes in = ESStateBytes.reading(message);
        int entityId = in.varInt();
        Entity entity = sender.serverLevel().getEntity(entityId);
        if (entity == null) {
            return; // gone before the call arrived
        }
        // The ownership gate, and it is load-bearing: the call is resolved against the entity the message names, so
        // without this line anybody could call a server rpc on anybody's body. Owns, not is — Unreal's rule, and the
        // same walk the sending side made (ESEntityRuntime.owningPlayer): a player may act through the body they ride
        // and the minion they own; a player who owns neither still cannot touch it.
        if (ESEntityRuntime.owningPlayer(entity) != sender) {
            warnOnce(
                    "rpc-not-owner:" + sender.getGameProfile().getName(),
                    "{} sent an rpc for entity {}, which they do not own; dropped",
                    sender.getGameProfile().getName(),
                    entityId);
            return;
        }
        Target target = resolve(in, entity, "server", attemptsLeft);
        if (target == null) {
            if (attemptsLeft > 1 && takesNoneYet(ESEntityRuntime.of(entity))) {
                hold(entity, message, sender);
            }
            return;
        }
        if (target.definition.kind() != RpcKind.SERVER) {
            warnOnce(
                    "rpc-kind-up:" + target.definition.name(),
                    "{} sent a {} rpc '{}' to the server; only server rpcs go up",
                    sender.getGameProfile().getName(),
                    target.definition.kind(),
                    target.definition.name());
            return;
        }
        Object[] values = target.definition.args().read(in);
        execute(target.component, target.definition, values, RpcInvocation.remote(RpcKind.SERVER, sender));
    }

    /** A call that came down from the server: a client rpc for this player, or a multicast. */
    public static void receiveOnClient(byte[] message, Level level) {
        receiveOnClient(message, level, PENDING_ATTEMPTS);
    }

    private static void receiveOnClient(byte[] message, Level level, int attemptsLeft) {
        ESStateBytes in = ESStateBytes.reading(message);
        int entityId = in.varInt();
        Entity entity = level.getEntity(entityId);
        if (entity == null) {
            return; // gone before the call arrived; nothing to run it on
        }
        Target target = resolve(in, entity, "client", attemptsLeft);
        if (target == null) {
            if (attemptsLeft > 1 && takesNoneYet(ESEntityRuntime.of(entity))) {
                hold(entity, message, null);
            }
            return;
        }
        if (target.definition.kind() == RpcKind.SERVER) {
            warnOnce(
                    "rpc-kind-down:" + target.definition.name(),
                    "the server sent server rpc '{}' down to a client; dropped",
                    target.definition.name());
            return;
        }
        Object[] values = target.definition.args().read(in);
        execute(target.component, target.definition, values, RpcInvocation.remote(target.definition.kind(), null));
    }

    /** Whether calls to a body wait for its next tick: it has no tree, or one that has not begun play in one. */
    private static boolean takesNoneYet(@Nullable ESEntityRuntime runtime) {
        return runtime == null || runtime.isStandingBy();
    }

    private record Target(ESComponent component, ESRpcSchema.Definition<ESComponent> definition) {}

    /** Shape hash, slot and index — the component and the call they name, or null with a reason logged. */
    @Nullable
    private static Target resolve(ESStateBytes in, Entity entity, String side, int attemptsLeft) {
        short shape = (short) in.i16();
        int slot = in.varInt();
        int rpcIndex = in.varInt();
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (takesNoneYet(runtime)) {
            // warned only once the waiting is over: a call that arrives a tick before its tree is normal and held
            // (Pending); one still homeless after the entity has ticked is a real loss and must reach the log.
            // Keyed without the entity id (here and below): the set is never cleared, ids are never reused, and one
            // prefab failing the same way on every entity would grow it for the life of the process
            if (attemptsLeft <= 1) {
                warnOnce(
                        "rpc-no-tree:" + entity.getType() + ":" + side,
                        "rpc for entity {} dropped on the {}: still no tree after waiting a tick",
                        entity.getId(),
                        side);
            }
            return null;
        }
        if (shape != runtime.rpcShapeHash()) {
            // the two sides disagree about which components declare calls. Dropped, as Unreal drops an rpc on an
            // unresolved object, but warned (once per entity type and pair of hashes): one script that resolves on
            // one side only (a reference the server cannot read, a graph that failed to load) takes every call on
            // the entity with it, the Java ones included, and a debug line would hide that.
            warnOnce(
                    "rpc-shape:" + entity.getType() + ":" + shape + ":" + runtime.rpcShapeHash(),
                    "rpc for entity {} dropped on the {}: the two sides disagree about which "
                            + "components declare calls ({} here, {} sent) — a script that has not "
                            + "resolved on one side, most likely",
                    entity.getId(),
                    side,
                    runtime.rpcShapeHash(),
                    shape);
            return null;
        }
        List<ESComponent> slots = runtime.rpcSlots();
        if (slot < 0 || slot >= slots.size()) {
            warnOnce(
                    "rpc-slot:" + entity.getType() + ":" + slot + ":" + side,
                    "rpc for entity {} dropped on the {}: slot {} of {} — the two sides agree about "
                            + "the shape but not about the list, which should be impossible",
                    entity.getId(),
                    side,
                    slot,
                    slots.size());
            return null;
        }
        ESComponent component = slots.get(slot);
        ESRpcSchema<ESComponent> schema = component.rpcSchema();
        if (rpcIndex < 0 || rpcIndex >= schema.size()) {
            warnOnce(
                    "rpc-index:" + component.type() + ":" + rpcIndex + ":" + side,
                    "rpc {} of {} dropped on the {} for component {}: the component declares a "
                            + "different set of calls here",
                    rpcIndex,
                    schema.size(),
                    side,
                    component.type());
            return null;
        }
        return new Target(component, schema.get(rpcIndex));
    }

    // ---- the message ----

    /**
     * The bytes a call to {@code index} on {@code component} would send, or null when the component
     * has no rpc slot on its entity. Public for tests, which feed it back through
     * {@link #receiveOnServer} and {@link #receiveOnClient}.
     */
    @Nullable
    public static byte[] encode(ESComponent component, int index, Object[] args) {
        Entity host = hostOf(component);
        ESRpcSchema<ESComponent> schema = component.rpcSchema();
        if (host == null || index < 0 || index >= schema.size()) {
            return null;
        }
        return encode(component, host, index, schema.get(index), args);
    }

    @Nullable
    private static byte[] encode(
            ESComponent component,
            Entity host,
            int index,
            ESRpcSchema.Definition<ESComponent> definition,
            Object[] args) {
        ESEntityRuntime runtime = ESEntityRuntime.of(host);
        int slot = runtime == null ? -1 : runtime.rpcSlotOf(component);
        if (slot < 0) {
            warnOnce(
                    "rpc-no-slot:" + component.type() + ":" + definition.name(),
                    "rpc '{}' on {} could not be sent: the component has no rpc slot on its entity yet",
                    definition.name(),
                    component.type());
            return null;
        }
        ESStateBytes out = new ESStateBytes();
        out.varInt(host.getId());
        out.i16(runtime.rpcShapeHash());
        out.varInt(slot);
        out.varInt(index);
        definition.args().write(out, args);
        byte[] message = out.toByteArray();
        if (message.length > ESRpcPayload.MAX_MESSAGE) {
            // checked where it is made, not only where it is read: over the limit the decoder throws, and a throw in a
            // decoder closes the connection, where this layer's promise is a log line and a dropped call (doc 24 §9)
            warnOnce(
                    "rpc-too-large:" + component.type() + ":" + definition.name(),
                    "rpc '{}' on {} was not sent: {} bytes, the most a message may carry is {}",
                    definition.name(),
                    component.type(),
                    message.length,
                    ESRpcPayload.MAX_MESSAGE);
            return null;
        }
        return message;
    }

    private static ESStateBytes encodeArgs(ESRpcSchema.Definition<ESComponent> definition, Object[] args) {
        ESStateBytes out = new ESStateBytes();
        definition.args().write(out, args);
        return ESStateBytes.reading(out.toByteArray());
    }

    /**
     * The arguments as the other end would decode them: through the codec even for a local run, so a value that would
     * not survive the wire does not survive a single-player world either.
     */
    private static Object[] copy(ESRpcSchema.Definition<ESComponent> definition, Object[] args) {
        return definition.args().read(encodeArgs(definition, args));
    }

    /** Validates, then runs; false when the validator said no or the handler threw. */
    private static boolean execute(
            ESComponent component,
            ESRpcSchema.Definition<ESComponent> definition,
            Object[] values,
            RpcInvocation invocation) {
        return run(component, definition, values, invocation) == Outcome.RAN;
    }

    /** What became of a call: the validator refused it, the handler ran, or the handler threw. */
    private enum Outcome {
        REFUSED,
        RAN,
        THREW
    }

    private static Outcome run(
            ESComponent component,
            ESRpcSchema.Definition<ESComponent> definition,
            Object[] values,
            RpcInvocation invocation) {
        try {
            if (definition.validator() != null && !definition.validator().validate(component, values, invocation)) {
                warnOnce(
                        "rpc-invalid:" + component.type() + ":" + definition.name(),
                        "rpc '{}' on {} failed validation and was dropped",
                        definition.name(),
                        component.type());
                return Outcome.REFUSED;
            }
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn(
                    "[es] rpc '{}' on {}: the validator threw", definition.name(), component.type(), e);
            return Outcome.REFUSED;
        }
        try {
            definition.handler().call(component, values, invocation);
            return Outcome.RAN;
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn("[es] rpc '{}' on {} threw", definition.name(), component.type(), e);
            return Outcome.THREW;
        }
    }

    @Nullable
    private static Entity hostOf(ESComponent component) {
        ESObject owner = component.owner();
        PrefabInstance tree = owner == null ? null : owner.tree();
        return tree == null ? null : tree.host();
    }
}
