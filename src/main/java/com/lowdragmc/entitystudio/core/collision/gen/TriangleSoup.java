package com.lowdragmc.entitystudio.core.collision.gen;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A model's triangles as the collider generator reads them: corners in the same place made one (an importer splits a
 * corner for every UV seam and hard edge), triangles with no area dropped, and the two facts that decide what fits it —
 * which triangles hang together, and whether the whole is closed.
 *
 * <p>Closed means every edge has exactly two triangles on it: a watertight model, which has an inside to be in. An open
 * one (a lone floor, a fence, a terrain sheet) has none, and a hull around it is all over-reach.
 */
public final class TriangleSoup {

    private final float[] positions;
    private final int[] triangles;
    private final boolean closed;

    private TriangleSoup(float[] positions, int[] triangles, boolean closed) {
        this.positions = positions;
        this.triangles = triangles;
        this.closed = closed;
    }

    /** {@code indices} over {@code positions}, welded and cleaned; empty when nothing is left. */
    public static TriangleSoup of(float[] positions, int[] indices) {
        int vertices = positions.length / 3;
        Map<Place, Integer> seen = new HashMap<>();
        int[] remap = new int[vertices];
        float[] welded = new float[positions.length];
        int count = 0;
        for (int i = 0; i < vertices; i++) {
            Place at = new Place(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2]);
            Integer known = seen.get(at);
            if (known == null) {
                seen.put(at, count);
                welded[count * 3] = at.x;
                welded[count * 3 + 1] = at.y;
                welded[count * 3 + 2] = at.z;
                remap[i] = count++;
            } else {
                remap[i] = known;
            }
        }
        IntArrayList kept = new IntArrayList(indices.length);
        for (int t = 0; t + 2 < indices.length; t += 3) {
            int a = indices[t], b = indices[t + 1], c = indices[t + 2];
            if (a < 0 || b < 0 || c < 0 || a >= vertices || b >= vertices || c >= vertices) {
                continue;
            }
            a = remap[a];
            b = remap[b];
            c = remap[c];
            if (a == b || b == c || a == c || area2(welded, a, b, c) < 1.0e-12) {
                continue;
            }
            kept.add(a);
            kept.add(b);
            kept.add(c);
        }
        return compact(welded, kept.toIntArray());
    }

    /** Only the corners {@code triangles} use, renumbered, and whether they close. */
    private static TriangleSoup compact(float[] positions, int[] triangles) {
        int[] remap = new int[positions.length / 3];
        Arrays.fill(remap, -1);
        IntArrayList order = new IntArrayList();
        int[] renumbered = new int[triangles.length];
        for (int i = 0; i < triangles.length; i++) {
            int v = triangles[i];
            if (remap[v] < 0) {
                remap[v] = order.size();
                order.add(v);
            }
            renumbered[i] = remap[v];
        }
        float[] used = new float[order.size() * 3];
        for (int i = 0; i < order.size(); i++) {
            System.arraycopy(positions, order.getInt(i) * 3, used, i * 3, 3);
        }
        return new TriangleSoup(used, renumbered, isClosed(renumbered));
    }

    private static boolean isClosed(int[] triangles) {
        if (triangles.length == 0) {
            return false;
        }
        Long2IntOpenHashMap edges = new Long2IntOpenHashMap();
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            for (int k = 0; k < 3; k++) {
                int from = triangles[t + k], to = triangles[t + (k + 1) % 3];
                edges.addTo(((long) Math.min(from, to) << 32) | Math.max(from, to), 1);
            }
        }
        for (int faces : edges.values()) {
            if (faces != 2) {
                return false;
            }
        }
        return true;
    }

    /** The pieces that share no corner with one another, largest first. */
    public List<TriangleSoup> pieces() {
        int vertices = vertexCount();
        int[] parent = new int[vertices];
        for (int i = 0; i < vertices; i++) {
            parent[i] = i;
        }
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            union(parent, triangles[t], triangles[t + 1]);
            union(parent, triangles[t], triangles[t + 2]);
        }
        Map<Integer, IntArrayList> byRoot = new HashMap<>();
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            IntArrayList piece = byRoot.computeIfAbsent(find(parent, triangles[t]), k -> new IntArrayList());
            piece.add(triangles[t]);
            piece.add(triangles[t + 1]);
            piece.add(triangles[t + 2]);
        }
        List<TriangleSoup> pieces = new ArrayList<>();
        for (IntArrayList piece : byRoot.values()) {
            pieces.add(compact(positions, piece.toIntArray()));
        }
        pieces.sort((a, b) -> Integer.compare(b.triangleCount(), a.triangleCount()));
        return pieces;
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
            parent[ra] = rb;
        }
    }

    static double area2(float[] p, int a, int b, int c) {
        double abx = p[b * 3] - p[a * 3], aby = p[b * 3 + 1] - p[a * 3 + 1], abz = p[b * 3 + 2] - p[a * 3 + 2];
        double acx = p[c * 3] - p[a * 3], acy = p[c * 3 + 1] - p[a * 3 + 1], acz = p[c * 3 + 2] - p[a * 3 + 2];
        double x = aby * acz - abz * acy, y = abz * acx - abx * acz, z = abx * acy - aby * acx;
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** Corners, {@code [x, y, z, ...]}, each place once. Not to be written. */
    public float[] positions() {
        return positions;
    }

    /** Three corners per triangle, as the model wound them. Not to be written. */
    public int[] triangles() {
        return triangles;
    }

    public int vertexCount() {
        return positions.length / 3;
    }

    public int triangleCount() {
        return triangles.length / 3;
    }

    public boolean isEmpty() {
        return triangles.length == 0;
    }

    /** Every edge on exactly two triangles: watertight, with an inside. */
    public boolean isClosed() {
        return closed;
    }

    /**
     * Closed and wound with its faces out: what a one-sided mesh collider is right for. A model wound inside out (a
     * room meant to be seen from within) is closed too, and stops nothing coming at it from outside.
     */
    public boolean isSolid() {
        return closed && signedVolume() > 0;
    }

    /** Six times the volume a closed model encloses, positive when its triangles face out. */
    double signedVolume() {
        double sum = 0;
        float[] p = positions;
        for (int i = 0; i + 2 < triangles.length; i += 3) {
            int a = triangles[i] * 3, b = triangles[i + 1] * 3, c = triangles[i + 2] * 3;
            double bx = p[b], by = p[b + 1], bz = p[b + 2];
            double cx = p[c], cy = p[c + 1], cz = p[c + 2];
            sum += p[a] * (by * cz - bz * cy) + p[a + 1] * (bz * cx - bx * cz) + p[a + 2] * (bx * cy - by * cx);
        }
        return sum;
    }

    /** The length of the diagonal of the box around it. */
    public double diagonal() {
        if (positions.length == 0) {
            return 0;
        }
        double[] min = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
        double[] max = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < positions.length; i++) {
            min[i % 3] = Math.min(min[i % 3], positions[i]);
            max[i % 3] = Math.max(max[i % 3], positions[i]);
        }
        double dx = max[0] - min[0], dy = max[1] - min[1], dz = max[2] - min[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private record Place(float x, float y, float z) {}
}
