package com.lowdragmc.entitystudio.client;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.runtime.StudioProfiler;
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

    /** Per-frame sampling for the performance bench; free when the profiler is not running. */
    @SubscribeEvent
    public static void onFrameRendered(RenderFrameEvent.Post event) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        StudioProfiler.onFrame(level == null ? 0
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances.activeCount(level));
    }
}
