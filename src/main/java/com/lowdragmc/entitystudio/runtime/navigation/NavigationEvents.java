package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.EntityStudio;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHooks;

/**
 * <b>Where the game tells navigation what happened</b>: a server level appearing, ticking, a chunk
 * unloading; the server going away; on the game test server, a tick ending. Block changes come through
 * {@code LevelChunkNavMixin}; chunks becoming accessible and not, through {@code ChunkMapNavMixin}; a level
 * unloading, through {@code ESEntityTicker.onLevelUnload} with everything else per level.
 *
 * <p>⚠️ Not {@code ChunkEvent.Load}: a chunk loads before it is accessible, and is accessible again,
 * after a player walks away and back, without loading — the full status is the question, and
 * {@code ChunkMapNavMixin} answers it. Unloading is kept as a backstop; a chunk is inaccessible before it
 * unloads, and telling navigation twice costs nothing.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class NavigationEvents {

    private NavigationEvents() {}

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

    /**
     * <b>The game test server's ticks wait for the workers</b> — test infrastructure, doing nothing anywhere else.
     *
     * <p>That server does not wait for the clock between ticks: it runs thousands a second, while the workers build and
     * search in real time. What a test sees a tick after handing out work was then how busy the machine happened to
     * be — loaded, its builds and searches came back hundreds of ticks late, and a dozen navigation and AI tests failed
     * now and then (2026-10-21, doc 50 §5.15). Here every tick ends once all it handed out has run, as a tick of a
     * running game, fifty milliseconds long, does: whatever comes back is taken up the next tick.
     *
     * <p>A wait that runs out — work that never ends — is reported, and none is waited for after it: the run goes on
     * as it would have, rather than stand still a while every tick.
     */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!waitForWorkers || !GameTestHooks.isGametestServer()) {
            return;
        }
        try {
            if (!NavWorkers.awaitIdle(WORKER_WAIT_NANOS)) {
                waitForWorkers = false;
                EntityStudio.LOGGER.error(
                        "[es] navigation workers still busy after {} s — game test ticks no longer" + " wait for them",
                        TimeUnit.NANOSECONDS.toSeconds(WORKER_WAIT_NANOS));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Far longer than any tick's work: a build is a millisecond or two, the most searches any test asks at once a second. */
    private static final long WORKER_WAIT_NANOS = TimeUnit.SECONDS.toNanos(10);

    private static boolean waitForWorkers = true;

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
