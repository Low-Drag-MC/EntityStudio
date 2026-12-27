package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.bars.StatBarClient;
import com.lowdragmc.entitystudio.client.bars.WorldBars;
import com.lowdragmc.entitystudio.client.combat.DamageNumbersView;
import com.lowdragmc.entitystudio.client.combat.LockOnView;
import com.lowdragmc.entitystudio.client.debug.ComponentDebuggers;
import com.lowdragmc.entitystudio.client.far.FarCopies;
import com.lowdragmc.entitystudio.client.far.FarDrawing;
import com.lowdragmc.entitystudio.client.fx.ClientFrames;
import com.lowdragmc.entitystudio.client.fx.ClientFxPlayback;
import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.input.ESClientInput;
import com.lowdragmc.entitystudio.client.light.PhotonLightBackend;
import com.lowdragmc.entitystudio.client.material.ArmorPasses;
import com.lowdragmc.entitystudio.client.material.CapePasses;
import com.lowdragmc.entitystudio.client.material.ElytraPasses;
import com.lowdragmc.entitystudio.client.material.MaterialPassProviders;
import com.lowdragmc.entitystudio.client.material.TextureSourceResolvers;
import com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.notify.ClientNotifyTypes;
import com.lowdragmc.entitystudio.client.notify.ClientSoundPlayback;
import com.lowdragmc.entitystudio.client.prefab.ClothBlockGatherer;
import com.lowdragmc.entitystudio.client.prefab.ESClientComponents;
import com.lowdragmc.entitystudio.client.prefab.HUDs;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.WorldUIDrawer;
import com.lowdragmc.entitystudio.client.prefab.WorldUIs;
import com.lowdragmc.entitystudio.client.preload.ClientPreloads;
import com.lowdragmc.entitystudio.client.render.*;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.iris.IrisBatch;
import com.lowdragmc.entitystudio.client.render.iris.IrisDrawCall;
import com.lowdragmc.entitystudio.client.render.iris.IrisMeshData;
import com.lowdragmc.entitystudio.client.render.iris.PackFaceSplit;
import com.lowdragmc.entitystudio.client.render.mesh.MorphedMeshes;
import com.lowdragmc.entitystudio.client.render.mesh.SortedMeshes;
import com.lowdragmc.entitystudio.client.scene.SceneAnchorRenderer;
import com.lowdragmc.entitystudio.client.sequence.ClientSequences;
import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver;
import com.lowdragmc.entitystudio.core.animgraph.expr.NativeMath;
import com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator;
import com.lowdragmc.entitystudio.gui.editor.player.PlayerBuiltins;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESEditorGizmos;
import com.lowdragmc.entitystudio.gui.editor.resource.EditorAssetBridge;
import com.lowdragmc.entitystudio.gui.editor.tool.EditorTools;
import com.lowdragmc.entitystudio.gui.editor.tool.collider.ColliderGeneratorTool;
import com.lowdragmc.entitystudio.runtime.ability.AbilityCheatsNetwork;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamsNetwork;
import com.lowdragmc.entitystudio.runtime.animation.SharedBindings;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlaybacks;
import com.lowdragmc.entitystudio.runtime.combat.StatBarElement;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.EntityLifecycle;
import com.lowdragmc.entitystudio.runtime.entity.ItemArmPose;
import com.lowdragmc.entitystudio.runtime.entity.MovedBetweenTicks;
import com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline;
import com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs;
import com.lowdragmc.entitystudio.runtime.far.FarBodiesPayload;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.light.Lights;
import com.lowdragmc.entitystudio.runtime.material.EquippedArmorMaterial;
import com.lowdragmc.entitystudio.runtime.material.EquippedElytraMaterial;
import com.lowdragmc.entitystudio.runtime.material.PlayerCapeMaterial;
import com.lowdragmc.entitystudio.runtime.movement.BasedRiders;
import com.lowdragmc.entitystudio.runtime.movement.PhysicsProxy;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ClothBlocks;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.HUDWidgets;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIWidgets;
import com.lowdragmc.entitystudio.runtime.targeting.Targeting;
import com.lowdragmc.kilagraph.rendertype.iris.PackTranslucentsEvent;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Client-side wiring for the in-world runtime. */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESClientRuntime {

    private ESClientRuntime() {}

    /**
     * Caches keyed on asset identity have to be dropped when the assets go away.
     *
     * <p>{@code SharedEventGraphs} and {@code SharedBindings} hold a whole compiled or deserialised graph per blueprint
     * reference, keyed by reference rather than by anything that changes when a project is closed; without this,
     * opening a second project keeps everything the first one ever loaded, for the life of the process. A leak does
     * not make a test fail, which is why it is wired up rather than noted.
     */
    @EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
    public static final class GameBus {
        private GameBus() {}

        @SubscribeEvent
        public static void onLeavingWorld(LeavingWorldEvent event) {
            SharedEventGraphs.clear();
            SharedBindings.invalidateAll();
            // and the render side's caches (ESRenderCaches)
            ESRenderCaches.releaseAll();
            // and the input stack: a context pushed by a prefab in a world we have left would keep
            // its bindings, so the first key pressed in the next world would still be bound to an
            // action from the previous one
            ESClientInput.reset();
            // and what a predicting ability queued to search a level that is going away
            Targeting.forgetClient();
            // and what waited on keys that server will never acknowledge now — each holding the old world's bodies
            PredictionKeyDelegates.clear();
            // and the ability cheats a server we played on switched here — they must not follow us into our own world
            AbilityCheatsNetwork.forgetServer();
            // and which teams that server let hurt each other
            TeamsNetwork.forgetServer();
        }

        /** Before anything of the world is let go of: what ends with it ends because we left. */
        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
            EntityLifecycle.setClientQuitting(true);
        }

        @SubscribeEvent
        public static void onLoggedIn(ClientPlayerNetworkEvent.LoggingIn event) {
            EntityLifecycle.setClientQuitting(false);
        }

        /** The client's own targeting queue — a predicting ability's async requests (see {@code Targeting}). */
        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            Targeting.tickClient();
        }

        /** The bodies on a base carried after everything moved this tick — MineBox3D's replicas included. */
        @SubscribeEvent(priority = EventPriority.LOWEST)
        public static void onClientTickLast(ClientTickEvent.Post event) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.level != null && !minecraft.isPaused()) {
                BasedRiders.carryRiders(minecraft.level);
            }
            MovedBetweenTicks.afterTheClientsTick();
        }

        /**
         * The watched bodies' timeline on by a tick ({@code ProxyTimeline}) — before the entities tick,
         * so every body drawn from it this tick is drawn at the same frame, and not while paused, when
         * they do not tick at all ({@code Minecraft.tick} runs {@code tickEntities} under
         * {@code !pause}, after this event).
         */
        @SubscribeEvent
        public static void onClientTickPre(ClientTickEvent.Pre event) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.level == null || minecraft.isPaused()) {
                return;
            }
            ProxyTimeline timeline = ESLevelRuntime.timelineOf(minecraft.level);
            if (timeline != null) {
                timeline.advance();
            }
            // and the server's word of this client's own physics body, which of others' near it are run here, and the
            // run of the physics again all that asks for (doc 61 §3.16)
            PhysicsProxy.beforeTheEntitiesTick(minecraft.level);
        }
    }

    @EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        private ModBus() {}

        /**
         * Component registration has to happen before anything deserialises a prefab: an unregistered type loads as
         * an inert {@code UnknownComponent}, so a late registration does not fail loudly; it produces a tree whose
         * renderers quietly draw nothing.
         */
        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                ESClientComponents.register();
                // what a graph may call: the pure maths core can supply, plus the host queries
                // only this layer can (velocity, facing) — a mod adds its own the same way
                NativeMath.registerAll();
                // the built-in player's blueprint, which only this side can build: registered before the
                // libraries below list what is registered
                PlayerBuiltins.register();
                // and how those components find assets and draw their reference rows: the runtime
                // declares what it needs, the editor layer supplies it (design doc 17 §3)
                EditorAssetBridge.install();
                // and the pickers of a script's pins whose choices only this side knows: the FX it can
                // see, and the attributes Java and its library declare
                FxPickers.registerPinEditor();
                AttributeConfigurator.registerPinEditor();
                // and what a component with nothing to look at shows the author in the viewport —
                // a camera is invisible until something draws its frustum
                ESEditorGizmos.register();
                // and the editor's Tools menu
                EditorTools.register(new ColliderGeneratorTool());
                // and what the debugger shows for each component class — the drawing half; what the
                // server reads for them was registered at common setup (ComponentReadings)
                ComponentDebuggers.bootstrap();
                // and how a prefab script asks what an action is worth: the component declares the
                // question, the side with a keyboard answers it
                ESClientInput.install();
                // and the notify types only this side has — a sound, an effect. Not in the common
                // bootstrap on purpose: a dedicated server must never learn their ids (doc 27 §6-5)
                ClientNotifyTypes.bootstrap();
                // and how each kind of texture source becomes pixels — the client half of the kinds
                // the common bootstrap registered; an add-on registers its own beside them
                TextureSourceResolvers.registerBuiltins();
                // and what each kind of material draws — the built-in armor, cape and elytra kinds beside any an
                // add-on adds
                MaterialPassProviders.register(EquippedArmorMaterial.TYPE, ArmorPasses.INSTANCE);
                MaterialPassProviders.register(PlayerCapeMaterial.TYPE, CapePasses.INSTANCE);
                MaterialPassProviders.register(EquippedElytraMaterial.TYPE, ElytraPasses.INSTANCE);
                // and the shader graphs, shaders a material names by the graph asset (doc 77 §3.1)
                ShaderGraphs.install();
                BuiltinShaderGraphs.register();
                // and what a script's FX nodes reach on this side — a dedicated server installs
                // nothing, and the nodes there do nothing (doc 27 §9.5)
                FxPlaybacks.install(ClientFxPlayback.INSTANCE);
                // and what only this side preloads: Photon's effects, uploads, compiles (doc 66)
                ClientPreloads.register();
                // (the examples' rigs written in Java are a development run's: gui.editor.example.ExampleCommands)
                // and the sounds common code plays — a cue's (doc 33 §29)
                SoundPlaybacks.install(ClientSoundPlayback.INSTANCE);
                DistantTerrain.install();
                // and the blocks a cloth collides with: read off the level on the render thread (doc 72 §4.8)
                ClothBlocks.install(ClothBlockGatherer.INSTANCE);
                // and that a cloth here is simulated only while its part is drawn, which the drawing says (doc 72 §4.9)
                ClothInstance.trackDraws(true);
                // and a sequence's client half: the clock its playbacks run on, and its camera cuts (doc 69)
                ClientSequences.install();
                // and what the server tells of bodies it does not send (doc 99 §2.3)
                FarBodiesPayload.install(FarCopies::receive);
                // and what draws a light component: Photon's dynamic lights
                Lights.install(PhotonLightBackend.INSTANCE);
                // and the live interfaces a World UI's userWidget() and its script nodes reach — the
                // same arrangement: a dedicated server installs nothing and gets null
                WorldUIWidgets.install(WorldUIs.ACCESS);
                // and a HUD's, the same way (doc 68)
                HUDWidgets.install(HUDs.ACCESS);
                // and whose value a stat bar element shows, and its looks (doc 87 §15.7)
                StatBarElement.install(StatBarClient.INSTANCE);
                // and how far into the tick a frame is, for the components that move on the frame
                // clock and are common code. A dedicated server installs nothing and gets 1.
                FrameTime.install(ClientFrames::partialTicks);
                // and how a modded item poses arms, which only its client extension says (doc 67)
                ItemArmPose.install(ClientArmPoses.INSTANCE);
                // and a player skin's arm width and who can see an invisible player (doc 71 §11)
                PlayerSkinComponent.setViewer(ClientPlayerSkins.INSTANCE);
                // and what steps a Rigid Body node's bodies: only where poses are drawn (doc 56 §18.4)
                RigidBodySolver.Provider.install(RigidBodySimulation::new);
                RigidBodySolver.Provider.installSwitch(ESClientConfig::rigidBodyNodes);
            });
        }

        @SubscribeEvent
        public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
            HUDs.registerLayers(event);
            WorldBars.registerLayer(event);
            LockOnView.registerLayer(event);
            DamageNumbersView.registerLayer(event);
        }

        @SubscribeEvent
        public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
            HUDs.registerKeys(event);
        }

        /**
         * Both studio types, one renderer. An {@code EntityType} whose class is registered but whose renderer is not
         * compiles, loads, and then throws the first time one is drawn — the same shape as forgetting
         * {@code EntityAttributeCreationEvent} (doc 33 §22.3). Before this line a living studio entity could be spawned
         * only from a game test.
         */
        @SubscribeEvent
        public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(ESEntities.STUDIO_ENTITY.get(), StudioEntityRenderer::new);
            event.registerEntityRenderer(ESEntities.STUDIO_LIVING.get(), StudioEntityRenderer::new);
            event.registerEntityRenderer(ESEntities.SCENE_ANCHOR.get(), SceneAnchorRenderer::new);
        }
    }

    /** Draws what is seen through under a shader pack, once the pack has lit what is behind it (doc 85). */
    @SubscribeEvent
    public static void onPackTranslucents(PackTranslucentsEvent event) {
        IrisBatch.flushWaiting();
    }

    /**
     * Draws everything the entity pass queued.
     *
     * <p>Instancing needs the whole frame's subjects before it can group them, so the draw cannot
     * happen inside {@code EntityRenderer.render}. This stage is the first point at which every
     * entity has been visited and the camera state is still the one they were queued against.
     */
    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            LatePass.openLevel();
            WorldUIDrawer.openLevel();
            FarDrawing.openLevel();
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            // the passes reading the scene that do not blend, before anything translucent (doc 77 §8.7); under a pack
            // only what they hide of the effects drawn with the opaque world, right after this
            LatePass.flushBeforeTranslucent(event.getModelViewMatrix(), event.getProjectionMatrix());
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            LatePass.tellDepths(event.getModelViewMatrix(), event.getProjectionMatrix());
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRIPWIRE_BLOCKS) {
            FarAsNear.takeBack();
            LatePass.layDepths(event.getModelViewMatrix(), event.getProjectionMatrix());
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            // the passes drawn over the finished world: under a pack, after its deferred lighting, so what they draw
            // is not lit over again (doc 77 §3.4)
            LatePass.flush(event.getModelViewMatrix(), event.getProjectionMatrix());
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            // under a pack its passes, and what waits for them of the late ones, are drawn by now
            LatePass.endFrame();
            // the late ones may have drawn cuts queued earlier in the frame
            PackFaceSplit.endFrame();
            if (event.getCamera() != Minecraft.getInstance().gameRenderer.getMainCamera()) {
                return;
            }
            // The Control Rigs the debugger is looking at: their controls, and what their nodes asked to have
            // drawn (doc 70). Over the whole world and not with the outlines below: a body's meshes are drawn
            // after the entities' stage, and a rig is inside its body.
            ControlRigDebugRenderer.render(
                    event.getModelViewMatrix(),
                    Minecraft.getInstance().renderBuffers().bufferSource(),
                    event.getCamera());
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        // an entity culled and never drawn (the camera's own, in first person) leaves no frustum behind for a doll
        RenderBounds.forget();
        // the prefabs with no entity under them, queued like the entity pass's and before its flush
        ClientLocalPrefabs.render(
                event.getPoseStack(),
                Minecraft.getInstance().renderBuffers().bufferSource(),
                event.getCamera().getPosition(),
                event.getFrustum());
        // Deform before the flush: everything the entity pass queued has to be written and made
        // visible by a memory barrier before a draw reads it. One batch, one barrier.
        DeformScheduler.runQueuedWork();
        InstanceBatcher.flush();
        // the bodies seen from further than the entity pass draws, queued and flushed by the fog each is seen through
        FarDrawing.draw(event);
        // and under a shader pack, what the entity pass queued to draw many to a draw (doc 37 §8)
        IrisBatch.flushLevel();
        // and the world UIs seen through everything, over the bodies just drawn
        WorldUIDrawer.drawOverBodies();

        // The upkeep belongs here and not on the components' teardown: these buffers are
        // client-side and a renderer component is not, so "whose side is this" stays a question the
        // tree answers rather than a class reaching across it.
        MorphedMeshes.endFrame(); // deformed copies nobody drew this frame go back (doc 31 §3.3)
        SortedMeshes.endFrame(); // and the depth-sorted index buffers, on the same rule
        ESRenderCaches.sweep(); // and what an unloaded asset left
        RenderPaths.endFrame();
        DeformScheduler.endFrame();
        InstanceBatcher.endFrame();
        // The shadow pass runs before this stage in the same frame, so its count is complete by
        // now. It has no event of its own on NeoForge, but the draws it makes are ours and are
        // counted where they happen, so they can be rolled from here (doc 37 §2.3).
        IrisDrawCall.endFrame();
        IrisMeshData.endFrame();
        IrisBatch.endFrame();

        // and the collider outlines, on the same switch as vanilla's hitboxes. They own their own
        // flush and depth state, because they own the switch they only make sense under.
        ColliderOutlines.render(
                event.getPoseStack(),
                Minecraft.getInstance().renderBuffers().bufferSource(),
                event.getCamera().getPosition());
        // and what queries asked to be drawn with — on no switch but their own
        DebugDrawRenderer.render(
                event.getPoseStack(), Minecraft.getInstance().renderBuffers().bufferSource(), event.getCamera());
        // and the navigation cells /es nav show streams — on no switch but the command
        NavDebugRenderer.render(
                event.getPoseStack(), Minecraft.getInstance().renderBuffers().bufferSource(), event.getCamera());
        // and the AI perceptions the debugger is looking at — their cones, rings and stimuli (doc 50 §6)
        PerceptionDebugRenderer.render(
                event.getPoseStack(), Minecraft.getInstance().renderBuffers().bufferSource(), event.getCamera());
    }

    /** Does nothing: the client trees are ticked, and freed when their entity goes, by {@code ESEntityTicker}. */
    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel().isClientSide) {
            // the trees are ticked and swept by ESEntityTicker, on both sides — this used to be a
            // second, client-only table doing the same job for one entity type
        }
    }
}
