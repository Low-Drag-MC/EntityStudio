package com.lowdragmc.entitystudio.client.preload;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.runtime.LeavingWorldEvent;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/** The client side's preloading: its render-thread work a slice a frame, and its session coming and going. */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ClientPreloadEvents {

    /** Of a frame, as Photon's own preload spends; a job longer than this still runs, alone. */
    private static final long FRAME_BUDGET_NANOS = 4_000_000L;

    private ClientPreloadEvents() {}

    @SubscribeEvent
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        // not while a reload's loading screen is up: the GL state is the reload's then
        if (!(Minecraft.getInstance().getOverlay() instanceof LoadingOverlay)) {
            ESPreload.drain(true, FRAME_BUDGET_NANOS);
        }
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        // the library's providers attached here, on the render thread, rather than by whichever preload reads first
        SourceCache.init();
        ESPreload.started(true);
    }

    @SubscribeEvent
    public static void onLeavingWorld(LeavingWorldEvent event) {
        ESPreload.stopped(true);
    }
}
