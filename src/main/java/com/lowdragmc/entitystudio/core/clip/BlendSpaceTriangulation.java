package com.lowdragmc.entitystudio.core.clip;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a point in a {@link BlendSpace} into per-sample weights (design doc 06 §5.7): 1D blends the
 * two bracketing samples, 2D locates the containing triangle of a Delaunay triangulation and uses
 * barycentric coordinates, and a point outside the hull projects onto the nearest edge.
 *
 * <p>Built once per binding (samples are fixed), then queried every frame with zero allocation.
 *
 * <p>Two things the design doc does not say, both learned the hard way in any blend space
 * implementation:
 * <ul>
 *   <li><b>Everything happens in normalized axis space.</b> A locomotion space might run 0..600 on
 *       Speed and -180..180 on Direction; triangulating those raw numbers produces slivers and
 *       blends that lean the wrong way. Samples and queries are both mapped through the axis range
 *       first, so the space is always a unit square (Unreal normalizes for the same reason).</li>
 *   <li><b>Degenerate layouts fall back to 1D.</b> Fewer than three samples, all samples on a line
 *       (a 2D space whose points all share a Y, say), or duplicates — Delaunay has nothing to chew
 *       on. Rather than fail, the solver blends along the line the samples do form.</li>
 * </ul>
 */
public final class BlendSpaceTriangulation {

    /** Below this cross product (in unit space) the samples count as collinear. */
    private static final float COLLINEAR_EPS = 1e-5f;

    private record Triangle(int a, int b, int c) {}

    private final int sampleCount;
    /** Samples in normalized [0,1] axis space. */
    private final float[] xs;

    private final float[] ys;
    private final BlendSpace.Axis axisX;
    private final BlendSpace.Axis axisY; // null on a 1D space
    private final boolean oneDimensional;
    /** 1D path: sample indices ordered along the line, with their position on it. */
    private final int[] order;

    private final float[] position;
    /** 1D path: the line's direction in unit space (x-axis for a declared 1D space). */
    private final float lineDirX, lineDirY;

    private final List<Triangle> triangles;

    private BlendSpaceTriangulation(
            int sampleCount,
            float[] xs,
            float[] ys,
            BlendSpace.Axis axisX,
            BlendSpace.Axis axisY,
            boolean oneDimensional,
            int[] order,
            float[] position,
            float lineDirX,
            float lineDirY,
            List<Triangle> triangles) {
        this.sampleCount = sampleCount;
        this.xs = xs;
        this.ys = ys;
        this.axisX = axisX;
        this.axisY = axisY;
        this.oneDimensional = oneDimensional;
        this.order = order;
        this.position = position;
        this.lineDirX = lineDirX;
        this.lineDirY = lineDirY;
        this.triangles = triangles;
    }

    public static BlendSpaceTriangulation of(BlendSpace space) {
        int n = space.sampleCount();
        float[] xs = new float[n];
        float[] ys = new float[n];
        BlendSpace.Axis axisX = space.axisX();
        BlendSpace.Axis axisY = space.axisY();
        for (int i = 0; i < n; i++) {
            BlendSpace.Sample sample = space.sample(i);
            xs[i] = normalize(axisX, sample.x());
            ys[i] = axisY == null ? 0f : normalize(axisY, sample.y());
        }
        boolean flat = !space.isTwoDimensional() || n < 3 || collinear(xs, ys, n);
        if (flat) {
            float dirX = 1f, dirY = 0f;
            if (space.isTwoDimensional() && n >= 2) {
                // the line the samples actually lie on — the extreme pair spans it
                int[] ends = extremePair(xs, ys, n);
                float dx = xs[ends[1]] - xs[ends[0]];
                float dy = ys[ends[1]] - ys[ends[0]];
                float length = (float) Math.sqrt(dx * dx + dy * dy);
                if (length > 1e-6f) {
                    dirX = dx / length;
                    dirY = dy / length;
                }
            }
            float[] position = new float[n];
            for (int i = 0; i < n; i++) {
                position[i] = xs[i] * dirX + ys[i] * dirY;
            }
            return new BlendSpaceTriangulation(
                    n, xs, ys, axisX, axisY, true, sortedByPosition(position), position, dirX, dirY, List.of());
        }
        return new BlendSpaceTriangulation(
                n, xs, ys, axisX, axisY, false, new int[0], new float[0], 0f, 0f, delaunay(xs, ys, n));
    }

    /** True when the samples cannot form a triangle and the solver blends along a line instead. */
    public boolean isOneDimensional() {
        return oneDimensional;
    }

    public int triangleCount() {
        return triangles.size();
    }

    /**
     * Sample index of one corner of a triangle — what the editor draws so the author can see which
     * samples actually blend together, which is the whole reason Unreal draws the mesh.
     *
     * @param corner 0, 1 or 2
     */
    public int triangleVertex(int triangle, int corner) {
        Triangle t = triangles.get(triangle);
        return switch (corner) {
            case 0 -> t.a();
            case 1 -> t.b();
            default -> t.c();
        };
    }

    /** Sample indices along the line, in order — the 1D fallback's equivalent of the mesh. */
    public int[] lineOrder() {
        return order.clone();
    }

    /**
     * Weights for the sample set at {@code (x, y)} in AXIS units, written into {@code out}
     * (length = sample count). Always sums to 1 when there is at least one sample.
     */
    public void solve(float x, float y, float[] out) {
        java.util.Arrays.fill(out, 0f);
        if (sampleCount == 0) {
            return;
        }
        if (sampleCount == 1) {
            out[0] = 1f;
            return;
        }
        float nx = normalize(axisX, x);
        float ny = axisY == null ? 0f : normalize(axisY, y);
        if (oneDimensional) {
            solveOnLine(nx, ny, out);
        } else {
            solveInTriangles(nx, ny, out);
        }
    }

    // ---- 1D / degenerate

    private void solveOnLine(float nx, float ny, float[] out) {
        float p = nx * lineDirX + ny * lineDirY;
        int first = order[0];
        int last = order[order.length - 1];
        if (p <= position[first]) {
            out[first] = 1f;
            return;
        }
        if (p >= position[last]) {
            out[last] = 1f;
            return;
        }
        for (int i = 0; i + 1 < order.length; i++) {
            int a = order[i];
            int b = order[i + 1];
            if (p >= position[a] && p <= position[b]) {
                float span = position[b] - position[a];
                if (span <= 1e-6f) { // duplicate samples: no gradient to blend across
                    out[a] = 1f;
                    return;
                }
                float t = (p - position[a]) / span;
                out[a] = 1f - t;
                out[b] = t;
                return;
            }
        }
        out[last] = 1f; // unreachable unless the positions are not sorted
    }

    // ---- 2D

    private void solveInTriangles(float nx, float ny, float[] out) {
        for (Triangle triangle : triangles) {
            float[] bary = barycentric(nx, ny, triangle);
            if (bary[0] >= -1e-5f && bary[1] >= -1e-5f && bary[2] >= -1e-5f) {
                out[triangle.a] += Math.max(0f, bary[0]);
                out[triangle.b] += Math.max(0f, bary[1]);
                out[triangle.c] += Math.max(0f, bary[2]);
                normalize(out);
                return;
            }
        }
        projectOntoNearestEdge(nx, ny, out);
    }

    /**
     * Outside the hull: blend the two ends of whichever edge is closest. For a point outside, the
     * nearest point of the whole triangulated region lies on its boundary, so scanning every edge
     * finds a boundary edge without having to compute the hull separately.
     */
    private void projectOntoNearestEdge(float nx, float ny, float[] out) {
        float bestDistance = Float.MAX_VALUE;
        for (Triangle triangle : triangles) {
            bestDistance = considerEdge(nx, ny, triangle.a, triangle.b, bestDistance, out);
            bestDistance = considerEdge(nx, ny, triangle.b, triangle.c, bestDistance, out);
            bestDistance = considerEdge(nx, ny, triangle.c, triangle.a, bestDistance, out);
        }
    }

    /** Keeps the closest edge seen so far, writing its blend into {@code out} when it wins. */
    private float considerEdge(float nx, float ny, int a, int b, float bestDistance, float[] out) {
        float ax = xs[a], ay = ys[a];
        float dx = xs[b] - ax, dy = ys[b] - ay;
        float lengthSquared = dx * dx + dy * dy;
        float t = lengthSquared < 1e-12f
                ? 0f
                : Math.max(0f, Math.min(1f, ((nx - ax) * dx + (ny - ay) * dy) / lengthSquared));
        float px = ax + dx * t, py = ay + dy * t;
        float distance = (nx - px) * (nx - px) + (ny - py) * (ny - py);
        if (distance < bestDistance) {
            java.util.Arrays.fill(out, 0f);
            out[a] = 1f - t;
            out[b] = t;
            return distance;
        }
        return bestDistance;
    }

    private float[] barycentric(float px, float py, Triangle triangle) {
        float ax = xs[triangle.a], ay = ys[triangle.a];
        float bx = xs[triangle.b], by = ys[triangle.b];
        float cx = xs[triangle.c], cy = ys[triangle.c];
        float area = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy);
        if (Math.abs(area) < 1e-12f) {
            return new float[] {-1f, -1f, -1f};
        }
        float w0 = ((by - cy) * (px - cx) + (cx - bx) * (py - cy)) / area;
        float w1 = ((cy - ay) * (px - cx) + (ax - cx) * (py - cy)) / area;
        return new float[] {w0, w1, 1f - w0 - w1};
    }

    // ---- construction helpers

    /**
     * Into the unit square — after clamping to the axis, or folding round it when it wraps, which is
     * Unreal's {@code GetClampedAndWrappedBlendInput} ahead of {@code ConvertBlendInputToGridSpace}
     * ({@code BlendSpace.cpp:2127-2130}). A wrapped query that its smoothing has carried past +180 is
     * at −179 on the other edge, not pinned to +180.
     */
    private static float normalize(BlendSpace.Axis axis, float value) {
        return (axis.clampOrWrap(value) - axis.min()) / (axis.max() - axis.min());
    }

    private static void normalize(float[] weights) {
        float sum = 0f;
        for (float weight : weights) {
            sum += weight;
        }
        if (sum > 1e-6f && Math.abs(sum - 1f) > 1e-6f) {
            for (int i = 0; i < weights.length; i++) {
                weights[i] /= sum;
            }
        }
    }

    private static boolean collinear(float[] xs, float[] ys, int n) {
        for (int i = 2; i < n; i++) {
            float cross = (xs[1] - xs[0]) * (ys[i] - ys[0]) - (ys[1] - ys[0]) * (xs[i] - xs[0]);
            if (Math.abs(cross) > COLLINEAR_EPS) {
                return false;
            }
        }
        return true;
    }

    /** The two samples farthest apart — they span whatever line a degenerate layout lies on. */
    private static int[] extremePair(float[] xs, float[] ys, int n) {
        int bestA = 0, bestB = n - 1;
        float best = -1f;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                float dx = xs[j] - xs[i], dy = ys[j] - ys[i];
                float distance = dx * dx + dy * dy;
                if (distance > best) {
                    best = distance;
                    bestA = i;
                    bestB = j;
                }
            }
        }
        return new int[] {bestA, bestB};
    }

    private static int[] sortedByPosition(float[] position) {
        Integer[] boxed = new Integer[position.length];
        for (int i = 0; i < boxed.length; i++) {
            boxed[i] = i;
        }
        java.util.Arrays.sort(boxed, (a, b) -> Float.compare(position[a], position[b]));
        int[] order = new int[boxed.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = boxed[i];
        }
        return order;
    }

    /**
     * Bowyer-Watson: start from a super-triangle enclosing everything, insert points one at a time
     * re-triangulating the cavity their circumcircles carve out, then drop anything still touching
     * the super-triangle.
     */
    private static List<Triangle> delaunay(float[] xs, float[] ys, int n) {
        // super-triangle, comfortably outside the unit square the samples were normalized into
        float[] px = new float[n + 3];
        float[] py = new float[n + 3];
        System.arraycopy(xs, 0, px, 0, n);
        System.arraycopy(ys, 0, py, 0, n);
        px[n] = -10f;
        py[n] = -10f;
        px[n + 1] = 10f;
        py[n + 1] = -10f;
        px[n + 2] = 0f;
        py[n + 2] = 10f;

        List<Triangle> triangles = new ArrayList<>();
        triangles.add(new Triangle(n, n + 1, n + 2));

        for (int i = 0; i < n; i++) {
            List<Triangle> bad = new ArrayList<>();
            for (Triangle triangle : triangles) {
                if (inCircumcircle(px, py, triangle, px[i], py[i])) {
                    bad.add(triangle);
                }
            }
            // the cavity's boundary = edges belonging to exactly one bad triangle
            List<int[]> boundary = new ArrayList<>();
            for (Triangle triangle : bad) {
                addEdge(boundary, triangle.a, triangle.b);
                addEdge(boundary, triangle.b, triangle.c);
                addEdge(boundary, triangle.c, triangle.a);
            }
            triangles.removeAll(bad);
            for (int[] edge : boundary) {
                triangles.add(new Triangle(edge[0], edge[1], i));
            }
        }
        triangles.removeIf(triangle -> triangle.a >= n || triangle.b >= n || triangle.c >= n);
        return List.copyOf(triangles);
    }

    /** Adds an edge, or removes it when already present — leaving only the once-used edges. */
    private static void addEdge(List<int[]> edges, int a, int b) {
        for (int i = 0; i < edges.size(); i++) {
            int[] edge = edges.get(i);
            if ((edge[0] == a && edge[1] == b) || (edge[0] == b && edge[1] == a)) {
                edges.remove(i);
                return;
            }
        }
        edges.add(new int[] {a, b});
    }

    private static boolean inCircumcircle(float[] px, float[] py, Triangle triangle, float x, float y) {
        double ax = px[triangle.a] - x, ay = py[triangle.a] - y;
        double bx = px[triangle.b] - x, by = py[triangle.b] - y;
        double cx = px[triangle.c] - x, cy = py[triangle.c] - y;
        double det = (ax * ax + ay * ay) * (bx * cy - cx * by)
                - (bx * bx + by * by) * (ax * cy - cx * ay)
                + (cx * cx + cy * cy) * (ax * by - bx * ay);
        // orientation-independent: flip the test for clockwise triangles
        double orientation = (px[triangle.b] - px[triangle.a]) * (py[triangle.c] - py[triangle.a])
                - (py[triangle.b] - py[triangle.a]) * (px[triangle.c] - px[triangle.a]);
        return orientation > 0 ? det > 0 : det < 0;
    }
}
