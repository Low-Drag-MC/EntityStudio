package com.lowdragmc.entitystudio.core.physics.gen;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A skinned model's vertices and triangles in the bind pose, by bone — what a bone's shapes are fitted to (UE's
 * {@code CalcBoneVertInfos} and {@code FSkinnedBoneTriangleCache}). Positions stay in model space, where the bind pose puts
 * them; a bone's own space is one matrix away. Joints are the skeleton's, matched to each mesh's by name.
 */
final class SkinnedGeometry {

    /** Blocks: positions this close are one point when finding a model's pieces */
    private static final float WELD = 1.0e-4f;

    final Skeleton skeleton;
    /** Model space to each joint's: the mesh's inverse bind where one has it (what skinning uses), else the bind pose's */
    final Matrix4f[] boneFromModel;
    /** {@code [x, y, z, ...]}, model space */
    final float[] positions;
    /** Four skeleton joints a vertex, -1 for none */
    final int[] joints;

    final float[] weights;
    final int[] triangles;
    /** Per vertex, the connected piece it is in: triangles and coincident positions, within one mesh */
    final int[] pieceOf;

    final int pieceCount;

    SkinnedGeometry(Skeleton skeleton, List<Mesh> meshes) {
        this.skeleton = skeleton;
        int jointCount = skeleton.jointCount();
        boneFromModel = new Matrix4f[jointCount];
        FloatArrayList positions = new FloatArrayList();
        IntArrayList joints = new IntArrayList();
        FloatArrayList weights = new FloatArrayList();
        IntArrayList triangles = new IntArrayList();
        List<int[]> meshRanges = new ArrayList<>();
        for (Mesh whole : meshes) {
            if (!whole.isSkinned()) {
                continue;
            }
            Mesh mesh = whole.finest();
            int[] toSkeleton = new int[mesh.skinJointCount()];
            for (int j = 0; j < toSkeleton.length; j++) {
                toSkeleton[j] = skeleton.indexOf(mesh.skinJointName(j));
                if (toSkeleton[j] >= 0 && boneFromModel[toSkeleton[j]] == null) {
                    boneFromModel[toSkeleton[j]] = new Matrix4f(mesh.inverseBind(j));
                }
            }
            int first = positions.size() / 3;
            for (int s = 0; s < mesh.submeshCount(); s++) {
                SubMesh sub = mesh.submesh(s);
                if (!sub.isSkinned()) {
                    continue;
                }
                int base = positions.size() / 3;
                positions.addElements(positions.size(), sub.positions());
                byte[] subJoints = sub.joints();
                float[] subWeights = sub.weights();
                for (int i = 0; i < 4 * sub.vertexCount(); i++) {
                    int local = subJoints[i] & 0xFF;
                    int joint = local < toSkeleton.length ? toSkeleton[local] : -1;
                    joints.add(joint);
                    weights.add(joint >= 0 ? subWeights[i] : 0);
                }
                for (int index : sub.indices()) {
                    triangles.add(base + index);
                }
            }
            meshRanges.add(new int[] {first, positions.size() / 3});
        }
        Matrix4f bind = new Matrix4f(), scratch = new Matrix4f();
        for (int j = 0; j < jointCount; j++) {
            if (boneFromModel[j] == null) {
                boneFromModel[j] = AffineInverse.of(skeleton.bindComponentTransform(j, bind, scratch), new Matrix4f());
            }
        }
        this.positions = positions.toFloatArray();
        this.joints = joints.toIntArray();
        this.weights = weights.toFloatArray();
        this.triangles = triangles.toIntArray();

        int vertexCount = this.positions.length / 3;
        int[] parent = new int[vertexCount];
        for (int i = 0; i < vertexCount; i++) {
            parent[i] = i;
        }
        for (int t = 0; t + 2 < this.triangles.length; t += 3) {
            union(parent, this.triangles[t], this.triangles[t + 1]);
            union(parent, this.triangles[t], this.triangles[t + 2]);
        }
        // a cuboid's faces have their own vertices (their own normals and UVs): its corners are one by position — the
        // same bone's only, or a limb flush against the torso would become one piece with it
        for (int[] range : meshRanges) {
            Long2IntOpenHashMap at = new Long2IntOpenHashMap();
            at.defaultReturnValue(-1);
            for (int i = range[0]; i < range[1]; i++) {
                long key = key(this.positions[3 * i], this.positions[3 * i + 1], this.positions[3 * i + 2]) * 31
                        + dominant(i);
                int other = at.putIfAbsent(key, i);
                if (other >= 0) {
                    union(parent, other, i);
                }
            }
        }
        pieceOf = new int[vertexCount];
        int[] numbering = new int[vertexCount];
        Arrays.fill(numbering, -1);
        int pieces = 0;
        for (int i = 0; i < vertexCount; i++) {
            int root = find(parent, i);
            if (numbering[root] < 0) {
                numbering[root] = pieces++;
            }
            pieceOf[i] = numbering[root];
        }
        pieceCount = pieces;
    }

    private static long key(float x, float y, float z) {
        long qx = Math.round(x / WELD) & 0x1FFFFF,
                qy = Math.round(y / WELD) & 0x1FFFFF,
                qz = Math.round(z / WELD) & 0x1FFFFF;
        return qx << 42 | qy << 21 | qz;
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a), rb = find(parent, b);
        if (ra != rb) {
            parent[Math.max(ra, rb)] = Math.min(ra, rb);
        }
    }

    int vertexCount() {
        return positions.length / 3;
    }

    /** The joint weighing on it most (the first of a tie), -1 for none — UE's dominant bone. */
    int dominant(int vertex) {
        int best = -1;
        float most = 0;
        for (int k = 0; k < 4; k++) {
            float w = weights[4 * vertex + k];
            if (w > most) {
                most = w;
                best = joints[4 * vertex + k];
            }
        }
        return best;
    }

    /** Whether a joint counts for it: as weighty as its heaviest (UE's triangle cache, ties all count), or weighing at all. */
    boolean influencedBy(int vertex, int joint, GeneratorSettings.VertexWeighting weighting) {
        float most = 0;
        if (weighting == GeneratorSettings.VertexWeighting.DOMINANT) {
            for (int k = 0; k < 4; k++) {
                most = Math.max(most, weights[4 * vertex + k]);
            }
        }
        for (int k = 0; k < 4; k++) {
            float w = weights[4 * vertex + k];
            if (joints[4 * vertex + k] == joint && w > 0 && w >= most) {
                return true;
            }
        }
        return false;
    }

    /** The joints a vertex is sized for: its dominant one, or every one weighing on it (UE's CalcBoneVertInfos). */
    void sizedFor(int vertex, GeneratorSettings.VertexWeighting weighting, IntArrayList into) {
        into.clear();
        if (weighting == GeneratorSettings.VertexWeighting.DOMINANT) {
            int joint = dominant(vertex);
            if (joint >= 0) {
                into.add(joint);
            }
            return;
        }
        for (int k = 0; k < 4; k++) {
            int joint = joints[4 * vertex + k];
            if (joint >= 0 && weights[4 * vertex + k] > 0 && !into.contains(joint)) {
                into.add(joint);
            }
        }
    }

    /** A vertex in a joint's space. */
    Vector3f inBone(int vertex, int joint, Vector3f dest) {
        return boneFromModel[joint].transformPosition(
                positions[3 * vertex], positions[3 * vertex + 1], positions[3 * vertex + 2], dest);
    }

    /**
     * Every triangle a vertex of which counts for one of {@code bones}, as points in {@code primary}'s space with triangles
     * indexing them — UE's {@code GetVerticesAndIndicesForBones}.
     */
    Points trianglesOf(BitSet bones, int primary, GeneratorSettings.VertexWeighting weighting) {
        BitSet taken = new BitSet();
        int[] remap = new int[vertexCount()];
        Arrays.fill(remap, -1);
        FloatArrayList points = new FloatArrayList();
        IntArrayList indices = new IntArrayList();
        Vector3f p = new Vector3f();
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            boolean owned = false;
            for (int k = 0; k < 3 && !owned; k++) {
                int vertex = triangles[t + k];
                for (int joint = bones.nextSetBit(0); joint >= 0 && !owned; joint = bones.nextSetBit(joint + 1)) {
                    owned = influencedBy(vertex, joint, weighting);
                }
            }
            if (!owned) {
                continue;
            }
            for (int k = 0; k < 3; k++) {
                int vertex = triangles[t + k];
                if (!taken.get(vertex)) {
                    taken.set(vertex);
                    remap[vertex] = points.size() / 3;
                    inBone(vertex, primary, p);
                    points.add(p.x);
                    points.add(p.y);
                    points.add(p.z);
                }
                indices.add(remap[vertex]);
            }
        }
        return new Points(points.toFloatArray(), indices.toIntArray());
    }

    /** The vertices sized for any of {@code bones} — UE's own and merged-in infos — in {@code primary}'s space. */
    Points verticesOf(BitSet bones, int primary, GeneratorSettings.VertexWeighting weighting) {
        FloatArrayList points = new FloatArrayList();
        IntArrayList owners = new IntArrayList();
        Vector3f p = new Vector3f();
        for (int vertex = 0; vertex < vertexCount(); vertex++) {
            sizedFor(vertex, weighting, owners);
            for (int k = 0; k < owners.size(); k++) {
                if (bones.get(owners.getInt(k))) {
                    inBone(vertex, primary, p);
                    points.add(p.x);
                    points.add(p.y);
                    points.add(p.z);
                    break;
                }
            }
        }
        return new Points(points.toFloatArray(), null);
    }

    /** The points of one piece in a joint's space, with its triangles. */
    Points piece(int piece, int primary) {
        indexPieces();
        int from = pieceVertexStart[piece], to = pieceVertexStart[piece + 1];
        float[] points = new float[3 * (to - from)];
        Vector3f p = new Vector3f();
        for (int k = from; k < to; k++) {
            int vertex = pieceVertices[k];
            pieceSlot[vertex] = k - from;
            inBone(vertex, primary, p);
            points[3 * (k - from)] = p.x;
            points[3 * (k - from) + 1] = p.y;
            points[3 * (k - from) + 2] = p.z;
        }
        int tFrom = pieceTriangleStart[piece], tTo = pieceTriangleStart[piece + 1];
        int[] indices = new int[3 * (tTo - tFrom)];
        for (int k = tFrom; k < tTo; k++) {
            int t = pieceTriangles[k];
            for (int c = 0; c < 3; c++) {
                indices[3 * (k - tFrom) + c] = pieceSlot[triangles[3 * t + c]];
            }
        }
        return new Points(points, indices);
    }

    /** The joint weighing on a piece most, its weights summed over its vertices; -1 for an unskinned one. */
    int pieceOwner(int piece) {
        indexPieces();
        return pieceOwners[piece];
    }

    // by piece: its vertices and triangles grouped together, and its owner — worked out once, not per body per piece
    private int[] pieceVertexStart, pieceVertices, pieceTriangleStart, pieceTriangles, pieceOwners, pieceSlot;

    private void indexPieces() {
        if (pieceOwners != null) {
            return;
        }
        int vertices = vertexCount();
        pieceVertexStart = new int[pieceCount + 1];
        for (int vertex = 0; vertex < vertices; vertex++) {
            pieceVertexStart[pieceOf[vertex] + 1]++;
        }
        for (int i = 0; i < pieceCount; i++) {
            pieceVertexStart[i + 1] += pieceVertexStart[i];
        }
        pieceVertices = new int[vertices];
        int[] fill = Arrays.copyOf(pieceVertexStart, pieceCount);
        for (int vertex = 0; vertex < vertices; vertex++) {
            pieceVertices[fill[pieceOf[vertex]]++] = vertex;
        }

        int count = triangles.length / 3;
        pieceTriangleStart = new int[pieceCount + 1];
        for (int t = 0; t < count; t++) {
            pieceTriangleStart[pieceOf[triangles[3 * t]] + 1]++;
        }
        for (int i = 0; i < pieceCount; i++) {
            pieceTriangleStart[i + 1] += pieceTriangleStart[i];
        }
        pieceTriangles = new int[count];
        fill = Arrays.copyOf(pieceTriangleStart, pieceCount);
        for (int t = 0; t < count; t++) {
            pieceTriangles[fill[pieceOf[triangles[3 * t]]]++] = t;
        }

        pieceOwners = new int[pieceCount];
        float[] total = new float[skeleton.jointCount()];
        for (int piece = 0; piece < pieceCount; piece++) {
            int best = -1;
            for (int k = pieceVertexStart[piece]; k < pieceVertexStart[piece + 1]; k++) {
                int vertex = pieceVertices[k];
                for (int c = 0; c < 4; c++) {
                    int joint = joints[4 * vertex + c];
                    if (joint >= 0) {
                        total[joint] += weights[4 * vertex + c];
                        if (total[joint] > 0
                                && (best < 0
                                        || total[joint] > total[best]
                                        || total[joint] == total[best] && joint < best)) {
                            best = joint;
                        }
                    }
                }
            }
            pieceOwners[piece] = best;
            for (int k = pieceVertexStart[piece]; k < pieceVertexStart[piece + 1]; k++) {
                for (int c = 0; c < 4; c++) {
                    int joint = joints[4 * pieceVertices[k] + c];
                    if (joint >= 0) {
                        total[joint] = 0;
                    }
                }
            }
        }
        pieceSlot = new int[vertices];
    }

    /** Points {@code [x, y, z, ...]} and, when known, triangles indexing them. */
    record Points(float[] points, int[] triangles) {
        int count() {
            return points.length / 3;
        }
    }
}
