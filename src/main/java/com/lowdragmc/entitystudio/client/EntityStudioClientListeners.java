package com.lowdragmc.entitystudio.client;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

import java.util.List;

@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public class EntityStudioClientListeners {
    @SubscribeEvent
    public static void onRegisterCommands(RegisterClientCommandsEvent event) {
        var dispatcher = event.getDispatcher();
        List<LiteralArgumentBuilder<CommandSourceStack>> commands = ClientCommands.createClientCommands();
        commands.forEach(dispatcher::register);
    }

    /**
     * Redraws every world UI into its own off-screen target, before the level is drawn.
     *
     * <p>⚠️ <b>Before</b>, deliberately: rendering an interface binds another framebuffer, and
     * doing that during the level pass would flush the world's batched geometry into it. See
     * {@code WorldUIs}.
     */
    @SubscribeEvent
    public static void onRenderFramePre(RenderFrameEvent.Pre event) {
        if (net.minecraft.client.Minecraft.getInstance().level == null) {
            com.lowdragmc.entitystudio.client.prefab.WorldUIs.releaseAll();
            return;
        }
        com.lowdragmc.entitystudio.client.prefab.WorldUIs.renderFrame(
                event.getPartialTick().getGameTimeDeltaPartialTick(false));
    }

    /** Per-frame sampling for the performance bench; free when the profiler is not running. */
    @SubscribeEvent
    public static void onFrameRendered(RenderFrameEvent.Post event) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        StudioProfiler.onFrame(level == null ? 0
                : com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.activeCount(level));
    }
}
