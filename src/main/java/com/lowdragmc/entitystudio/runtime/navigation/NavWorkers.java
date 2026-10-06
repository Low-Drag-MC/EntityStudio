package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavPathSmoother;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavRegionHierarchy;
import com.lowdragmc.entitystudio.core.navigation.NavSectionBuilder;
import net.neoforged.fml.loading.FMLEnvironment;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * <b>The threads navigation work runs on</b> (doc 50 §4.3).
 *
 * <p>Its own pool, not Minecraft's {@code Worker-Main}: world generation and chunk work queue there, and
 * a navigation build behind a hundred chunk tasks would be a path behind a hundred chunk tasks.
 *
 * <h2>⚠️ core = max</h2>
 *
 * <p>A {@code ThreadPoolExecutor} with fewer core threads than its maximum and an unbounded queue never
 * grows past its core: it only adds threads when the queue refuses work, and an unbounded queue never
 * does. MineColonies, Ice and Fire and Leaf's 1.21.1 asynchronous pathfinding all shipped "N threads"
 * that were one (doc 50 R2). Here the two are the same number.
 *
 * <h2>Priorities</h2>
 *
 * <p>Lower runs first, and the priority is the server tick a task was handed out in: whatever one tick
 * hands out runs before the next tick's, path queries first within a tick ({@link #queryPriority},
 * {@link #buildPriority}), then in the order handed out — builds nearest an agent first, since that is the
 * order they are handed out in. Queries always ahead of every build would let a stream of re-planning agents
 * starve the very sections they are waiting for (G2 review R5).
 *
 * <h2>No threads to spare</h2>
 *
 * <p>With two cores or fewer the pool has no threads ({@link #threads()} is 0) and the work runs on the
 * server thread inside a time budget instead — Factorio's arrangement (doc 50 §4.3).
 */
public final class NavWorkers {

    @Nullable
    private static ThreadPoolExecutor pool;
    private static int poolThreads = -1;
    private static final AtomicLong SEQUENCE = new AtomicLong();

    private static final ThreadLocal<NavSectionBuilder> BUILDERS = ThreadLocal.withInitial(NavSectionBuilder::new);
    private static final ThreadLocal<NavSnapshot.Window> WINDOWS = ThreadLocal.withInitial(NavSnapshot.Window::new);
    /** Set on each worker's own thread as it starts. */
    private static final ThreadLocal<Boolean> ON_WORKER = ThreadLocal.withInitial(() -> false);
    /**
     * Each thread's search. Off a worker — the server's own thread, inline queries and synchronous ones — a search going
     * on through ground not built yet gets no more nodes than its filter allows: four times as many would be a tick
     * stalled (doc 50 §5.8 review C6).
     */
    private static final ThreadLocal<NavPathfinder> PATHFINDERS = ThreadLocal.withInitial(() -> {
        NavPathfinder pathfinder = new NavPathfinder();
        if (!ON_WORKER.get()) {
            pathfinder.setOptimisticNodes(1);
        }
        return pathfinder;
    });
    private static final ThreadLocal<NavPathSmoother> SMOOTHERS = ThreadLocal.withInitial(NavPathSmoother::new);
    private static final ThreadLocal<NavRegionHierarchy.Scratch> HIERARCHY_SCRATCH =
            ThreadLocal.withInitial(NavRegionHierarchy.Scratch::new);

    private NavWorkers() {
    }

    /**
     * How many threads there are; 0 when work runs on the server thread. Picked, a dedicated server takes
     * all but two cores, at most six; a singleplayer server shares the machine with the game drawing it
     * — the render thread and its own chunk builders — and takes half of what is left, at most three.
     */
    public static int threads() {
        int configured = ESServerConfig.navigationThreads();
        if (configured >= 0) {
            return configured;
        }
        int cores = Runtime.getRuntime().availableProcessors();
        if (cores <= 2) {
            return 0;
        }
        return FMLEnvironment.dist.isClient() ? Math.max(1, Math.min((cores - 2) / 2, 3)) : Math.min(cores - 2, 6);
    }

    /** The builder this thread uses. */
    static NavSectionBuilder builder() {
        return BUILDERS.get();
    }

    static NavSnapshot.Window window() {
        return WINDOWS.get();
    }

    /** The search this thread uses — any thread may search; each keeps its own scratch. */
    static NavPathfinder pathfinder() {
        return PATHFINDERS.get();
    }

    static NavPathSmoother smoother() {
        return SMOOTHERS.get();
    }

    /** What making the region hierarchy's cells needs, this thread's (doc 50 §5.12). */
    static NavRegionHierarchy.Scratch hierarchyScratch() {
        return HIERARCHY_SCRATCH.get();
    }

    /** The priority of a path query handed out in server tick {@code tick}. */
    static long queryPriority(int tick) {
        return (long) tick << 1;
    }

    /** The priority of a section build handed out in server tick {@code tick}: after that tick's queries. */
    static long buildPriority(int tick) {
        return ((long) tick << 1) | 1L;
    }

    /** Runs {@code task} on a worker. False when there are no workers — the caller runs it. */
    static synchronized boolean submit(long priority, Runnable task) {
        int threads = threads();
        if (threads <= 0) {
            return false;
        }
        if (pool == null) {
            AtomicInteger count = new AtomicInteger();
            pool = new ThreadPoolExecutor(threads, threads, 30, TimeUnit.SECONDS, new PriorityBlockingQueue<>(),
                    runnable -> {
                        Thread thread = new Thread(() -> {
                            ON_WORKER.set(true);
                            runnable.run();
                        }, "EntityStudio Navigation #" + count.incrementAndGet());
                        thread.setDaemon(true);
                        thread.setPriority(Thread.NORM_PRIORITY - 1);
                        return thread;
                    });
            pool.allowCoreThreadTimeOut(true);
            poolThreads = threads;
        } else if (poolThreads != threads) {
            // ⚠️ Resized, never replaced: replacing drops the work queued on the old pool, and a build that
            // never comes back leaves its section "building" for good. Core and maximum stay equal; which
            // moves first is whichever keeps core ≤ maximum on the way.
            if (threads > poolThreads) {
                pool.setMaximumPoolSize(threads);
                pool.setCorePoolSize(threads);
            } else {
                pool.setCorePoolSize(threads);
                pool.setMaximumPoolSize(threads);
            }
            poolThreads = threads;
        }
        pool.execute(new Prioritized(priority, SEQUENCE.incrementAndGet(), task));
        return true;
    }

    /**
     * Stops the threads — the server is going away. Work still queued is dropped; it was for that server,
     * whose navigation is gone with it.
     */
    public static synchronized void shutdown() {
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
            poolThreads = -1;
        }
    }

    private record Prioritized(long priority, long sequence, Runnable task) implements Runnable, Comparable<Prioritized> {

        @Override
        public void run() {
            try {
                task.run();
            } catch (Throwable t) {
                EntityStudio.LOGGER.error("[es] navigation work failed", t);
            }
        }

        @Override
        public int compareTo(Prioritized other) {
            int byPriority = Long.compare(priority, other.priority);
            return byPriority != 0 ? byPriority : Long.compare(sequence, other.sequence);
        }
    }
}
