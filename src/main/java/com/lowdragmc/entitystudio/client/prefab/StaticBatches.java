package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.render.iris.IrisMeshCache;
import com.lowdragmc.entitystudio.client.render.iris.PackFaceSplit;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.Util;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;

/**
 * Static batching (doc 86): in the level, the mesh renderers marked Static Batching are drawn merged, a few draws for
 * thousands of parts. One {@link StaticBatchSet} per tree drawn in the level, made the first time it is; one
 * {@link StaticBatchBuild} per distinct merge, shared by the trees it fits.
 *
 * <p>Only the level's own passes, the shadow pass of a shader pack's among them: not an editor's view, the hands' pass
 * or a body drawn into a screen ({@link #appliesTo}). Off with {@link ESClientConfig#staticBatching}, which draws every
 * part on its own again at once.
 *
 * <p>A tree destroyed, or not drawn for {@link #UNUSED_MILLIS}, is let go of: one only turned away from keeps its
 * batch, which costs nothing undrawn. A merge no tree has used for {@link #KEEP_MILLIS} is deleted: a tree reloaded,
 * or one more copy placed, finds it still there. Leaving the world lets go of all of it ({@link #clear}). Render
 * thread.
 */
public final class StaticBatches {

    static final long UNUSED_MILLIS = 60_000;
    static final long KEEP_MILLIS = 30_000;
    private static final int SWEEP_FRAMES = 60;

    private static final Map<PrefabInstance, StaticBatchSet> SETS = new IdentityHashMap<>();
    private static final Map<StaticBatchBuild.Recipe, StaticBatchBuild> BUILDS = new HashMap<>();
    /** Meshes drawn with this frame and not again: deleted once the frame is over. */
    private static final List<Mesh> RETIRED = new ArrayList<>();

    private static int maskVersion;
    private static int sweptInFrame;
    private static int countedFrame = Integer.MIN_VALUE;
    private static int drawnThisFrame, drawnLastFrame;

    private StaticBatches() {}

    /** Whether parts are drawn merged in this draw: one of the level's passes. */
    static boolean appliesTo(PrefabRenderContext context) {
        return context.cull() != null
                && context.allowInstancing()
                && context.hiddenInEditor() == null
                && context.pass() != PerspectivePass.FIRST_PERSON_LAYER
                && ESClientConfig.staticBatching()
                && !MeshDrawing.intoScreen();
    }

    /**
     * Draws the blocks of {@code root}'s tree when it is drawn in a level pass, before the walk, which passes by what
     * they draw. Nothing for any other object.
     */
    static void draw(ESObject root, PrefabRenderContext context) {
        PrefabInstance tree = root.tree();
        if (root.parent() != null || tree == null || tree.root() != root || tree.isEditor() || !appliesTo(context)) {
            return;
        }
        int now = ESFrameDriver.drawnFrame();
        StaticBatchSet set = SETS.get(tree);
        if (set == null) {
            if (tree.isDestroyed()) {
                return;
            }
            set = new StaticBatchSet(tree, now);
            SETS.put(tree, set);
        }
        set.usedInFrame = now;
        if (set.prepare(context, now)) {
            set.draw(context, now);
        }
    }

    /** Where the culling found a tree this frame ({@code RenderBounds}): what its blocks are culled by. */
    static void placed(PrefabInstance tree, Matrix4fc toWorld, double ox, double oy, double oz) {
        // in any state: a batch put live later this frame culls its blocks by it from the first
        StaticBatchSet set = SETS.get(tree);
        if (set != null) {
            set.placed(toWorld, ox, oy, oz, ESFrameDriver.drawnFrame());
        }
    }

    /** The merge for a recipe: one made or being made for a tree like it, or a new one. */
    static StaticBatchBuild buildFor(StaticBatchBuild.Recipe recipe) {
        return BUILDS.computeIfAbsent(recipe, StaticBatchBuild::new);
    }

    /** Moves whenever which sections any renderer's batch draws changes: what a still tree's list is written against. */
    static int maskVersion() {
        return maskVersion;
    }

    static void masksChanged() {
        maskVersion++;
    }

    /** A mesh a block stops drawing with: its buffers go once nothing this frame can still draw from them. */
    static void retire(Mesh mesh) {
        RETIRED.add(mesh);
    }

    /** Deletes what was made on the GPU for a merged mesh: its buffers, and under a shader pack its stream and cuts. */
    static void free(Mesh mesh) {
        MeshRenderCache.release(mesh);
        IrisMeshCache.release(mesh);
        PackFaceSplit.release(mesh);
    }

    static void countDrawn() {
        int frame = ESFrameDriver.drawnFrame();
        if (frame != countedFrame) {
            drawnLastFrame = countedFrame == frame - 1 ? drawnThisFrame : 0;
            drawnThisFrame = 0;
            countedFrame = frame;
        }
        drawnThisFrame++;
    }

    /** At the end of every frame drawn ({@code ESFrameDriver}). */
    public static void endFrame() {
        for (Mesh mesh : RETIRED) {
            free(mesh);
        }
        RETIRED.clear();
        int now = ESFrameDriver.drawnFrame();
        if (!ESClientConfig.staticBatching() && !SETS.isEmpty()) {
            for (StaticBatchSet set : SETS.values()) {
                set.release();
            }
            SETS.clear();
        }
        if (now - sweptInFrame >= SWEEP_FRAMES) {
            int since = sweptInFrame;
            sweptInFrame = now;
            long millis = Util.getMillis();
            SETS.entrySet().removeIf(entry -> {
                StaticBatchSet set = entry.getValue();
                if (set.usedInFrame - since > 0) {
                    set.seenAt = millis;
                }
                if (entry.getKey().isDestroyed() || millis - set.seenAt > UNUSED_MILLIS) {
                    set.release();
                    return true;
                }
                return false;
            });
            BUILDS.values().removeIf(build -> {
                if (build.users <= 0 && millis - build.unusedSince > KEEP_MILLIS) {
                    build.dispose();
                    return true;
                }
                return false;
            });
        }
    }

    /** Lets go of every batch and merge: leaving the world, or a re-import ({@code ESRenderCaches}). */
    public static void clear() {
        for (StaticBatchSet set : SETS.values()) {
            set.release();
        }
        SETS.clear();
        for (StaticBatchBuild build : BUILDS.values()) {
            build.dispose();
        }
        BUILDS.clear();
        for (Mesh mesh : RETIRED) {
            free(mesh);
        }
        RETIRED.clear();
        maskVersion++;
    }

    // ---- what a scenario or a memory report reads

    /** Video memory the merged meshes hold: the merges', and the trees' own ones without their hidden parts. */
    public static long gpuBytes() {
        long bytes = 0;
        for (StaticBatchBuild build : BUILDS.values()) {
            bytes += build.gpuBytes();
        }
        for (StaticBatchSet set : SETS.values()) {
            bytes += set.ownGpuBytes();
        }
        return bytes;
    }

    /** Blocks drawn the frame before this one, every pass counted. */
    public static int drawnLastFrame() {
        int frame = ESFrameDriver.drawnFrame();
        return countedFrame == frame ? drawnLastFrame : countedFrame == frame - 1 ? drawnThisFrame : 0;
    }

    /** Merges kept, in use or waiting to be deleted. */
    public static int builds() {
        return BUILDS.size();
    }

    /**
     * A tree's batch as it stands, or null when it has none (never drawn in the level since it was last let go of).
     *
     * @param state      {@code SETTLING}, {@code EMPTY}, {@code BUILDING}, {@code LIVE} or {@code FAILED}
     * @param parts      the static parts read, a section of a renderer each
     * @param merged     those a block draws now
     * @param dropped    those that were merged and are drawn by their renderers again
     * @param blocks     the blocks
     * @param drawn      the blocks with anything to draw
     * @param ownMeshes  the blocks drawn with a mesh of the tree's own, its hidden parts left out
     * @param sharedWith the trees drawing the same merge, this one among them
     */
    public record Stats(
            String state, int parts, int merged, int dropped, int blocks, int drawn, int ownMeshes, int sharedWith) {}

    @Nullable
    public static Stats stats(PrefabInstance tree) {
        StaticBatchSet set = SETS.get(tree);
        return set == null ? null : set.stats();
    }

    /** The meshes of a tree's blocks, in block order; empty with none. Two trees sharing a merge list the same ones. */
    public static List<Mesh> blockMeshes(PrefabInstance tree) {
        StaticBatchSet set = SETS.get(tree);
        return set == null ? List.of() : set.blockMeshes();
    }
}
