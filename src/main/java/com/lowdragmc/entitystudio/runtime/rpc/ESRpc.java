package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcInvocation;
import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>Remote calls between the copies of a component</b> — doc 24 §6, the four rules of Unreal's
 * RPCs as one class:
 *
 * <table>
 *   <tr><th>kind</th><th>called on</th><th>runs on</th></tr>
 *   <tr><td>{@code SERVER}</td><td>the client that <b>owns</b> the entity; on the server it runs
 *       locally; on any other client it is <b>absorbed</b></td><td>the server</td></tr>
 *   <tr><td>{@code CLIENT}</td><td>the server; sent to the entity's own player, dropped for an
 *       entity that is not a player</td><td>that client</td></tr>
 *   <tr><td>{@code MULTICAST}</td><td>the server; runs there too</td><td>every client told about
 *       the entity — the state channel's recipients</td></tr>
 * </table>
 *
 * <h2>Addressing</h2>
 *
 * <p>{@code entityId · rpcShapeHash · slot · rpcIndex · args}. The slot numbers the components
 * that declare calls, tree order across every mount ({@link ESEntityRuntime#rpcSlots()}), and the
 * hash folds their types and their schemas' digests, so a message from a copy whose trees or
 * scripts differ is dropped rather than delivered to the wrong handler.
 *
 * <h2>Authorisation is a property of the message</h2>
 *
 * <p>The server accepts a call only from the connection whose player <b>is</b> the entity, and only
 * for a component on a mount with {@code CONTROL} — the same rule the movement channel applies to
 * an input packet ({@code MoveNetwork.input}), stated once more here. Unreal's
 * {@code ShouldCallRemoteFunction} requires {@code bNetOwner}; this is what "owner" means for us.
 * A validator that says no drops the call with a log line and does not disconnect.
 *
 * <h2>What is not here</h2>
 *
 * <p>No reliable/unreliable axis (TCP), no "call on somebody else's entity" (there is no owner
 * chain yet, §6.2), no blueprint-side validator (§9).
 */
public final class ESRpc {

    private ESRpc() {
    }

    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    /** Logs a warning once per key — the layer's way of saying something without saying it per tick. */
    public static void warnOnce(String key, String message, Object... args) {
        if (WARNED.add(key)) {
            EntityStudio.LOGGER.warn("[es] " + message, args);
        }
    }

    /** For tests: the next warning with a key already seen is logged again. */
    public static void forgetWarnings() {
        WARNED.clear();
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
            warnOnce("unknown:" + component.type() + ":" + name,
                    "component {} declares no rpc named '{}'", component.type(), name);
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
            // no entity behind the tree — the editor, a test's stub — is the standalone case:
            // every kind runs here, as it would in a world with no server to defer to
            return execute(component, definition, definition.args().read(encodeArgs(definition, args)),
                    RpcInvocation.local(definition.kind()));
        }
        boolean client = host.level().isClientSide();
        switch (definition.kind()) {
            case SERVER -> {
                if (!client) {
                    return execute(component, definition, copy(definition, args), RpcInvocation.local(RpcKind.SERVER));
                }
                if (!(host instanceof Player owner && owner.isLocalPlayer())) {
                    // Unreal: a call with no owning connection is Absorbed — not an error, and
                    // the normal fate of a server call made from a simulated copy. ⚠️ The same
                    // test the server applies (entity == sender), not isControlledByLocalInstance:
                    // that is also true of what the local player rides, and the server would drop
                    // a call for the horse — there is no owner chain yet (doc 24 §6.2).
                    return false;
                }
                byte[] message = encode(component, host, index, definition, args);
                if (message == null) {
                    return false;
                }
                PacketDistributor.sendToServer(new ESRpcPayload(message));
                return true;
            }
            case CLIENT -> {
                if (client) {
                    if (host.isControlledByLocalInstance()) {
                        return execute(component, definition, copy(definition, args), RpcInvocation.local(RpcKind.CLIENT));
                    }
                    return false;
                }
                if (!(host instanceof ServerPlayer player)) {
                    warnOnce("client-rpc-not-player:" + component.type() + ":" + definition.name(),
                            "client rpc '{}' on {} was dropped: the entity is not a player, so no "
                                    + "client owns it", definition.name(), component.type());
                    return false;
                }
                byte[] message = encode(component, host, index, definition, args);
                if (message == null) {
                    return false;
                }
                PacketDistributor.sendToPlayer(player, new ESRpcPayload(message));
                return true;
            }
            case MULTICAST -> {
                if (client) {
                    return execute(component, definition, copy(definition, args), RpcInvocation.local(RpcKind.MULTICAST));
                }
                byte[] message = encode(component, host, index, definition, args);
                Object[] values = copy(definition, args);
                boolean ran = execute(component, definition, values, RpcInvocation.local(RpcKind.MULTICAST));
                if (!ran) {
                    return false;
                }
                if (message == null) {
                    return false;   // ran here, but nobody else was told — which is what "sent" asks
                }
                if (host.level() instanceof ServerLevel level) {
                    ESRpcPayload payload = new ESRpcPayload(message);
                    for (ServerPlayer watcher : ESStateSync.recipients(level, host)) {
                        PacketDistributor.sendToPlayer(watcher, payload);
                    }
                }
                return true;
            }
        }
        return false;
    }

    // ---- receiving ----

    /**
     * A call that came up from a client. Accepted only from the player the entity is, on a
     * component whose mount controls the host; everything else is dropped with one warning.
     */
    public static void receiveOnServer(byte[] message, ServerPlayer sender) {
        ESStateBytes in = ESStateBytes.reading(message);
        int entityId = in.varInt();
        Entity entity = sender.serverLevel().getEntity(entityId);
        if (entity == null) {
            return;   // gone before the call arrived
        }
        // ⚠️ The one gate, and it is load-bearing: the message names the entity, and the call is
        // resolved against THAT entity, so without this line anybody could call a server rpc on
        // anybody's body. (Resolving against the sender instead would have made the gate look
        // redundant — a mutation removing it survived until the resolve was moved to the message.)
        if (entity != sender) {
            warnOnce("rpc-not-owner:" + sender.getGameProfile().getName(),
                    "{} sent an rpc for entity {} which is not them; dropped",
                    sender.getGameProfile().getName(), entityId);
            return;
        }
        Target target = resolve(in, entity, "server");
        if (target == null) {
            return;
        }
        if (target.definition.kind() != RpcKind.SERVER) {
            warnOnce("rpc-kind-up:" + target.definition.name(),
                    "{} sent a {} rpc '{}' to the server; only server rpcs go up",
                    sender.getGameProfile().getName(), target.definition.kind(), target.definition.name());
            return;
        }
        ESObject owner = target.component.owner();
        PrefabInstance tree = owner == null ? null : owner.tree();
        if (tree == null || !tree.controlsHost()) {
            warnOnce("rpc-no-control:" + target.definition.name(),
                    "{} called server rpc '{}' on a mount without CONTROL; dropped",
                    sender.getGameProfile().getName(), target.definition.name());
            return;
        }
        Object[] values = target.definition.args().read(in);
        execute(target.component, target.definition, values, RpcInvocation.remote(RpcKind.SERVER, sender));
    }

    /** A call that came down from the server: a client rpc for this player, or a multicast. */
    public static void receiveOnClient(byte[] message, Level level) {
        ESStateBytes in = ESStateBytes.reading(message);
        int entityId = in.varInt();
        Entity entity = level.getEntity(entityId);
        if (entity == null) {
            return;   // gone before the call arrived; nothing to run it on
        }
        Target target = resolve(in, entity, "client");
        if (target == null) {
            return;
        }
        if (target.definition.kind() == RpcKind.SERVER) {
            warnOnce("rpc-kind-down:" + target.definition.name(),
                    "the server sent server rpc '{}' down to a client; dropped", target.definition.name());
            return;
        }
        Object[] values = target.definition.args().read(in);
        execute(target.component, target.definition, values,
                RpcInvocation.remote(target.definition.kind(), null));
    }

    private record Target(ESComponent component, ESRpcSchema.Definition<ESComponent> definition) {
    }

    /** Shape hash, slot and index — the component and the call they name, or null with a reason logged. */
    @Nullable
    private static Target resolve(ESStateBytes in, Entity entity, String side) {
        short shape = (short) in.i16();
        int slot = in.varInt();
        int rpcIndex = in.varInt();
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return null;   // the tree is not built on this side yet: the call has nothing to land on
        }
        if (shape != runtime.rpcShapeHash()) {
            // The two sides do not agree about which components declare calls. Dropped, as Unreal
            // drops an rpc on an unresolved object — but said out loud, once per entity and shape:
            // one script that resolves on only one side (a reference the server cannot read, a
            // graph that failed to load) takes every call on the entity with it, the Java ones
            // included, and a debug line would make that the one failure in this layer nobody sees.
            warnOnce("rpc-shape:" + entity.getId() + ":" + shape + ":" + runtime.rpcShapeHash(),
                    "rpc for entity {} dropped on the {}: the two sides disagree about which "
                            + "components declare calls ({} here, {} sent) — a script that has not "
                            + "resolved on one side, most likely",
                    entity.getId(), side, runtime.rpcShapeHash(), shape);
            return null;
        }
        List<ESComponent> slots = runtime.rpcSlots();
        if (slot < 0 || slot >= slots.size()) {
            return null;
        }
        ESComponent component = slots.get(slot);
        ESRpcSchema<ESComponent> schema = component.rpcSchema();
        if (rpcIndex < 0 || rpcIndex >= schema.size()) {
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
    private static byte[] encode(ESComponent component, Entity host, int index,
                                 ESRpcSchema.Definition<ESComponent> definition, Object[] args) {
        ESEntityRuntime runtime = ESEntityRuntime.of(host);
        int slot = runtime == null ? -1 : runtime.rpcSlotOf(component);
        if (slot < 0) {
            warnOnce("rpc-no-slot:" + component.type() + ":" + definition.name(),
                    "rpc '{}' on {} could not be sent: the component has no rpc slot on its entity yet",
                    definition.name(), component.type());
            return null;
        }
        ESStateBytes out = new ESStateBytes();
        out.varInt(host.getId());
        out.i16(runtime.rpcShapeHash());
        out.varInt(slot);
        out.varInt(index);
        definition.args().write(out, args);
        return out.toByteArray();
    }

    private static ESStateBytes encodeArgs(ESRpcSchema.Definition<ESComponent> definition, Object[] args) {
        ESStateBytes out = new ESStateBytes();
        definition.args().write(out, args);
        return ESStateBytes.reading(out.toByteArray());
    }

    /**
     * The arguments as the other end would decode them — through the codec even for a local run,
     * so a value that would not survive the wire does not survive a single-player world either.
     */
    private static Object[] copy(ESRpcSchema.Definition<ESComponent> definition, Object[] args) {
        return definition.args().read(encodeArgs(definition, args));
    }

    /** Validates, then runs; false when the validator said no or the handler threw. */
    private static boolean execute(ESComponent component, ESRpcSchema.Definition<ESComponent> definition,
                                   Object[] values, RpcInvocation invocation) {
        try {
            if (definition.validator() != null
                    && !definition.validator().validate(component, values, invocation)) {
                warnOnce("rpc-invalid:" + component.type() + ":" + definition.name(),
                        "rpc '{}' on {} failed validation and was dropped", definition.name(), component.type());
                return false;
            }
            definition.handler().call(component, values, invocation);
            return true;
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn("[es] rpc '{}' on {} threw", definition.name(), component.type(), e);
            return false;
        }
    }

    @Nullable
    private static Entity hostOf(ESComponent component) {
        ESObject owner = component.owner();
        PrefabInstance tree = owner == null ? null : owner.tree();
        return tree == null ? null : tree.host();
    }
}
