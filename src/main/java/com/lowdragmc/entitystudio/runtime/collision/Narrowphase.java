package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.Triangles;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A shape against an axis-aligned box — the narrow phase for what is not in the collision world: an entity's own box
 * and a block's collision box (doc 41 §5.3).
 *
 * <p>Overlaps are exact for all three shapes: a sphere by its closest point, a capsule by the exact distance from its
 * segment to the box, a box by the separating axis test. A sweep clips the centre's path against the box grown by the
 * shape's bounding radius, before which nothing can touch, and walks the stretch inside it with the exact test, sampled
 * and then halved to the first touch ({@link #sweep}): a graze shorter than one sample's step is missed.
 */
public final class Narrowphase {

    private static final double EPSILON = 1.0E-9;

    private Narrowphase() {}

    /** Whether {@code shape}, turned by {@code rotation} and centred at {@code (cx, cy, cz)}, overlaps {@code box}. */
    public static boolean overlaps(EsShape shape, Quaternionf rotation, double cx, double cy, double cz, AABB box) {
        return switch (shape.kind) {
            case SPHERE -> pointDistanceSqr(cx, cy, cz, box) <= (double) shape.radius * shape.radius;
            case CAPSULE -> {
                Matrix3f turn = new Matrix3f().rotation(rotation);
                double ax = turn.m10() * shape.halfHeight;
                double ay = turn.m11() * shape.halfHeight;
                double az = turn.m12() * shape.halfHeight;
                yield segmentDistanceSqr(cx - ax, cy - ay, cz - az, cx + ax, cy + ay, cz + az, box)
                        <= (double) shape.radius * shape.radius;
            }
            case BOX -> obbOverlaps(shape, rotation, cx, cy, cz, box);
            case CONVEX -> convexOverlaps(shape, rotation, cx, cy, cz, box);
            // triangles are something to stand on, not a volume: no query is ever a mesh (EsShape.canQuery)
            case MESH -> false;
        };
    }

    /**
     * How far along {@code from → to} the shape first meets {@code box}: 0 when it starts inside,
     * empty when it never does. A null shape is a ray.
     */
    public static Optional<Double> sweep(EsShape shape, Quaternionf rotation, Vec3 from, Vec3 to, AABB box) {
        if (shape == null ? box.contains(from) : overlaps(shape, rotation, from.x, from.y, from.z, box)) {
            return Optional.of(0.0);
        }
        double length = from.distanceTo(to);
        if (length < EPSILON) {
            return Optional.empty();
        }
        AABB grown = shape == null ? box : box.inflate(shape.boundingRadius());
        double enters = 0.0;
        if (!grown.contains(from)) {
            Optional<Vec3> entry = grown.clip(from, to);
            if (entry.isEmpty()) {
                return Optional.empty();
            }
            enters = Math.min(1.0, from.distanceTo(entry.get()) / length);
            if (shape == null) {
                return Optional.of(enters);
            }
            // No contact comes before the grown box is entered, but a box or a capsule is not its bounding sphere: met
            // there, a box half a block across stopped about 0.37 short of a wall it hit face on
            if (overlapsAt(shape, rotation, from, to, enters, box)) {
                return Optional.of(enters);
            }
        }
        // Beside the box without touching it — inside the grown box, which is not the shape — there is no entry to
        // clip; answered "started inside", a capsule setting off half a block from a pig dropped the pig as an initial
        // overlap. Either way: the first moment the shape itself touches, up to where its path leaves the grown box.
        double leaves = grown.clip(to, from)
                .map(point -> 1.0 - to.distanceTo(point) / length)
                .orElse(1.0);
        return firstContact(shape, rotation, from, to, enters, Math.max(enters, Math.min(1.0, leaves)), box);
    }

    /** Samples the stretch of a path inside the grown box this many times before halving towards the first touch. */
    private static final int CONTACT_SAMPLES = 32;

    /**
     * The first time in {@code (since, until]} the shape overlaps the box, or empty. The times it overlaps are one
     * interval — both are convex — so the first sample inside it is followed by halving back to its start; one
     * shorter than a sample's step is a graze, and missed.
     */
    private static Optional<Double> firstContact(
            EsShape shape, Quaternionf rotation, Vec3 from, Vec3 to, double since, double until, AABB box) {
        double before = since;
        for (int i = 1; i <= CONTACT_SAMPLES; i++) {
            double t = since + (until - since) * i / CONTACT_SAMPLES;
            if (overlapsAt(shape, rotation, from, to, t, box)) {
                double hit = t;
                for (int k = 0; k < 24; k++) {
                    double mid = (before + hit) * 0.5;
                    if (overlapsAt(shape, rotation, from, to, mid, box)) {
                        hit = mid;
                    } else {
                        before = mid;
                    }
                }
                return Optional.of(hit);
            }
            before = t;
        }
        return Optional.empty();
    }

    private static boolean overlapsAt(EsShape shape, Quaternionf rotation, Vec3 from, Vec3 to, double t, AABB box) {
        return overlaps(
                shape,
                rotation,
                from.x + (to.x - from.x) * t,
                from.y + (to.y - from.y) * t,
                from.z + (to.z - from.z) * t,
                box);
    }

    /**
     * Squared distance from a point to {@code shape}, turned by {@code rotation} and centred at
     * {@code (cx, cy, cz)}; zero inside. Exact for all three.
     */
    public static double pointDistanceSqr(
            EsShape shape, Quaternionf rotation, double cx, double cy, double cz, double px, double py, double pz) {
        // into the shape's own frame, where each is centred and upright
        Vector3f local = new Quaternionf(rotation)
                .conjugate()
                .transform(new Vector3f((float) (px - cx), (float) (py - cy), (float) (pz - cz)));
        double outside =
                switch (shape.kind) {
                    case SPHERE -> Math.max(0.0, local.length() - shape.radius);
                    case CAPSULE -> {
                        double along = Math.max(-shape.halfHeight, Math.min(shape.halfHeight, local.y));
                        double dy = local.y - along;
                        yield Math.max(0.0, Math.sqrt(local.x * local.x + dy * dy + local.z * local.z) - shape.radius);
                    }
                    case BOX -> {
                        double dx = Math.max(0.0, Math.abs(local.x) - shape.halfExtents.x);
                        double dy = Math.max(0.0, Math.abs(local.y) - shape.halfExtents.y);
                        double dz = Math.max(0.0, Math.abs(local.z) - shape.halfExtents.z);
                        yield Math.sqrt(dx * dx + dy * dy + dz * dz);
                    }
                    case CONVEX -> Math.sqrt(convexDistanceSqr(shape, local.x, local.y, local.z));
                    case MESH -> Math.sqrt(meshDistanceSqr(shape, local.x, local.y, local.z));
                };
        return outside * outside;
    }

    /**
     * From a point in the hull's own frame to the hull: zero behind every face, else to the nearest face. A hull handed
     * over without its faces is measured as the box around its corners, which is never nearer than the hull.
     */
    private static double convexDistanceSqr(EsShape shape, double px, double py, double pz) {
        float[] p = shape.hullPoints();
        int[] t = shape.hullTriangles();
        if (t.length < 3) {
            if (p.length < 3) {
                return Double.MAX_VALUE;
            }
            double minX = p[0], minY = p[1], minZ = p[2], maxX = p[0], maxY = p[1], maxZ = p[2];
            for (int i = 3; i + 2 < p.length; i += 3) {
                minX = Math.min(minX, p[i]);
                maxX = Math.max(maxX, p[i]);
                minY = Math.min(minY, p[i + 1]);
                maxY = Math.max(maxY, p[i + 1]);
                minZ = Math.min(minZ, p[i + 2]);
                maxZ = Math.max(maxZ, p[i + 2]);
            }
            return pointDistanceSqr(px, py, pz, new AABB(minX, minY, minZ, maxX, maxY, maxZ));
        }
        boolean inside = true;
        double best = Double.MAX_VALUE;
        for (int k = 0; k + 2 < t.length; k += 3) {
            int a = t[k] * 3, b = t[k + 1] * 3, c = t[k + 2] * 3;
            double abx = p[b] - p[a], aby = p[b + 1] - p[a + 1], abz = p[b + 2] - p[a + 2];
            double acx = p[c] - p[a], acy = p[c + 1] - p[a + 1], acz = p[c + 2] - p[a + 2];
            double nx = aby * acz - abz * acy, ny = abz * acx - abx * acz, nz = abx * acy - aby * acx;
            if (nx * (px - p[a]) + ny * (py - p[a + 1]) + nz * (pz - p[a + 2]) > 0.0) {
                inside = false;
            }
            best = Math.min(
                    best,
                    Triangles.distanceSqr(
                            px, py, pz, p[a], p[a + 1], p[a + 2], p[b], p[b + 1], p[b + 2], p[c], p[c + 1], p[c + 2]));
        }
        return inside ? 0.0 : best;
    }

    /** From a point in the mesh's own frame to its nearest triangle. Every triangle, so not for every tick. */
    private static double meshDistanceSqr(EsShape shape, double px, double py, double pz) {
        CollisionMesh mesh = shape.collisionMesh;
        if (mesh == null) {
            return Double.MAX_VALUE;
        }
        float[] p = mesh.positions();
        int[] t = mesh.indices();
        float sx = shape.meshScale.x, sy = shape.meshScale.y, sz = shape.meshScale.z;
        double best = Double.MAX_VALUE;
        for (int k = 0; k + 2 < t.length; k += 3) {
            int a = t[k] * 3, b = t[k + 1] * 3, c = t[k + 2] * 3;
            best = Math.min(
                    best,
                    Triangles.distanceSqr(
                            px,
                            py,
                            pz,
                            p[a] * sx,
                            p[a + 1] * sy,
                            p[a + 2] * sz,
                            p[b] * sx,
                            p[b + 1] * sy,
                            p[b + 2] * sz,
                            p[c] * sx,
                            p[c + 1] * sy,
                            p[c + 2] * sz));
        }
        return best;
    }

    /** Squared distance from a point to a box; zero inside. */
    public static double pointDistanceSqr(double x, double y, double z, AABB box) {
        double dx = Math.max(Math.max(box.minX - x, 0.0), x - box.maxX);
        double dy = Math.max(Math.max(box.minY - y, 0.0), y - box.maxY);
        double dz = Math.max(Math.max(box.minZ - z, 0.0), z - box.maxZ);
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * The point of {@code shape}'s surface nearest {@code (px, py, pz)}, and the surface's outward normal there — from
     * inside too, out through the nearest face. Exact for a sphere, a capsule and a box; a hull is taken as the box
     * around its corners, and a mesh as the sphere around it.
     *
     * @param shape    turned by {@code rotation} and centred at {@code (cx, cy, cz)}
     * @param point    written with the point, in the level
     * @param normal   written with the normal, a unit vector
     * @return false for a hull with no corners, when neither is written
     */
    public static boolean nearestSurface(
            EsShape shape,
            Quaternionf rotation,
            double cx,
            double cy,
            double cz,
            double px,
            double py,
            double pz,
            Vector3d point,
            Vector3f normal) {
        Vector3f local = new Quaternionf(rotation)
                .conjugate()
                .transform(new Vector3f((float) (px - cx), (float) (py - cy), (float) (pz - cz)));
        double[] at = new double[3];
        double[] out = new double[3];
        switch (shape.kind) {
            case SPHERE -> sphereSurface(shape.radius, local.x, local.y, local.z, at, out);
            case MESH -> sphereSurface(shape.boundingRadius(), local.x, local.y, local.z, at, out);
            case CAPSULE -> {
                double along = Math.max(-shape.halfHeight, Math.min(shape.halfHeight, local.y));
                sphereSurface(shape.radius, local.x, local.y - along, local.z, at, out);
                at[1] += along;
            }
            case BOX ->
                boxSurface(
                        0,
                        0,
                        0,
                        shape.halfExtents.x,
                        shape.halfExtents.y,
                        shape.halfExtents.z,
                        local.x,
                        local.y,
                        local.z,
                        at,
                        out);
            case CONVEX -> {
                float[] p = shape.hullPoints();
                if (p.length < 3) {
                    return false;
                }
                double minX = p[0], minY = p[1], minZ = p[2], maxX = p[0], maxY = p[1], maxZ = p[2];
                for (int i = 3; i + 2 < p.length; i += 3) {
                    minX = Math.min(minX, p[i]);
                    maxX = Math.max(maxX, p[i]);
                    minY = Math.min(minY, p[i + 1]);
                    maxY = Math.max(maxY, p[i + 1]);
                    minZ = Math.min(minZ, p[i + 2]);
                    maxZ = Math.max(maxZ, p[i + 2]);
                }
                boxSurface(
                        (minX + maxX) * 0.5,
                        (minY + maxY) * 0.5,
                        (minZ + maxZ) * 0.5,
                        (maxX - minX) * 0.5,
                        (maxY - minY) * 0.5,
                        (maxZ - minZ) * 0.5,
                        local.x,
                        local.y,
                        local.z,
                        at,
                        out);
            }
        }
        Vector3f turned = rotation.transform(new Vector3f((float) at[0], (float) at[1], (float) at[2]));
        point.set(cx + turned.x, cy + turned.y, cz + turned.z);
        rotation.transform(normal.set((float) out[0], (float) out[1], (float) out[2]))
                .normalize();
        return true;
    }

    /** The same for a box in the level's own frame — an entity's. */
    public static void nearestSurface(AABB box, double px, double py, double pz, Vector3d point, Vector3f normal) {
        double[] at = new double[3];
        double[] out = new double[3];
        boxSurface(
                (box.minX + box.maxX) * 0.5,
                (box.minY + box.maxY) * 0.5,
                (box.minZ + box.maxZ) * 0.5,
                box.getXsize() * 0.5,
                box.getYsize() * 0.5,
                box.getZsize() * 0.5,
                px,
                py,
                pz,
                at,
                out);
        point.set(at[0], at[1], at[2]);
        normal.set((float) out[0], (float) out[1], (float) out[2]).normalize();
    }

    /** A sphere of {@code radius} about the origin: towards the point, or straight up from its very middle. */
    private static void sphereSurface(double radius, double x, double y, double z, double[] at, double[] out) {
        double length = Math.sqrt(x * x + y * y + z * z);
        if (length < EPSILON) {
            out[0] = 0.0;
            out[1] = 1.0;
            out[2] = 0.0;
        } else {
            out[0] = x / length;
            out[1] = y / length;
            out[2] = z / length;
        }
        at[0] = out[0] * radius;
        at[1] = out[1] * radius;
        at[2] = out[2] * radius;
    }

    /**
     * A box about {@code (ox, oy, oz)} with half sizes {@code (hx, hy, hz)}: the point clamped onto it from outside,
     * facing back at the point; from inside, out through the face nearest it.
     */
    private static void boxSurface(
            double ox,
            double oy,
            double oz,
            double hx,
            double hy,
            double hz,
            double x,
            double y,
            double z,
            double[] at,
            double[] out) {
        double lx = x - ox, ly = y - oy, lz = z - oz;
        double qx = Math.max(-hx, Math.min(hx, lx));
        double qy = Math.max(-hy, Math.min(hy, ly));
        double qz = Math.max(-hz, Math.min(hz, lz));
        double dx = lx - qx, dy = ly - qy, dz = lz - qz;
        double outside = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (outside > EPSILON) {
            out[0] = dx / outside;
            out[1] = dy / outside;
            out[2] = dz / outside;
        } else {
            double toX = hx - Math.abs(lx), toY = hy - Math.abs(ly), toZ = hz - Math.abs(lz);
            out[0] = 0.0;
            out[1] = 0.0;
            out[2] = 0.0;
            if (toX <= toY && toX <= toZ) {
                out[0] = lx < 0 ? -1.0 : 1.0;
                qx = out[0] * hx;
            } else if (toY <= toZ) {
                out[1] = ly < 0 ? -1.0 : 1.0;
                qy = out[1] * hy;
            } else {
                out[2] = lz < 0 ? -1.0 : 1.0;
                qz = out[2] * hz;
            }
        }
        at[0] = ox + qx;
        at[1] = oy + qy;
        at[2] = oz + qz;
    }

    /**
     * Exact squared distance from the segment {@code a → b} to a box. The squared distance along the segment is convex
     * and piecewise quadratic, its pieces changing only where the point crosses one of the box's six planes: so find
     * those crossings, and on each piece minimise the quadratic in closed form.
     */
    public static double segmentDistanceSqr(
            double ax, double ay, double az, double bx, double by, double bz, AABB box) {
        double[] a = {ax, ay, az};
        double[] d = {bx - ax, by - ay, bz - az};
        double[] lo = {box.minX, box.minY, box.minZ};
        double[] hi = {box.maxX, box.maxY, box.maxZ};
        double[] cuts = new double[8];
        int count = 0;
        cuts[count++] = 0.0;
        cuts[count++] = 1.0;
        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < EPSILON) {
                continue;
            }
            double t0 = (lo[i] - a[i]) / d[i];
            double t1 = (hi[i] - a[i]) / d[i];
            if (t0 > 0.0 && t0 < 1.0) {
                cuts[count++] = t0;
            }
            if (t1 > 0.0 && t1 < 1.0) {
                cuts[count++] = t1;
            }
        }
        Arrays.sort(cuts, 0, count);
        double best = Double.MAX_VALUE;
        for (int k = 0; k + 1 < count; k++) {
            double from = cuts[k];
            double to = cuts[k + 1];
            double mid = (from + to) * 0.5;
            // on this piece each axis is below, inside or above, and its distance is linear in t
            double sumAB = 0.0;
            double sumBB = 0.0;
            double[] alpha = new double[3];
            double[] beta = new double[3];
            for (int i = 0; i < 3; i++) {
                double p = a[i] + d[i] * mid;
                if (p < lo[i]) {
                    alpha[i] = lo[i] - a[i];
                    beta[i] = -d[i];
                } else if (p > hi[i]) {
                    alpha[i] = a[i] - hi[i];
                    beta[i] = d[i];
                }
                sumAB += alpha[i] * beta[i];
                sumBB += beta[i] * beta[i];
            }
            double t = sumBB < EPSILON ? mid : Math.max(from, Math.min(to, -sumAB / sumBB));
            double f = 0.0;
            for (int i = 0; i < 3; i++) {
                double v = alpha[i] + beta[i] * t;
                f += v * v;
            }
            best = Math.min(best, f);
        }
        return best;
    }

    /** The separating axis test between the shape's oriented box and an axis-aligned one: fifteen axes. */
    private static boolean obbOverlaps(EsShape shape, Quaternionf rotation, double cx, double cy, double cz, AABB box) {
        Matrix3f turn = new Matrix3f().rotation(rotation);
        // B's axes in A's (world) frame: the matrix's columns
        double[][] r = {
            {turn.m00(), turn.m10(), turn.m20()},
            {turn.m01(), turn.m11(), turn.m21()},
            {turn.m02(), turn.m12(), turn.m22()}
        };
        double[] ea = {(box.maxX - box.minX) * 0.5, (box.maxY - box.minY) * 0.5, (box.maxZ - box.minZ) * 0.5};
        double[] eb = {shape.halfExtents.x, shape.halfExtents.y, shape.halfExtents.z};
        double[] t = {
            cx - (box.minX + box.maxX) * 0.5, cy - (box.minY + box.maxY) * 0.5, cz - (box.minZ + box.maxZ) * 0.5
        };
        double[][] abs = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                abs[i][j] = Math.abs(r[i][j]) + 1.0E-6;
            }
        }
        for (int i = 0; i < 3; i++) {
            double rb = eb[0] * abs[i][0] + eb[1] * abs[i][1] + eb[2] * abs[i][2];
            if (Math.abs(t[i]) > ea[i] + rb) {
                return false;
            }
        }
        for (int j = 0; j < 3; j++) {
            double ra = ea[0] * abs[0][j] + ea[1] * abs[1][j] + ea[2] * abs[2][j];
            double tj = t[0] * r[0][j] + t[1] * r[1][j] + t[2] * r[2][j];
            if (Math.abs(tj) > ra + eb[j]) {
                return false;
            }
        }
        for (int i = 0; i < 3; i++) {
            int i1 = (i + 1) % 3;
            int i2 = (i + 2) % 3;
            for (int j = 0; j < 3; j++) {
                int j1 = (j + 1) % 3;
                int j2 = (j + 2) % 3;
                double ra = ea[i1] * abs[i2][j] + ea[i2] * abs[i1][j];
                double rb = eb[j1] * abs[i][j2] + eb[j2] * abs[i][j1];
                double tl = t[i2] * r[i1][j] - t[i1] * r[i2][j];
                if (Math.abs(tl) > ra + rb) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Whether a hull overlaps a box: GJK on the two's Minkowski difference, which holds the origin exactly when they
     * touch. It asks only for each one's farthest point along a direction, so it costs the hull's corners times a
     * handful of steps; a separating-axis test would be every face and every edge against the box's axes, hundreds of
     * axes each projecting every corner, and a sweep asks this dozens of times.
     */
    private static boolean convexOverlaps(
            EsShape shape, Quaternionf rotation, double cx, double cy, double cz, AABB box) {
        float[] points = shape.hullPoints();
        int n = points.length / 3;
        if (n == 0) {
            return false;
        }
        Matrix3f turn = new Matrix3f().rotation(rotation);
        // the corners in the world, about the box's centre so the origin is the box's and the numbers stay small
        double ox = cx - (box.minX + box.maxX) * 0.5;
        double oy = cy - (box.minY + box.maxY) * 0.5;
        double oz = cz - (box.minZ + box.maxZ) * 0.5;
        double ex = (box.maxX - box.minX) * 0.5, ey = (box.maxY - box.minY) * 0.5, ez = (box.maxZ - box.minZ) * 0.5;
        double[] corners = new double[n * 3];
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            float x = points[i * 3], y = points[i * 3 + 1], z = points[i * 3 + 2];
            double wx = ox + turn.m00() * x + turn.m10() * y + turn.m20() * z;
            double wy = oy + turn.m01() * x + turn.m11() * y + turn.m21() * z;
            double wz = oz + turn.m02() * x + turn.m12() * y + turn.m22() * z;
            corners[i * 3] = wx;
            corners[i * 3 + 1] = wy;
            corners[i * 3 + 2] = wz;
            minX = Math.min(minX, wx);
            maxX = Math.max(maxX, wx);
            minY = Math.min(minY, wy);
            maxY = Math.max(maxY, wy);
            minZ = Math.min(minZ, wz);
            maxZ = Math.max(maxZ, wz);
        }
        // the box around the turned hull misses the box: most calls, and the answer without the loop
        if (minX > ex || maxX < -ex || minY > ey || maxY < -ey || minZ > ez || maxZ < -ez) {
            return false;
        }
        return new Gjk(corners, n, ex, ey, ez)
                .intersects((minX + maxX) * 0.5, (minY + maxY) * 0.5, (minZ + maxZ) * 0.5);
    }

    /**
     * The boolean GJK between a set of points (their hull) and a box centred at the origin: the simplex walks toward
     * the origin through the Minkowski difference, and either a support point fails to reach past the origin (apart)
     * or a tetrahedron closes around it (touching). Point 0 is always the newest.
     */
    private static final class Gjk {
        private static final int MAX_STEPS = 64;

        private final double[] corners;
        private final int count;
        private final double ex, ey, ez;
        private final double[] simplex = new double[12];
        private int size;
        private final double[] d = new double[3];

        Gjk(double[] corners, int count, double ex, double ey, double ez) {
            this.corners = corners;
            this.count = count;
            this.ex = ex;
            this.ey = ey;
            this.ez = ez;
        }

        boolean intersects(double startX, double startY, double startZ) {
            d[0] = startX;
            d[1] = startY;
            d[2] = startZ;
            if (lengthSqr(d) < 1.0E-30) {
                d[0] = 1.0;
            }
            support(0);
            size = 1;
            d[0] = -simplex[0];
            d[1] = -simplex[1];
            d[2] = -simplex[2];
            for (int step = 0; step < MAX_STEPS; step++) {
                if (lengthSqr(d) < 1.0E-30) {
                    // the origin is on the simplex
                    return true;
                }
                // the new point goes in front: the others move back one
                System.arraycopy(simplex, 0, simplex, 3, size * 3);
                support(0);
                double reach = simplex[0] * d[0] + simplex[1] * d[1] + simplex[2] * d[2];
                if (reach < 0.0) {
                    return false;
                }
                if (alreadyHeld()) {
                    // No further along than the simplex already was, yet not short of the origin either: the origin
                    // is on the difference's surface, so the two are touching
                    return true;
                }
                size++;
                if (evolve()) {
                    return true;
                }
            }
            // Not settled in this many steps happens only at a graze; touching is the nearer answer
            return true;
        }

        /** The difference's farthest point along {@link #d} into slot {@code slot}: the hull's farthest minus the box's along {@code -d}. */
        private void support(int slot) {
            int best = 0;
            double most = -Double.MAX_VALUE;
            for (int i = 0; i < count; i++) {
                double along = corners[i * 3] * d[0] + corners[i * 3 + 1] * d[1] + corners[i * 3 + 2] * d[2];
                if (along > most) {
                    most = along;
                    best = i;
                }
            }
            int at = slot * 3;
            simplex[at] = corners[best * 3] + (d[0] >= 0.0 ? ex : -ex);
            simplex[at + 1] = corners[best * 3 + 1] + (d[1] >= 0.0 ? ey : -ey);
            simplex[at + 2] = corners[best * 3 + 2] + (d[2] >= 0.0 ? ez : -ez);
        }

        private boolean alreadyHeld() {
            for (int i = 1; i <= size; i++) {
                double dx = simplex[0] - simplex[i * 3];
                double dy = simplex[1] - simplex[i * 3 + 1];
                double dz = simplex[2] - simplex[i * 3 + 2];
                if (dx * dx + dy * dy + dz * dz < 1.0E-18) {
                    return true;
                }
            }
            return false;
        }

        private boolean evolve() {
            return switch (size) {
                case 2 -> line();
                case 3 -> triangle();
                default -> tetrahedron();
            };
        }

        // the cases below follow the usual reduction: keep the feature of the simplex the origin lies beyond, and
        // look from it toward the origin

        private boolean line() {
            double abx = simplex[3] - simplex[0], aby = simplex[4] - simplex[1], abz = simplex[5] - simplex[2];
            double aox = -simplex[0], aoy = -simplex[1], aoz = -simplex[2];
            if (abx * aox + aby * aoy + abz * aoz > 0.0) {
                tripleCross(abx, aby, abz, aox, aoy, aoz);
            } else {
                size = 1;
                d[0] = aox;
                d[1] = aoy;
                d[2] = aoz;
            }
            return false;
        }

        private boolean triangle() {
            double ax = simplex[0], ay = simplex[1], az = simplex[2];
            double abx = simplex[3] - ax, aby = simplex[4] - ay, abz = simplex[5] - az;
            double acx = simplex[6] - ax, acy = simplex[7] - ay, acz = simplex[8] - az;
            double aox = -ax, aoy = -ay, aoz = -az;
            // abc = ab × ac
            double nx = aby * acz - abz * acy, ny = abz * acx - abx * acz, nz = abx * acy - aby * acx;
            if (nx * nx + ny * ny + nz * nz < 1.0E-30) {
                // three in a line: the newest and the one before carry on as a segment
                size = 2;
                return line();
            }
            // abc × ac: out of the edge ac, in the triangle's plane
            double ex1 = ny * acz - nz * acy, ey1 = nz * acx - nx * acz, ez1 = nx * acy - ny * acx;
            if (ex1 * aox + ey1 * aoy + ez1 * aoz > 0.0) {
                if (acx * aox + acy * aoy + acz * aoz > 0.0) {
                    // beyond ac: [a, c]
                    simplex[3] = simplex[6];
                    simplex[4] = simplex[7];
                    simplex[5] = simplex[8];
                    size = 2;
                    tripleCross(acx, acy, acz, aox, aoy, aoz);
                    return false;
                }
                size = 2;
                return line();
            }
            // ab × abc: out of the edge ab
            double ex2 = aby * nz - abz * ny, ey2 = abz * nx - abx * nz, ez2 = abx * ny - aby * nx;
            if (ex2 * aox + ey2 * aoy + ez2 * aoz > 0.0) {
                size = 2;
                return line();
            }
            double side = nx * aox + ny * aoy + nz * aoz;
            if (side > 0.0) {
                d[0] = nx;
                d[1] = ny;
                d[2] = nz;
            } else if (side < 0.0) {
                // below: swap b and c so the next tetrahedron is wound the same way
                swap(1, 2);
                d[0] = -nx;
                d[1] = -ny;
                d[2] = -nz;
            } else {
                // in the triangle itself
                return true;
            }
            return false;
        }

        private boolean tetrahedron() {
            // the three faces through the newest point, each turned away from the point it leaves out
            if (outside(1, 2, 3)) {
                return reduceTo(1, 2);
            }
            if (outside(2, 3, 1)) {
                return reduceTo(2, 3);
            }
            if (outside(3, 1, 2)) {
                return reduceTo(3, 1);
            }
            return true;
        }

        /** Whether the origin is beyond the face through the newest point, {@code b} and {@code c}, away from {@code other}. */
        private boolean outside(int b, int c, int other) {
            double ax = simplex[0], ay = simplex[1], az = simplex[2];
            double abx = simplex[b * 3] - ax, aby = simplex[b * 3 + 1] - ay, abz = simplex[b * 3 + 2] - az;
            double acx = simplex[c * 3] - ax, acy = simplex[c * 3 + 1] - ay, acz = simplex[c * 3 + 2] - az;
            double nx = aby * acz - abz * acy, ny = abz * acx - abx * acz, nz = abx * acy - aby * acx;
            double toOther = nx * (simplex[other * 3] - ax)
                    + ny * (simplex[other * 3 + 1] - ay)
                    + nz * (simplex[other * 3 + 2] - az);
            double toOrigin = -(nx * ax + ny * ay + nz * az);
            return toOther > 0.0 ? toOrigin < 0.0 : toOrigin > 0.0;
        }

        /** Keeps the newest point and {@code b}, {@code c} as a triangle, and reduces that. */
        private boolean reduceTo(int b, int c) {
            double[] keep = new double[6];
            System.arraycopy(simplex, b * 3, keep, 0, 3);
            System.arraycopy(simplex, c * 3, keep, 3, 3);
            System.arraycopy(keep, 0, simplex, 3, 6);
            size = 3;
            return triangle();
        }

        private void swap(int i, int j) {
            for (int k = 0; k < 3; k++) {
                double t = simplex[i * 3 + k];
                simplex[i * 3 + k] = simplex[j * 3 + k];
                simplex[j * 3 + k] = t;
            }
        }

        /** {@code d = (u × v) × u}: across {@code u}, toward {@code v}. */
        private void tripleCross(double ux, double uy, double uz, double vx, double vy, double vz) {
            double wx = uy * vz - uz * vy, wy = uz * vx - ux * vz, wz = ux * vy - uy * vx;
            d[0] = wy * uz - wz * uy;
            d[1] = wz * ux - wx * uz;
            d[2] = wx * uy - wy * ux;
        }

        private static double lengthSqr(double[] v) {
            return v[0] * v[0] + v[1] * v[1] + v[2] * v[2];
        }
    }

    /** The world-space box around a shape, for asking a broad phase. */
    public static AABB bounds(EsShape shape, double cx, double cy, double cz) {
        double r = shape.boundingRadius();
        return new AABB(cx - r, cy - r, cz - r, cx + r, cy + r, cz + r);
    }

    /**
     * The face of a box a query ran into — Unreal's {@code FindGeometryOpposingNormal} for a box
     * (Chaos {@code TAABB}): of the faces the contact's own normal leans out of, the one whose outward
     * normal most opposes the query's direction. On a face, that face; on an edge or a corner, where the
     * contact's normal leans out of two or three, the face the query ran into hardest.
     *
     * @param contact the contact's normal in the box's own frame, written over with the face's
     * @return {@code contact}, unchanged when it leans out of no face
     */
    public static Vector3f opposingFace(Vector3f contact, double dx, double dy, double dz) {
        final float small = 1.0E-4f; // UE_KINDA_SMALL_NUMBER
        int axis = -1;
        float sign = 0f;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            float n = contact.get(i);
            double along = i == 0 ? dx : i == 1 ? dy : dz;
            if (n > small && along < best) {
                best = along;
                axis = i;
                sign = 1f;
            } else if (n < -small && -along < best) {
                best = -along;
                axis = i;
                sign = -1f;
            }
        }
        return axis < 0 ? contact : contact.zero().setComponent(axis, sign);
    }

    /**
     * Which faces of {@code box} the point {@code (x, y, z)} lies on, as a normal leaning out of each —
     * the contact's normal for a point on the surface with nothing else to say which way it faces.
     */
    public static Vector3f facesAt(AABB box, double x, double y, double z) {
        final double eps = 1.0E-6;
        return new Vector3f(
                side(x, box.minX, box.maxX, eps), side(y, box.minY, box.maxY, eps), side(z, box.minZ, box.maxZ, eps));
    }

    private static float side(double v, double min, double max, double eps) {
        return Math.abs(v - max) < eps ? 1f : Math.abs(v - min) < eps ? -1f : 0f;
    }
}
