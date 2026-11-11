package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SimulationNetwork {

    /** How far from the player a body may be put down: what the Game view shows of the sandbox, and more. */
    private static final double REACH = 128;

    private SimulationNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(SimulationPayloads.Request.TYPE, SimulationPayloads.Request.STREAM_CODEC,
                SimulationNetwork::onRequest);
        registrar.playToClient(SimulationPayloads.State.TYPE, SimulationPayloads.State.STREAM_CODEC,
                (state, context) -> SimulationState.receive(state));
        registrar.playToServer(SimulationPayloads.Change.TYPE, SimulationPayloads.Change.STREAM_CODEC,
                SimulationNetwork::onChange);
        registrar.playToClient(SimulationPayloads.Placed.TYPE, SimulationPayloads.Placed.STREAM_CODEC,
                (placed, context) -> SimulationState.placed(placed.entity()));
        registrar.playToServer(SimulationPayloads.Inspect.TYPE, SimulationPayloads.Inspect.STREAM_CODEC,
                ServerCopies::inspect);
        registrar.playToServer(SimulationPayloads.Edit.TYPE, SimulationPayloads.Edit.STREAM_CODEC, ServerCopies::edit);
        registrar.playToClient(SimulationPayloads.ServerCopy.TYPE, SimulationPayloads.ServerCopy.STREAM_CODEC,
                (copy, context) -> SimulationState.serverCopy(copy));
    }

    /** What the editor's Game view changes in its player's sandbox, and nothing outside it (doc 63 §11.12). */
    private static void onChange(SimulationPayloads.Change change, IPayloadContext context) {
        SandboxLevel sandbox = context.player() instanceof ServerPlayer player ? Simulations.ownSandbox(player) : null;
        if (sandbox == null) {
            return;
        }
        ServerPlayer player = (ServerPlayer) context.player();
        switch (change.kind()) {
            case PLACE -> {
                if (Simulations.canRead(change.prefab()) && change.position().distanceTo(player.position()) <= REACH) {
                    Entity placed = Simulations.placeAt(sandbox, change.prefab(), change.position(),
                            player.getEyePosition());
                    ESPackets.sendTo(player, new SimulationPayloads.Placed(placed.getId()));
                }
            }
            case REMOVE -> {
                Entity entity = sandbox.getEntity(change.entity());
                if (entity != null && !(entity instanceof Player)) {
                    entity.discard();
                }
            }
            case MOVE -> {
                Entity entity = sandbox.getEntity(change.entity());
                if (entity != null && !(entity instanceof Player)
                        && change.position().distanceTo(player.position()) <= REACH) {
                    Simulations.moveTo(entity, change.position(), change.yaw());
                }
            }
        }
    }

    /** A singleplayer host or an operator, as for {@code /es} and the debugger. */
    public static boolean mayUse(ServerPlayer player) {
        var server = player.getServer();
        return server != null && (server.isSingleplayerOwner(player.getGameProfile()) || player.hasPermissions(2));
    }

    private static void onRequest(SimulationPayloads.Request request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        if (!mayUse(player)) {
            refuse(player, "entitystudio.simulation.refused.permission", "");
            return;
        }
        switch (request.action()) {
            case START -> {
                if (!Simulations.canRead(request.prefab())) {
                    refuse(player, "entitystudio.simulation.refused.prefab", request.prefab().toString());
                } else if (Simulations.start(player, request.prefab(), request.mode(), request.stage()) == null) {
                    refuse(player, "entitystudio.simulation.refused.travel", "");
                }
            }
            case STOP -> Simulations.stop(player);
            case RELOAD -> Simulations.reload(player);
            case PAUSE, RESUME, STEP -> {
                if (!Simulations.isSimulating(player)) {
                    return;
                }
                switch (request.action()) {
                    case PAUSE -> SimulationPause.pause(player.server);
                    case RESUME -> SimulationPause.resume(player.server);
                    default -> SimulationPause.step(player.server);
                }
            }
        }
    }

    static void tell(ServerPlayer player, @Nullable SimulationSnapshot snapshot) {
        ESPackets.sendTo(player, state(snapshot));
    }

    private static void refuse(ServerPlayer player, String key, String arg) {
        ESPackets.sendTo(player, state(Simulations.snapshot(player)).refusing(key, arg));
    }

    private static SimulationPayloads.State state(@Nullable SimulationSnapshot snapshot) {
        return snapshot == null ? SimulationPayloads.State.INACTIVE : SimulationPayloads.State.of(snapshot);
    }
}
