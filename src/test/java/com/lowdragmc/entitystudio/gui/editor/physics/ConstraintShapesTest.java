package com.lowdragmc.entitystudio.gui.editor.physics;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointAngles;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.SwingShape;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>What the viewport draws of a joint's limits is what the joint holds</b> (doc 56 §17.12): every point on the drawn cone
 * measures, the way {@link JointAngles} measures a joint, exactly at the limit.
 */
class ConstraintShapesTest {

    private static ConstraintProfile swings(JointMotion m1, float a1, JointMotion m2, float a2, SwingShape shape) {
        ConstraintProfile p = new ConstraintProfile();
        p.swing1Motion = m1;
        p.swing1Limit = a1;
        p.swing2Motion = m2;
        p.swing2Limit = a2;
        p.swingShape = shape;
        return p;
    }

    /** The joint's reading of a child whose x points along {@code direction}: the shortest turn there is a pure swing. */
    private static JointAngles measured(Vector3f direction) {
        Quaternionf swing = new Quaternionf().rotationTo(1, 0, 0, direction.x, direction.y, direction.z);
        return new JointAngles().set(swing);
    }

    @Test
    void theEllipsesRimMeasuresOnTheEllipseAllTheWayRound() {
        ConstraintProfile p = swings(JointMotion.LIMITED, 40, JointMotion.LIMITED, 20, SwingShape.ELLIPSE);
        List<Vector3f> rim = ConstraintShapes.swingRim(p, 40);
        assertEquals(41, rim.size(), "closed: the last point is the first");
        float a1 = (float) Math.toRadians(40), a2 = (float) Math.toRadians(20);
        for (Vector3f point : rim) {
            JointAngles angles = measured(point);
            float u = angles.swing1 / a1, v = angles.swing2 / a2;
            assertEquals(1, u * u + v * v, 1e-3f, "on the limit at " + point);
            assertEquals(0, angles.twist, 1e-4f);
        }
        // at the start it is swing 1 alone, toward +y
        assertTrue(
                rim.getFirst().y > 0.6f && Math.abs(rim.getFirst().z) < 1e-5f,
                "swing 1 turns x toward y: " + rim.getFirst());
    }

    @Test
    void thePyramidsRimMeasuresOnTheRectangleAndReachesFurtherDiagonally() {
        ConstraintProfile p = swings(JointMotion.LIMITED, 45, JointMotion.LIMITED, 30, SwingShape.PYRAMID);
        float a1 = (float) Math.toRadians(45), a2 = (float) Math.toRadians(30);
        float widest = 0;
        for (Vector3f point : ConstraintShapes.swingRim(p, 64)) {
            JointAngles angles = measured(point);
            assertEquals(
                    1,
                    Math.max(Math.abs(angles.swing1) / a1, Math.abs(angles.swing2) / a2),
                    1e-3f,
                    "on an edge: " + point);
            widest = Math.max(widest, angles.swing);
        }
        assertTrue(
                widest > Math.toRadians(45) + 0.1f,
                "its corners are past either limit alone: " + Math.toDegrees(widest));
    }

    @Test
    void oneSwingLimitedAndTheOtherLockedIsAFlatFanAndBothFreeOrLockedDrawNoCone() {
        ConstraintProfile fan = swings(JointMotion.LIMITED, 60, JointMotion.LOCKED, 0, SwingShape.ELLIPSE);
        for (Vector3f point : ConstraintShapes.swingRim(fan, 32)) {
            assertEquals(0, point.z, 1e-5f, "swing 2 locked: it stays in the xy plane");
            assertTrue(Math.abs(measured(point).swing1) <= Math.toRadians(60) + 1e-3f);
        }
        assertTrue(
                ConstraintShapes.swingRim(swings(JointMotion.FREE, 0, JointMotion.FREE, 0, SwingShape.ELLIPSE), 8)
                        .isEmpty(),
                "a sphere instead");
        assertTrue(
                ConstraintShapes.swingRim(swings(JointMotion.LOCKED, 0, JointMotion.LOCKED, 0, SwingShape.ELLIPSE), 8)
                        .isEmpty());
    }

    @Test
    void oneSwingLimitedAndTheOtherFreeIsABandAsMineBox3dsDualConeHoldsIt() {
        // MineBox3D's b3GetDualConeAngle: swing 1 limited with swing 2 free holds asin(x · y) — x's lean toward y —
        // whatever
        // way swing 2 has turned it; measured here off the direction itself, not through the swing-twist reading
        ConstraintProfile p = swings(JointMotion.LIMITED, 30, JointMotion.FREE, 0, SwingShape.ELLIPSE);
        assertEquals(1, ConstraintShapes.band(p));
        List<List<Vector3f>> rims = ConstraintShapes.swingRims(p, 32);
        assertEquals(2, rims.size(), "the band's two edges");
        for (List<Vector3f> rim : rims) {
            for (Vector3f point : rim) {
                assertEquals(30, Math.toDegrees(Math.abs(Math.asin(point.y))), 1e-3, "on the limit at " + point);
            }
        }
        // swing 2 turned it 90°: x now leans 25° toward y from where z was — inside, though the swing reads 45°-odd
        Vector3f side = new Vector3f(0, (float) Math.sin(Math.toRadians(25)), (float) Math.cos(Math.toRadians(25)));
        assertFalse(ConstraintShapes.swingPast(p, measured(side)));
        Vector3f over = new Vector3f(0, (float) Math.sin(Math.toRadians(35)), (float) Math.cos(Math.toRadians(35)));
        assertTrue(ConstraintShapes.swingPast(p, measured(over)));

        ConstraintProfile two = swings(JointMotion.FREE, 0, JointMotion.LIMITED, 20, SwingShape.ELLIPSE);
        assertEquals(2, ConstraintShapes.band(two));
        for (Vector3f point : ConstraintShapes.swingRims(two, 16).getFirst()) {
            assertEquals(20, Math.toDegrees(Math.abs(Math.asin(point.z))), 1e-3, "swing 2's band leans toward z");
        }
        assertEquals(
                0,
                ConstraintShapes.band(swings(JointMotion.LIMITED, 30, JointMotion.LOCKED, 0, SwingShape.ELLIPSE)),
                "the other locked: a fan, not a band");
    }

    @Test
    void theTwistFanRunsFromTheLowerLimitToTheUpperTheWayTheJointCountsIt() {
        ConstraintProfile p = new ConstraintProfile();
        p.twistMotion = JointMotion.LIMITED;
        p.lowerTwistLimit = -20;
        p.upperTwistLimit = 120;
        List<Vector3f> arc = ConstraintShapes.twistArc(p, 28);
        assertEquals(29, arc.size());
        for (int i : new int[] {0, 28}) {
            float degrees = i == 0 ? -20 : 120;
            Vector3f y = arc.get(i);
            // the child turned by this much about x carries its y here, and the joint reads the same twist back
            Quaternionf twist = new Quaternionf().rotationAxis((float) Math.toRadians(degrees), 1, 0, 0);
            assertTrue(twist.transform(new Vector3f(0, 1, 0)).distance(y) < 1e-5f, degrees + "° at " + y);
            assertEquals(degrees, Math.toDegrees(new JointAngles().set(twist).twist), 1e-3);
        }
        p.twistMotion = JointMotion.FREE;
        List<Vector3f> round = ConstraintShapes.twistArc(p, 16);
        assertTrue(round.getFirst().distance(round.getLast()) < 1e-5f, "free: all the way round");
        p.twistMotion = JointMotion.LOCKED;
        assertTrue(ConstraintShapes.twistArc(p, 16).isEmpty());
    }

    @Test
    void aJointPastItsLimitIsMarkedByTheShapeThatHoldsIt() {
        // 40° on both swings: inside the 45° pyramid, outside the 45° ellipse
        Vector3f diagonal = ConstraintShapes.direction((float) Math.toRadians(40), (float) Math.toRadians(40));
        JointAngles angles = measured(diagonal);
        assertTrue(ConstraintShapes.swingPast(
                swings(JointMotion.LIMITED, 45, JointMotion.LIMITED, 45, SwingShape.ELLIPSE), angles));
        assertFalse(ConstraintShapes.swingPast(
                swings(JointMotion.LIMITED, 45, JointMotion.LIMITED, 45, SwingShape.PYRAMID), angles));
        assertFalse(
                ConstraintShapes.swingPast(
                        swings(JointMotion.FREE, 0, JointMotion.FREE, 0, SwingShape.ELLIPSE), angles),
                "nothing limited, nothing to pass");

        ConstraintProfile knee = new ConstraintProfile();
        knee.twistMotion = JointMotion.LIMITED;
        knee.lowerTwistLimit = 0;
        knee.upperTwistLimit = 140;
        JointAngles bent = new JointAngles().set(new Quaternionf().rotationAxis((float) Math.toRadians(90), 1, 0, 0));
        JointAngles back = new JointAngles().set(new Quaternionf().rotationAxis((float) Math.toRadians(-10), 1, 0, 0));
        assertFalse(ConstraintShapes.twistPast(knee, bent));
        assertTrue(ConstraintShapes.twistPast(knee, back), "below an uneven range's lower limit");
    }
}
