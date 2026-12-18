package com.lowdragmc.entitystudio.runtime.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.minebox3d.physics.Geometry;
import java.util.Random;
import java.util.function.DoubleUnaryOperator;
import java.util.function.ToDoubleFunction;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

/**
 * A collider's shape met by a ray worked out in Java, as Box3D's ray cast meets it (doc 83 §14.4). Each convex shape
 * against a ray that comes into it somewhere along the part asked: the least of a convex distance along the segment,
 * found by narrowing in — no shape's ray arithmetic.
 */
class RayShapeTest {

    private static final int RAYS = 20_000;

    @Test
    void aSphereIsMetWhereTheRayComesWithinItsRadius() {
        Vector3d c = new Vector3d(0.3, -0.2, 0.5);
        agrees(new RayShape.Sphere(c.x, c.y, c.z, 1.2), p -> p.distance(c) - 1.2);
    }

    @Test
    void aCapsuleIsMetWhereTheRayComesWithinItsRadiusOfItsSpine() {
        Vector3d a = new Vector3d(0, -0.8, 0), b = new Vector3d(0, 0.8, 0);
        agrees(new RayShape.Capsule(a.x, a.y, a.z, b.x, b.y, b.z, 0.6), p -> toSegment(p, a, b) - 0.6);
        Vector3d tiltedA = new Vector3d(-1, 0.4, 0.3), tiltedB = new Vector3d(0.9, -0.5, -0.7);
        agrees(
                new RayShape.Capsule(tiltedA.x, tiltedA.y, tiltedA.z, tiltedB.x, tiltedB.y, tiltedB.z, 0.35),
                p -> toSegment(p, tiltedA, tiltedB) - 0.35);
        Vector3d point = new Vector3d(0.2, 0.1, 0);
        agrees(new RayShape.Capsule(0.2, 0.1, 0, 0.2, 0.1, 0, 0.9), p -> p.distance(point) - 0.9);
    }

    @Test
    void aBoxIsMetWhereTheRayComesIntoIt() {
        agrees(new RayShape.Box(0.5, 1.5, 0.25), p -> box(p, 0.5, 1.5, 0.25));
        Quaterniond turn = new Quaterniond().rotateXYZ(0.4, -1.1, 0.7);
        Vector3d centre = new Vector3d(0.4, -0.3, 0.2);
        RayShape turned = RayShape.of(new Geometry.Box(
                0.8f,
                0.3f,
                1.1f,
                (float) centre.x,
                (float) centre.y,
                (float) centre.z,
                (float) turn.x,
                (float) turn.y,
                (float) turn.z,
                (float) turn.w));
        assertNotNull(turned);
        agrees(turned, p -> box(turn.transformInverse(new Vector3d(p).sub(centre)), 0.8, 0.3, 1.1));
    }

    @Test
    void aHullOfABoxsCornersIsTheBox() {
        RayShape.Hull hull = RayShape.Hull.of(new float[] {
            -0.5f, -1.5f, -0.25f, 0.5f, -1.5f, -0.25f, 0.5f, 1.5f, -0.25f, -0.5f, 1.5f, -0.25f, -0.5f, -1.5f, 0.25f,
            0.5f, -1.5f, 0.25f, 0.5f, 1.5f, 0.25f, -0.5f, 1.5f, 0.25f
        });
        assertNotNull(hull);
        agrees(hull, p -> box(p, 0.5, 1.5, 0.25));
    }

    @Test
    void aTetrahedronIsMetWhereTheRayComesIntoIt() {
        Vector3d a = new Vector3d(-1, -0.5, -0.8), b = new Vector3d(1.2, -0.4, -0.6);
        Vector3d c = new Vector3d(0.1, -0.6, 1.1), d = new Vector3d(0.2, 1.3, 0.1);
        RayShape.Hull hull = RayShape.Hull.of(new float[] {
            (float) a.x,
            (float) a.y,
            (float) a.z,
            (float) b.x,
            (float) b.y,
            (float) b.z,
            (float) c.x,
            (float) c.y,
            (float) c.z,
            (float) d.x,
            (float) d.y,
            (float) d.z,
            // inside it: no corner of the hull
            0.1f,
            -0.2f,
            0.05f
        });
        assertNotNull(hull);
        agrees(hull, p -> outsideOf(p, a, b, c, d));
    }

    @Test
    void aShapeWhereItStandsIsAskedInItsOwnFrame() {
        Quaternionf turn = new Quaternionf().rotateXYZ(0.9f, 0.3f, -0.6f);
        Vector3d at = new Vector3d(1.0E6 + 0.3, 70.25, -2.0E6 + 0.7);
        RayShape.Placed placed = RayShape.at(new RayShape.Box(0.5, 1.5, 0.25), at, turn);
        Quaterniond exact = new Quaterniond(turn.x, turn.y, turn.z, turn.w);
        RayShape.Box box = new RayShape.Box(0.5, 1.5, 0.25);
        Random random = new Random(144L);
        int met = 0;
        for (int i = 0; i < RAYS; i++) {
            Vector3d o = new Vector3d(at).add(random.nextDouble() * 6 - 3, random.nextDouble() * 6 - 3, 0);
            o.z += random.nextDouble() * 6 - 3;
            Vector3d d = new Vector3d(random.nextDouble() * 6 - 3, random.nextDouble() * 6 - 3, 0);
            d.z = random.nextDouble() * 6 - 3;
            double before = random.nextDouble();
            Vector3d localO = exact.transformInverse(new Vector3d(o).sub(at));
            Vector3d localD = exact.transformInverse(new Vector3d(d));
            boolean expected = box.meets(localO.x, localO.y, localO.z, localD.x, localD.y, localD.z, before);
            assertEquals(expected, placed.meets(o.x, o.y, o.z, d.x, d.y, d.z, before), "ray " + i);
            met += expected ? 1 : 0;
        }
        assertTrue(met > RAYS / 100 && met < RAYS - RAYS / 100, "met " + met);
    }

    /**
     * Where it stands, every kind of shape answers each ray as the shape itself does in its own frame: a ray its sphere
     * turns away before the shape is asked would have missed the shape too — off the shape's own centre, along a tilted
     * capsule, a box moved and turned inside its frame, a hull away from its points' zero.
     */
    @Test
    void aRayTheBoundingSphereTurnsAwayMissesTheShapeToo() {
        Quaternionf inner = new Quaternionf().rotateXYZ(-0.4f, 1.1f, 0.2f);
        RayShape hull = RayShape.Hull.of(
                new float[] {1.5f, 0.2f, -0.6f, 2.6f, 0.1f, -0.4f, 2.1f, 1.3f, -0.5f, 1.8f, 0.6f, 0.4f, 2.4f, 0.9f, 0.3f
                });
        RayShape[] shapes = {
            new RayShape.Sphere(0.9, -0.4, 0.6, 0.7),
            new RayShape.Capsule(-1.2, -0.3, 0.4, 0.8, 1.1, -0.5, 0.35),
            new RayShape.Box(0.5, 1.5, 0.25),
            RayShape.of(new Geometry.Box(0.4f, 0.9f, 0.3f, 1.5f, -0.5f, 0.7f, inner.x, inner.y, inner.z, inner.w)),
            hull
        };
        Quaternionf turn = new Quaternionf().rotateXYZ(0.9f, 0.3f, -0.6f);
        Quaterniond exact = new Quaterniond(turn.x, turn.y, turn.z, turn.w);
        Vector3d at = new Vector3d(1.0E6 + 0.3, 70.25, -2.0E6 + 0.7);
        Random random = new Random(1_486L);
        for (RayShape shape : shapes) {
            assertNotNull(shape);
            RayShape.Placed placed = RayShape.at(shape, at, turn);
            Vector3d bound = exact.transform(new Vector3d(shape.boundX, shape.boundY, shape.boundZ))
                    .add(at);
            double reach = shape.boundRadius * 1.3;
            int met = 0;
            for (int i = 0; i < RAYS; i++) {
                Vector3d o = new Vector3d(at)
                        .add(random.nextDouble() * 8 - 4, random.nextDouble() * 8 - 4, random.nextDouble() * 8 - 4);
                // every other one aimed about the bounding sphere, through it and just past it
                Vector3d d = i % 2 == 0
                        ? new Vector3d(
                                random.nextDouble() * 8 - 4, random.nextDouble() * 8 - 4, random.nextDouble() * 8 - 4)
                        : new Vector3d(bound)
                                .add(
                                        (random.nextDouble() * 2 - 1) * reach,
                                        (random.nextDouble() * 2 - 1) * reach,
                                        (random.nextDouble() * 2 - 1) * reach)
                                .sub(o)
                                .mul(1.3);
                double before = random.nextDouble();
                Vector3d localO = exact.transformInverse(new Vector3d(o).sub(at));
                Vector3d localD = exact.transformInverse(new Vector3d(d));
                boolean expected = shape.meets(localO.x, localO.y, localO.z, localD.x, localD.y, localD.z, before);
                assertEquals(
                        expected,
                        placed.meets(o.x, o.y, o.z, d.x, d.y, d.z, before),
                        shape.getClass().getSimpleName() + ", ray " + i);
                met += expected ? 1 : 0;
            }
            assertTrue(met > RAYS / 50 && met < RAYS / 2, shape.getClass().getSimpleName() + " met " + met);
        }
    }

    @Test
    void aRayStartingInsideMeetsAtOnce() {
        RayShape[] shapes = {
            new RayShape.Sphere(0, 0, 0, 1),
            new RayShape.Capsule(0, -1, 0, 0, 1, 0, 0.5),
            new RayShape.Box(1, 1, 1),
            RayShape.Hull.of(new float[] {-1, -1, -1, 1, -1, -1, 0, 1, -1, 0, 0, 1})
        };
        for (RayShape shape : shapes) {
            assertNotNull(shape);
            assertTrue(shape.meets(0, 0, 0, 5, 0, 0, 1.0E-9), shape.getClass().getSimpleName());
            assertTrue(
                    shape.meets(0.1, -0.1, 0, 0, 5, 3, 1.0E-9), shape.getClass().getSimpleName() + ", turned");
        }
    }

    /** Met at a fraction of exactly {@code before} is met after it: the blast's slack is counted from there. */
    @Test
    void aRayIsMetOnlyBeforeWhereItIsCut() {
        RayShape[] shapes = {
            new RayShape.Sphere(0, 0, 0, 1),
            new RayShape.Capsule(0, -1, 0, 0, 1, 0, 1),
            new RayShape.Box(1, 1, 1),
            RayShape.Hull.of(
                    new float[] {-1, -1, -1, 1, -1, -1, 1, 1, -1, -1, 1, -1, -1, -1, 1, 1, -1, 1, 1, 1, 1, -1, 1, 1})
        };
        for (RayShape shape : shapes) {
            String name = shape.getClass().getSimpleName();
            // from x -3 along +4: comes to the surface at x -1, half way
            assertFalse(shape.meets(-3, 0, 0, 4, 0, 0, 0.5), name);
            assertTrue(shape.meets(-3, 0, 0, 4, 0, 0, 0.5001), name);
            assertFalse(shape.meets(-3, 0, 0, -4, 0, 0, 1), name + ", going away");
            assertFalse(shape.meets(-3, 2.5, 0, 6, 0, 0, 1), name + ", passing over it");
        }
    }

    @Test
    void pointsInOnePlaneMakeNoHull() {
        assertNull(RayShape.Hull.of(new float[] {0, 0, 0, 1, 0, 0, 1, 0, 1, 0, 0, 1}));
        assertNull(RayShape.Hull.of(new float[] {0, 0, 0, 1, 1, 1}));
    }

    @Test
    void aGeometryOfOursIsOneOfItsShapes() {
        assertTrue(RayShape.of(new Geometry.Sphere(0, 0, 0, 1)) instanceof RayShape.Sphere);
        assertTrue(RayShape.of(new Geometry.Capsule(0, -1, 0, 0, 1, 0, 1)) instanceof RayShape.Capsule);
        assertTrue(RayShape.of(Geometry.Box.of(1, 2, 3)) instanceof RayShape.Box, "a box at the origin, not turned");
        RayShape moved = RayShape.of(Geometry.Box.of(1, 1, 1, 5, 0, 0));
        assertNotNull(moved);
        assertTrue(moved.meets(5, 3, 0, 0, -6, 0, 1));
        assertFalse(moved.meets(0, 3, 0, 0, -6, 0, 1));
    }

    /**
     * Random rays at {@code shape} agree with {@code outside}, a convex function of a point that is not above 0 just
     * inside the shape; a ray whose closest pass is too near the surface to tell is left out.
     */
    private static void agrees(RayShape shape, ToDoubleFunction<Vector3d> outside) {
        Random random = new Random(83_144L + shape.getClass().getName().hashCode());
        int met = 0, missed = 0;
        for (int i = 0; i < RAYS; i++) {
            Vector3d o = new Vector3d(random.nextDouble() * 6 - 3, random.nextDouble() * 6 - 3, 0);
            o.z = random.nextDouble() * 6 - 3;
            Vector3d d = new Vector3d(random.nextDouble() * 8 - 4, random.nextDouble() * 8 - 4, 0);
            d.z = random.nextDouble() * 8 - 4;
            double before = random.nextDouble();
            double least = least(t -> outside.applyAsDouble(new Vector3d(o).fma(t, d)), before);
            if (Math.abs(least) < 1.0E-6) {
                continue;
            }
            boolean expected = least < 0;
            assertEquals(
                    expected,
                    shape.meets(o.x, o.y, o.z, d.x, d.y, d.z, before),
                    "ray " + i + " from " + o + " along " + d + " before " + before);
            if (expected) {
                met++;
            } else {
                missed++;
            }
        }
        assertTrue(met > RAYS / 100 && missed > RAYS / 100, "met " + met + ", missed " + missed);
    }

    /** The least of a convex function on {@code [0, before]}. */
    private static double least(DoubleUnaryOperator f, double before) {
        double lo = 0, hi = before;
        for (int i = 0; i < 200; i++) {
            double a = lo + (hi - lo) / 3, b = hi - (hi - lo) / 3;
            if (f.applyAsDouble(a) <= f.applyAsDouble(b)) {
                hi = b;
            } else {
                lo = a;
            }
        }
        return Math.min(f.applyAsDouble((lo + hi) / 2), Math.min(f.applyAsDouble(0), f.applyAsDouble(before)));
    }

    private static double toSegment(Vector3d p, Vector3d a, Vector3d b) {
        Vector3d ab = new Vector3d(b).sub(a);
        double ll = ab.lengthSquared();
        double t = ll == 0 ? 0 : Math.clamp(new Vector3d(p).sub(a).dot(ab) / ll, 0, 1);
        return p.distance(new Vector3d(a).fma(t, ab));
    }

    /** Not a distance, but convex and not above 0 just inside. */
    private static double box(Vector3d p, double hx, double hy, double hz) {
        return Math.max(Math.abs(p.x) - hx, Math.max(Math.abs(p.y) - hy, Math.abs(p.z) - hz));
    }

    /** The most negative of the four corners' weights for {@code p}, turned round: above 0 outside. */
    private static double outsideOf(Vector3d p, Vector3d a, Vector3d b, Vector3d c, Vector3d d) {
        Vector3d ab = new Vector3d(b).sub(a), ac = new Vector3d(c).sub(a), ad = new Vector3d(d).sub(a);
        Vector3d ap = new Vector3d(p).sub(a);
        double volume = ab.dot(new Vector3d(ac).cross(ad));
        double wb = ap.dot(new Vector3d(ac).cross(ad)) / volume;
        double wc = ab.dot(new Vector3d(ap).cross(ad)) / volume;
        double wd = ab.dot(new Vector3d(ac).cross(ap)) / volume;
        double wa = 1 - wb - wc - wd;
        return -Math.min(Math.min(wa, wb), Math.min(wc, wd));
    }
}
