package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * <b>Where the game tells navigation what happened</b>: a server level appearing, ticking, loading and
 * unloading chunks; the server going away. Block changes come through {@code LevelChunkNavMixin}; a
 * level unloading, through {@code ESEntityTicker.onLevelUnload} with everything else per level.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class NavigationEvents {

    private NavigationEvents() {
    }

    /**
     * Every server level has its navigation from the start, so that it has seen every chunk load: the
     * spawn chunks load before anything could ask for it, and "build everywhere" needs to know them.
     * Costs nothing until something wants sections.
     */
    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) {
            NavigationSystem.of(level);
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            NavigationSystem system = NavigationSystem.existing(level);
            if (system != null) {
                system.tick();
            }
        }
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && event.getChunk() instanceof LevelChunk chunk) {
            NavigationSystem system = NavigationSystem.existing(level);
            if (system != null) {
                system.chunkLoaded(chunk.getPos().x, chunk.getPos().z);
            }
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && event.getChunk() instanceof LevelChunk chunk) {
            NavigationSystem system = NavigationSystem.existing(level);
            if (system != null) {
                system.chunkUnloaded(chunk.getPos().x, chunk.getPos().z);
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        NavigationSystem.unloadAll();
        NavWorkers.shutdown();
    }
}
