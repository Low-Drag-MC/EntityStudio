package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A cache's files written, read or deleted several at a time. A scene exported a part at a time is eleven thousand
 * files, and one at a time each cost about a millisecond of the file system's own, not of ours: a third creating it,
 * the rest writing it through to the disk, which a cache no longer waits for ({@code ImportedKind#writeCached}). Twelve
 * seconds the editor stood still. The work waits for the file system, so a few threads overlap the waits; the caller
 * still waits for all of it, as it did.
 */
final class CacheFileWork {

    /** Below this many files the threads cost more than the waits they overlap. */
    private static final int ALONE = 32;

    private static final int THREADS =
            Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors()));

    private static final AtomicInteger NAMES = new AtomicInteger();

    private CacheFileWork() {}

    @FunctionalInterface
    interface Task {
        void run() throws IOException;
    }

    record Write(File file, Task task) {}

    /**
     * {@link #runAll} over writes, those of one file in turn and in their order: two names may land on one file (a case
     * apart, on a file system that ignores it), and two writers at once would mix its bytes. Upper-cased, as NTFS
     * compares names; two kept apart there and put in turn here only lose the overlap.
     */
    static void writeAll(List<Write> writes) throws IOException {
        Map<String, List<Task>> byFile = new LinkedHashMap<>();
        for (Write write : writes) {
            byFile.computeIfAbsent(write.file().getPath().toUpperCase(Locale.ROOT), unused -> new ArrayList<>())
                    .add(write.task());
        }
        List<Task> tasks = new ArrayList<>(byFile.size());
        for (List<Task> inTurn : byFile.values()) {
            tasks.add(
                    inTurn.size() == 1
                            ? inTurn.get(0)
                            : () -> {
                                for (Task task : inTurn) {
                                    task.run();
                                }
                            });
        }
        runAll(tasks);
    }

    /**
     * Runs every task, several at once when there are many, and throws the first failure in the list's order, as an
     * {@link IOException} unless it is an {@link Error}, once all have run. A few run in turn and stop at the first
     * failure.
     */
    static void runAll(List<Task> tasks) throws IOException {
        if (tasks.size() < ALONE) {
            for (Task task : tasks) {
                try {
                    task.run();
                } catch (RuntimeException e) {
                    throw new IOException(e);
                }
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
            Throwable failed = null;
            for (Future<?> each : running) {
                try {
                    each.get();
                } catch (ExecutionException e) {
                    if (failed == null) {
                        failed = e.getCause();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", e);
                }
            }
            if (failed instanceof Error error) {
                throw error;
            }
            if (failed != null) {
                throw failed instanceof IOException io ? io : new IOException(failed);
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
