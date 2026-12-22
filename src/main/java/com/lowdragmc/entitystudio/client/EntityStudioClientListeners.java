package com.lowdragmc.entitystudio.client;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.prefab.HUDs;
import com.lowdragmc.entitystudio.client.prefab.WorldUIs;
import com.lowdragmc.entitystudio.client.render.iris.IrisBatch;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshThumbnails;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public class EntityStudioClientListeners {
    @SubscribeEvent
    public static void onRegisterCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(ClientCommands.create());
    }

    /**
     * Redraws every world UI into its own off-screen target, before the level is drawn.
     *
     * <p>Before, deliberately: rendering an interface binds another framebuffer, and doing that
     * during the level pass would flush the world's batched geometry into it. See {@code WorldUIs}.
     */
    @SubscribeEvent
    public static void onRenderFramePre(RenderFrameEvent.Pre event) {
        IrisBatch.beginFrame();
        ShaderGraphs.beginFrame();
        MeshThumbnails.onFrame();
        if (Minecraft.getInstance().level == null) {
            WorldUIs.releaseAll();
            HUDs.releaseAll();
            return;
        }
        WorldUIs.renderFrame(event.getPartialTick().getGameTimeDeltaPartialTick(false));
    }

    /**
     * Advances every running world UI and every HUD worn by the body looked through once — on the
     * tick, not the frame, so an interface's own logic keeps time however often it is drawn. See
     * {@code WorldUIs.tick}.
     */
    @SubscribeEvent
    public static void onClientTickPost(ClientTickEvent.Post event) {
        if (Minecraft.getInstance().level != null) {
            WorldUIs.tick();
            HUDs.tick();
        }
    }

    /** Per-frame sampling for the performance bench; free when the profiler is not running. */
    @SubscribeEvent
    public static void onFrameRendered(RenderFrameEvent.Post event) {
        var level = Minecraft.getInstance().level;
        StudioProfiler.onFrame(level == null ? 0 : ESLevelRuntime.activeCount(level));
    }
}
