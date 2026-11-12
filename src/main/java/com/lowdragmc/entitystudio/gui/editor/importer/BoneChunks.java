package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.joml.Matrix4f;

/**
 * <b>A skinned mesh weighting more joints than one draw can carry, split into pieces that each can</b> — UE's bone
 * chunks (a skeletal mesh section split at {@code MaxBonesPerChunk} for the GPU skin cache). A vertex names its joints in a
 * byte, so a mesh's joint table holds {@value #MAX} at most; the skeleton itself has no such bound. Triangles are taken in
 * the file's order into a piece until the next would bring in a joint too many — an export orders a body part by part,
 * so a body weighting 276 joints comes out as two pieces. Each piece is a mesh of its own: its table the joints its
 * vertices weight, its vertices — and their morph deltas — the ones its triangles use.
 */
final class BoneChunks {

    static final int MAX = 256;

    private BoneChunks() {}

    /**
     * @param rawJoints each submesh's joints as the file numbers them (four a vertex, indices into {@code table}) — the
     *                  submesh's own bytes cannot hold them
     */
    static List<Mesh> split(
            String name,
            String[] table,
            Matrix4f[] inverseBind,
            List<SubMesh> submeshes,
            Function<SubMesh, int[]> rawJoints,
            int max) {
        List<Chunk> chunks = new ArrayList<>();
        Chunk current = new Chunk(submeshes.size());
        int[] triangleJoints = new int[12];
        for (int s = 0; s < submeshes.size(); s++) {
            SubMesh submesh = submeshes.get(s);
            int[] joints = rawJoints.apply(submesh);
            float[] weights = submesh.weights();
            int[] indices = submesh.indices();
            for (int t = 0; t < indices.length; t += 3) {
                int count = 0;
                for (int corner = 0; corner < 3; corner++) {
                    int vertex = indices[t + corner];
                    for (int c = 0; c < 4; c++) {
                        if (weights[vertex * 4 + c] > 0f) {
                            triangleJoints[count++] = joints[vertex * 4 + c];
                        }
                    }
                }
                if (!current.canTake(triangleJoints, count, max)) {
                    chunks.add(current);
                    current = new Chunk(submeshes.size());
                }
                current.take(s, t, triangleJoints, count);
            }
        }
        chunks.add(current);

        List<Mesh> meshes = new ArrayList<>();
        for (int k = 0; k < chunks.size(); k++) {
            Chunk chunk = chunks.get(k);
            String[] localTable = new String[chunk.joints.size()];
            Matrix4f[] localInverse = new Matrix4f[chunk.joints.size()];
            chunk.joints.forEach((skin, local) -> {
                localTable[local] = table[skin];
                localInverse[local] = new Matrix4f(inverseBind[skin]);
            });
            List<SubMesh> pieces = new ArrayList<>();
            for (int s = 0; s < submeshes.size(); s++) {
                if (!chunk.triangles[s].isEmpty()) {
                    pieces.add(piece(submeshes.get(s), rawJoints.apply(submeshes.get(s)), chunk, chunk.triangles[s]));
                }
            }
            meshes.add(new Mesh(
                    chunks.size() == 1 ? name : name + "_" + (k + 1),
                    localTable,
                    localInverse,
                    pieces.toArray(SubMesh[]::new)));
        }
        return meshes;
    }

    /** The triangles a piece takes from one submesh, as a submesh: their vertices, renumbered, and the joints too. */
    private static SubMesh piece(SubMesh from, int[] rawJoints, Chunk chunk, List<Integer> triangles) {
        int[] fromIndices = from.indices();
        Map<Integer, Integer> vertexOf = new LinkedHashMap<>();
        int[] indices = new int[triangles.size() * 3];
        int at = 0;
        for (int t : triangles) {
            for (int corner = 0; corner < 3; corner++) {
                indices[at++] = vertexOf.computeIfAbsent(fromIndices[t + corner], old -> vertexOf.size());
            }
        }
        int n = vertexOf.size();
        float[] positions = new float[n * 3],
                normals = new float[n * 3],
                uv0 = new float[n * 2],
                weights = new float[n * 4];
        byte[] colors = from.colors() == null ? null : new byte[n * 4];
        byte[] joints = new byte[n * 4];
        for (var entry : vertexOf.entrySet()) {
            int old = entry.getKey(), now = entry.getValue();
            System.arraycopy(from.positions(), old * 3, positions, now * 3, 3);
            System.arraycopy(from.normals(), old * 3, normals, now * 3, 3);
            System.arraycopy(from.uv0(), old * 2, uv0, now * 2, 2);
            System.arraycopy(from.weights(), old * 4, weights, now * 4, 4);
            if (colors != null) {
                System.arraycopy(from.colors(), old * 4, colors, now * 4, 4);
            }
            for (int c = 0; c < 4; c++) {
                // a joint with no weight takes nothing from the table; the first entry stands in for it
                Integer local = weights[now * 4 + c] > 0f ? chunk.joints.get(rawJoints[old * 4 + c]) : null;
                joints[now * 4 + c] = (byte) (local == null ? 0 : local);
            }
        }
        MorphTarget[] targets = from.morphTargets();
        List<MorphTarget> kept = new ArrayList<>();
        for (MorphTarget target : targets) {
            MorphTarget sliced = slice(target, vertexOf);
            if (sliced != null) {
                kept.add(sliced);
            }
        }
        return new SubMesh(
                from.materialSlot(),
                positions,
                normals,
                uv0,
                colors,
                joints,
                weights,
                indices,
                kept.toArray(MorphTarget[]::new));
    }

    /** A morph target's deltas on the vertices a piece kept, renumbered and ascending; null when it moves none of them. */
    private static MorphTarget slice(MorphTarget target, Map<Integer, Integer> vertexOf) {
        int[] vertices = target.vertices();
        long[] kept = new long[vertices.length];
        int count = 0;
        for (int i = 0; i < vertices.length; i++) {
            Integer now = vertexOf.get(vertices[i]);
            if (now != null) {
                kept[count++] = (long) now << 32 | i;
            }
        }
        if (count == 0) {
            return null;
        }
        Arrays.sort(kept, 0, count);
        int[] newVertices = new int[count];
        float[] positions = new float[count * 3];
        float[] normals = target.normalDeltas() == null ? null : new float[count * 3];
        for (int k = 0; k < count; k++) {
            int i = (int) kept[k];
            newVertices[k] = (int) (kept[k] >>> 32);
            System.arraycopy(target.positionDeltas(), i * 3, positions, k * 3, 3);
            if (normals != null) {
                System.arraycopy(target.normalDeltas(), i * 3, normals, k * 3, 3);
            }
        }
        return new MorphTarget(target.name(), newVertices, positions, normals);
    }

    /** One piece being filled: its joints (skin index to its own) and, per submesh, the triangles it took. */
    private static final class Chunk {
        final Map<Integer, Integer> joints = new LinkedHashMap<>();
        final List<Integer>[] triangles;

        @SuppressWarnings("unchecked")
        Chunk(int submeshes) {
            triangles = new List[submeshes];
            for (int s = 0; s < submeshes; s++) {
                triangles[s] = new ArrayList<>();
            }
        }

        boolean canTake(int[] joints, int count, int max) {
            int added = 0;
            for (int i = 0; i < count; i++) {
                if (!this.joints.containsKey(joints[i]) && !seenBefore(joints, i)) {
                    added++;
                }
            }
            return this.joints.size() + added <= max;
        }

        void take(int submesh, int triangle, int[] joints, int count) {
            for (int i = 0; i < count; i++) {
                this.joints.putIfAbsent(joints[i], this.joints.size());
            }
            triangles[submesh].add(triangle);
        }

        private static boolean seenBefore(int[] joints, int i) {
            for (int k = 0; k < i; k++) {
                if (joints[k] == joints[i]) {
                    return true;
                }
            }
            return false;
        }
    }
}
