package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabClass;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.SharedScriptGraphs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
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

    private static final Runnable NOTHING = () -> {};

    private final Preloader side;
    private final ESAssets library;
    private final boolean inline;
    private final Set<String> seen = ConcurrentHashMap.newKeySet();
    private final Set<ResourceLocation> walked = ConcurrentHashMap.newKeySet();
    private final Set<CompoundTag> scripts =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    /** What unloading the prefab lets go of. */
    private final Set<Preloaded> held = ConcurrentHashMap.newKeySet();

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
            Preloaded.Asset asset = new Preloaded.Asset(kind, ref);
            // held again first: an unload let go of it, and it may still be around
            if (side.wasLetGo(asset)) {
                library.keep(kind, ref);
            }
            Object value = library.get(kind, ref);
            if (value != null) {
                loaded.incrementAndGet();
                held.add(asset);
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
        if (Prefabs.has(prefab)) {
            // built in code each time: built where it will be used
            onGameThread(() -> walk(prefab, Prefabs.instantiate(prefab)), "prefab", prefab.toString());
        } else {
            onWorker(
                    () -> {
                        Preloaded.Asset asset = new Preloaded.Asset(ESAssetKinds.PREFAB, prefab.toString());
                        if (side.wasLetGo(asset)) {
                            library.keep(ESAssetKinds.PREFAB, prefab.toString());
                        }
                        ESObject template = library.get(ESAssetKinds.PREFAB, prefab.toString());
                        if (template != null) {
                            held.add(asset);
                        }
                        walk(prefab, template);
                    },
                    "prefab",
                    prefab.toString());
        }
    }

    /** Prefabs found and walked: what a preload may say it preloaded. */
    Set<ResourceLocation> walked() {
        return walked;
    }

    /** What it loaded, for an unload to let go of. Complete once it is done. */
    Set<Preloaded> held() {
        return held;
    }

    @Override
    public void loaded(Preloaded preloaded) {
        if (!stale()) {
            held.add(preloaded);
        }
    }

    private void walk(ResourceLocation prefab, @Nullable ESObject tree) {
        if (tree == null) {
            return;
        }
        loaded.incrementAndGet();
        tree.forEachInSubtree(object -> {
            for (ESComponent component : object.components()) {
                run(() -> Preloads.walkObject(component, this), NOTHING, component.type(), prefab.toString());
            }
        });
        walked.add(prefab);
    }

    @Override
    public void fx(@Nullable String fx) {
        if (fx == null || fx.isEmpty() || !side.isClient() || stale() || !seen.add("fx|" + fx)) {
            return;
        }
        if (inline) {
            run(() -> Preloader.fxNow.accept(fx), NOTHING, "fx", fx);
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
    public void cue(@Nullable GameplayTag tag) {
        if (tag != null && !stale() && seen.add("cue|" + tag)) {
            PreloadContext.super.cue(tag);
        }
    }

    @Override
    public void script(@Nullable CompoundTag graph, Supplier<? extends EsScriptGraph> type) {
        if (graph == null || graph.isEmpty() || stale() || !scripts.add(graph)) {
            return;
        }
        // read for the game thread, which runs it. A Spawn Prefab's class is a choice its node made, saved as a plain
        // string, so it is found on the graph once read
        onWorker(
                () -> {
                    Thread runs = side.gameThread();
                    EsScriptGraph read =
                            SharedScriptGraphs.get(graph, type, runs != null ? runs : Thread.currentThread());
                    for (Object choice : MemberNodes.choicesFor(read.graphModel, PrefabClass.class)) {
                        if (choice instanceof String prefab) {
                            prefab(ResourceLocation.tryParse(prefab));
                        }
                    }
                },
                "script",
                "");
        onWorker(() -> GraphConstants.walk(graph, this), "script", "");
    }

    @Override
    public void onGameThread(Runnable job, Runnable dropped) {
        onGameThread(job, dropped, "work", "");
    }

    private void onGameThread(Runnable job, String what, String ref) {
        onGameThread(job, NOTHING, what, ref);
    }

    private void onGameThread(Runnable job, Runnable dropped, String what, String ref) {
        if (inline) {
            run(job, dropped, what, ref);
            return;
        }
        if (stale()) {
            drop(dropped, what, ref);
            return;
        }
        pending.incrementAndGet();
        PreloadLanes.Job queued = new PreloadLanes.Job() {
            @Override
            public void run() {
                PreloadBatch.this.run(job, dropped, what, ref);
                release();
            }

            @Override
            public void drop() {
                PreloadBatch.this.drop(dropped, what, ref);
                release();
            }
        };
        side.lane().submit(queued);
        // the side may have gone between the check above and the submit, emptying the lane before this was in it
        if (stale() && side.lane().remove(queued)) {
            queued.drop();
        }
    }

    private void onWorker(Runnable job, String what, String ref) {
        if (inline) {
            run(job, NOTHING, what, ref);
            return;
        }
        if (stale()) {
            return;
        }
        pending.incrementAndGet();
        try {
            PreloadLanes.WORKER.execute(() -> {
                run(job, NOTHING, what, ref);
                release();
            });
        } catch (RuntimeException e) {
            failed(e, what, ref);
            release();
        }
    }

    private void run(Runnable job, Runnable dropped, String what, String ref) {
        if (stale()) {
            drop(dropped, what, ref);
            return;
        }
        try {
            job.run();
        } catch (Throwable e) {
            failed(e, what, ref);
        }
    }

    private void drop(Runnable dropped, String what, String ref) {
        try {
            dropped.run();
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
