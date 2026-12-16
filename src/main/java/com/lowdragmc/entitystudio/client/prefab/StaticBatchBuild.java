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
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;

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
        /**
         * Per part {@link LightSampling#AUTO} lights, whether it is lit per vertex where the tree is drawn: copies
         * scaled otherwise share a merge as long as each part is lit alike.
         */
        final boolean[] perVertex;

        private final int hash;

        Recipe(
                int[] parents,
                float[] trs,
                Mesh[] meshes,
                int[] objects,
                int[] sections,
                StaticBatchKey[] keys,
                boolean[] perVertex) {
            this.parents = parents;
            this.trs = trs;
            this.meshes = meshes;
            this.objects = objects;
            this.sections = sections;
            this.keys = keys;
            this.perVertex = perVertex;
            int h = Arrays.hashCode(parents);
            h = h * 31 + Arrays.hashCode(trs);
            for (Mesh mesh : meshes) {
                h = h * 31 + System.identityHashCode(mesh);
            }
            h = h * 31 + Arrays.hashCode(objects);
            h = h * 31 + Arrays.hashCode(sections);
            h = h * 31 + Arrays.hashCode(keys);
            this.hash = h * 31 + Arrays.hashCode(perVertex);
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Recipe that) || hash != that.hash || meshes.length != that.meshes.length) {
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
                    && Arrays.equals(keys, that.keys)
                    && Arrays.equals(perVertex, that.perVertex);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    /** The blocks, and each block's key by {@link StaticBatchCombine.Block#key}, its light sampling worked out. */
    record Result(List<StaticBatchCombine.Block> blocks, StaticBatchKey[] keys) {}

    final Recipe recipe;
    final CompletableFuture<Result> result;

    /** The trees drawing it now. */
    int users;

    /** When the last of them let go of it, in {@code Util.getMillis()}. */
    long unusedSince;

    StaticBatchBuild(Recipe recipe) {
        this.recipe = recipe;
        this.result = CompletableFuture.supplyAsync(() -> make(recipe), Util.backgroundExecutor());
    }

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
        for (int p = 0; p < recipe.meshes.length; p++) {
            StaticBatchKey key = recipe.keys[p];
            if (key.sampling() == LightSampling.AUTO) {
                key = key.withSampling(recipe.perVertex[p] ? LightSampling.PER_VERTEX : LightSampling.POINT);
            }
            int k = keyIndex.computeIfAbsent(key, unused -> keyIndex.size());
            parts.add(new StaticBatchCombine.Part(
                    recipe.meshes[p].submesh(recipe.sections[p]), toRoot[recipe.objects[p]], k));
        }
        return new Result(StaticBatchCombine.combine(parts), keyIndex.keySet().toArray(new StaticBatchKey[0]));
    }

    // ---- how a part AUTO lights is lit: as MeshDrawing.lightFor decides it drawn alone

    /** Per object, the linear part of its matrix into the root's space, column-major, nine floats; {@link Recipe}'s. */
    static float[] linearToRoot(int[] parents, float[] trs) {
        float[] out = new float[parents.length * 9];
        Matrix3f local = new Matrix3f(), composed = new Matrix3f();
        Quaternionf rotation = new Quaternionf();
        for (int i = 0; i < parents.length; i++) {
            int parent = parents[i], to = i * 9;
            if (parent < 0) {
                out[to] = out[to + 4] = out[to + 8] = 1f;
                continue;
            }
            int at = i * 10, from = parent * 9;
            rotation.set(trs[at + 3], trs[at + 4], trs[at + 5], trs[at + 6]);
            local.rotation(rotation).scale(trs[at + 7], trs[at + 8], trs[at + 9]);
            composed.set(
                            out[from],
                            out[from + 1],
                            out[from + 2],
                            out[from + 3],
                            out[from + 4],
                            out[from + 5],
                            out[from + 6],
                            out[from + 7],
                            out[from + 8])
                    .mul(local);
            out[to] = composed.m00;
            out[to + 1] = composed.m01;
            out[to + 2] = composed.m02;
            out[to + 3] = composed.m10;
            out[to + 4] = composed.m11;
            out[to + 5] = composed.m12;
            out[to + 6] = composed.m20;
            out[to + 7] = composed.m21;
            out[to + 8] = composed.m22;
        }
        return out;
    }

    /** {@code Hᵀ H} of the linear part of {@code host}: g00, g01, g02, g11, g12, g22. */
    static void gram(Matrix4fc host, float[] out) {
        float ax = host.m00(), ay = host.m01(), az = host.m02();
        float bx = host.m10(), by = host.m11(), bz = host.m12();
        float cx = host.m20(), cy = host.m21(), cz = host.m22();
        out[0] = ax * ax + ay * ay + az * az;
        out[1] = ax * bx + ay * by + az * bz;
        out[2] = ax * cx + ay * cy + az * cz;
        out[3] = bx * bx + by * by + bz * bz;
        out[4] = bx * cx + by * cy + bz * cz;
        out[5] = cx * cx + cy * cy + cz * cz;
    }

    /**
     * Whether a part AUTO lights is lit per vertex drawn under a host whose {@link #gram} is {@code g}: its longest
     * side, three axes from {@code at} in {@code columns}, each its object's axis in the root's space times its mesh's
     * size along it.
     */
    static boolean perVertexUnder(float[] columns, int at, float[] g) {
        float longest = 0f;
        for (int j = 0; j < 3; j++) {
            float x = columns[at + j * 3], y = columns[at + j * 3 + 1], z = columns[at + j * 3 + 2];
            float length = x * (g[0] * x + g[1] * y + g[2] * z)
                    + y * (g[1] * x + g[3] * y + g[4] * z)
                    + z * (g[2] * x + g[4] * y + g[5] * z);
            longest = Math.max(longest, length);
        }
        return LightSampling.AUTO.perVertex((float) Math.sqrt(longest));
    }
}
