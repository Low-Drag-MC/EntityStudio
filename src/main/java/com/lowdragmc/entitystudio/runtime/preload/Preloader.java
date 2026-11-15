package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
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
 *
 * <p>And one way out, {@link #unload}: a prefab nothing keeps preloaded any more lets go of what its preloads loaded
 * (doc 66 §7.1), as Unreal releases what no streamable handle holds.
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
    /** Guarded by this: per prefab, the handles and {@link #preloadNow}s not released this session. */
    private final Map<ResourceLocation, Integer> claims = new HashMap<>();
    /** Guarded by this: what each prefab still claimed loaded, this session. */
    private final Map<ResourceLocation, Set<Preloaded>> loadedBy = new HashMap<>();
    /**
     * Guarded by this: per prefab, how many times it was unloaded. A handle taken before releases nothing of it: the
     * unload took its claim already, and what it would take is a later handle's.
     */
    private final Map<ResourceLocation, Integer> unloads = new HashMap<>();
    /**
     * What was let go of: a preload loading it again holds it again, and nothing else needs to be told. Kept across
     * sessions: a client's library outlives a world, and what it let go of may still be around in the next.
     */
    private final Set<Preloaded> letGo = ConcurrentHashMap.newKeySet();

    private volatile boolean live;
    /** The thread this side's session came up on: its game thread. */
    @Nullable
    private volatile Thread gameThread;
    /** Bumped whenever this side goes away or drops what it loaded: a preload asked for before stops. */
    private final AtomicInteger generation = new AtomicInteger();
    /** Bumped whenever this side goes away: a handle of an earlier session releases nothing of this one. */
    private final AtomicInteger session = new AtomicInteger();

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
     *
     * <p>Kept loaded until the handle is {@linkplain PreloadHandle#release released} or the prefab {@linkplain #unload
     * unloaded}.
     */
    public PreloadHandle preload(ResourceLocation prefab) {
        return preload(List.of(prefab));
    }

    /**
     * {@link #preload(ResourceLocation)} for several, done once all are. One already preloaded this session is not
     * walked again, and one being preloaded is waited for rather than started twice.
     */
    public PreloadHandle preload(Collection<ResourceLocation> prefabs) {
        List<ResourceLocation> asked = List.copyOf(new LinkedHashSet<>(prefabs));
        int claimedIn = session.get();
        Map<ResourceLocation, Integer> unloadsThen = new HashMap<>();
        synchronized (this) {
            for (ResourceLocation prefab : asked) {
                claims.merge(prefab, 1, Integer::sum);
                unloadsThen.put(prefab, unloads.getOrDefault(prefab, 0));
            }
        }
        return PreloadHandle.of(start(asked), () -> releaseClaims(unloadsThen, claimedIn));
    }

    /** One part per prefab not preloaded yet: its own preload, or the one already under way. */
    private List<PreloadHandle> start(List<ResourceLocation> prefabs) {
        List<PreloadHandle> parts = new ArrayList<>();
        for (ResourceLocation prefab : prefabs) {
            if (preloaded.contains(prefab)) {
                continue;
            }
            PreloadBatch[] made = new PreloadBatch[1];
            PreloadHandle part = inFlight.computeIfAbsent(prefab, key -> {
                made[0] = new PreloadBatch(this, library.get(), false);
                // done once it is recorded, not when the last load is: isPreloaded says so by then
                return new PreloadHandle(new CompletableFuture<>(), made[0]::loaded, PreloadHandle.NOTHING);
            });
            if (made[0] != null) {
                // outside the map's lock: a preload with nothing to do finishes as it is sealed
                PreloadBatch batch = made[0];
                batch.prefab(prefab);
                batch.seal();
                batch.done().thenRun(() -> {
                    try {
                        finished(prefab, batch, false);
                    } finally {
                        inFlight.remove(prefab, part);
                        part.done().complete(null);
                    }
                });
            }
            parts.add(part);
        }
        return parts;
    }

    /** Whether a preload of {@code prefab} on this side has finished, this session, and it is not unloaded. */
    public boolean isPreloaded(ResourceLocation prefab) {
        return preloaded.contains(prefab);
    }

    /**
     * {@link #preload(ResourceLocation)} for one asset of any kind, and what it names in turn. Not kept by anything: an
     * unload of a prefab that uses it lets it go too.
     */
    public PreloadHandle preload(ESAssetKind<?> kind, String ref) {
        PreloadBatch batch = new PreloadBatch(this, library.get(), false);
        batch.asset(kind, ref);
        batch.seal();
        return new PreloadHandle(batch.done(), batch::loaded, PreloadHandle.NOTHING);
    }

    /**
     * {@link #preload(ResourceLocation)} done now: everything is loaded and warm when it returns. On this side's game
     * thread only — behind a loading screen of one's own, say. Kept loaded until it is {@linkplain #unload unloaded}.
     */
    public void preloadNow(ResourceLocation prefab) {
        Thread game = gameThread;
        if (game != null && game != Thread.currentThread()) {
            throw new IllegalStateException(
                    "preloadNow is for this side's game thread; preload in the background instead");
        }
        synchronized (this) {
            claims.merge(prefab, 1, Integer::sum);
        }
        PreloadBatch batch = new PreloadBatch(this, library.get(), true);
        batch.prefab(prefab);
        batch.seal();
        finished(prefab, batch, true);
    }

    /**
     * Keeps prefabs preloaded for the whole session: preloaded now in the background if this side is up, and again
     * whenever it comes up or its assets are reloaded. Callable from any thread, mod construction included. Kept until
     * {@linkplain #unload unloaded}.
     */
    public void keepPreloaded(ResourceLocation... prefabs) {
        keepPreloaded(List.of(prefabs));
    }

    public void keepPreloaded(Collection<ResourceLocation> prefabs) {
        List<ResourceLocation> added = prefabs.stream().filter(kept::add).toList();
        if (live && !added.isEmpty()) {
            start(added);
        }
    }

    public Set<ResourceLocation> kept() {
        return Set.copyOf(kept);
    }

    /**
     * A prefab was built on this side: what it uses later is preloaded in the background, once a session. What it has
     * just loaded to be built the walk finds done. Kept for the session, or until {@linkplain #unload unloaded}.
     */
    public void spawned(ResourceLocation prefab) {
        if (spawned.add(prefab)) {
            start(List.of(prefab));
        }
    }

    /**
     * Unloads {@code prefab}: whatever asked for it to be preloaded — a handle, {@link #preloadNow}, {@link
     * #keepPreloaded}, a spawn — no longer keeps it, and what its preloads loaded that no other prefab still preloaded
     * loaded too is let go of. A body in the world still using any of it keeps it, the very same object; the rest is
     * freed once nothing uses it — decoded assets, a mesh's buffers, a texture not drawn for a while. Callable from any
     * thread; what is let go of is let go of on the game thread.
     *
     * <p>What Photon loaded for its effects stays: Photon lets go of no single effect without stopping every preload of
     * effects under way.
     */
    public void unload(ResourceLocation prefab) {
        synchronized (this) {
            claims.remove(prefab);
            unloads.merge(prefab, 1, Integer::sum);
        }
        kept.remove(prefab);
        spawned.remove(prefab);
        letGo(prefab);
    }

    /** @param unloadsThen each prefab's {@link #unloads} when the handle claimed it: one unloaded since claims nothing now */
    private void releaseClaims(Map<ResourceLocation, Integer> unloadsThen, int claimedIn) {
        if (claimedIn != session.get()) {
            return;
        }
        List<ResourceLocation> unclaimed = new ArrayList<>();
        synchronized (this) {
            for (var claim : unloadsThen.entrySet()) {
                ResourceLocation prefab = claim.getKey();
                if (!claim.getValue().equals(unloads.getOrDefault(prefab, 0))) {
                    continue;
                }
                Integer left = claims.computeIfPresent(prefab, (key, count) -> count > 1 ? count - 1 : null);
                if (left == null) {
                    unclaimed.add(prefab);
                }
            }
        }
        unclaimed.forEach(this::letGo);
    }

    private synchronized boolean claimed(ResourceLocation prefab) {
        return claims.containsKey(prefab) || kept.contains(prefab) || spawned.contains(prefab);
    }

    /** A preload of {@code prefab} is done: what it loaded is recorded, held again, and let go of if no longer asked for. */
    private void finished(ResourceLocation prefab, PreloadBatch batch, boolean onGameThread) {
        if (batch.stale() || !batch.walked().contains(prefab)) {
            return;
        }
        Set<Preloaded> held = Set.copyOf(batch.held());
        synchronized (this) {
            loadedBy.put(prefab, held);
            preloaded.add(prefab);
        }
        List<Preloaded> again = held.stream().filter(letGo::remove).toList();
        if (!again.isEmpty()) {
            ESAssets lib = batch.library();
            Runnable keep = () -> again.forEach(preloaded -> preloaded.keep(lib));
            if (onGameThread) {
                keep.run();
            } else {
                onGameThread(keep);
            }
        }
        if (!claimed(prefab)) {
            letGo(prefab);
        }
    }

    /** Whether {@code preloaded} was let go of, so loading it again has to hold it again. */
    boolean wasLetGo(Preloaded preloaded) {
        return !letGo.isEmpty() && letGo.contains(preloaded);
    }

    /** Lets go of what {@code prefab}'s preloads loaded, unless it is asked for again or another prefab loaded it too. */
    private void letGo(ResourceLocation prefab) {
        Set<Preloaded> mine;
        Set<Preloaded> others = new HashSet<>();
        synchronized (this) {
            if (claimed(prefab)) {
                return;
            }
            preloaded.remove(prefab);
            mine = loadedBy.remove(prefab);
            if (mine == null) {
                return;
            }
            loadedBy.values().forEach(others::addAll);
        }
        ESAssets lib = library.get();
        List<Preloaded> going =
                mine.stream().filter(preloaded -> !others.contains(preloaded)).toList();
        letGo.addAll(going);
        onGameThread(() -> {
            // asked again: another prefab's preload may have finished with some of it since
            List<Preloaded> still = new ArrayList<>();
            synchronized (this) {
                Set<Preloaded> wanted = new HashSet<>();
                loadedBy.values().forEach(wanted::addAll);
                for (Preloaded preloaded : going) {
                    if (wanted.contains(preloaded)) {
                        letGo.remove(preloaded);
                    } else {
                        still.add(preloaded);
                    }
                }
            }
            still.forEach(preloaded -> preloaded.release(lib));
        });
    }

    /** Now on this side's game thread, else queued for it. */
    private void onGameThread(Runnable job) {
        if (Thread.currentThread() == gameThread) {
            job.run();
            return;
        }
        lane.submit(new PreloadLanes.Job() {
            @Override
            public void run() {
                job.run();
            }

            @Override
            public void drop() {}
        });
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
            start(List.copyOf(kept));
        }
    }

    void stopped() {
        live = false;
        generation.incrementAndGet();
        session.incrementAndGet();
        spawned.clear();
        preloaded.clear();
        inFlight.clear();
        synchronized (this) {
            claims.clear();
            loadedBy.clear();
        }
        lane.clear();
    }

    /** What was loaded was dropped: what is under way stops, or it would fill the caches with what was just dropped. */
    void reloaded() {
        generation.incrementAndGet();
        spawned.clear();
        preloaded.clear();
        inFlight.clear();
        if (live && !kept.isEmpty()) {
            start(List.copyOf(kept));
        }
    }
}
