package com.lowdragmc.entitystudio.core.physics.gen;

import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Shapes fitted to points in a bone's space, blocks — UE's {@code CreateCollisionFromBoneInternal}.
 *
 * <p>The frame the points are boxed in is the tightest of the bone's axes, the points' principal axes (UE's auto orient)
 * and their triangles' own edges. UE stops at the principal axes, which cannot turn a box to a square cross-section — a
 * blocky model's limb turned in its bone comes out loose; a triangle's edges give that cuboid exactly.
 */
public final class ShapeFitter {

    /** UE's MinPrimSize, half a centimetre: no half extent smaller */
    static final float MIN_EXTENT = 0.005f;
    /** UE's one percent over, so the mesh does not show through */
    static final float GROW = 1.01f;
    /** Box3D's largest hull */
    static final int MAX_HULL_VERTICES = 128;
    /** Triangles tried as a box's frame, the largest first */
    private static final int FRAME_TRIANGLES = 64;
    /** A split of a hull is kept when the two halves' hulls take off at least this much of its volume */
    private static final double SPLIT_GAIN = 0.1;

    /** Points boxed in a frame: its rotation, the box's centre and half extents, in the points' space. */
    record Box(Quaternionf rotation, Vector3f center, Vector3f extents) {
        float volume() {
            return 8 * extents.x * extents.y * extents.z;
        }
    }

    private ShapeFitter() {}

    /** The tightest box of the points; {@code orient} off, in the bone's axes. No points: a smallest box at the origin. */
    static Box box(float[] points, int count, @Nullable int[] triangles, boolean orient) {
        Box best = boxIn(points, count, new Quaternionf());
        if (!orient || count == 0) {
            return best;
        }
        List<Quaternionf> frames = new ArrayList<>();
        frames.add(principalFrame(points, count));
        if (triangles != null) {
            triangleFrames(points, triangles, frames);
        }
        for (Quaternionf frame : frames) {
            Box box = boxIn(points, count, frame);
            // the bone's own axes and the earlier frames win a tie
            if (box.volume() < best.volume() * 0.999f) {
                best = box;
            }
        }
        return best;
    }

    static Box boxIn(float[] points, int count, Quaternionf frame) {
        Vector3f min = new Vector3f(Float.POSITIVE_INFINITY);
        Vector3f max = new Vector3f(Float.NEGATIVE_INFINITY);
        Quaternionf inverse = frame.conjugate(new Quaternionf());
        Vector3f p = new Vector3f();
        for (int i = 0; i < count; i++) {
            inverse.transform(points[3 * i], points[3 * i + 1], points[3 * i + 2], p);
            min.min(p);
            max.max(p);
        }
        if (count == 0) {
            min.zero();
            max.zero();
        }
        Vector3f center = frame.transform(min.add(max, new Vector3f()).mul(0.5f));
        Vector3f extents = max.sub(min).mul(0.5f).max(new Vector3f(MIN_EXTENT));
        return new Box(new Quaternionf(frame), center, extents);
    }

    /** UE's box, sphere or capsule around a box — the capsule along our local Y, its tips at the box's ends. */
    static PhysicsShape primitive(GeneratorSettings.ShapeType type, Box box) {
        Vector3f e = box.extents;
        return switch (type) {
            case SPHERE ->
                PhysicsShape.sphere(Math.max(e.x, Math.max(e.y, e.z)) * GROW)
                        .at(box.center.x, box.center.y, box.center.z);
            case CAPSULE -> capsule(box);
            case TAPERED_CAPSULE -> tapered(capsule(box));
            default ->
                PhysicsShape.box(e.x * GROW, e.y * GROW, e.z * GROW)
                        .at(box.center.x, box.center.y, box.center.z)
                        .turned(box.rotation);
        };
    }

    /**
     * Along the box's longest side, as wide as its wider other side. UE takes the longest half extent for the capsule's
     * straight part, which it measures whole, so its capsules come out short by a half extent less a diameter; ours ends where
     * the box does (doc 56 §11 item 5).
     */
    private static PhysicsShape capsule(Box box) {
        Vector3f e = box.extents;
        int axis = e.x >= e.y && e.x >= e.z ? 0 : e.y >= e.z ? 1 : 2;
        float length = e.get(axis) * GROW;
        float radius = Math.max(e.get((axis + 1) % 3), e.get((axis + 2) % 3)) * GROW;
        Quaternionf rotation = new Quaternionf(box.rotation);
        if (axis == 0) {
            rotation.rotateZ((float) (-Math.PI / 2));
        } else if (axis == 2) {
            rotation.rotateX((float) (Math.PI / 2));
        }
        return PhysicsShape.capsule(radius, Math.max(length - radius, 0))
                .at(box.center.x, box.center.y, box.center.z)
                .turned(rotation);
    }

    /**
     * UE's tapered capsule fit ({@code PhysicsAssetUtils.cpp:972-1003}) is its capsule fit with both radii the capsule's;
     * ours is ours of the capsule likewise. Its half height is between the two ends' centres, as the capsule's is.
     */
    private static PhysicsShape tapered(PhysicsShape capsule) {
        PhysicsShape shape = PhysicsShape.taperedCapsule(capsule.radius, capsule.radius, capsule.halfHeight);
        shape.center.set(capsule.center);
        shape.rotation.set(capsule.rotation);
        return shape;
    }

    /** One hull of at most {@code maxVertices} corners; points in one plane get the box instead. */
    static PhysicsShape convex(float[] points, int count, int maxVertices, Box fallback) {
        PhysicsShape hull = hull(points, count, maxVertices);
        return hull != null ? hull : primitive(GeneratorSettings.ShapeType.BOX, fallback);
    }

    /** One hull of at most {@code maxVertices} corners around the first {@code count} points; null when they hold no volume. */
    @Nullable
    public static PhysicsShape hull(float[] points, int count, int maxVertices) {
        QuickHull.Hull hull = QuickHull.build(points, count, clampHull(maxVertices));
        return hull == null || QuickHull.volume(hull) <= 1.0e-9 ? null : hullShape(hull);
    }

    /**
     * Up to {@code hullCount} hulls: the biggest hull is cut through its middle across its principal axis while that takes off
     * a tenth of its volume. Not UE's V-HACD, which cuts where it is most concave. Each half keeps the other's points near the
     * cut, so the hulls overlap there rather than leave a gap.
     */
    static List<PhysicsShape> multiConvex(float[] points, int count, int hullCount, int maxVertices, Box fallback) {
        int budget = clampHull(maxVertices);
        List<Part> parts = new ArrayList<>();
        Part whole = new Part(Arrays.copyOf(points, 3 * count), budget);
        if (whole.hull == null) {
            return List.of(primitive(GeneratorSettings.ShapeType.BOX, fallback));
        }
        parts.add(whole);
        while (parts.size() < Math.max(1, hullCount)) {
            Part biggest = null;
            for (Part part : parts) {
                if (!part.whole && (biggest == null || part.volume > biggest.volume)) {
                    biggest = part;
                }
            }
            if (biggest == null) {
                break;
            }
            Part[] halves = biggest.split(budget);
            if (halves == null || halves[0].volume + halves[1].volume > (1 - SPLIT_GAIN) * biggest.volume) {
                biggest.whole = true;
                continue;
            }
            parts.remove(biggest);
            parts.add(halves[0]);
            parts.add(halves[1]);
        }
        List<PhysicsShape> shapes = new ArrayList<>();
        for (Part part : parts) {
            shapes.add(hullShape(part.hull));
        }
        return shapes;
    }

    private static int clampHull(int maxVertices) {
        return Math.max(4, Math.min(maxVertices, MAX_HULL_VERTICES));
    }

    /** About the hull's corners' mean, so moving it moves its centre. */
    private static PhysicsShape hullShape(QuickHull.Hull hull) {
        float[] v = hull.vertices();
        int n = hull.vertexCount();
        float cx = 0, cy = 0, cz = 0;
        for (int i = 0; i < n; i++) {
            cx += v[3 * i];
            cy += v[3 * i + 1];
            cz += v[3 * i + 2];
        }
        cx /= n;
        cy /= n;
        cz /= n;
        float[] local = new float[3 * n];
        for (int i = 0; i < n; i++) {
            local[3 * i] = v[3 * i] - cx;
            local[3 * i + 1] = v[3 * i + 1] - cy;
            local[3 * i + 2] = v[3 * i + 2] - cz;
        }
        return PhysicsShape.convex(local, hull.triangles()).at(cx, cy, cz);
    }

    /** A piece of a body's points with its hull. */
    private static final class Part {
        /** How far past the cut each half reaches, as a share of the points' spread along the cut's axis */
        private static final float OVERLAP = 0.05f;

        final float[] points;

        @Nullable
        final QuickHull.Hull hull;

        final double volume;
        boolean whole;

        Part(float[] points, int budget) {
            this.points = points;
            this.hull = QuickHull.build(points, points.length / 3, budget);
            this.volume = hull == null ? 0 : QuickHull.volume(hull);
        }

        /** Cut across the principal axis through the points' mean; null when a half spans no volume. */
        @Nullable
        Part[] split(int budget) {
            int count = points.length / 3;
            Vector3f axis = principalFrame(points, count).transform(new Vector3f(1, 0, 0));
            float[] along = new float[count];
            float mean = 0, low = Float.POSITIVE_INFINITY, high = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < count; i++) {
                along[i] = axis.x * points[3 * i] + axis.y * points[3 * i + 1] + axis.z * points[3 * i + 2];
                mean += along[i];
                low = Math.min(low, along[i]);
                high = Math.max(high, along[i]);
            }
            mean /= count;
            float overlap = OVERLAP * (high - low);
            FloatArrayList below = new FloatArrayList();
            FloatArrayList above = new FloatArrayList();
            for (int i = 0; i < count; i++) {
                if (along[i] < mean + overlap) {
                    below.add(points[3 * i]);
                    below.add(points[3 * i + 1]);
                    below.add(points[3 * i + 2]);
                }
                if (along[i] > mean - overlap) {
                    above.add(points[3 * i]);
                    above.add(points[3 * i + 1]);
                    above.add(points[3 * i + 2]);
                }
            }
            Part first = new Part(below.toFloatArray(), budget);
            Part second = new Part(above.toFloatArray(), budget);
            return first.hull == null || second.hull == null ? null : new Part[] {first, second};
        }
    }

    /** The points' principal axes, the widest spread first, right-handed, each pointing its larger part positive. */
    public static Quaternionf principalFrame(float[] points, int count) {
        double mx = 0, my = 0, mz = 0;
        for (int i = 0; i < count; i++) {
            mx += points[3 * i];
            my += points[3 * i + 1];
            mz += points[3 * i + 2];
        }
        mx /= count;
        my /= count;
        mz /= count;
        double[] m = new double[9];
        for (int i = 0; i < count; i++) {
            double x = points[3 * i] - mx, y = points[3 * i + 1] - my, z = points[3 * i + 2] - mz;
            m[0] += x * x;
            m[1] += x * y;
            m[2] += x * z;
            m[4] += y * y;
            m[5] += y * z;
            m[8] += z * z;
        }
        m[3] = m[1];
        m[6] = m[2];
        m[7] = m[5];
        double[] v = {1, 0, 0, 0, 1, 0, 0, 0, 1};
        jacobi(m, v);

        Integer[] order = {0, 1, 2};
        Arrays.sort(order, (a, b) -> Double.compare(m[4 * b], m[4 * a]));
        Vector3f x = column(v, order[0]);
        Vector3f y = column(v, order[1]);
        Vector3f z = x.cross(y, new Vector3f()).normalize();
        y = z.cross(x, new Vector3f()).normalize();
        return new Quaternionf().setFromNormalized(new Matrix3f(x, y, z));
    }

    private static Vector3f column(double[] v, int c) {
        Vector3f axis = new Vector3f((float) v[c], (float) v[3 + c], (float) v[6 + c]).normalize();
        float largest = Math.abs(axis.x) >= Math.abs(axis.y) && Math.abs(axis.x) >= Math.abs(axis.z)
                ? axis.x
                : Math.abs(axis.y) >= Math.abs(axis.z) ? axis.y : axis.z;
        return largest < 0 ? axis.negate() : axis;
    }

    /** A symmetric 3×3 (row-major) diagonalised in place by cyclic Jacobi rotations; {@code v} collects them, columns the eigenvectors. */
    private static void jacobi(double[] m, double[] v) {
        double scale = Math.abs(m[0]) + Math.abs(m[4]) + Math.abs(m[8]);
        for (int sweep = 0; sweep < 32; sweep++) {
            double off = m[1] * m[1] + m[2] * m[2] + m[5] * m[5];
            if (off <= 1.0e-24 * scale * scale) {
                return;
            }
            for (int p = 0; p < 2; p++) {
                for (int q = p + 1; q < 3; q++) {
                    double apq = m[3 * p + q];
                    if (apq == 0) {
                        continue;
                    }
                    double theta = (m[3 * q + q] - m[3 * p + p]) / (2 * apq);
                    double t = (theta >= 0 ? 1 : -1) / (Math.abs(theta) + Math.sqrt(theta * theta + 1));
                    double c = 1 / Math.sqrt(t * t + 1), s = t * c;
                    for (int k = 0; k < 3; k++) {
                        double kp = m[3 * k + p], kq = m[3 * k + q];
                        m[3 * k + p] = c * kp - s * kq;
                        m[3 * k + q] = s * kp + c * kq;
                    }
                    for (int k = 0; k < 3; k++) {
                        double pk = m[3 * p + k], qk = m[3 * q + k];
                        m[3 * p + k] = c * pk - s * qk;
                        m[3 * q + k] = s * pk + c * qk;
                    }
                    for (int k = 0; k < 3; k++) {
                        double kp = v[3 * k + p], kq = v[3 * k + q];
                        v[3 * k + p] = c * kp - s * kq;
                        v[3 * k + q] = s * kp + c * kq;
                    }
                }
            }
        }
    }

    /** Each of the largest triangles' three edges as a frame's x, its normal as z. */
    private static void triangleFrames(float[] points, int[] triangles, List<Quaternionf> into) {
        int count = triangles.length / 3;
        float[] areas = new float[count];
        Integer[] order = new Integer[count];
        Vector3f u = new Vector3f(), w = new Vector3f(), n = new Vector3f();
        for (int t = 0; t < count; t++) {
            edge(points, triangles[3 * t], triangles[3 * t + 1], u);
            edge(points, triangles[3 * t], triangles[3 * t + 2], w);
            areas[t] = u.cross(w, n).length();
            order[t] = t;
        }
        Arrays.sort(order, (a, b) -> Float.compare(areas[b], areas[a]));
        for (int k = 0; k < Math.min(count, FRAME_TRIANGLES) && areas[order[k]] > 0; k++) {
            int t = order[k];
            int a = triangles[3 * t], b = triangles[3 * t + 1], c = triangles[3 * t + 2];
            edge(points, a, b, u);
            edge(points, a, c, w);
            u.cross(w, n).normalize();
            int[][] sides = {{a, b}, {b, c}, {c, a}};
            for (int[] side : sides) {
                Vector3f x = edge(points, side[0], side[1], new Vector3f());
                if (x.lengthSquared() == 0) {
                    continue;
                }
                x.normalize();
                Vector3f y = n.cross(x, new Vector3f()).normalize();
                into.add(new Quaternionf().setFromNormalized(new Matrix3f(x, y, n)));
            }
        }
    }

    private static Vector3f edge(float[] points, int from, int to, Vector3f dest) {
        return dest.set(
                points[3 * to] - points[3 * from],
                points[3 * to + 1] - points[3 * from + 1],
                points[3 * to + 2] - points[3 * from + 2]);
    }
}
