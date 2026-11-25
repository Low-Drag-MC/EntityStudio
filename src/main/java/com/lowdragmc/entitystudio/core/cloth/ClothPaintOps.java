package com.lowdragmc.entitystudio.core.cloth;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.Arrays;
import java.util.PriorityQueue;
import org.jetbrains.annotations.Nullable;

/**
 * What the cloth editor's tools do to a layer's values (doc 72 §5), as arithmetic on its 0..1 a point: the brush and the
 * smoothing brush, the fill that spreads along the surface, the gradient between two sets of points, and the one-click
 * changes. Every function changes {@code values} in place and nothing else; what changed is worked out afterwards
 * ({@link ClothValueEdit#diff}), so a stroke of many dabs is one undo step.
 *
 * <p>Positions are the points as they are posed now — what the author sees and aims at — except where a distance along
 * the cloth is wanted, which the caller gives at rest.
 */
public final class ClothPaintOps {

    private ClothPaintOps() {}

    /**
     * How much a dab reaches a point {@code distance} from its centre: all of it within {@code radius × hardness}, then
     * less in a straight line to nothing at the edge. Hardness 1 is a hard disc, 0 a cone.
     */
    public static float falloff(float distance, float radius, float hardness) {
        if (!(radius > 0) || distance >= radius) {
            return 0;
        }
        float inner = radius * Math.clamp(hardness, 0f, 1f);
        if (distance <= inner) {
            return 1;
        }
        return (radius - distance) / (radius - inner);
    }

    /**
     * One dab of the brush: every point within {@code radius} of the centre moves {@code strength × falloff} of the way
     * to {@code target}. The falloff is measured across the brush — on the plane through the centre square to
     * {@code normal} — so a cloth seen edge on is painted as it looks.
     *
     * @param normal the surface's facing at the centre; need not be unit length, zero for plain distance
     * @return how many points changed
     */
    public static int paint(
            float[] values,
            float[] positions,
            float cx,
            float cy,
            float cz,
            float nx,
            float ny,
            float nz,
            float radius,
            float hardness,
            float strength,
            float target) {
        float normalLength = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        float ux = normalLength > 0 ? nx / normalLength : 0,
                uy = normalLength > 0 ? ny / normalLength : 0,
                uz = normalLength > 0 ? nz / normalLength : 0;
        float reach = Math.clamp(strength, 0f, 1f);
        int changed = 0;
        for (int i = 0; i < values.length; i++) {
            float w = reach * weight(positions, i, cx, cy, cz, ux, uy, uz, radius, hardness);
            if (w <= 0) {
                continue;
            }
            float next = values[i] + (target - values[i]) * w;
            if (next != values[i]) {
                values[i] = next;
                changed++;
            }
        }
        return changed;
    }

    /**
     * One dab of the smoothing brush: every point within reach moves {@code strength × falloff} of the way to the mean of
     * its neighbours as they were before the dab, so the order the points are visited in does not matter.
     *
     * @param scratch where the values before the dab are kept, at least as long as {@code values}: a stroke hands the
     *                same one to every dab rather than a copy of the layer being made for each
     */
    public static int smooth(
            float[] values,
            float[] positions,
            ClothPaintMesh mesh,
            float cx,
            float cy,
            float cz,
            float nx,
            float ny,
            float nz,
            float radius,
            float hardness,
            float strength,
            float[] scratch) {
        float normalLength = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        float ux = normalLength > 0 ? nx / normalLength : 0,
                uy = normalLength > 0 ? ny / normalLength : 0,
                uz = normalLength > 0 ? nz / normalLength : 0;
        float reach = Math.clamp(strength, 0f, 1f);
        float[] before = scratch;
        System.arraycopy(values, 0, before, 0, values.length);
        int changed = 0;
        for (int i = 0; i < values.length; i++) {
            float w = reach * weight(positions, i, cx, cy, cz, ux, uy, uz, radius, hardness);
            int around = mesh.neighbourCount(i);
            if (w <= 0 || around == 0) {
                continue;
            }
            float sum = 0;
            for (int k = 0; k < around; k++) {
                sum += before[mesh.neighbour(i, k)];
            }
            float next = before[i] + (sum / around - before[i]) * w;
            if (next != values[i]) {
                values[i] = next;
                changed++;
            }
        }
        return changed;
    }

    /** Smoothing over the whole layer at once, {@code strength} of the way to the neighbours' mean. */
    public static int smoothAll(float[] values, ClothPaintMesh mesh, float strength) {
        float[] before = values.clone();
        float reach = Math.clamp(strength, 0f, 1f);
        int changed = 0;
        for (int i = 0; i < values.length; i++) {
            int around = mesh.neighbourCount(i);
            if (around == 0) {
                continue;
            }
            float sum = 0;
            for (int k = 0; k < around; k++) {
                sum += before[mesh.neighbour(i, k)];
            }
            float next = before[i] + (sum / around - before[i]) * reach;
            if (next != values[i]) {
                values[i] = next;
                changed++;
            }
        }
        return changed;
    }

    private static float weight(
            float[] positions,
            int i,
            float cx,
            float cy,
            float cz,
            float ux,
            float uy,
            float uz,
            float radius,
            float hardness) {
        float dx = positions[3 * i] - cx, dy = positions[3 * i + 1] - cy, dz = positions[3 * i + 2] - cz;
        float squared = dx * dx + dy * dy + dz * dz;
        if (squared > radius * radius) {
            return 0;
        }
        float along = dx * ux + dy * uy + dz * uz;
        float across = (float) Math.sqrt(Math.max(0, squared - along * along));
        return falloff(across, radius, hardness);
    }

    /**
     * The fill: from {@code seed}, across the cloth's own triangles, every point whose value is within
     * {@code threshold} of the seed's takes {@code value}; the spread stops at a point outside it and at the edge of the
     * piece of cloth the seed is on.
     */
    public static int fill(float[] values, ClothPaintMesh mesh, int seed, float threshold, float value) {
        if (seed < 0 || seed >= values.length) {
            return 0;
        }
        float from = values[seed];
        float within = Math.max(0, threshold) + 1.0e-6f;
        boolean[] seen = new boolean[values.length];
        IntArrayList queue = new IntArrayList();
        queue.add(seed);
        seen[seed] = true;
        int changed = 0;
        for (int head = 0; head < queue.size(); head++) {
            int p = queue.getInt(head);
            if (values[p] != value) {
                values[p] = value;
                changed++;
            }
            for (int k = 0; k < mesh.neighbourCount(p); k++) {
                int q = mesh.neighbour(p, k);
                if (!seen[q] && Math.abs(values[q] - from) <= within) {
                    seen[q] = true;
                    queue.add(q);
                }
            }
        }
        return changed;
    }

    /**
     * The gradient: each point between the low points and the high points takes the value its distance along the cloth
     * says — {@code low} at a low point, {@code high} at a high one, in between as far from the nearest of each as it is.
     * A point only one set reaches (another piece of cloth) is left as it was; a point in both sets counts as low.
     *
     * @param rest the points at rest, for the distances: measured along the edges, so the two sides of a skirt are as
     *             far apart as the cloth between them, not as the air
     */
    public static int gradient(
            float[] values, ClothPaintMesh mesh, float[] rest, int[] lows, int[] highs, float low, float high) {
        if (lows.length == 0 || highs.length == 0) {
            return 0;
        }
        float[] fromLow = distances(mesh, rest, lows);
        float[] fromHigh = distances(mesh, rest, highs);
        int changed = 0;
        for (int i = 0; i < values.length; i++) {
            float a = fromLow[i], b = fromHigh[i];
            if (a == Float.POSITIVE_INFINITY || b == Float.POSITIVE_INFINITY) {
                continue;
            }
            float t = a == 0 ? 0 : b == 0 ? 1 : a / (a + b);
            float next = low + (high - low) * t;
            if (next != values[i]) {
                values[i] = next;
                changed++;
            }
        }
        return changed;
    }

    /** The shortest way along the edges from any of {@code sources} to every point; infinity where none reaches. */
    static float[] distances(ClothPaintMesh mesh, float[] rest, int[] sources) {
        float[] distance = new float[mesh.pointCount()];
        Arrays.fill(distance, Float.POSITIVE_INFINITY);
        PriorityQueue<float[]> open = new PriorityQueue<>((x, y) -> Float.compare(x[0], y[0]));
        for (int source : sources) {
            if (source >= 0 && source < distance.length && distance[source] != 0) {
                distance[source] = 0;
                open.add(new float[] {0, source});
            }
        }
        while (!open.isEmpty()) {
            float[] head = open.poll();
            int p = (int) head[1];
            if (head[0] > distance[p]) {
                continue;
            }
            for (int k = 0; k < mesh.neighbourCount(p); k++) {
                int q = mesh.neighbour(p, k);
                float x = rest[3 * p] - rest[3 * q],
                        y = rest[3 * p + 1] - rest[3 * q + 1],
                        z = rest[3 * p + 2] - rest[3 * q + 2];
                float through = distance[p] + (float) Math.sqrt(x * x + y * y + z * z);
                if (through < distance[q]) {
                    distance[q] = through;
                    open.add(new float[] {through, q});
                }
            }
        }
        return distance;
    }

    /**
     * Every edge of the triangles once, {@code low << 32 | high}. An edge on the cloth's border belongs to one triangle
     * only, which may wind it either way: keeping only the edges a triangle winds low to high loses half the border.
     */
    public static long[] edges(int[] triangles) {
        LongLinkedOpenHashSet set = new LongLinkedOpenHashSet();
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            for (int k = 0; k < 3; k++) {
                int a = triangles[t + k], b = triangles[t + (k + 1) % 3];
                set.add(a < b ? (long) a << 32 | b : (long) b << 32 | a);
            }
        }
        return set.toLongArray();
    }

    /** Every value {@code value}: Fill All and Clear. */
    public static int setAll(float[] values, float value) {
        int changed = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i] != value) {
                values[i] = value;
                changed++;
            }
        }
        return changed;
    }

    /** {@code 1 − v}: what was held becomes free and the other way round. */
    public static int invert(float[] values) {
        int changed = 0;
        for (int i = 0; i < values.length; i++) {
            float next = 1 - values[i];
            if (next != values[i]) {
                values[i] = next;
                changed++;
            }
        }
        return changed;
    }

    /** Every value times {@code factor}, kept within 0..1. */
    public static int multiply(float[] values, float factor) {
        int changed = 0;
        for (int i = 0; i < values.length; i++) {
            float next = Math.clamp(values[i] * factor, 0f, 1f);
            if (next != values[i]) {
                values[i] = next;
                changed++;
            }
        }
        return changed;
    }

    /** The points within {@code radius} of a point, in index order; the nearest one alone when none is. */
    public static int[] near(float[] positions, float x, float y, float z, float radius) {
        IntArrayList found = new IntArrayList();
        int count = positions.length / 3;
        int nearest = -1;
        float best = Float.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            float d = distanceSquared(positions, i, x, y, z);
            if (d <= radius * radius) {
                found.add(i);
            }
            if (d < best) {
                best = d;
                nearest = i;
            }
        }
        if (found.isEmpty()) {
            return nearest < 0 ? new int[0] : new int[] {nearest};
        }
        return found.toIntArray();
    }

    private static float distanceSquared(float[] positions, int i, float x, float y, float z) {
        float dx = positions[3 * i] - x, dy = positions[3 * i + 1] - y, dz = positions[3 * i + 2] - z;
        return dx * dx + dy * dy + dz * dz;
    }

    /** Where a ray meets the cloth: the triangle, how far along the ray, and the two barycentric weights of its b and c. */
    public record Hit(int triangle, float t, float u, float v) {

        /** The point it is at, xyz. */
        public void point(float[] positions, int[] triangles, float[] out) {
            int a = triangles[3 * triangle], b = triangles[3 * triangle + 1], c = triangles[3 * triangle + 2];
            float w = 1 - u - v;
            for (int k = 0; k < 3; k++) {
                out[k] = positions[3 * a + k] * w + positions[3 * b + k] * u + positions[3 * c + k] * v;
            }
        }

        /** The triangle's facing, not unit length. */
        public void normal(float[] positions, int[] triangles, float[] out) {
            int a = triangles[3 * triangle], b = triangles[3 * triangle + 1], c = triangles[3 * triangle + 2];
            float ux = positions[3 * b] - positions[3 * a],
                    uy = positions[3 * b + 1] - positions[3 * a + 1],
                    uz = positions[3 * b + 2] - positions[3 * a + 2];
            float vx = positions[3 * c] - positions[3 * a],
                    vy = positions[3 * c + 1] - positions[3 * a + 1],
                    vz = positions[3 * c + 2] - positions[3 * a + 2];
            out[0] = uy * vz - uz * vy;
            out[1] = uz * vx - ux * vz;
            out[2] = ux * vy - uy * vx;
        }

        /** The layer's value there, from the triangle's three corners. */
        public float value(float[] values, int[] triangles) {
            int a = triangles[3 * triangle], b = triangles[3 * triangle + 1], c = triangles[3 * triangle + 2];
            return values[a] * (1 - u - v) + values[b] * u + values[c] * v;
        }

        /** The corner nearest the point. */
        public int nearestCorner(int[] triangles) {
            float w = 1 - u - v;
            int corner = w >= u && w >= v ? 0 : u >= v ? 1 : 2;
            return triangles[3 * triangle + corner];
        }
    }

    /**
     * The ray grazing past the cloth: where it comes within {@code reach} of a vertex, that vertex — the nearest to the
     * ray, the nearest along it of those as near — as a hit on a corner of one of its triangles. What lets a stroke start
     * on the cloth's edge, the top row of a cape, where a ray right on the edge passes beside both triangles. Null when
     * no vertex is that near, or none is in front.
     *
     * @param direction the ray's, unit length
     */
    @Nullable
    public static Hit graze(
            float[] positions,
            int[] triangles,
            float ox,
            float oy,
            float oz,
            float dx,
            float dy,
            float dz,
            float reach) {
        int best = -1;
        float bestDistance = reach, bestAlong = 0;
        for (int i = 0; i < positions.length / 3; i++) {
            float px = positions[3 * i] - ox, py = positions[3 * i + 1] - oy, pz = positions[3 * i + 2] - oz;
            float along = px * dx + py * dy + pz * dz;
            if (along <= 0) {
                continue;
            }
            float ax = px - along * dx, ay = py - along * dy, az = pz - along * dz;
            float distance = (float) Math.sqrt(ax * ax + ay * ay + az * az);
            if (distance < bestDistance - 1.0e-6f
                    || (best >= 0 && distance <= bestDistance + 1.0e-6f && along < bestAlong)) {
                best = i;
                bestDistance = distance;
                bestAlong = along;
            }
        }
        if (best < 0) {
            return null;
        }
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            for (int k = 0; k < 3; k++) {
                if (triangles[t + k] == best) {
                    return new Hit(t / 3, bestAlong, k == 1 ? 1 : 0, k == 2 ? 1 : 0);
                }
            }
        }
        return null;
    }

    /**
     * The nearest triangle the ray passes through, either face (Möller–Trumbore): the back of a cape is painted as
     * readily as its front. Null when it misses them all.
     */
    @Nullable
    public static Hit raycast(
            float[] positions, int[] triangles, float ox, float oy, float oz, float dx, float dy, float dz) {
        Hit best = null;
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            int a = 3 * triangles[t], b = 3 * triangles[t + 1], c = 3 * triangles[t + 2];
            float e1x = positions[b] - positions[a],
                    e1y = positions[b + 1] - positions[a + 1],
                    e1z = positions[b + 2] - positions[a + 2];
            float e2x = positions[c] - positions[a],
                    e2y = positions[c + 1] - positions[a + 1],
                    e2z = positions[c + 2] - positions[a + 2];
            float px = dy * e2z - dz * e2y, py = dz * e2x - dx * e2z, pz = dx * e2y - dy * e2x;
            float det = e1x * px + e1y * py + e1z * pz;
            if (Math.abs(det) < 1.0e-12f) {
                continue;
            }
            float inv = 1 / det;
            float sx = ox - positions[a], sy = oy - positions[a + 1], sz = oz - positions[a + 2];
            float u = (sx * px + sy * py + sz * pz) * inv;
            if (u < 0 || u > 1) {
                continue;
            }
            float qx = sy * e1z - sz * e1y, qy = sz * e1x - sx * e1z, qz = sx * e1y - sy * e1x;
            float v = (dx * qx + dy * qy + dz * qz) * inv;
            if (v < 0 || u + v > 1) {
                continue;
            }
            float along = (e2x * qx + e2y * qy + e2z * qz) * inv;
            if (along > 0 && (best == null || along < best.t())) {
                best = new Hit(t / 3, along, u, v);
            }
        }
        return best;
    }
}
