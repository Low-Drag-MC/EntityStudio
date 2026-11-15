package com.lowdragmc.entitystudio.runtime.preload;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;

/**
 * One preload under way: {@link #done()} completes once everything it found is loaded and warm. Until {@link #release}d
 * it keeps what it asked for loaded, as Unreal's streamable handle does.
 */
public final class PreloadHandle {

    static final Runnable NOTHING = () -> {};

    private final CompletableFuture<Void> done;
    private final IntSupplier loaded;
    private final Runnable release;
    private final AtomicBoolean released = new AtomicBoolean();

    PreloadHandle(CompletableFuture<Void> done, IntSupplier loaded, Runnable release) {
        this.done = done;
        this.loaded = loaded;
        this.release = release;
    }

    /** Done when all of {@code parts} are; releasing it is {@code release}, not theirs. */
    static PreloadHandle of(List<PreloadHandle> parts, Runnable release) {
        CompletableFuture<?>[] futures = parts.stream().map(PreloadHandle::done).toArray(CompletableFuture[]::new);
        return new PreloadHandle(
                CompletableFuture.allOf(futures),
                () -> parts.stream().mapToInt(PreloadHandle::loaded).sum(),
                release);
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

    /**
     * No longer needs what it preloaded: a prefab nothing else keeps preloaded is unloaded ({@link
     * Preloader#unload}). Callable from any thread; a second call does nothing.
     */
    public void release() {
        if (released.compareAndSet(false, true)) {
            release.run();
        }
    }
}
