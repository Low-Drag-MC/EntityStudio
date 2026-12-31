package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.ScenePreviews;
import com.lowdragmc.entitystudio.runtime.scene.SceneStage;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SimulationNetwork {

    /** How far from the player a body may be put down: what the Game view shows of the sandbox, and more. */
    static final double REACH = 128;

    private SimulationNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(
                SimulationPayloads.Request.TYPE, SimulationPayloads.Request.STREAM_CODEC, SimulationNetwork::onRequest);
        registrar.playToClient(
                SimulationPayloads.State.TYPE,
                SimulationPayloads.State.STREAM_CODEC,
                (state, context) -> SimulationState.receive(state));
        registrar.playToServer(
                SimulationPayloads.Change.TYPE, SimulationPayloads.Change.STREAM_CODEC, SimulationNetwork::onChange);
        registrar.playToServer(
                SimulationPayloads.Spawn.TYPE, SimulationPayloads.Spawn.STREAM_CODEC, SimulationNetwork::onSpawn);
        registrar.playToClient(
                SimulationPayloads.Placed.TYPE,
                SimulationPayloads.Placed.STREAM_CODEC,
                (placed, context) -> SimulationState.placed(placed.entity()));
        registrar.playToServer(
                SimulationPayloads.Preview.TYPE, SimulationPayloads.Preview.STREAM_CODEC, SimulationNetwork::onPreview);
        registrar.playToClient(
                SimulationPayloads.Previewing.TYPE,
                SimulationPayloads.Previewing.STREAM_CODEC,
                (previewing, context) -> SimulationState.receivePreview(previewing));
    }

    /**
     * Into a preview of the scene the editor's prefab is to be simulated on, or out of one (doc 65 §10.25); answered
     * with what the player previews, and why not when refused.
     */
    private static void onPreview(SimulationPayloads.Preview request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        if (!mayUse(player)) {
            refusePreview(player, "es.simulation.refused.permission", "");
            return;
        }
        ResourceLocation scene = request.scene().orElse(null);
        if (scene == null) {
            boolean was = ScenePreviews.isPreviewing(player);
            player = ScenePreviews.close(player);
            if (ScenePreviews.isPreviewing(player)) {
                refusePreview(player, "es.simulation.refused.travel", "");
            } else if (!was) {
                // answered once (leaving a preview answers by itself), even with none to leave: the client waits for
                // an answer before asking again
                ScenePreviews.tell(player);
            }
            return;
        }
        if (!SceneStage.exists(scene)) {
            refusePreview(player, SimulationPayloads.REFUSED_SCENE_MISSING, scene.toString());
        } else if (SceneEditing.isEditing(player)) {
            refusePreview(player, "es.simulation.refused.editing_scene", "");
        } else if (Simulations.isSimulating(player)) {
            refusePreview(player, "es.simulation.refused.simulating", "");
        } else {
            try {
                if (ScenePreviews.open(player, scene) == null) {
                    refusePreview(player, "es.simulation.refused.travel", "");
                }
            } catch (IllegalArgumentException unreadable) {
                EntityStudio.LOGGER.warn("[es] could not preview {}", scene, unreadable);
                refusePreview(player, "es.simulation.refused.scene", scene.toString());
            }
        }
    }

    private static void refusePreview(ServerPlayer player, String key, String arg) {
        ESPackets.sendTo(player, new SimulationPayloads.Previewing(ScenePreviews.sceneOf(player), key, arg));
    }

    private static void onChange(SimulationPayloads.Change change, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            apply(player, change);
        }
    }

    /**
     * What the editor changes in its player's sandbox — a simulation's, or the scene's edit level it stands in — and
     * nothing outside it (doc 63 §11.12, §11.24; doc 65 §10.8). Whatever a client sends: anything it should not ask is
     * let go of, never thrown.
     */
    public static void apply(ServerPlayer player, SimulationPayloads.Change change) {
        SandboxLevel sandbox = editedSandbox(player);
        if (sandbox == null) {
            return;
        }
        if (change.kind() != SimulationPayloads.Change.Kind.PLACE) {
            // in a scene's edit level a change is a History step: the body as it was is noted first
            SceneEditing.entityChanging(sandbox, change.entity());
        }
        switch (change.kind()) {
            case PLACE -> {
                if (Simulations.canRead(change.prefab())
                        && Simulations.isMountId(change.mount())
                        && change.position().distanceTo(player.position()) <= REACH) {
                    Entity placed = Simulations.placeAt(
                            sandbox,
                            new ESMount(change.mount(), change.prefab(), change.flags()),
                            change.position(),
                            player.getEyePosition());
                    ESPackets.sendTo(player, new SimulationPayloads.Placed(placed.getId()));
                }
            }
            case MOUNT -> {
                Entity entity = sandbox.getEntity(change.entity());
                // no reach: a body of one's own sandbox, as Delete and taking a mount off — the editor lists it
                if (entity != null && Simulations.isMountId(change.mount())) {
                    Simulations.wear(player, entity, new ESMount(change.mount(), change.prefab(), change.flags()));
                }
            }
            case UNMOUNT -> {
                Entity entity = sandbox.getEntity(change.entity());
                if (entity != null) {
                    Simulations.takeOff(player, entity, change.mount());
                }
            }
            case REMOVE -> {
                Entity entity = sandbox.getEntity(change.entity());
                if (entity != null && !(entity instanceof Player)) {
                    if (SceneEditing.isEditLevel(sandbox)) {
                        SceneEditing.takeOut(sandbox, entity);
                    } else {
                        entity.discard();
                    }
                }
            }
            case MOVE -> {
                Entity entity = sandbox.getEntity(change.entity());
                // the player themselves too, never another
                if (entity != null
                        && (entity == player || !(entity instanceof Player))
                        && change.position().distanceTo(player.position()) <= REACH) {
                    Simulations.moveTo(entity, change.position(), change.yaw(), change.pitch());
                }
            }
        }
    }

    private static void onSpawn(SimulationPayloads.Spawn spawn, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            spawn(player, spawn.entityType(), spawn.position());
        }
    }

    /** An entity of the type, wearing nothing, put down in the sandbox the editor changes, as a prefab's body is. */
    public static void spawn(ServerPlayer player, ResourceLocation entityType, Vec3 at) {
        SandboxLevel sandbox = editedSandbox(player);
        EntityType<?> type =
                BuiltInRegistries.ENTITY_TYPE.getOptional(entityType).orElse(null);
        if (sandbox != null
                && type != null
                && Simulations.canSpawn(type)
                && at.distanceTo(player.position()) <= REACH) {
            Entity made = Simulations.spawnAt(sandbox, type, at, player.getEyePosition());
            if (made != null) {
                ESPackets.sendTo(player, new SimulationPayloads.Placed(made.getId()));
            }
        }
    }

    /**
     * Where the player's editor changes the world: their own simulation's sandbox, or the scene's edit level they stand
     * in; null when neither.
     */
    @Nullable
    public static SandboxLevel editedSandbox(ServerPlayer player) {
        SandboxLevel sandbox = Simulations.ownSandbox(player);
        return sandbox == null && mayUse(player) ? SceneEditing.editLevel(player) : sandbox;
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
            refuse(player, "es.simulation.refused.permission", "");
            return;
        }
        switch (request.action()) {
            case START -> {
                boolean edited = request.stage() == SimulationStage.SCENE;
                boolean file = request.stage() == SimulationStage.SCENE_FILE;
                // a start spot that is not one (not a number, past the border) counts as none
                SimulationStage.Options options = new SimulationStage.Options(
                        request.options().scene(),
                        request.options().from().filter(spot -> Simulations.isStartSpot(player, request.stage(), spot)),
                        request.options().wornAs());
                String scene = options.scene().map(ResourceLocation::toString).orElse("");
                // the scene's own player prefab, worn when it is played
                ResourceLocation playedAs = edited && request.mode() == SimulationMode.PLAY
                        ? SceneEditing.playerOf(player).orElse(null)
                        : null;
                if (edited && SceneEditing.editLevel(player) == null) {
                    refuse(player, "es.simulation.refused.no_scene", "");
                } else if (!edited && !Simulations.canRead(request.prefab())) {
                    refuse(
                            player,
                            "es.simulation.refused.prefab",
                            request.prefab().toString());
                } else if (playedAs != null && !Simulations.canRead(playedAs)) {
                    refuse(player, "es.simulation.refused.prefab", playedAs.toString());
                } else if (file && !options.scene().map(SceneStage::exists).orElse(false)) {
                    refuse(player, SimulationPayloads.REFUSED_SCENE_MISSING, scene);
                } else if (!edited && SceneEditing.isEditing(player)) {
                    refuse(player, "es.simulation.refused.editing_scene", "");
                } else {
                    try {
                        if (Simulations.start(player, request.prefab(), request.mode(), request.stage(), options)
                                == null) {
                            refuse(player, "es.simulation.refused.travel", "");
                        }
                    } catch (IllegalArgumentException unreadable) {
                        // a scene file that does not read, or a prefab gone since it was checked
                        EntityStudio.LOGGER.warn("[es] could not simulate {}", request, unreadable);
                        refuse(
                                player,
                                file ? "es.simulation.refused.scene" : "es.simulation.refused.prefab",
                                file ? scene : request.prefab().toString());
                    }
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

    /** The start, with the Pre-mounts it was made without: told over the editor, as a refusal is. */
    static void tellStarted(ServerPlayer player, SimulationSnapshot snapshot, List<PreMounts.Issue> leftOut) {
        ESPackets.sendTo(player, state(snapshot).leavingOut(leftOut));
    }

    private static void refuse(ServerPlayer player, String key, String arg) {
        ESPackets.sendTo(player, state(Simulations.snapshot(player)).refusing(key, arg));
    }

    private static SimulationPayloads.State state(@Nullable SimulationSnapshot snapshot) {
        return snapshot == null ? SimulationPayloads.State.INACTIVE : SimulationPayloads.State.of(snapshot);
    }
}
