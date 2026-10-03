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
 * <b>Where the game tells navigation what happened</b>: a server level appearing, ticking, a chunk
 * unloading; the server going away. Block changes come through {@code LevelChunkNavMixin}; chunks
 * becoming accessible and not, through {@code ChunkMapNavMixin}; a level unloading, through
 * {@code ESEntityTicker.onLevelUnload} with everything else per level.
 *
 * <p>⚠️ Not {@code ChunkEvent.Load}: a chunk loads before it is accessible, and is accessible again,
 * after a player walks away and back, without loading — the full status is the question, and
 * {@code ChunkMapNavMixin} answers it. Unloading is kept as a backstop; a chunk is inaccessible before it
 * unloads, and telling navigation twice costs nothing.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class NavigationEvents {

    private NavigationEvents() {
    }

    /**
     * Every server level has its navigation from the start, so that it has seen every chunk become
     * accessible: the spawn chunks do before anything could ask for it, and "build everywhere" needs to
     * know them. Costs nothing until something wants sections.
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
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && event.getChunk() instanceof LevelChunk chunk) {
            NavigationSystem.chunkStatusChanged(level, chunk.getPos().x, chunk.getPos().z, false);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        NavigationSystem.unloadAll();
        NavWorkers.shutdown();
        NavDebug.reset();
    }
}
