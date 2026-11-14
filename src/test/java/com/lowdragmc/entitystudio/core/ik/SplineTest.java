package com.lowdragmc.entitystudio.core.ik;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The spline under Spline IK, against the rules Unreal's {@code FInterpCurveVector} follows.
 *
 * <p>Two of those rules get a test each because both are invisible in a picture of a curve that looks fine: the zero
 * tangents at the ends, and parameter not being distance, the reason the arc-length table exists.
 */
class SplineTest {

    private static final float EPS = 1e-3f;

    private static Spline through(Vector3f... points) {
        Spline spline = new Spline();
        for (Vector3f at : points) {
            spline.add(at);
        }
        spline.build();
        return spline;
    }

    /** The curve passes through every control point it was given. */
    @Test
    void theCurvePassesThroughItsPoints() {
        Spline spline = through(
                new Vector3f(0f, 0f, 0f), new Vector3f(1f, 1f, 0f), new Vector3f(2f, 0f, 0f), new Vector3f(3f, 1f, 0f));

        for (int i = 0; i < spline.count(); i++) {
            Vector3f at = spline.eval(i, new Vector3f());
            assertEquals(0f, at.distance(spline.point(i)), EPS, "key " + i);
        }
    }

    /**
     * The ends are stationary. Unreal's {@code AutoSetTangents} gives the first and last keys a tangent of zero, so
     * the curve leaves the first point along the chain rather than along the line to the second. Measured as a curve
     * that stays nearer its first point just after the start than a straight run would.
     */
    @Test
    void theEndsLeaveWithZeroTangent() {
        Spline spline = through(new Vector3f(0f, 0f, 0f), new Vector3f(1f, 0f, 0f), new Vector3f(2f, 0f, 0f));

        Vector3f justAfterStart = spline.eval(0.1f, new Vector3f());
        // a Hermite segment with a zero start tangent moves as t², so a tenth of the way along the
        // parameter it has covered far less than a tenth of the segment
        assertTrue(
                justAfterStart.x < 0.05f,
                "a zero start tangent creeps away from the first point, got " + justAfterStart);
    }

    /** A straight run of points has the length of the line through them. */
    @Test
    void aStraightCurveIsAsLongAsItLooks() {
        Spline spline = through(
                new Vector3f(0f, 0f, 0f), new Vector3f(1f, 0f, 0f), new Vector3f(2f, 0f, 0f), new Vector3f(3f, 0f, 0f));

        assertEquals(3f, spline.length(), 0.02f);
    }

    /** A curved one is longer than the straight line between its ends. */
    @Test
    void aBentCurveIsLongerThanItsChord() {
        Spline spline = through(new Vector3f(0f, 0f, 0f), new Vector3f(1f, 1f, 0f), new Vector3f(2f, 0f, 0f));

        assertTrue(spline.length() > 2.2f, "a curve through a bend is longer than 2, got " + spline.length());
    }

    /**
     * Walking by distance, which parameter cannot do: stepping a bone's length along the curve must give a point that
     * far away. On a bent curve the same step in the parameter gives something else, and the bones would stretch and
     * squash as the curve bends.
     */
    @Test
    void steppingBySphereIntersectionKeepsTheDistance() {
        Spline spline = through(
                new Vector3f(0f, 0f, 0f),
                new Vector3f(1f, 1.5f, 0f),
                new Vector3f(2f, 0f, 0f),
                new Vector3f(3f, 1.5f, 0f));

        int[] cursor = {0};
        Vector3f previous = spline.eval(0f, new Vector3f());
        float worst = 0f;
        for (int step = 0; step < 4; step++) {
            float param = spline.findParamAtFirstSphereIntersection(previous, 0.5f, cursor);
            Vector3f at = spline.eval(param, new Vector3f());
            worst = Math.max(worst, Math.abs(at.distance(previous) - 0.5f));
            previous = at;
        }
        // Tighter than the table's spacing (a fiftieth of a block), the point of interpolating between two entries
        // rather than taking the nearer: table points alone are accurate to half a spacing, and a looser tolerance
        // cannot tell the two apart.
        assertTrue(worst < 0.005f, "each step is half a block along, worst error " + worst);
    }

    /** Asking for a step past the end gives the end, and the cursor goes back to the start. */
    @Test
    void steppingPastTheEndGivesTheEnd() {
        Spline spline = through(new Vector3f(0f, 0f, 0f), new Vector3f(1f, 0f, 0f));

        int[] cursor = {0};
        float param = spline.findParamAtFirstSphereIntersection(new Vector3f(0f, 0f, 0f), 99f, cursor);

        assertEquals(spline.totalParam(), param, EPS);
        assertEquals(0, cursor[0], "the cursor is reset, so the next chain starts from the beginning");
    }

    /** Fewer than two points is not a curve, and must not pretend to be one. */
    @Test
    void aSinglePointIsNotACurve() {
        Spline spline = through(new Vector3f(1f, 2f, 3f));
        assertEquals(0f, spline.length(), EPS);
        assertEquals(0f, spline.totalParam(), EPS);
        assertEquals(0f, spline.eval(0.5f, new Vector3f()).distance(new Vector3f(1f, 2f, 3f)), EPS);
    }

    /** {@code clear()} forgets the curve, its length and its table. */
    @Test
    void clearForgetsEverything() {
        Spline spline = through(new Vector3f(0f, 0f, 0f), new Vector3f(2f, 0f, 0f));
        spline.clear();
        assertEquals(0, spline.count());
        assertEquals(0f, spline.length(), EPS);
    }
}
