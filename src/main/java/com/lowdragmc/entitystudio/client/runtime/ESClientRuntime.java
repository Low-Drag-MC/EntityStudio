package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Client-side wiring for the in-world runtime. */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESClientRuntime {

    private ESClientRuntime() {
    }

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
        private GameBus() {
        }

        @SubscribeEvent
        public static void onLoggedOut(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
            com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs.clear();
            com.lowdragmc.entitystudio.runtime.animation.SharedBindings.invalidateAll();
            // and the render side, which had no caller at all — see ESRenderCaches
            com.lowdragmc.entitystudio.client.render.ESRenderCaches.releaseAll();
            // and the input stack: a context pushed by a prefab in a world we have left would keep
            // its bindings, so the first key pressed in the next world would still be bound to an
            // action from the previous one
            com.lowdragmc.entitystudio.client.input.ESClientInput.reset();
        }
    }

    @EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        private ModBus() {
        }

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
                // and what a component with nothing to look at shows the author in the viewport —
                // a camera is invisible until something draws its frustum
                com.lowdragmc.entitystudio.gui.editor.prefab.ESEditorGizmos.register();
                // and how a prefab script asks what an action is worth: the component declares the
                // question, the side with a keyboard answers it
                com.lowdragmc.entitystudio.client.input.ESClientInput.install();
                // and the notify types only this side has — a sound, an effect. Not in the common
                // bootstrap on purpose: a dedicated server must never learn their ids (doc 27 §6-5)
                com.lowdragmc.entitystudio.client.notify.ClientNotifyTypes.bootstrap();
                // and what a script's FX nodes reach on this side — a dedicated server installs
                // nothing, and the nodes there do nothing (doc 27 §9.5)
                com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks.install(
                        com.lowdragmc.entitystudio.client.fx.ClientFxPlayback.INSTANCE);
                // and how far into the tick a frame is, for the components that move on the frame
                // clock and are common code. A dedicated server installs nothing and gets 1.
                com.lowdragmc.entitystudio.runtime.prefab.FrameTime.install(
                        com.lowdragmc.entitystudio.client.fx.ClientFrames::partialTicks);
            });
        }

        @SubscribeEvent
        public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(ESEntities.STUDIO_ENTITY.get(), StudioEntityRenderer::new);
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
    public static void onRenderLevelStage(net.neoforged.neoforge.client.event.RenderLevelStageEvent event) {
        if (event.getStage() == net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            com.lowdragmc.entitystudio.client.render.InstanceBatcher.flush();
            // and the deformed copies nobody drew this frame go back (doc 31 §3.3). Here rather
            // than on the component's own teardown, because those buffers are client-side and the
            // renderer component is not — "whose side is this" is decided by the tree, not by a
            // class reaching across it.
            com.lowdragmc.entitystudio.client.render.MorphedMeshBuffers.endFrame();
            // and the collider outlines, on the same switch as vanilla's hitboxes — this stage is
            // where the camera offset is still the one the entities were queued against
            var buffers = net.minecraft.client.Minecraft.getInstance().renderBuffers().bufferSource();
            com.lowdragmc.entitystudio.client.render.ColliderOutlines.render(
                    event.getPoseStack(), buffers, event.getCamera().getPosition());
            // ⚠️⚠️ Flushed with the depth test OFF, so the outlines are drawn THROUGH the body.
            // A volume is inside the body it wraps by definition, so lines that lost to the model's
            // depth buffer were invisible in exactly the case somebody turns this on for — which is
            // what "I cannot tell what shape it is" was about. The editor's viewport has had the same
            // rule since it was written (see PrefabSceneAdapter.drawGizmos), and a debug overlay that
            // shows two different pictures of one volume is worse than either.
            com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
            buffers.endBatch(net.minecraft.client.renderer.RenderType.lines());
            com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();
        }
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
