package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * One side's preloading: its library, and the game thread that does what only it may (a client's render thread: the
 * uploads and shader compiles). Got from {@link ESPreload}.
 *
 * <p>Three ways in, as Photon's {@code FXHelper} has: {@link #preload} in the background, {@link #preloadNow} right
 * there on the game thread (behind a loading screen of one's own), {@link #keepPreloaded} for the whole session —
 * preloaded again whenever what it loaded is dropped (a world joined again, a server started, {@code /es reload}).
 */
public final class Preloader {

    /** Photon's preload, installed by the client ({@link #installFx}); common code cannot name Photon. */
    static volatile Function<String, CompletableFuture<?>> fxAsync = fx -> CompletableFuture.completedFuture(null);

    static volatile Consumer<String> fxNow = fx -> {};

    private final boolean client;
    private final Supplier<ESAssets> library;
    private final PreloadLanes.GameLane lane;
    private final Set<ResourceLocation> kept = ConcurrentHashMap.newKeySet();
    private final Set<ResourceLocation> spawned = ConcurrentHashMap.newKeySet();
    private final Set<ResourceLocation> preloaded = ConcurrentHashMap.newKeySet();
    private final Map<ResourceLocation, PreloadHandle> inFlight = new ConcurrentHashMap<>();

    private volatile boolean live;
    /** The thread this side's session came up on: its game thread. */
    @Nullable
    private volatile Thread gameThread;
    /** Bumped whenever this side goes away or drops what it loaded: a preload asked for before stops. */
    private final AtomicInteger generation = new AtomicInteger();

    Preloader(boolean client, Supplier<ESAssets> library, PreloadLanes.GameLane lane) {
        this.client = client;
        this.library = library;
        this.lane = lane;
    }

    /** For a client: hands effects to Photon. Client setup only. */
    public static void installFx(Function<String, CompletableFuture<?>> async, Consumer<String> now) {
        fxAsync = async;
        fxNow = now;
    }

    public boolean isClient() {
        return client;
    }

    PreloadLanes.GameLane lane() {
        return lane;
    }

    int generation() {
        return generation.get();
    }

    /** This side's game thread, or null before it first came up. */
    @Nullable
    Thread gameThread() {
        return gameThread;
    }

    /**
     * Loads {@code prefab} and everything it names in the background: its meshes, materials and animations, what its
     * abilities and scripts play and spawn, the effects of their notifies. Reading and decoding run on a worker, work
     * for the game thread a few milliseconds at a time. Callable from any thread.
     */
    public PreloadHandle preload(ResourceLocation prefab) {
        return preload(List.of(prefab));
    }

    /**
     * {@link #preload(ResourceLocation)} for several, done once all are. One already preloaded this session is not
     * walked again, and one being preloaded is waited for rather than started twice.
     */
    public PreloadHandle preload(Collection<ResourceLocation> prefabs) {
        List<PreloadHandle> parts = new ArrayList<>();
        List<ResourceLocation> fresh = new ArrayList<>();
        for (ResourceLocation prefab : prefabs) {
            if (preloaded.contains(prefab)) {
                continue;
            }
            PreloadHandle running = inFlight.get(prefab);
            if (running != null) {
                parts.add(running);
            } else if (!fresh.contains(prefab)) {
                fresh.add(prefab);
            }
        }
        if (!fresh.isEmpty()) {
            PreloadBatch batch = new PreloadBatch(this, library.get(), false);
            PreloadHandle handle = new PreloadHandle(batch.done(), batch::loaded);
            fresh.forEach(prefab -> inFlight.put(prefab, handle));
            fresh.forEach(batch::prefab);
            batch.seal();
            batch.done().thenRun(() -> {
                if (!batch.stale()) {
                    fresh.stream().filter(batch.walked()::contains).forEach(preloaded::add);
                }
                fresh.forEach(prefab -> inFlight.remove(prefab, handle));
            });
            parts.add(handle);
        }
        return parts.isEmpty()
                ? new PreloadHandle(CompletableFuture.completedFuture(null), () -> 0)
                : PreloadHandle.of(parts);
    }

    /** Whether a preload of {@code prefab} on this side has finished, this session. */
    public boolean isPreloaded(ResourceLocation prefab) {
        return preloaded.contains(prefab);
    }

    /** {@link #preload(ResourceLocation)} for one asset of any kind, and what it names in turn. */
    public PreloadHandle preload(ESAssetKind<?> kind, String ref) {
        PreloadBatch batch = new PreloadBatch(this, library.get(), false);
        batch.asset(kind, ref);
        batch.seal();
        return new PreloadHandle(batch.done(), batch::loaded);
    }

    /**
     * {@link #preload(ResourceLocation)} done now: everything is loaded and warm when it returns. On this side's game
     * thread only — behind a loading screen of one's own, say.
     */
    public void preloadNow(ResourceLocation prefab) {
        Thread game = gameThread;
        if (game != null && game != Thread.currentThread()) {
            throw new IllegalStateException(
                    "preloadNow is for this side's game thread; preload in the background instead");
        }
        PreloadBatch batch = new PreloadBatch(this, library.get(), true);
        batch.prefab(prefab);
        batch.seal();
        if (!batch.stale() && batch.walked().contains(prefab)) {
            preloaded.add(prefab);
        }
    }

    /**
     * Keeps prefabs preloaded for the whole session: preloaded now in the background if this side is up, and again
     * whenever it comes up or its assets are reloaded. Callable from any thread, mod construction included.
     */
    public void keepPreloaded(ResourceLocation... prefabs) {
        keepPreloaded(List.of(prefabs));
    }

    public void keepPreloaded(Collection<ResourceLocation> prefabs) {
        List<ResourceLocation> added = prefabs.stream().filter(kept::add).toList();
        if (live && !added.isEmpty()) {
            preload(added);
        }
    }

    public Set<ResourceLocation> kept() {
        return Set.copyOf(kept);
    }

    /**
     * A prefab was built on this side: what it uses later is preloaded in the background, once a session. What it has
     * just loaded to be built the walk finds done.
     */
    public void spawned(ResourceLocation prefab) {
        if (spawned.add(prefab)) {
            preload(prefab);
        }
    }

    public int pendingJobs() {
        return lane.pending();
    }

    void started() {
        gameThread = Thread.currentThread();
        live = true;
        spawned.clear();
        preloaded.clear();
        if (!kept.isEmpty()) {
            preload(List.copyOf(kept));
        }
    }

    void stopped() {
        live = false;
        generation.incrementAndGet();
        spawned.clear();
        preloaded.clear();
        inFlight.clear();
        lane.clear();
    }

    /** What was loaded was dropped: what is under way stops, or it would fill the caches with what was just dropped. */
    void reloaded() {
        generation.incrementAndGet();
        spawned.clear();
        preloaded.clear();
        inFlight.clear();
        if (live && !kept.isEmpty()) {
            preload(List.copyOf(kept));
        }
    }
}
