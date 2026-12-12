package com.lowdragmc.entitystudio.core.mesh;

import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Cuts a mesh's triangles until no edge is longer than asked, for a shader pack that bends its shadow map per vertex
 * (doc 37 §9).
 *
 * <p>Longest-edge bisection, each edge cut at its middle, the middle shared by the triangles on both sides. An edge
 * longer than asked is cut on both sides sooner or later at the same vertex, and so are its halves, so no vertex is
 * left standing on another triangle's edge to open a crack. Triangles keep their winding; new vertices are appended, so
 * every original vertex keeps its index. A new vertex takes the mean of its edge's ends: position, normal
 * (renormalized), UV, colour, skin weights (the four heaviest of both ends) and every morph target's deltas.
 */
public final class MeshEdgeSplit {

    private MeshEdgeSplit() {}

    /**
     * {@code mesh} with no edge longer than {@code maxEdge}, in its own units.
     *
     * @param maxTriangles the most triangles the result may have
     * @return {@code mesh} itself when no edge is longer; null when the result would have more than {@code maxTriangles}
     */
    @Nullable
    public static Mesh split(Mesh mesh, float maxEdge, long maxTriangles) {
        if (!(maxEdge > 0f) || !Float.isFinite(maxEdge)) {
            return mesh;
        }
        // refused before any cutting when it surely cannot fit, so a hopeless request costs a pass over the triangles
        if (leastTriangles(mesh, maxEdge) > maxTriangles) {
            return null;
        }
        float maxEdgeSq = maxEdge * maxEdge;
        SubMesh[] out = new SubMesh[mesh.submeshCount()];
        long budget = maxTriangles - triangleCount(mesh);
        boolean changed = false;
        for (int s = 0; s < out.length; s++) {
            SubMesh submesh = mesh.submesh(s);
            int before = submesh.indices().length / 3;
            SubMesh cut = split(submesh, maxEdgeSq, budget);
            if (cut == null) {
                return null;
            }
            budget -= cut.indices().length / 3 - before;
            out[s] = cut;
            changed |= cut != submesh;
        }
        if (!changed) {
            return mesh;
        }
        String[] joints = new String[mesh.skinJointCount()];
        Matrix4f[] inverseBind = new Matrix4f[joints.length];
        for (int j = 0; j < joints.length; j++) {
            joints[j] = mesh.skinJointName(j);
            inverseBind[j] = mesh.inverseBind(j);
        }
        return new Mesh(mesh.name(), joints, inverseBind, out);
    }

    public static float longestEdge(Mesh mesh) {
        float longestSq = 0f;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            float[] p = submesh.positions();
            int[] indices = submesh.indices();
            for (int i = 0; i < indices.length; i += 3) {
                int a = indices[i], b = indices[i + 1], c = indices[i + 2];
                longestSq = Math.max(
                        longestSq, Math.max(lengthSq(p, a, b), Math.max(lengthSq(p, b, c), lengthSq(p, c, a))));
            }
        }
        return (float) Math.sqrt(longestSq);
    }

    public static int triangleCount(Mesh mesh) {
        int triangles = 0;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            triangles += mesh.submesh(s).indices().length / 3;
        }
        return triangles;
    }

    /**
     * No fewer triangles than {@link #split} would make: each triangle's area over that of the largest triangle with no
     * edge longer than {@code maxEdge}, the equilateral one.
     */
    static long leastTriangles(Mesh mesh, float maxEdge) {
        double piece = Math.sqrt(3.0) / 4.0 * maxEdge * maxEdge;
        long least = 0;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            float[] p = mesh.submesh(s).positions();
            int[] indices = mesh.submesh(s).indices();
            for (int i = 0; i < indices.length; i += 3) {
                double area = area(p, indices[i], indices[i + 1], indices[i + 2]);
                least += area > piece && area < Double.POSITIVE_INFINITY ? (long) Math.ceil(area / piece) : 1;
            }
        }
        return least;
    }

    private static double area(float[] p, int a, int b, int c) {
        double ux = p[b * 3] - p[a * 3], uy = p[b * 3 + 1] - p[a * 3 + 1], uz = p[b * 3 + 2] - p[a * 3 + 2];
        double vx = p[c * 3] - p[a * 3], vy = p[c * 3 + 1] - p[a * 3 + 1], vz = p[c * 3 + 2] - p[a * 3 + 2];
        double x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx;
        return 0.5 * Math.sqrt(x * x + y * y + z * z);
    }

    @Nullable
    private static SubMesh split(SubMesh submesh, float maxEdgeSq, long extraBudget) {
        float[] p = submesh.positions();
        int[] indices = submesh.indices();
        if (!anyLonger(p, indices, maxEdgeSq)) {
            return submesh;
        }
        return new Cutter(submesh, maxEdgeSq).run(extraBudget);
    }

    private static boolean anyLonger(float[] p, int[] indices, float maxEdgeSq) {
        for (int i = 0; i < indices.length; i += 3) {
            int a = indices[i], b = indices[i + 1], c = indices[i + 2];
            if (cuts(lengthSq(p, a, b), maxEdgeSq)
                    || cuts(lengthSq(p, b, c), maxEdgeSq)
                    || cuts(lengthSq(p, c, a), maxEdgeSq)) {
                return true;
            }
        }
        return false;
    }

    /** Whether an edge this long is cut: not one whose length is not a finite number, which no cutting shortens. */
    private static boolean cuts(float lengthSq, float maxEdgeSq) {
        return lengthSq > maxEdgeSq && lengthSq < Float.POSITIVE_INFINITY;
    }

    /**
     * Bit for bit the same either way round ({@code a - b} is exactly {@code -(b - a)}), so the triangles on both sides
     * of an edge, across a UV seam too, cut it alike.
     */
    private static float lengthSq(float[] p, int a, int b) {
        float dx = p[b * 3] - p[a * 3];
        float dy = p[b * 3 + 1] - p[a * 3 + 1];
        float dz = p[b * 3 + 2] - p[a * 3 + 2];
        return dx * dx + dy * dy + dz * dz;
    }

    private static final class Cutter {
        private final SubMesh source;
        private final float maxEdgeSq;
        private final int originalVertices;
        private final FloatArrayList positions;
        private final FloatArrayList normals;
        private final FloatArrayList uv0;

        @Nullable
        private final ByteArrayList colors;

        @Nullable
        private final ByteArrayList joints;

        @Nullable
        private final FloatArrayList weights;
        /** The two ends of the edge each new vertex halves, in the order they were made. */
        private final IntArrayList parents = new IntArrayList();

        private final Long2IntOpenHashMap middles = new Long2IntOpenHashMap();
        private final IntArrayList out;
        private final IntArrayList pending = new IntArrayList();
        private final int[] skinJoint = new int[8];
        private final float[] skinWeight = new float[8];

        Cutter(SubMesh source, float maxEdgeSq) {
            this.source = source;
            this.maxEdgeSq = maxEdgeSq;
            this.originalVertices = source.vertexCount();
            this.positions = new FloatArrayList(source.positions());
            this.normals = new FloatArrayList(source.normals());
            this.uv0 = new FloatArrayList(source.uv0());
            this.colors = source.colors() == null ? null : new ByteArrayList(source.colors());
            this.joints = source.joints() == null ? null : new ByteArrayList(source.joints());
            this.weights = source.weights() == null ? null : new FloatArrayList(source.weights());
            this.out = new IntArrayList(source.indices().length * 2);
            middles.defaultReturnValue(-1);
        }

        @Nullable
        SubMesh run(long extraBudget) {
            int[] indices = source.indices();
            for (int i = 0; i < indices.length; i += 3) {
                // one source triangle at a time, so its pieces stay together in the index buffer
                pending.add(indices[i]);
                pending.add(indices[i + 1]);
                pending.add(indices[i + 2]);
                while (!pending.isEmpty()) {
                    int size = pending.size();
                    int c = pending.removeInt(size - 1);
                    int b = pending.removeInt(size - 2);
                    int a = pending.removeInt(size - 3);
                    cut(a, b, c);
                    // made and queued, past the source triangles taken so far
                    long added = (out.size() + pending.size() - i - 3) / 3;
                    if (added > extraBudget) {
                        return null;
                    }
                }
            }
            return new SubMesh(
                    source.materialSlot(),
                    positions.toFloatArray(),
                    normals.toFloatArray(),
                    uv0.toFloatArray(),
                    colors == null ? null : colors.toByteArray(),
                    joints == null ? null : joints.toByteArray(),
                    weights == null ? null : weights.toFloatArray(),
                    out.toIntArray(),
                    morphTargets());
        }

        /** Emits the triangle, or halves it on its longest edge and queues both halves, winding kept. */
        private void cut(int a, int b, int c) {
            float[] p = positions.elements();
            float ab = cutLength(lengthSq(p, a, b));
            float bc = cutLength(lengthSq(p, b, c));
            float ca = cutLength(lengthSq(p, c, a));
            if (ab < 0f && bc < 0f && ca < 0f) {
                out.add(a);
                out.add(b);
                out.add(c);
            } else if (ab >= bc && ab >= ca) {
                int m = middle(a, b);
                push(a, m, c);
                push(m, b, c);
            } else if (bc >= ca) {
                int m = middle(b, c);
                push(a, b, m);
                push(a, m, c);
            } else {
                int m = middle(c, a);
                push(a, b, m);
                push(m, b, c);
            }
        }

        private float cutLength(float lengthSq) {
            return cuts(lengthSq, maxEdgeSq) ? lengthSq : -1f;
        }

        private void push(int a, int b, int c) {
            pending.add(a);
            pending.add(b);
            pending.add(c);
        }

        private int middle(int a, int b) {
            int lo = Math.min(a, b), hi = Math.max(a, b);
            long key = ((long) lo << 32) | (hi & 0xFFFFFFFFL);
            int kept = middles.get(key);
            if (kept >= 0) {
                return kept;
            }
            int m = positions.size() / 3;
            middles.put(key, m);
            parents.add(lo);
            parents.add(hi);
            for (int k = 0; k < 3; k++) {
                positions.add((positions.getFloat(lo * 3 + k) + positions.getFloat(hi * 3 + k)) * 0.5f);
            }
            float nx = normals.getFloat(lo * 3) + normals.getFloat(hi * 3);
            float ny = normals.getFloat(lo * 3 + 1) + normals.getFloat(hi * 3 + 1);
            float nz = normals.getFloat(lo * 3 + 2) + normals.getFloat(hi * 3 + 2);
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length > 1e-6f) {
                normals.add(nx / length);
                normals.add(ny / length);
                normals.add(nz / length);
            } else {
                // opposite normals, a crease folded flat: either end's is as true as the other's
                normals.add(normals.getFloat(lo * 3));
                normals.add(normals.getFloat(lo * 3 + 1));
                normals.add(normals.getFloat(lo * 3 + 2));
            }
            uv0.add((uv0.getFloat(lo * 2) + uv0.getFloat(hi * 2)) * 0.5f);
            uv0.add((uv0.getFloat(lo * 2 + 1) + uv0.getFloat(hi * 2 + 1)) * 0.5f);
            if (colors != null) {
                for (int k = 0; k < 4; k++) {
                    int sum = (colors.getByte(lo * 4 + k) & 0xFF) + (colors.getByte(hi * 4 + k) & 0xFF);
                    colors.add((byte) ((sum + 1) >> 1));
                }
            }
            if (joints != null && weights != null) {
                blendSkin(lo, hi);
            }
            return m;
        }

        /** Both ends' weights halved and summed per joint, the four heaviest kept and scaled back to the same total. */
        private void blendSkin(int a, int b) {
            int n = 0;
            float total = 0f;
            for (int end = 0; end < 2; end++) {
                int v = end == 0 ? a : b;
                for (int k = 0; k < 4; k++) {
                    float w = weights.getFloat(v * 4 + k);
                    if (!(w > 0f)) {
                        continue;
                    }
                    int joint = joints.getByte(v * 4 + k) & 0xFF;
                    float half = w * 0.5f;
                    total += half;
                    int found = -1;
                    for (int i = 0; i < n; i++) {
                        if (skinJoint[i] == joint) {
                            found = i;
                            break;
                        }
                    }
                    if (found >= 0) {
                        skinWeight[found] += half;
                    } else {
                        skinJoint[n] = joint;
                        skinWeight[n] = half;
                        n++;
                    }
                }
            }
            // ties by joint, so the copies of a vertex on both sides of a UV seam keep the same four
            for (int i = 0; i < n; i++) {
                int best = i;
                for (int j = i + 1; j < n; j++) {
                    if (skinWeight[j] > skinWeight[best]
                            || (skinWeight[j] == skinWeight[best] && skinJoint[j] < skinJoint[best])) {
                        best = j;
                    }
                }
                int tj = skinJoint[i];
                skinJoint[i] = skinJoint[best];
                skinJoint[best] = tj;
                float tw = skinWeight[i];
                skinWeight[i] = skinWeight[best];
                skinWeight[best] = tw;
            }
            int kept = Math.min(n, 4);
            float keptTotal = 0f;
            for (int i = 0; i < kept; i++) {
                keptTotal += skinWeight[i];
            }
            float scale = keptTotal > 0f ? total / keptTotal : 0f;
            for (int i = 0; i < 4; i++) {
                joints.add(i < kept ? (byte) skinJoint[i] : 0);
                weights.add(i < kept ? skinWeight[i] * scale : 0f);
            }
        }

        /** Each target with its deltas carried to the new vertices: the mean of the edge's ends, zero where absent. */
        private MorphTarget[] morphTargets() {
            MorphTarget[] targets = source.morphTargets();
            if (targets.length == 0) {
                return targets;
            }
            int vertexCount = positions.size() / 3;
            int[] slot = new int[vertexCount];
            MorphTarget[] carried = new MorphTarget[targets.length];
            for (int t = 0; t < targets.length; t++) {
                MorphTarget target = targets[t];
                Arrays.fill(slot, -1);
                int[] moved = target.vertices();
                for (int i = 0; i < moved.length; i++) {
                    slot[moved[i]] = i;
                }
                IntArrayList vertices = new IntArrayList(moved);
                FloatArrayList positionDeltas = new FloatArrayList(target.positionDeltas());
                FloatArrayList normalDeltas = target.hasNormals() ? new FloatArrayList(target.normalDeltas()) : null;
                for (int v = originalVertices; v < vertexCount; v++) {
                    int a = parents.getInt((v - originalVertices) * 2);
                    int b = parents.getInt((v - originalVertices) * 2 + 1);
                    int sa = slot[a], sb = slot[b];
                    if (sa < 0 && sb < 0) {
                        continue;
                    }
                    slot[v] = vertices.size();
                    vertices.add(v);
                    for (int k = 0; k < 3; k++) {
                        positionDeltas.add(half(positionDeltas, sa, k) + half(positionDeltas, sb, k));
                        if (normalDeltas != null) {
                            normalDeltas.add(half(normalDeltas, sa, k) + half(normalDeltas, sb, k));
                        }
                    }
                }
                carried[t] = new MorphTarget(
                        target.name(),
                        vertices.toIntArray(),
                        positionDeltas.toFloatArray(),
                        normalDeltas == null ? null : normalDeltas.toFloatArray());
            }
            return carried;
        }

        private static float half(FloatArrayList deltas, int slot, int axis) {
            return slot < 0 ? 0f : deltas.getFloat(slot * 3 + axis) * 0.5f;
        }
    }
}
