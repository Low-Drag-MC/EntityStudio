package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A cache's files written, read or deleted several at a time. A scene exported a part at a time is eleven thousand
 * files, and one at a time each cost about a millisecond of the file system's own (Windows creating, truncating and
 * closing it), not of ours: twelve seconds the editor stood still. The work waits for the file system, so a few
 * threads overlap the waits; the caller still waits for all of it, as it did.
 */
final class CacheFileWork {

    /** Below this many files the threads cost more than the waits they overlap. */
    private static final int ALONE = 32;

    private static final int THREADS =
            Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors()));

    private static final AtomicInteger NAMES = new AtomicInteger();

    private CacheFileWork() {}

    /** One file's work. */
    @FunctionalInterface
    interface Task {
        void run() throws IOException;
    }

    /** Runs every task, several at once when there are many, and throws the first failure once all have run. */
    static void runAll(List<Task> tasks) throws IOException {
        if (tasks.size() < ALONE) {
            for (Task task : tasks) {
                task.run();
            }
            return;
        }
        ExecutorService pool = Executors.newFixedThreadPool(THREADS, runnable -> {
            Thread thread = new Thread(runnable, "ES cache files #" + NAMES.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        try {
            List<Future<?>> running = new ArrayList<>(tasks.size());
            for (Task task : tasks) {
                running.add(pool.submit(() -> {
                    task.run();
                    return null;
                }));
            }
            IOException failed = null;
            for (Future<?> each : running) {
                try {
                    each.get();
                } catch (ExecutionException e) {
                    if (failed == null) {
                        failed = e.getCause() instanceof IOException io ? io : new IOException(e.getCause());
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", e);
                }
            }
            if (failed != null) {
                throw failed;
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** {@code dir} and everything in it, its files several at once; what cannot be deleted is logged and left. */
    static void deleteRecursively(File dir) {
        List<File> files = new ArrayList<>();
        List<File> dirs = new ArrayList<>();
        collect(dir, files, dirs);
        List<Task> deletes = new ArrayList<>(files.size());
        for (File file : files) {
            deletes.add(() -> {
                if (!file.delete() && file.exists()) {
                    EntityStudio.LOGGER.warn("Could not delete {}", file);
                }
            });
        }
        try {
            runAll(deletes);
        } catch (IOException e) {
            EntityStudio.LOGGER.warn("Could not delete {}", dir, e);
        }
        // deepest first, each empty by now
        for (int i = dirs.size() - 1; i >= 0; i--) {
            File each = dirs.get(i);
            if (!each.delete() && each.exists()) {
                EntityStudio.LOGGER.warn("Could not delete {}", each);
            }
        }
    }

    private static void collect(File dir, List<File> files, List<File> dirs) {
        if (!dir.isDirectory()) {
            if (dir.exists()) {
                files.add(dir);
            }
            return;
        }
        // one that cannot be listed is still tried, and said so when it stays
        dirs.add(dir);
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collect(child, files, dirs);
            } else {
                files.add(child);
            }
        }
    }
}
