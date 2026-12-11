package com.lowdragmc.entitystudio.core.collision.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.collision.Triangles;
import com.lowdragmc.entitystudio.core.physics.gen.QuickHull;
import java.util.List;
import java.util.Random;
import java.util.SplittableRandom;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

/** The parts the generator is built from: the model's questions, the smallest shapes, and the cut. */
class FittingPartsTest {

    @Test
    void weldingJoinsAnImportersSplitCornersAndFindsTheModelClosed() {
        TriangleSoup cube = Models.start().box(0, 0, 0, 1, 1, 1).soup();
        assertEquals(8, cube.vertexCount());
        assertEquals(12, cube.triangleCount());
        assertTrue(cube.isClosed());
        assertTrue(cube.isSolid());
        TriangleSoup open = Models.start()
                .box(new Vector3d(), new Vector3d(1, 1, 1), new Quaterniond(), "+y")
                .soup();
        assertFalse(open.isClosed());
        assertEquals(
                2,
                Models.start()
                        .box(0, 0, 0, 1, 1, 1)
                        .box(5, 0, 0, 1, 1, 1)
                        .soup()
                        .pieces()
                        .size());
    }

    @Test
    void theNearestTriangleIsTheOneEveryTriangleWouldSay() {
        TriangleSoup ball =
                Models.start().sphere(new Vector3d(1, 0, 0), 2, 32, 16).soup();
        TriangleBvh tree = new TriangleBvh(ball);
        Random random = new Random(3);
        float[] p = ball.positions();
        int[] t = ball.triangles();
        for (int i = 0; i < 300; i++) {
            double x = random.nextDouble() * 8 - 3, y = random.nextDouble() * 8 - 4, z = random.nextDouble() * 8 - 4;
            double want = Double.MAX_VALUE;
            for (int k = 0; k < t.length; k += 3) {
                int a = t[k] * 3, b = t[k + 1] * 3, c = t[k + 2] * 3;
                want = Math.min(
                        want,
                        Triangles.distanceSqr(
                                x, y, z, p[a], p[a + 1], p[a + 2], p[b], p[b + 1], p[b + 2], p[c], p[c + 1], p[c + 2]));
            }
            assertEquals(want, tree.distanceSqr(x, y, z), 1e-9, "at " + x + ", " + y + ", " + z);
        }
    }

    @Test
    void theWindingNumberIsOneInsideNoneOutsideAndMinusOneInsideOut() {
        // fine enough that far places go through the dipoles
        TriangleSoup ball = Models.start().sphere(new Vector3d(), 1, 64, 32).soup();
        TriangleBvh tree = new TriangleBvh(ball);
        // the dipoles are first order: a couple of percent off, against a threshold of a half
        assertEquals(1, tree.winding(0, 0, 0), 0.05);
        assertEquals(1, tree.winding(0.9, 0, 0), 0.05);
        assertEquals(0, tree.winding(1.1, 0, 0), 0.05);
        assertEquals(0, tree.winding(10, -4, 3), 0.05);
        TriangleBvh inverted = new TriangleBvh(
                Models.start().sphere(new Vector3d(), 1, 64, 32).insideOut().soup());
        assertEquals(-1, inverted.winding(0.2, 0.1, 0), 0.05);
        Random random = new Random(11);
        for (int i = 0; i < 500; i++) {
            double x = random.nextDouble() * 4 - 2, y = random.nextDouble() * 4 - 2, z = random.nextDouble() * 4 - 2;
            double r = Math.sqrt(x * x + y * y + z * z);
            if (Math.abs(r - 1) < 0.05) {
                continue;
            }
            assertEquals(r < 1, tree.winding(x, y, z) > 0.5, "at radius " + r);
        }
    }

    @Test
    void theSmallestSphereAroundPointsOnASphereIsThatSphere() {
        SplittableRandom random = new SplittableRandom(5);
        int count = 2000;
        float[] points = new float[count * 3];
        double[] at = new double[3];
        Fit.Sphere truth = new Fit.Sphere(new Vector3d(1, -2, 0.5), 3);
        for (int i = 0; i < count; i++) {
            truth.sample(random, random.nextDouble(), true, at);
            points[i * 3] = (float) at[0];
            points[i * 3 + 1] = (float) at[1];
            points[i * 3 + 2] = (float) at[2];
        }
        Fit.Sphere fit = Fitters.sphere(points, count);
        assertEquals(3, fit.radius(), 0.01);
        assertTrue(fit.centre().distance(truth.centre()) < 0.01);
        for (int i = 0; i < count; i++) {
            assertEquals(0, fit.outside(points[i * 3], points[i * 3 + 1], points[i * 3 + 2]), 1e-6);
        }
    }

    @Test
    void theSmallestSphereOfFourCornersOfASquareIsNotThrownByThemBeingInOnePlane() {
        float[] square = {0, 0, 0, 2, 0, 0, 2, 0, 2, 0, 0, 2, 1, 0, 1};
        Fit.Sphere fit = Fitters.sphere(square, 5);
        assertEquals(Math.sqrt(2), fit.radius(), 1e-6);
    }

    @Test
    void aTurnedBoxIsFoundFromItsPointsWithinAFewPercent() {
        SplittableRandom random = new SplittableRandom(9);
        Random turns = new Random(13);
        for (int trial = 0; trial < 20; trial++) {
            Quaterniond turn =
                    new Quaterniond().rotateXYZ(turns.nextDouble() * 6, turns.nextDouble() * 6, turns.nextDouble() * 6);
            Fit.Box truth = new Fit.Box(
                    new Vector3d(turns.nextDouble(), turns.nextDouble(), turns.nextDouble()),
                    turn,
                    new Vector3d(0.2 + turns.nextDouble(), 0.2 + turns.nextDouble(), 0.2 + turns.nextDouble()));
            int count = 600;
            float[] points = new float[count * 3];
            double[] at = new double[3];
            for (int i = 0; i < count; i++) {
                truth.sample(random, random.nextDouble(), true, at);
                points[i * 3] = (float) at[0];
                points[i * 3 + 1] = (float) at[1];
                points[i * 3 + 2] = (float) at[2];
            }
            Fit.Box fit = Fitters.box(points, count, QuickHull.build(points, count, 64));
            assertTrue(
                    fit.volume() <= truth.volume() * 1.03,
                    "trial " + trial + ": " + fit.volume() + " for a box of " + truth.volume());
            for (int i = 0; i < count; i++) {
                assertEquals(0, fit.outside(points[i * 3], points[i * 3 + 1], points[i * 3 + 2]), 1e-5);
            }
        }
    }

    @Test
    void aCapsulesPointsGiveBackThatCapsule() {
        SplittableRandom random = new SplittableRandom(21);
        Quaterniond turn = new Quaterniond().rotateX(0.4).rotateZ(-0.9);
        Fit.Capsule truth = new Fit.Capsule(new Vector3d(0.5, 1, -1), turn, 0.4, 1.2);
        int count = 3000;
        float[] points = new float[count * 3];
        double[] at = new double[3];
        for (int i = 0; i < count; i++) {
            truth.sample(random, random.nextDouble(), true, at);
            points[i * 3] = (float) at[0];
            points[i * 3 + 1] = (float) at[1];
            points[i * 3 + 2] = (float) at[2];
        }
        Fit.Capsule fit = Fitters.capsuleAlong(points, count, turn.transform(new Vector3d(0, 1, 0)));
        assertEquals(0.4, fit.radius(), 0.01);
        assertEquals(1.2, fit.halfHeight(), 0.01);
        assertTrue(fit.centre().distance(truth.centre()) < 0.01);
    }

    @Test
    void theFlatHullOfASquareWithPointsInsideAndAlongItsSidesIsItsFourCorners() {
        double[] flat = {0, 0, 1, 0, 2, 0, 2, 1, 2, 2, 1, 2, 0, 2, 0, 1, 1, 1, 0.5, 0.5};
        double[] ring = Fitters.hull2d(flat, flat.length / 2);
        assertEquals(8, ring.length, "four corners");
        double area = 0;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            area += ring[i * 2] * ring[j * 2 + 1] - ring[j * 2] * ring[i * 2 + 1];
        }
        assertEquals(8, area, 1e-12, "counter-clockwise, twice the area");
    }

    @Test
    void aCutKeepsEveryBitOfSurfaceOnOneSideOrTheOther() {
        float[] whole = Decomposer.triangles(
                Models.start().sphere(new Vector3d(), 1, 16, 8).soup());
        for (Vector3d axis : List.of(new Vector3d(1, 0, 0), new Vector3d(1, 1, 0).normalize())) {
            float[][] sides = Decomposer.clip(whole, axis, 0.3);
            assertEquals(area(whole), area(sides[0]) + area(sides[1]), 1e-4);
            for (int i = 0; i < sides[0].length; i += 3) {
                assertTrue(axis.x * sides[0][i] + axis.y * sides[0][i + 1] + axis.z * sides[0][i + 2] <= 0.3 + 1e-5);
            }
            for (int i = 0; i < sides[1].length; i += 3) {
                assertTrue(axis.x * sides[1][i] + axis.y * sides[1][i + 1] + axis.z * sides[1][i + 2] >= 0.3 - 1e-5);
            }
        }
    }

    private static double area(float[] t) {
        double sum = 0;
        for (int i = 0; i + 8 < t.length; i += 9) {
            double ux = t[i + 3] - t[i], uy = t[i + 4] - t[i + 1], uz = t[i + 5] - t[i + 2];
            double vx = t[i + 6] - t[i], vy = t[i + 7] - t[i + 1], vz = t[i + 8] - t[i + 2];
            double x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx;
            sum += Math.sqrt(x * x + y * y + z * z) / 2;
        }
        return sum;
    }

    @Test
    void aBoxThatFillsTheOpenCornerOfAnLIsMeasuredAsFarOff() {
        TriangleSoup l = Models.start().letterL().soup();
        Measure measure = new Measure(l, 0.09);
        Fit.Box around = new Fit.Box(new Vector3d(1, 1, 0.5), new Quaterniond(), new Vector3d(1, 1, 0.5));
        Fit.Box arm = new Fit.Box(new Vector3d(1, 0.5, 0.5), new Quaterniond(), new Vector3d(1, 0.5, 0.5));
        float[] none = new float[0];
        assertTrue(measure.error(around, none, 0, Double.POSITIVE_INFINITY) > 0.2, "a quarter of it is empty");
        assertEquals(0, measure.error(arm, none, 0, Double.POSITIVE_INFINITY), 0.02, "the arm is all solid");
    }
}
