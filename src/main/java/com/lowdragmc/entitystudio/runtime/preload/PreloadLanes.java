package com.lowdragmc.entitystudio.runtime.preload;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Where a preload's work runs: reading and decoding on one worker thread, work only the game thread may do queued for
 * it and run a slice at a time ({@link GameLane#drain}).
 *
 * <p>One worker, not a pool: what a preload derives (a state tree compiled) locks what it reads, and two workers
 * compiling linked assets in opposite order could lock each other.
 */
final class PreloadLanes {

    static volatile Thread workerThread;

    static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ES Preload");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY + 1);
        workerThread = thread;
        return thread;
    });

    /** The client's: drained on the render thread at the start of a frame. */
    static final GameLane CLIENT = new GameLane();
    /** The server's: drained on the server thread at the end of a tick. */
    static final GameLane SERVER = new GameLane();

    private PreloadLanes() {}

    /** A piece of a preload: run on its thread, or dropped unrun when that side goes away. */
    interface Job {
        void run();

        void drop();
    }

    /** Work for one side's game thread. */
    static final class GameLane {
        private final Queue<Job> jobs = new ConcurrentLinkedQueue<>();

        void submit(Job job) {
            jobs.add(job);
        }

        /** Whether {@code job} was still queued, and is not any more. */
        boolean remove(Job job) {
            return jobs.remove(job);
        }

        /** Runs queued work until {@code budgetNanos} is spent — at least one job, so a long one cannot stall the rest. */
        void drain(long budgetNanos) {
            if (jobs.isEmpty()) {
                return;
            }
            long start = System.nanoTime();
            Job job;
            while ((job = jobs.poll()) != null) {
                job.run();
                if (System.nanoTime() - start >= budgetNanos) {
                    break;
                }
            }
        }

        int pending() {
            return jobs.size();
        }

        /** Drops what is queued, each told so: the side went away (a world left, a server stopped). */
        void clear() {
            Job job;
            while ((job = jobs.poll()) != null) {
                job.drop();
            }
        }
    }
}
