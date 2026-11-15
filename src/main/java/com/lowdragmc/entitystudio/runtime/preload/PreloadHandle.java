package com.lowdragmc.entitystudio.runtime.preload;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntSupplier;

/** One preload under way: {@link #done()} completes once everything it found is loaded and warm. */
public final class PreloadHandle {

    private final CompletableFuture<Void> done;
    private final IntSupplier loaded;

    PreloadHandle(CompletableFuture<Void> done, IntSupplier loaded) {
        this.done = done;
        this.loaded = loaded;
    }

    static PreloadHandle of(List<PreloadHandle> parts) {
        if (parts.size() == 1) {
            return parts.getFirst();
        }
        CompletableFuture<?>[] futures = parts.stream().map(PreloadHandle::done).toArray(CompletableFuture[]::new);
        return new PreloadHandle(
                CompletableFuture.allOf(futures),
                () -> parts.stream().mapToInt(PreloadHandle::loaded).sum());
    }

    /**
     * Completes, on whichever thread finished last, once everything is loaded — what failed to load is no error, as a
     * first use would have found nothing either. Never wait on it on a game thread: what it waits for runs there.
     */
    public CompletableFuture<Void> done() {
        return done;
    }

    public boolean isDone() {
        return done.isDone();
    }

    /** How many assets it has loaded so far. */
    public int loaded() {
        return loaded.getAsInt();
    }
}
