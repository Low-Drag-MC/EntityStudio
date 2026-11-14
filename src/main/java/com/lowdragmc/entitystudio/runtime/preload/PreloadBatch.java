package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.SharedScriptGraphs;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * One preload: what it was asked for and everything that turned out to need, each loaded once. In the background, a
 * worker reads and decodes and the side's game thread does the rest a slice at a time; {@linkplain #inline inline}
 * ({@code preloadNow}), all of it on the calling game thread before returning.
 *
 * <p>Done once nothing is left to run: a count held at one while it is being filled, so it cannot finish early.
 */
final class PreloadBatch implements PreloadContext {

    private final Preloader side;
    private final ESAssets library;
    private final boolean inline;
    private final Set<String> seen = ConcurrentHashMap.newKeySet();
    private final Set<CompoundTag> scripts =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    private final AtomicInteger pending = new AtomicInteger(1);
    private final AtomicInteger loaded = new AtomicInteger();
    private final CompletableFuture<Void> done = new CompletableFuture<>();

    /** The side's session it was asked in ({@link Preloader#generation}): past it, nothing more of it runs. */
    private final int generation;

    PreloadBatch(Preloader side, ESAssets library, boolean inline) {
        this.side = side;
        this.library = library;
        this.inline = inline;
        this.generation = side.generation();
    }

    CompletableFuture<Void> done() {
        return done;
    }

    /**
     * The side went away or dropped what it loaded since this was asked: what is left of it would fill caches just
     * emptied, from a library that may be gone. It finishes without doing it.
     */
    boolean stale() {
        return side.generation() != generation;
    }

    int loaded() {
        return loaded.get();
    }

    /** Everything has been asked for: it finishes once what was asked has run. */
    void seal() {
        release();
    }

    @Override
    public ESAssets library() {
        return library;
    }

    @Override
    public boolean clientSide() {
        return side.isClient();
    }

    @Override
    public void asset(ESAssetKind<?> kind, @Nullable String ref) {
        // a server never loads what only a client draws (ESAssets.forServer strips it anyway, a test's library may not)
        if (ref == null || ref.isEmpty() || stale() || (!side.isClient() && kind.isClientOnly())) {
            return;
        }
        if (kind == ESAssetKinds.PREFAB) {
            prefab(ResourceLocation.tryParse(ref));
            return;
        }
        if (!seen.add(kind.id() + '|' + ref)) {
            return;
        }
        Runnable load = () -> {
            Object value = library.get(kind, ref);
            if (value != null) {
                loaded.incrementAndGet();
                Preloads.walkAsset(kind, value, ref, this);
            }
        };
        if (Preloads.loadsOnGameThread(kind)) {
            onGameThread(load, kind.id(), ref);
        } else {
            onWorker(load, kind.id(), ref);
        }
    }

    @Override
    public void prefab(@Nullable ResourceLocation prefab) {
        if (prefab == null || stale() || !seen.add("prefab|" + prefab)) {
            return;
        }
        if (BuiltInPrefabs.has(prefab)) {
            // built in code each time: built where it will be used
            onGameThread(() -> walk(BuiltInPrefabs.instantiate(prefab)), "prefab", prefab.toString());
        } else {
            // baked on the game thread, walked on the worker: a bake holds the templates' lock, which every spawn on
            // this side waits for
            onGameThread(
                    () -> {
                        ESObject template = library.get(ESAssetKinds.PREFAB, prefab.toString());
                        if (template != null) {
                            onWorker(() -> walk(template), "prefab", prefab.toString());
                        }
                    },
                    "prefab",
                    prefab.toString());
        }
    }

    private void walk(@Nullable ESObject tree) {
        if (tree == null) {
            return;
        }
        loaded.incrementAndGet();
        tree.forEachInSubtree(object -> {
            for (ESComponent component : object.components()) {
                Preloads.walkObject(component, this);
            }
        });
    }

    @Override
    public void fx(@Nullable String fx) {
        if (fx == null || fx.isEmpty() || !side.isClient() || stale() || !seen.add("fx|" + fx)) {
            return;
        }
        if (inline) {
            run(() -> Preloader.fxNow.accept(fx), "fx", fx);
            return;
        }
        pending.incrementAndGet();
        CompletableFuture<?> loading;
        try {
            loading = Preloader.fxAsync.apply(fx);
        } catch (RuntimeException e) {
            failed(e, "fx", fx);
            release();
            return;
        }
        loading.whenComplete((value, error) -> {
            if (error != null) {
                failed(error, "fx", fx);
            } else {
                loaded.incrementAndGet();
            }
            release();
        });
    }

    @Override
    public void script(@Nullable CompoundTag graph, Supplier<? extends EsScriptGraph> type) {
        if (graph == null || graph.isEmpty() || stale() || !scripts.add(graph)) {
            return;
        }
        // read for sharing on the thread that runs it: a graph's prepared form is one thread's
        onGameThread(() -> SharedScriptGraphs.get(graph, type), "script", "");
        onWorker(() -> GraphConstants.walk(graph, this), "script", "");
    }

    @Override
    public void onGameThread(Runnable job) {
        onGameThread(job, "work", "");
    }

    private void onGameThread(Runnable job, String what, String ref) {
        if (inline) {
            run(job, what, ref);
            return;
        }
        if (stale()) {
            return;
        }
        pending.incrementAndGet();
        side.lane().submit(new PreloadLanes.Job() {
            @Override
            public void run() {
                PreloadBatch.this.run(job, what, ref);
                release();
            }

            @Override
            public void drop() {
                release();
            }
        });
    }

    private void onWorker(Runnable job, String what, String ref) {
        if (inline) {
            run(job, what, ref);
            return;
        }
        if (stale()) {
            return;
        }
        pending.incrementAndGet();
        try {
            PreloadLanes.WORKER.execute(() -> {
                run(job, what, ref);
                release();
            });
        } catch (RuntimeException e) {
            failed(e, what, ref);
            release();
        }
    }

    private void run(Runnable job, String what, String ref) {
        if (stale()) {
            return;
        }
        try {
            job.run();
        } catch (Throwable e) {
            failed(e, what, ref);
        }
    }

    private void failed(Throwable e, String what, String ref) {
        WarnOnce.warn(
                "preload-failed-" + what + "-" + ref + "#" + e.getClass().getName(),
                e,
                "preloading {} '{}' failed; it is loaded when first used instead",
                what,
                ref);
    }

    private void release() {
        if (pending.decrementAndGet() == 0) {
            done.complete(null);
        }
    }
}
