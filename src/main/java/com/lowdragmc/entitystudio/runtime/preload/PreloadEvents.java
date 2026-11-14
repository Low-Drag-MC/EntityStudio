package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.EntityStudio;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** The server side's preloading: its game-thread work a slice a tick, and its session coming and going. */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class PreloadEvents {

    /** Of a server tick's 50 ms; a job longer than this still runs, alone. */
    private static final long SERVER_BUDGET_NANOS = 2_000_000L;

    private PreloadEvents() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        ESPreload.drain(false, SERVER_BUDGET_NANOS);
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        ESPreload.started(false);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ESPreload.stopped(false);
    }
}
