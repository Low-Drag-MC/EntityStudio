package com.lowdragmc.entitystudio.core.collision.gen;

import com.lowdragmc.entitystudio.core.physics.gen.QuickHull;
import com.lowdragmc.entitystudio.core.physics.gen.ShapeFitter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import javax.annotation.Nullable;
import org.joml.Matrix3d;
import org.joml.Matrix3f;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * The tightest sphere, capsule, box and hull around a set of points. Each one encloses every point except the hull,
 * which is held to a number of corners and may leave the odd one out — the measuring that follows says by how much.
 *
 * <ul>
 *   <li>Sphere: the smallest one, exactly (Welzl's algorithm, move-to-front).
 *   <li>Box: the smallest of a set of candidate turns — the model's own axes, its principal axes, and for each of
 *       those and each of the hull's largest faces, that direction up and the smallest rectangle around the rest
 *       (rotating calipers). The smallest box always has a face on a hull face or very nearly; trying the largest
 *       faces gets within a few percent of the exact answer (O'Rourke) at a small part of its cost.
 *   <li>Capsule: along each candidate axis, the smallest circle around the points seen down that axis, then the
 *       shortest segment that circle can be swept along and still reach every point.
 * </ul>
 */
final class Fitters {

    /** How many of the hull's largest faces a box is tried standing on. */
    private static final int FACE_FRAMES = 16;

    private Fitters() {}

    /** A hull of at most {@code corners} corners; null for points that span no volume. */
    @Nullable
    static Fit.Hull hull(float[] points, int count, int corners) {
        QuickHull.Hull hull = QuickHull.build(points, count, corners);
        return hull == null ? null : new Fit.Hull(hull.vertices(), hull.triangles());
    }

    // ---- sphere ----

    static Fit.Sphere sphere(float[] points, int count) {
        double[] p = toDoubles(points, count);
        Welzl ball = new Welzl(p, count, 3);
        ball.solve();
        Vector3d centre = new Vector3d(ball.centre[0], ball.centre[1], ball.centre[2]);
        double reach = 0;
        for (int i = 0; i < count; i++) {
            reach = Math.max(reach, centre.distanceSquared(p[i * 3], p[i * 3 + 1], p[i * 3 + 2]));
        }
        return new Fit.Sphere(centre, Math.sqrt(reach));
    }

    // ---- box ----

    static Fit.Box box(float[] points, int count, @Nullable QuickHull.Hull hull) {
        List<Matrix3d> frames = new ArrayList<>();
        frames.add(new Matrix3d());
        Matrix3d principal = new Matrix3d().set(new Matrix3f().set(ShapeFitter.principalFrame(points, count)));
        frames.add(principal);
        List<Vector3d> ups =
                new ArrayList<>(List.of(new Vector3d(1, 0, 0), new Vector3d(0, 1, 0), new Vector3d(0, 0, 1)));
        for (int c = 0; c < 3; c++) {
            ups.add(principal.getColumn(c, new Vector3d()));
        }
        if (hull != null) {
            ups.addAll(largestFaceNormals(hull, FACE_FRAMES));
        }
        for (Vector3d up : ups) {
            Matrix3d frame = calipers(points, count, up);
            if (frame != null) {
                frames.add(frame);
            }
        }
        double size = diagonal(points, count);
        double slack = Math.max(size, 1.0e-6) * 1.0e-4;
        Fit.Box best = null;
        double bestScore = Double.MAX_VALUE;
        for (Matrix3d frame : frames) {
            Fit.Box box = boxIn(points, count, frame);
            // a flat set of points has no volume in its own plane's frames; the slack ranks those by area instead
            double score = (box.half().x + slack) * (box.half().y + slack) * (box.half().z + slack);
            if (score < bestScore * (1 - 1.0e-9)) {
                bestScore = score;
                best = box;
            }
        }
        return best;
    }

    /** The box around the points with the frame's columns as its axes, turned the way nearest to not turned at all. */
    static Fit.Box boxIn(float[] points, int count, Matrix3d frame) {
        Vector3d[] axis = {
            frame.getColumn(0, new Vector3d()), frame.getColumn(1, new Vector3d()), frame.getColumn(2, new Vector3d())
        };
        double[] lo = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
        double[] hi = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < count; i++) {
            double x = points[i * 3], y = points[i * 3 + 1], z = points[i * 3 + 2];
            for (int k = 0; k < 3; k++) {
                double t = axis[k].x * x + axis[k].y * y + axis[k].z * z;
                lo[k] = Math.min(lo[k], t);
                hi[k] = Math.max(hi[k], t);
            }
        }
        Vector3d centre = new Vector3d();
        double[] half = new double[3];
        for (int k = 0; k < 3; k++) {
            centre.fma((lo[k] + hi[k]) / 2, axis[k]);
            half[k] = (hi[k] - lo[k]) / 2;
        }
        // of the 24 ways to name a box's axes, the one closest to the model's own, so an unturned box reads 0, 0, 0
        Vector3d[] bestAxes = null;
        double[] bestHalf = null;
        double bestTrace = -Double.MAX_VALUE;
        int[][] orders = {{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}};
        for (int[] o : orders) {
            for (int signs = 0; signs < 8; signs++) {
                Vector3d x = new Vector3d(axis[o[0]]).mul((signs & 1) == 0 ? 1 : -1);
                Vector3d y = new Vector3d(axis[o[1]]).mul((signs & 2) == 0 ? 1 : -1);
                Vector3d z = new Vector3d(axis[o[2]]).mul((signs & 4) == 0 ? 1 : -1);
                if (x.cross(y, new Vector3d()).dot(z) <= 0) {
                    continue;
                }
                double trace = x.x + y.y + z.z;
                if (trace > bestTrace + 1.0e-12) {
                    bestTrace = trace;
                    bestAxes = new Vector3d[] {x, y, z};
                    bestHalf = new double[] {half[o[0]], half[o[1]], half[o[2]]};
                }
            }
        }
        Quaterniond rotation = new Quaterniond().setFromNormalized(new Matrix3d(bestAxes[0], bestAxes[1], bestAxes[2]));
        return new Fit.Box(centre, rotation, new Vector3d(bestHalf[0], bestHalf[1], bestHalf[2]));
    }

    /** The hull's faces' normals, the largest faces first, a direction once. */
    private static List<Vector3d> largestFaceNormals(QuickHull.Hull hull, int most) {
        float[] v = hull.vertices();
        int[] t = hull.triangles();
        int faces = t.length / 3;
        double[] area = new double[faces];
        Vector3d[] normal = new Vector3d[faces];
        Integer[] order = new Integer[faces];
        for (int f = 0; f < faces; f++) {
            int a = t[f * 3] * 3, b = t[f * 3 + 1] * 3, c = t[f * 3 + 2] * 3;
            Vector3d u = new Vector3d(v[b] - v[a], v[b + 1] - v[a + 1], v[b + 2] - v[a + 2]);
            Vector3d w = new Vector3d(v[c] - v[a], v[c + 1] - v[a + 1], v[c + 2] - v[a + 2]);
            normal[f] = u.cross(w);
            area[f] = normal[f].length();
            order[f] = f;
        }
        Arrays.sort(order, (x, y) -> Double.compare(area[y], area[x]));
        List<Vector3d> out = new ArrayList<>();
        for (int f : order) {
            if (out.size() >= most || area[f] <= 0) {
                break;
            }
            Vector3d n = normal[f].normalize(new Vector3d());
            boolean seen = false;
            for (Vector3d known : out) {
                seen |= Math.abs(known.dot(n)) > 0.9999;
            }
            if (!seen) {
                out.add(n);
            }
        }
        return out;
    }

    /**
     * The frame with {@code up} as one axis and the other two along the smallest rectangle around the points seen down
     * it: the smallest rectangle around a convex polygon has a side on one of its edges, so each edge is tried.
     */
    @Nullable
    private static Matrix3d calipers(float[] points, int count, Vector3d up) {
        Vector3d n = up.normalize(new Vector3d());
        Vector3d e1 = Math.abs(n.x) < 0.9 ? new Vector3d(1, 0, 0) : new Vector3d(0, 1, 0);
        e1.sub(new Vector3d(n).mul(e1.dot(n))).normalize();
        Vector3d e2 = n.cross(e1, new Vector3d());
        double[] flat = new double[count * 2];
        for (int i = 0; i < count; i++) {
            double x = points[i * 3], y = points[i * 3 + 1], z = points[i * 3 + 2];
            flat[i * 2] = e1.x * x + e1.y * y + e1.z * z;
            flat[i * 2 + 1] = e2.x * x + e2.y * y + e2.z * z;
        }
        double[] ring = hull2d(flat, count);
        int corners = ring.length / 2;
        if (corners < 2) {
            return null;
        }
        double bestArea = Double.MAX_VALUE, bestX = 1, bestY = 0;
        for (int i = 0; i < corners; i++) {
            int j = (i + 1) % corners;
            double dx = ring[j * 2] - ring[i * 2], dy = ring[j * 2 + 1] - ring[i * 2 + 1];
            double length = Math.sqrt(dx * dx + dy * dy);
            if (length == 0) {
                continue;
            }
            dx /= length;
            dy /= length;
            double loU = Double.MAX_VALUE, hiU = -Double.MAX_VALUE, loV = Double.MAX_VALUE, hiV = -Double.MAX_VALUE;
            for (int k = 0; k < corners; k++) {
                double u = ring[k * 2] * dx + ring[k * 2 + 1] * dy;
                double w = -ring[k * 2] * dy + ring[k * 2 + 1] * dx;
                loU = Math.min(loU, u);
                hiU = Math.max(hiU, u);
                loV = Math.min(loV, w);
                hiV = Math.max(hiV, w);
            }
            double area = (hiU - loU) * (hiV - loV);
            if (area < bestArea) {
                bestArea = area;
                bestX = dx;
                bestY = dy;
            }
        }
        Vector3d x = new Vector3d(e1).mul(bestX).fma(bestY, e2).normalize();
        Vector3d z = x.cross(n, new Vector3d()).normalize();
        return new Matrix3d(x, n, z);
    }

    /** The convex hull of 2D points (Andrew's monotone chain), counter-clockwise, without its collinear points. */
    static double[] hull2d(double[] flat, int count) {
        Integer[] order = new Integer[count];
        for (int i = 0; i < count; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (a, b) -> {
            int byX = Double.compare(flat[a * 2], flat[b * 2]);
            return byX != 0 ? byX : Double.compare(flat[a * 2 + 1], flat[b * 2 + 1]);
        });
        int[] chain = new int[count * 2 + 1];
        int k = 0;
        for (int s = 0; s < count; s++) {
            int i = order[s];
            while (k >= 2 && cross(flat, chain[k - 2], chain[k - 1], i) <= 0) {
                k--;
            }
            chain[k++] = i;
        }
        for (int s = count - 2, floor = k + 1; s >= 0; s--) {
            int i = order[s];
            while (k >= floor && cross(flat, chain[k - 2], chain[k - 1], i) <= 0) {
                k--;
            }
            chain[k++] = i;
        }
        // the last one is the first again; a single point has no chain to close
        int size = count == 1 ? 1 : k - 1;
        double[] out = new double[Math.max(size, 0) * 2];
        for (int i = 0; i < size; i++) {
            out[i * 2] = flat[chain[i] * 2];
            out[i * 2 + 1] = flat[chain[i] * 2 + 1];
        }
        return out;
    }

    private static double cross(double[] flat, int o, int a, int b) {
        return (flat[a * 2] - flat[o * 2]) * (flat[b * 2 + 1] - flat[o * 2 + 1])
                - (flat[a * 2 + 1] - flat[o * 2 + 1]) * (flat[b * 2] - flat[o * 2]);
    }

    // ---- capsule ----

    /** The smallest of the capsules along each of {@code axes}. */
    static Fit.Capsule capsule(float[] points, int count, List<Vector3d> axes) {
        Fit.Capsule best = null;
        for (Vector3d axis : axes) {
            Fit.Capsule capsule = capsuleAlong(points, count, axis);
            if (best == null || capsule.volume() < best.volume()) {
                best = capsule;
            }
        }
        return best;
    }

    static Fit.Capsule capsuleAlong(float[] points, int count, Vector3d axis) {
        Vector3d u = axis.normalize(new Vector3d());
        // pointing the way its largest part does, so an axis and its reverse come out as the same turn
        double largest = Math.abs(u.x) >= Math.abs(u.y) && Math.abs(u.x) >= Math.abs(u.z)
                ? u.x
                : Math.abs(u.y) >= Math.abs(u.z) ? u.y : u.z;
        if (largest < 0) {
            u.negate();
        }
        Quaterniond rotation = new Quaterniond().rotationTo(new Vector3d(0, 1, 0), u);
        Vector3d e1 = rotation.transform(new Vector3d(1, 0, 0));
        Vector3d e2 = rotation.transform(new Vector3d(0, 0, 1));
        double[] flat = new double[count * 2];
        for (int i = 0; i < count; i++) {
            double x = points[i * 3], y = points[i * 3 + 1], z = points[i * 3 + 2];
            flat[i * 2] = e1.x * x + e1.y * y + e1.z * z;
            flat[i * 2 + 1] = e2.x * x + e2.y * y + e2.z * z;
        }
        Welzl circle = new Welzl(flat, count, 2);
        circle.solve();
        double c1 = circle.centre[0], c2 = circle.centre[1];
        double r2 = 0;
        for (int i = 0; i < count; i++) {
            double dx = flat[i * 2] - c1, dy = flat[i * 2 + 1] - c2;
            r2 = Math.max(r2, dx * dx + dy * dy);
        }
        double top = -Double.MAX_VALUE, bottom = Double.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            double t = u.x * points[i * 3] + u.y * points[i * 3 + 1] + u.z * points[i * 3 + 2];
            double dx = flat[i * 2] - c1, dy = flat[i * 2 + 1] - c2;
            double cap = Math.sqrt(Math.max(0, r2 - dx * dx - dy * dy));
            top = Math.max(top, t - cap);
            bottom = Math.min(bottom, t + cap);
        }
        if (top < bottom) {
            double middle = (top + bottom) / 2;
            top = middle;
            bottom = middle;
        }
        Vector3d centre = new Vector3d(e1).mul(c1).fma(c2, e2).fma((top + bottom) / 2, u);
        return new Fit.Capsule(centre, rotation, Math.sqrt(r2), (top - bottom) / 2);
    }

    // ---- the smallest ball, in two or three dimensions ----

    /**
     * Welzl's smallest enclosing ball with Gärtner's move-to-front: the points in a random order, and each one found
     * outside the ball so far starts the search again with it on the boundary. Expected linear. Points that leave the
     * boundary nothing to solve (three in a line, four in a plane) keep the ball of the others grown to reach the last
     * one, and the caller measures the radius from the final centre, so the ball always holds every point.
     */
    private static final class Welzl {
        final double[] p;
        final int count;
        final int dim;
        final int[] order;
        final double[] centre;
        double radius2 = -1;
        final int[] support = new int[4];

        Welzl(double[] p, int count, int dim) {
            this.p = p;
            this.count = count;
            this.dim = dim;
            this.centre = new double[dim];
            this.order = new int[count];
            for (int i = 0; i < count; i++) {
                order[i] = i;
            }
            SplittableRandom random = new SplittableRandom(0x5EED);
            for (int i = count - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                int swap = order[i];
                order[i] = order[j];
                order[j] = swap;
            }
        }

        void solve() {
            if (count > 0) {
                search(count, 0);
            }
        }

        private void search(int end, int bound) {
            ballOf(bound);
            if (bound == dim + 1) {
                return;
            }
            for (int i = 0; i < end; i++) {
                int at = order[i];
                if (!holds(at)) {
                    support[bound] = at;
                    search(i, bound + 1);
                    System.arraycopy(order, 0, order, 1, i);
                    order[0] = at;
                }
            }
        }

        private boolean holds(int i) {
            if (radius2 < 0) {
                return false;
            }
            double d = 0;
            for (int k = 0; k < dim; k++) {
                double delta = p[i * dim + k] - centre[k];
                d += delta * delta;
            }
            return d <= radius2 * (1 + 1.0e-10) + 1.0e-14;
        }

        /** The smallest ball with the first {@code bound} support points on its boundary. */
        private void ballOf(int bound) {
            switch (bound) {
                case 0 -> radius2 = -1;
                case 1 -> {
                    for (int k = 0; k < dim; k++) {
                        centre[k] = p[support[0] * dim + k];
                    }
                    radius2 = 0;
                }
                case 2 -> {
                    for (int k = 0; k < dim; k++) {
                        centre[k] = (p[support[0] * dim + k] + p[support[1] * dim + k]) / 2;
                    }
                    radius2 = distance2(support[0]);
                }
                default -> {
                    if (!circumscribe(bound)) {
                        // no ball has them all on its boundary: the others' ball, reaching the last one too
                        ballOf(bound - 1);
                        radius2 = Math.max(radius2, distance2(support[bound - 1]));
                    }
                }
            }
        }

        private double distance2(int i) {
            double d = 0;
            for (int k = 0; k < dim; k++) {
                double delta = p[i * dim + k] - centre[k];
                d += delta * delta;
            }
            return d;
        }

        /** The ball through three (or, in 3D, four) support points; false when they are degenerate. */
        private boolean circumscribe(int bound) {
            int o = support[0] * dim;
            if (dim == 2) {
                double ax = p[support[1] * 2] - p[o], ay = p[support[1] * 2 + 1] - p[o + 1];
                double cx = p[support[2] * 2] - p[o], cy = p[support[2] * 2 + 1] - p[o + 1];
                double d = 2 * (ax * cy - ay * cx);
                double a2 = ax * ax + ay * ay, c2 = cx * cx + cy * cy;
                if (Math.abs(d) <= 1.0e-12 * (a2 + c2)) {
                    return false;
                }
                double ux = (cy * a2 - ay * c2) / d, uy = (ax * c2 - cx * a2) / d;
                centre[0] = p[o] + ux;
                centre[1] = p[o + 1] + uy;
                radius2 = ux * ux + uy * uy;
                return true;
            }
            Vector3d origin = new Vector3d(p[o], p[o + 1], p[o + 2]);
            Vector3d a = at(support[1]).sub(origin);
            Vector3d b = at(support[2]).sub(origin);
            if (bound == 3) {
                Vector3d axb = a.cross(b, new Vector3d());
                double under = 2 * axb.lengthSquared();
                if (under <= 1.0e-12 * a.lengthSquared() * b.lengthSquared()) {
                    return false;
                }
                Vector3d offset = new Vector3d(b)
                        .mul(a.lengthSquared())
                        .sub(new Vector3d(a).mul(b.lengthSquared()))
                        .cross(axb)
                        .div(under);
                centre[0] = origin.x + offset.x;
                centre[1] = origin.y + offset.y;
                centre[2] = origin.z + offset.z;
                radius2 = offset.lengthSquared();
                return true;
            }
            Vector3d c = at(support[3]).sub(origin);
            Vector3d bxc = b.cross(c, new Vector3d());
            double det = a.dot(bxc);
            double scale = a.length() * b.length() * c.length();
            if (Math.abs(det) <= 1.0e-9 * scale) {
                return false;
            }
            Vector3d offset = new Vector3d(bxc)
                    .mul(a.lengthSquared())
                    .add(c.cross(a, new Vector3d()).mul(b.lengthSquared()))
                    .add(a.cross(b, new Vector3d()).mul(c.lengthSquared()))
                    .div(2 * det);
            centre[0] = origin.x + offset.x;
            centre[1] = origin.y + offset.y;
            centre[2] = origin.z + offset.z;
            radius2 = offset.lengthSquared();
            return true;
        }

        private Vector3d at(int i) {
            return new Vector3d(p[i * 3], p[i * 3 + 1], p[i * 3 + 2]);
        }
    }

    // ---- helpers ----

    private static double[] toDoubles(float[] points, int count) {
        double[] out = new double[count * 3];
        for (int i = 0; i < count * 3; i++) {
            out[i] = points[i];
        }
        return out;
    }

    static double diagonal(float[] points, int count) {
        double[] lo = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
        double[] hi = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < count * 3; i++) {
            lo[i % 3] = Math.min(lo[i % 3], points[i]);
            hi[i % 3] = Math.max(hi[i % 3], points[i]);
        }
        if (count == 0) {
            return 0;
        }
        double dx = hi[0] - lo[0], dy = hi[1] - lo[1], dz = hi[2] - lo[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
