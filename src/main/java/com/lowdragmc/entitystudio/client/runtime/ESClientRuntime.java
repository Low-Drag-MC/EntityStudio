package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.ColliderOutlines;
import com.lowdragmc.entitystudio.client.render.ESRenderCaches;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.iris.IrisDrawCall;
import com.lowdragmc.entitystudio.client.render.iris.IrisMeshData;
import com.lowdragmc.entitystudio.client.render.mesh.MorphedMeshes;
import com.lowdragmc.entitystudio.client.render.mesh.SortedMeshes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Client-side wiring for the in-world runtime. */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESClientRuntime {

    private ESClientRuntime() {}

    /**
     * Caches keyed on asset identity have to be dropped when the assets go away.
     *
     * <p>Both of these hold a whole compiled or deserialised graph per blueprint reference, and both
     * are keyed by reference rather than by anything that changes when a project is closed — so
     * without this, opening a second project keeps everything the first one ever loaded, for the
     * life of the process. A leak does not make a test fail, which is why it is worth wiring up
     * rather than noting.
     */
    @EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
    public static final class GameBus {
        private GameBus() {}

        @SubscribeEvent
        public static void onLoggedOut(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
            com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs.clear();
            com.lowdragmc.entitystudio.runtime.animation.SharedBindings.invalidateAll();
            // and the render side, which had no caller at all — see ESRenderCaches
            ESRenderCaches.releaseAll();
            // and the input stack: a context pushed by a prefab in a world we have left would keep
            // its bindings, so the first key pressed in the next world would still be bound to an
            // action from the previous one
            com.lowdragmc.entitystudio.client.input.ESClientInput.reset();
            // and what a predicting ability queued to search a level that is going away
            com.lowdragmc.entitystudio.runtime.targeting.Targeting.forgetClient();
            // and what waited on keys that server will never acknowledge now — each holding the old world's bodies
            com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates.clear();
            // and the notifies' scripts, which the assets hold for the life of the game: what they kept between
            // runs — the last entity one ran for among it — is the old world's
            com.lowdragmc.entitystudio.runtime.notify.ScriptNotifyRunner.releaseClientSide();
            // and the ability cheats a server we played on switched here — they must not follow us into our own world
            com.lowdragmc.entitystudio.runtime.ability.AbilityCheatsNetwork.forgetServer();
            // and which teams that server let hurt each other
            com.lowdragmc.entitystudio.runtime.ai.perception.TeamsNetwork.forgetServer();
        }

        /** The client's own targeting queue — a predicting ability's async requests (see {@code Targeting}). */
        @SubscribeEvent
        public static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
            com.lowdragmc.entitystudio.runtime.targeting.Targeting.tickClient();
        }

        /** The bodies on a base carried after everything moved this tick — MineBox3D's replicas included. */
        @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
        public static void onClientTickLast(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
            net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
            if (minecraft.level != null && !minecraft.isPaused()) {
                com.lowdragmc.entitystudio.runtime.movement.BasedRiders.carryRiders(minecraft.level);
            }
        }

        /**
         * The watched bodies' timeline on by a tick ({@code ProxyTimeline}) — before the entities tick,
         * so every body drawn from it this tick is drawn at the same frame, and not while paused, when
         * they do not tick at all ({@code Minecraft.tick} runs {@code tickEntities} under
         * {@code !pause}, after this event).
         */
        @SubscribeEvent
        public static void onClientTickPre(net.neoforged.neoforge.client.event.ClientTickEvent.Pre event) {
            net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
            if (minecraft.level == null || minecraft.isPaused()) {
                return;
            }
            com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline timeline =
                    com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.timelineOf(minecraft.level);
            if (timeline != null) {
                timeline.advance();
            }
        }
    }

    @EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        private ModBus() {}

        /**
         * Component registration has to happen before anything deserialises a prefab: an
         * unregistered type is silently DROPPED on load ({@code ESComponents.create} warns and
         * returns null), so a late registration does not fail loudly — it produces a tree that is
         * quietly missing its renderers.
         */
        @SubscribeEvent
        public static void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                com.lowdragmc.entitystudio.client.prefab.ESClientComponents.register();
                // where a movement correction lands. Common code owns the endpoint (LDLib2 scans
                // for @RPCPacket on a dedicated server too); this is the client saying where to put it
                // what a graph may call: the pure maths core can supply, plus the host queries
                // only this layer can (velocity, facing) — a mod adds its own the same way
                com.lowdragmc.entitystudio.core.animgraph.expr.NativeMath.registerAll();
                // and how those components find assets and draw their reference rows: the runtime
                // declares what it needs, the editor layer supplies it (design doc 17 §3)
                com.lowdragmc.entitystudio.gui.editor.resource.EditorAssetBridge.install();
                // and the pickers of a script's pins whose choices only this side knows: the FX it can
                // see, and the attributes Java and its library declare
                com.lowdragmc.entitystudio.client.fx.FxPickers.registerPinEditor();
                com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator.registerPinEditor();
                // and what a component with nothing to look at shows the author in the viewport —
                // a camera is invisible until something draws its frustum
                com.lowdragmc.entitystudio.gui.editor.prefab.ESEditorGizmos.register();
                // and what the debugger shows for each component class — the drawing half; what the
                // server reads for them was registered at common setup (ComponentReadings)
                com.lowdragmc.entitystudio.client.debug.ComponentDebuggers.bootstrap();
                // and how a prefab script asks what an action is worth: the component declares the
                // question, the side with a keyboard answers it
                com.lowdragmc.entitystudio.client.input.ESClientInput.install();
                // and the notify types only this side has — a sound, an effect. Not in the common
                // bootstrap on purpose: a dedicated server must never learn their ids (doc 27 §6-5)
                com.lowdragmc.entitystudio.client.notify.ClientNotifyTypes.bootstrap();
                // and how each kind of texture source becomes pixels — the client half of the kinds
                // the common bootstrap registered; an add-on registers its own beside them
                com.lowdragmc.entitystudio.client.material.TextureSourceResolvers.registerBuiltins();
                // and what each kind of material draws — the built-in armor kind beside any an add-on adds
                com.lowdragmc.entitystudio.client.material.MaterialPassProviders.register(
                        com.lowdragmc.entitystudio.runtime.material.EquippedArmorMaterial.TYPE,
                        com.lowdragmc.entitystudio.client.material.ArmorPasses.INSTANCE);
                // and what a script's FX nodes reach on this side — a dedicated server installs
                // nothing, and the nodes there do nothing (doc 27 §9.5)
                com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks.install(
                        com.lowdragmc.entitystudio.client.fx.ClientFxPlayback.INSTANCE);
                // and the sounds common code plays — a cue's (doc 33 §29)
                com.lowdragmc.entitystudio.runtime.audio.SoundPlaybacks.install(
                        com.lowdragmc.entitystudio.client.notify.ClientSoundPlayback.INSTANCE);
                // and the live interfaces a World UI's userWidget() and its script nodes reach — the
                // same arrangement: a dedicated server installs nothing and gets null
                com.lowdragmc.entitystudio.runtime.prefab.WorldUIWidgets.install(
                        com.lowdragmc.entitystudio.client.prefab.WorldUIs.ACCESS);
                // and how far into the tick a frame is, for the components that move on the frame
                // clock and are common code. A dedicated server installs nothing and gets 1.
                com.lowdragmc.entitystudio.runtime.prefab.FrameTime.install(
                        com.lowdragmc.entitystudio.client.fx.ClientFrames::partialTicks);
                // and what steps a Rigid Body node's bodies: only where poses are drawn (doc 56 §18.4)
                com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver.Provider.install(
                        com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation::new);
                com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver.Provider.installSwitch(
                        com.lowdragmc.entitystudio.ESClientConfig::rigidBodyNodes);
            });
        }

        /**
         * ⚠️ <b>Both studio types, one renderer.</b> An {@code EntityType} whose class is registered
         * but whose renderer is not compiles, loads, and then throws the first time one is drawn —
         * the same shape as forgetting {@code EntityAttributeCreationEvent} (doc 33 §22.3), and the
         * reason a living studio entity was spawnable only from a game test until this line existed.
         */
        @SubscribeEvent
        public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(ESEntities.STUDIO_ENTITY.get(), StudioEntityRenderer::new);
            event.registerEntityRenderer(ESEntities.STUDIO_LIVING.get(), StudioEntityRenderer::new);
        }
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
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        // an entity culled and never drawn (the camera's own, in first person) leaves no frustum behind for a doll
        com.lowdragmc.entitystudio.client.prefab.RenderBounds.forget();
        // the prefabs with no entity under them, queued like the entity pass's and before its flush
        ClientLocalPrefabs.render(
                event.getPoseStack(),
                net.minecraft.client.Minecraft.getInstance().renderBuffers().bufferSource(),
                event.getCamera().getPosition());
        // ⚠️ Deform BEFORE the flush: everything the entity pass queued has to be written and made
        // visible by a memory barrier before a draw reads it. One batch, one barrier.
        DeformScheduler.runQueuedWork();
        InstanceBatcher.flush();

        // ⚠️ The upkeep belongs here and not on the components' teardown: these buffers are
        // client-side and a renderer component is not, so "whose side is this" stays a question the
        // tree answers rather than a class reaching across it.
        MorphedMeshes.endFrame(); // deformed copies nobody drew this frame go back (doc 31 §3.3)
        SortedMeshes.endFrame(); // and the depth-sorted index buffers, on the same rule
        RenderPaths.endFrame();
        DeformScheduler.endFrame();
        // ⚠️ The shadow pass runs BEFORE this stage in the same frame, so its count is complete by
        // now. That it can be rolled from here at all is the point: the shadow pass has no event of
        // its own on NeoForge, but the draws it makes are ours and they are counted where they
        // happen (doc 37 §2.3).
        IrisDrawCall.endFrame();
        IrisMeshData.endFrame();

        // and the collider outlines, on the same switch as vanilla's hitboxes. They own their own
        // flush and depth state, because they own the switch they only make sense under.
        ColliderOutlines.render(
                event.getPoseStack(),
                net.minecraft.client.Minecraft.getInstance().renderBuffers().bufferSource(),
                event.getCamera().getPosition());
        // and what queries asked to be drawn with — on no switch but their own
        com.lowdragmc.entitystudio.client.render.DebugDrawRenderer.render(
                event.getPoseStack(),
                net.minecraft.client.Minecraft.getInstance().renderBuffers().bufferSource(),
                event.getCamera());
        // and the navigation cells /es nav show streams — on no switch but the command
        com.lowdragmc.entitystudio.client.render.NavDebugRenderer.render(
                event.getPoseStack(),
                net.minecraft.client.Minecraft.getInstance().renderBuffers().bufferSource(),
                event.getCamera());
        // and the AI perceptions the debugger is looking at — their cones, rings and stimuli (doc 50 §6)
        com.lowdragmc.entitystudio.client.render.PerceptionDebugRenderer.render(
                event.getPoseStack(),
                net.minecraft.client.Minecraft.getInstance().renderBuffers().bufferSource(),
                event.getCamera());
    }

    /**
     * The client tree's tick pump, and the thing that frees instances when an entity despawns.
     *
     * <p>Prefab instances are per-entity state and nothing else frees them. The tick half is newer:
     * this table used to be advanced only by the renderer, so structure existed only where somebody
     * was looking.
     */
    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel().isClientSide) {
            // the trees are ticked and swept by ESEntityTicker, on both sides — this used to be a
            // second, client-only table doing the same job for one entity type
        }
    }
}
