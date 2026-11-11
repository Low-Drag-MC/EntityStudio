package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SimulationNetwork {

    private SimulationNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(SimulationPayloads.Request.TYPE, SimulationPayloads.Request.STREAM_CODEC,
                SimulationNetwork::onRequest);
        registrar.playToClient(SimulationPayloads.State.TYPE, SimulationPayloads.State.STREAM_CODEC,
                (state, context) -> SimulationState.receive(state));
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
