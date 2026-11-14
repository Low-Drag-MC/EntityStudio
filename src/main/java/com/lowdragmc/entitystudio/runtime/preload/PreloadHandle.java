package com.lowdragmc.entitystudio.runtime.preload;

import java.util.concurrent.CompletableFuture;

/** One preload under way: {@link #done()} completes once everything it found is loaded and warm. */
public final class PreloadHandle {

    private final PreloadBatch batch;

    PreloadHandle(PreloadBatch batch) {
        this.batch = batch;
    }

    /**
     * Completes, on whichever thread finished last, once everything is loaded — nothing that failed to load is an
     * error, as a first use would have found nothing either. Never wait on it on a game thread: what it waits for runs
     * there; use {@code preloadNow} instead.
     */
    public CompletableFuture<Void> done() {
        return batch.done();
    }

    public boolean isDone() {
        return batch.done().isDone();
    }

    /** How many assets it has loaded so far. */
    public int loaded() {
        return batch.loaded();
    }
}
