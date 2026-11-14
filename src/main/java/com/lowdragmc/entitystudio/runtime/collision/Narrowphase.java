package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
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
                };
        return outside * outside;
    }

    /** Squared distance from a point to a box; zero inside. */
    public static double pointDistanceSqr(double x, double y, double z, AABB box) {
        double dx = Math.max(Math.max(box.minX - x, 0.0), x - box.maxX);
        double dy = Math.max(Math.max(box.minY - y, 0.0), y - box.maxY);
        double dz = Math.max(Math.max(box.minZ - z, 0.0), z - box.maxZ);
        return dx * dx + dy * dy + dz * dz;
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
