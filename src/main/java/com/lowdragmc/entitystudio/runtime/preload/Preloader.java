package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;

/**
 * One side's preloading: its library, and the game thread that does what only it may (a client's render thread: the
 * uploads and compiles; a server's: reading script graphs). Got from {@link ESPreload}.
 *
 * <p>Three ways in, as Photon's {@code FXHelper} has: {@link #preload} in the background, {@link #preloadNow} right
 * there on the game thread (behind a loading screen of one's own), {@link #keepPreloaded} for the whole session —
 * preloaded again whenever what it loaded is dropped (a world joined again, a server started, {@code /es reload}).
 */
public final class Preloader {

    /** How a client preloads a Photon effect, set by the client ({@code FXHelper.preload}); nothing until then. */
    static volatile Function<String, CompletableFuture<?>> fxAsync = fx -> CompletableFuture.completedFuture(null);
    /** And right now, on the render thread ({@code FXHelper.preloadNow}). */
    static volatile Consumer<String> fxNow = fx -> {};

    private final boolean client;
    private final Supplier<ESAssets> library;
    private final PreloadLanes.GameLane lane;
    private final Set<ResourceLocation> kept = ConcurrentHashMap.newKeySet();
    /** Prefabs spawned this session whose later needs were preloaded ({@link #spawned}). */
    private final Set<ResourceLocation> spawned = ConcurrentHashMap.newKeySet();
    /** Prefabs whose preload has finished this session ({@link #isPreloaded}). */
    private final Set<ResourceLocation> preloaded = ConcurrentHashMap.newKeySet();

    private volatile boolean live;
    /** Bumped whenever this side goes away or drops what it loaded: what a preload asked for before is then not done. */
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

    /**
     * Loads {@code prefab} and everything it names in the background: its meshes, materials and animations, what its
     * abilities and scripts play and spawn, the effects of their notifies. Reading and decoding run on a worker, work
     * for the game thread a few milliseconds at a time. Callable from any thread.
     */
    public PreloadHandle preload(ResourceLocation prefab) {
        return preload(List.of(prefab));
    }

    /** {@link #preload(ResourceLocation)} for several, done once all are. */
    public PreloadHandle preload(Collection<ResourceLocation> prefabs) {
        PreloadBatch batch = new PreloadBatch(this, library.get(), false);
        prefabs.forEach(batch::prefab);
        batch.seal();
        List<ResourceLocation> asked = List.copyOf(prefabs);
        batch.done().thenRun(() -> {
            if (!batch.stale()) {
                preloaded.addAll(asked);
            }
        });
        return new PreloadHandle(batch);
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
        return new PreloadHandle(batch);
    }

    /**
     * {@link #preload(ResourceLocation)} done now: everything is loaded and warm when it returns. On this side's game
     * thread only — behind a loading screen of one's own, say.
     */
    public void preloadNow(ResourceLocation prefab) {
        PreloadBatch batch = new PreloadBatch(this, library.get(), true);
        batch.prefab(prefab);
        batch.seal();
        preloaded.add(prefab);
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

    /** What is kept preloaded. */
    public Set<ResourceLocation> kept() {
        return Set.copyOf(kept);
    }

    /**
     * A prefab was spawned on this side: what it uses later is preloaded in the background, once a session — its own
     * assets it has just loaded anyway, so the walk finds those done.
     */
    public void spawned(ResourceLocation prefab) {
        if (spawned.add(prefab)) {
            preload(prefab);
        }
    }

    /** How much game-thread work is waiting. */
    public int pendingJobs() {
        return lane.pending();
    }

    /** This side came up — a world joined, a server started: what is kept is preloaded. */
    void started() {
        live = true;
        spawned.clear();
        preloaded.clear();
        if (!kept.isEmpty()) {
            preload(List.copyOf(kept));
        }
    }

    /** This side went away: what is under way stops, and what is queued for its game thread is dropped. */
    void stopped() {
        live = false;
        generation.incrementAndGet();
        spawned.clear();
        preloaded.clear();
        lane.clear();
    }

    /**
     * What was loaded was dropped ({@code /es reload}, a re-import): what is under way stops — it would fill the caches
     * with what was just dropped — and what is kept is preloaded again.
     */
    void reloaded() {
        generation.incrementAndGet();
        spawned.clear();
        preloaded.clear();
        if (live && !kept.isEmpty()) {
            preload(List.copyOf(kept));
        }
    }
}
