package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jetbrains.annotations.Nullable;

/**
 * Where a renderer's cloth build comes from (doc 72 §4.10): one per cloth as it is now, on one mesh and one rig, shared
 * by every renderer wearing it — and with it the GPU's copy of its render mapping, which is kept per build — and made
 * off the thread that asks, so a crowd putting on the same cape costs one build and the frame none.
 *
 * <p>Asking returns at once. Until the build is done the cloth's part is drawn as skinned, as UE draws a cloth whose
 * simulation has not caught up; then the cloth starts from rest. What is built is a copy of the cloth taken when it was
 * asked for, so painting it while a build runs is safe; painted, it is a new cloth to ask for
 * ({@link ClothAsset#changed()}).
 *
 * <p>Kept: the last {@link #KEPT} asked for, and nothing past an asset reload, which makes every asset anew. A renderer
 * keeps the build it has whatever is let go here.
 */
public final class ClothBuilds {

    /** Builds kept for sharing; a renderer holds on to its own */
    static final int KEPT = 32;

    /** How long {@link #awaitIdle} waits at most */
    private static final long AWAIT_MILLIS = 30_000;

    private ClothBuilds() {}

    /** A build on its way, or done: its result, or why there is none. */
    public static final class Pending {
        private volatile boolean done;

        @Nullable
        private volatile ClothBuild build;

        @Nullable
        private volatile String refusal;

        /** {@link #clear}ed while it was being made: its result was let go, and a renderer still wanting it asks again */
        private volatile boolean dropped;

        /** Whether it is done; once true, {@link #build()} or {@link #refusal()} says how, unless it was {@link #dropped()}. */
        public boolean done() {
            return done;
        }

        /** Whether it finished after everything kept was let go ({@link #clear}): nothing was kept of it, to ask again. */
        public boolean dropped() {
            return dropped;
        }

        @Nullable
        public ClothBuild build() {
            return build;
        }

        /** Why this cloth cannot go on this mesh, once done without a build. */
        @Nullable
        public String refusal() {
            return refusal;
        }
    }

    /** A cloth as it is now, on a mesh and a rig: compared by identity, the cloth's changes counted. */
    private static final class Key {
        final ClothAsset asset;
        final int version;
        final Mesh mesh;

        @Nullable
        final Skeleton skeleton;

        Key(ClothAsset asset, Mesh mesh, @Nullable Skeleton skeleton) {
            this.asset = asset;
            this.version = asset.version();
            this.mesh = mesh;
            this.skeleton = skeleton;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k
                    && k.asset == asset
                    && k.version == version
                    && k.mesh == mesh
                    && k.skeleton == skeleton;
        }

        @Override
        public int hashCode() {
            return ((System.identityHashCode(asset) * 31 + version) * 31 + System.identityHashCode(mesh)) * 31
                    + System.identityHashCode(skeleton);
        }
    }

    private static final Map<Key, Pending> KEPT_BUILDS = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Pending> eldest) {
            return size() > KEPT;
        }
    };

    private static int keptFor = Integer.MIN_VALUE;
    /** Counts {@link #clear}s: a build started before the last one is let go when it finishes */
    private static int clears;

    private static int running;

    @Nullable
    private static ExecutorService builder;

    /**
     * The build for this cloth on this mesh and rig: the one already made or on its way, else a new one started.
     *
     * @param skeleton the rig the mesh is posed by, for the cloth's reference bone; null when there is none
     */
    public static synchronized Pending request(ClothAsset asset, Mesh mesh, @Nullable Skeleton skeleton) {
        int generation = ESAssets.reloadGeneration();
        if (generation != keptFor) {
            KEPT_BUILDS.clear();
            keptFor = generation;
        }
        Key key = new Key(asset, mesh, skeleton);
        Pending pending = KEPT_BUILDS.get(key);
        if (pending == null) {
            pending = new Pending();
            KEPT_BUILDS.put(key, pending);
            start(pending, asset.copy(), mesh, skeleton, clears);
        }
        return pending;
    }

    /**
     * Lets go of every build kept for sharing — and with them the cloths, meshes and rigs they were made for, and their
     * meshes' copies on the GPU — when those go away: leaving a world, a mesh imported over. A build on its way is let
     * go of too as it finishes, so nothing of the old ones lands after. A renderer keeps the build it runs on.
     */
    public static synchronized void clear() {
        KEPT_BUILDS.clear();
        clears++;
    }

    /** How many builds are kept for sharing now (for a test). */
    public static synchronized int keptCount() {
        return KEPT_BUILDS.size();
    }

    /**
     * Blocks until every build asked for so far is done: what a loading screen, or a test stepping frames by hand,
     * waits on. Gives up after half a minute.
     */
    public static void awaitIdle() {
        long until = System.currentTimeMillis() + AWAIT_MILLIS;
        synchronized (ClothBuilds.class) {
            while (running > 0) {
                long left = until - System.currentTimeMillis();
                if (left <= 0) {
                    return;
                }
                try {
                    ClothBuilds.class.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private static void start(
            Pending pending, ClothAsset cloth, Mesh mesh, @Nullable Skeleton skeleton, int startedAfter) {
        running++;
        if (builder == null) {
            builder = Executors.newSingleThreadExecutor(task -> {
                Thread thread = new Thread(task, "ES Cloth Build");
                thread.setDaemon(true);
                thread.setPriority(Thread.NORM_PRIORITY - 1);
                return thread;
            });
        }
        builder.execute(() -> {
            try {
                String refused = refusal(cloth, mesh);
                if (refused == null) {
                    pending.build = ClothBuild.of(cloth, mesh, skeleton);
                } else {
                    pending.refusal = refused;
                }
            } catch (RuntimeException e) {
                pending.refusal = "it could not be built: " + e.getMessage();
                if (!(e instanceof IllegalArgumentException)) {
                    EntityStudio.LOGGER.error("[es] building a cloth failed", e);
                }
            } finally {
                synchronized (ClothBuilds.class) {
                    if (startedAfter != clears) {
                        pending.build = null;
                        pending.refusal = null;
                        pending.dropped = true;
                    }
                    pending.done = true;
                    running--;
                    ClothBuilds.class.notifyAll();
                }
            }
        });
    }

    /**
     * Why this cloth cannot go on this mesh, or null: painted on it before it changed, or covering or simulated on a part
     * weighted to no bone.
     */
    @Nullable
    static String refusal(ClothAsset cloth, Mesh mesh) {
        if (cloth.isStale(mesh)) {
            return "the mesh has changed since the cloth was painted";
        }
        if (!mesh.submesh(cloth.renderSubmesh).isSkinned()) {
            return "the part of the mesh it covers is weighted to no bone";
        }
        if (!mesh.submesh(cloth.simSubmeshIndex()).isSkinned()) {
            return "the part of the mesh it is simulated on is weighted to no bone";
        }
        return null;
    }
}
