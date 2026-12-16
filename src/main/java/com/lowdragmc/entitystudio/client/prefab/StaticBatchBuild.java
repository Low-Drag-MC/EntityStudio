package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.prefab.LightSampling;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * One merge of a tree's static parts (doc 86), shared by every tree whose parts are the same and stand the same way in
 * it: copies of one prefab in a level draw the same blocks, each from its own root. Made on a background thread from
 * what was read of the tree ({@link Recipe}), which touches nothing of the game; let go of by {@link StaticBatches} a
 * while after no tree uses it.
 */
final class StaticBatchBuild {

    /**
     * What a merge is made from, read off a tree on the render thread: its objects down to every part, each with its
     * parent and its position, rotation and scale, and the parts. Equal for two trees that merge alike; meshes and
     * materials by identity.
     */
    static final class Recipe {
        /** Per object, its parent's index; -1 for the root, which comes first. A parent comes before its children. */
        final int[] parents;
        /** Per object, position, rotation and scale, ten floats; the root's are left at zero, its place is the draw's. */
        final float[] trs;

        final Mesh[] meshes;
        final int[] objects;
        final int[] sections;
        /** Per part, how it is drawn, its light sampling as its renderer has it. */
        final StaticBatchKey[] keys;
        /** The tree's scale where it is drawn, what a part lit by {@link LightSampling#AUTO} is measured at. */
        final float hostScale;

        private final int hash;

        Recipe(
                int[] parents,
                float[] trs,
                Mesh[] meshes,
                int[] objects,
                int[] sections,
                StaticBatchKey[] keys,
                float hostScale) {
            this.parents = parents;
            this.trs = trs;
            this.meshes = meshes;
            this.objects = objects;
            this.sections = sections;
            this.keys = keys;
            this.hostScale = hostScale;
            int h = Arrays.hashCode(parents);
            h = h * 31 + Arrays.hashCode(trs);
            for (Mesh mesh : meshes) {
                h = h * 31 + System.identityHashCode(mesh);
            }
            h = h * 31 + Arrays.hashCode(objects);
            h = h * 31 + Arrays.hashCode(sections);
            h = h * 31 + Arrays.hashCode(keys);
            this.hash = h * 31 + Float.hashCode(hostScale);
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Recipe that)
                    || hash != that.hash
                    || Float.compare(hostScale, that.hostScale) != 0
                    || meshes.length != that.meshes.length) {
                return false;
            }
            for (int i = 0; i < meshes.length; i++) {
                if (meshes[i] != that.meshes[i]) {
                    return false;
                }
            }
            return Arrays.equals(parents, that.parents)
                    && Arrays.equals(trs, that.trs)
                    && Arrays.equals(objects, that.objects)
                    && Arrays.equals(sections, that.sections)
                    && Arrays.equals(keys, that.keys);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    /**
     * The blocks, and each block's key by {@link StaticBatchCombine.Block#key}, its light sampling worked out.
     *
     * @param perVertexShortest of the parts {@link LightSampling#AUTO} lights per vertex, the shortest longest side at
     *                          a host scale of 1; infinite for none
     * @param pointLongest      of those it lights at one place, the longest; 0 for none
     */
    record Result(
            List<StaticBatchCombine.Block> blocks, StaticBatchKey[] keys, float perVertexShortest, float pointLongest) {

        /** Whether at {@code hostScale} every part is lit the way it is here: no merge again for a tree scaled so. */
        boolean lightsAlikeAt(float hostScale) {
            return (perVertexShortest == Float.POSITIVE_INFINITY
                            || LightSampling.AUTO.perVertex(perVertexShortest * hostScale))
                    && !LightSampling.AUTO.perVertex(pointLongest * hostScale);
        }
    }

    final Recipe recipe;
    final CompletableFuture<Result> result;

    /** The trees drawing it now. */
    int users;

    /** The frame the last of them let go of it. */
    int unusedSince;

    StaticBatchBuild(Recipe recipe) {
        this.recipe = recipe;
        this.result = CompletableFuture.supplyAsync(() -> make(recipe), Util.backgroundExecutor());
    }

    /** What it made, when it has and did not fail. */
    @Nullable
    Result made() {
        return result.isDone() && !result.isCompletedExceptionally() ? result.join() : null;
    }

    /** Video memory its blocks hold now: those drawn so far. */
    long gpuBytes() {
        Result made = made();
        long bytes = 0;
        if (made != null) {
            for (StaticBatchCombine.Block block : made.blocks()) {
                MeshRenderData data = MeshRenderCache.peek(block.mesh());
                bytes += data == null ? 0 : data.gpuBytes();
            }
        }
        return bytes;
    }

    /** Deletes its blocks' buffers: nothing draws them any more. Render thread, between frames. */
    void dispose() {
        Result made = made();
        if (made != null) {
            for (StaticBatchCombine.Block block : made.blocks()) {
                StaticBatches.free(block.mesh());
            }
        }
    }

    static Result make(Recipe recipe) {
        int objectCount = recipe.parents.length;
        Matrix4f[] toRoot = new Matrix4f[objectCount];
        float[] t = recipe.trs;
        for (int i = 0; i < objectCount; i++) {
            int parent = recipe.parents[i];
            if (parent < 0) {
                toRoot[i] = new Matrix4f();
                continue;
            }
            int at = i * 10;
            // as ESTransform.localMatrix, then onto the parent as localToWorld composes it
            Matrix4f local = new Matrix4f()
                    .translationRotateScale(
                            t[at], t[at + 1], t[at + 2], t[at + 3], t[at + 4], t[at + 5], t[at + 6], t[at + 7],
                            t[at + 8], t[at + 9]);
            toRoot[i] = new Matrix4f(toRoot[parent]).mul(local);
        }
        Map<StaticBatchKey, Integer> keyIndex = new LinkedHashMap<>();
        List<StaticBatchCombine.Part> parts = new ArrayList<>(recipe.meshes.length);
        Vector3f scale = new Vector3f();
        float perVertexShortest = Float.POSITIVE_INFINITY, pointLongest = 0f;
        for (int p = 0; p < recipe.meshes.length; p++) {
            Mesh mesh = recipe.meshes[p];
            Matrix4f matrix = toRoot[recipe.objects[p]];
            StaticBatchKey key = recipe.keys[p];
            if (key.sampling() == LightSampling.AUTO) {
                // as MeshDrawing.lightFor decides it for the part drawn alone: its own box at its scale where it is
                // drawn
                float[] box = mesh.bounds();
                matrix.getScale(scale);
                float longest = Math.max(
                        (box[3] - box[0]) * scale.x,
                        Math.max((box[4] - box[1]) * scale.y, (box[5] - box[2]) * scale.z));
                // decided as Result.lightsAlikeAt asks again, so the scale it was made at always agrees
                boolean perVertex = LightSampling.AUTO.perVertex(longest * recipe.hostScale);
                if (perVertex) {
                    perVertexShortest = Math.min(perVertexShortest, longest);
                } else {
                    pointLongest = Math.max(pointLongest, longest);
                }
                key = key.withSampling(perVertex ? LightSampling.PER_VERTEX : LightSampling.POINT);
            }
            int k = keyIndex.computeIfAbsent(key, unused -> keyIndex.size());
            parts.add(new StaticBatchCombine.Part(mesh.submesh(recipe.sections[p]), matrix, k));
        }
        return new Result(
                StaticBatchCombine.combine(parts),
                keyIndex.keySet().toArray(new StaticBatchKey[0]),
                perVertexShortest,
                pointLongest);
    }
}
