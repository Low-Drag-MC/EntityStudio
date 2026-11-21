package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationNetwork;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SceneEditNetwork {

    private SceneEditNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(
                SceneEditPayloads.Request.TYPE, SceneEditPayloads.Request.STREAM_CODEC, SceneEditNetwork::onRequest);
        registrar.playToClient(
                SceneEditPayloads.State.TYPE,
                SceneEditPayloads.State.STREAM_CODEC,
                (state, context) -> SceneEditState.receive(state));
        registrar.playToClient(
                SceneEditPayloads.Step.TYPE,
                SceneEditPayloads.Step.STREAM_CODEC,
                (step, context) -> SceneEditState.step(step));
    }

    /**
     * Whatever a client sends: anything it should not ask is answered no, never thrown. Only a trip is answered — its
     * editor is put away until it hears back; anything else refused is only logged.
     */
    private static void onRequest(SceneEditPayloads.Request request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        boolean trip = request.action().isTrip();
        if (!SimulationNetwork.mayUse(player)) {
            if (trip) {
                refuse(player, "es.scene.refused.permission", "");
            }
            return;
        }
        try {
            handle(player, request);
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.error("[es] a scene edit request ({}) failed", request.action(), e);
            if (trip) {
                refuse(player, "es.scene.refused.failed", "");
            }
        }
    }

    private static void handle(ServerPlayer player, SceneEditPayloads.Request request) {
        switch (request.action()) {
            case OPEN -> {
                request.scene().ifPresent(SceneLoader::checkId);
                SceneSettings settings = SceneSettings.read(request.settings());
                String recoveryKey = SceneRecovery.checkKey(request.recoveryKey());
                // what was kept when the world was left, taken back; the scene's file when nothing is kept there
                SceneEditing.Contents kept = request.restoreKey().isEmpty()
                        ? null
                        : SceneEditing.readKept(player.server, SceneRecovery.checkKey(request.restoreKey()));
                if (Simulations.isSimulating(player)) {
                    refuse(player, "es.scene.refused.simulating", "");
                } else if (fits(player, settings)) {
                    SceneEditing.Contents contents =
                            kept != null ? kept : SceneEditing.readContents(player.server, request.scene());
                    if (contents == null) {
                        refuse(
                                player,
                                "es.scene.refused.unreadable",
                                request.scene().map(ResourceLocation::toString).orElse(""));
                    } else if (SceneEditing.open(player, request.scene(), settings, contents, recoveryKey, kept != null)
                            == null) {
                        refuse(player, "es.scene.refused.travel", "");
                    }
                }
            }
            case OPEN_FROM_WORLD -> {
                SceneSettings settings = SceneSettings.read(request.settings());
                String recoveryKey = SceneRecovery.checkKey(request.recoveryKey());
                if (Simulations.isSimulating(player)) {
                    refuse(player, "es.scene.refused.simulating", "");
                } else if (SceneEditing.isEditing(player) || player.level() instanceof SandboxLevel) {
                    refuse(player, "es.scene.refused.from_world", "");
                } else if (fits(player, settings)
                        && SceneEditing.openFromWorld(player, settings, recoveryKey) == null) {
                    refuse(player, "es.scene.refused.travel", "");
                }
            }
            case REOPEN -> {
                SceneSettings settings = SceneSettings.read(request.settings());
                if (fits(player, settings) && SceneEditing.reopen(player, settings) == null) {
                    refuse(player, "es.scene.refused.travel", "");
                }
            }
            case CLOSE -> {
                ServerPlayer after = SceneEditing.close(player);
                if (SceneEditing.isEditing(after)) {
                    // the trip home refused: the editor, put away for it, comes back
                    refuse(after, "es.scene.refused.home", "");
                }
            }
            case UNDO -> request.level().ifPresent(level -> SceneEditing.undo(player, level, request.step()));
            case REDO -> request.level().ifPresent(level -> SceneEditing.redo(player, level, request.step()));
            case SETTINGS ->
                SceneEditing.settingsChanged(
                        player, SceneSettings.read(request.settings()), SceneRecovery.checkKey(request.recoveryKey()));
            case SAVED ->
                SceneEditing.saved(
                        player,
                        request.scene().map(SceneLoader::checkId),
                        request.step(),
                        SceneSettings.read(request.settings()),
                        SceneRecovery.checkKey(request.recoveryKey()));
        }
    }

    /** Bounds a level of the background can hold, and saving can read; refused, and false, when not. */
    private static boolean fits(ServerPlayer player, SceneSettings settings) {
        if (!SceneSettings.fitsWidth(settings.bounds())) {
            refuse(player, "es.scene.refused.too_wide", Integer.toString(SceneSettings.MAX_WIDTH));
            return false;
        }
        if (!SceneBackground.fitsHeight(player.server.registryAccess(), settings.bounds())) {
            refuse(player, "es.scene.refused.height", SceneBackground.heightRange(player.server.registryAccess()));
            return false;
        }
        return true;
    }

    private static void refuse(ServerPlayer player, String key, String arg) {
        ESPackets.sendTo(player, SceneEditing.state(player).refusing(key, arg));
    }
}
