package com.lowdragmc.entitystudio.core.ik;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** The law-of-cosines solve, against the numbers Unreal's {@code SolveTwoBoneIK} produces. */
class TwoBoneIKTest {

    private static final float EPS = 1e-4f;

    private final TwoBoneIK.Scratch scratch = new TwoBoneIK.Scratch();

    /** A straight leg hanging down from (0,1,0): hip, knee at half, foot at the origin. */
    private static final Vector3f ROOT = new Vector3f(0f, 1f, 0f);

    private static final Vector3f JOINT = new Vector3f(0f, 0.5f, 0f);
    private static final Vector3f END = new Vector3f(0f, 0f, 0f);
    /** In front of the knee: the leg bends forward. */
    private static final Vector3f JOINT_TARGET = new Vector3f(0f, 0.5f, 1f);

    @Test
    void aReachableGoalIsReachedWithBothBonesTheirOwnLength() {
        Vector3f effector = new Vector3f(0.3f, 0.2f, 0f);
        Vector3f joint = new Vector3f();
        Vector3f end = new Vector3f();
        TwoBoneIK.solve(ROOT, JOINT, END, JOINT_TARGET, effector, 0.5f, 0.5f, false, 1f, 1.2f, joint, end, scratch);
        assertEquals(0f, end.distance(effector), EPS, "the end lands on the goal");
        assertEquals(0.5f, joint.distance(ROOT), EPS, "the upper bone keeps its length");
        assertEquals(0.5f, end.distance(joint), EPS, "and so does the lower");
        assertTrue(joint.z > 0.1f, "the knee bent towards the joint target: " + joint);
        // the numbers: cos = (0.25 + 0.73 − 0.25) / (2 × 0.5 × 0.8544) = 0.8544
        Vector3f dir = new Vector3f(effector).sub(ROOT).normalize();
        float along = new Vector3f(joint).sub(ROOT).dot(dir);
        assertEquals(0.5f * 0.8544f, along, 1e-3f, "the knee's distance along the reach line");
    }

    @Test
    void aGoalBeyondReachStraightensTheLimbTowardsIt() {
        Vector3f effector = new Vector3f(0f, -0.5f, 0f); // 1.5 away, the limb is 1
        Vector3f joint = new Vector3f();
        Vector3f end = new Vector3f();
        TwoBoneIK.solve(ROOT, JOINT, END, JOINT_TARGET, effector, 0.5f, 0.5f, false, 1f, 1.2f, joint, end, scratch);
        assertVector(0f, 0f, 0f, end, "the end stops at full extension");
        assertVector(0f, 0.5f, 0f, joint, "with the knee on the line");
    }

    /** A lower bone longer than the upper and a goal close by: the upper bone points AWAY from the goal. */
    @Test
    void aCloseGoalWithALongLowerBoneReversesTheUpperBone() {
        Vector3f root = new Vector3f(0f, 0f, 0f);
        Vector3f jointIn = new Vector3f(0.3f, 0f, 0f);
        Vector3f endIn = new Vector3f(1f, 0f, 0f);
        Vector3f effector = new Vector3f(0.5f, 0f, 0f);
        Vector3f jointTarget = new Vector3f(0.5f, 1f, 0f);
        Vector3f joint = new Vector3f();
        Vector3f end = new Vector3f();
        TwoBoneIK.solve(root, jointIn, endIn, jointTarget, effector, 0.3f, 0.7f, false, 1f, 1.2f, joint, end, scratch);
        assertVector(0.5f, 0f, 0f, end, "reached");
        assertTrue(joint.x < 0f, "the upper bone points behind the root: " + joint);
        assertEquals(0.3f, joint.distance(root), EPS);
        assertEquals(0.7f, end.distance(joint), EPS);
    }

    @Test
    void stretchingLengthensBothBonesPastTheStartRatio() {
        Vector3f effector = new Vector3f(0f, -0.25f, 0f); // 1.25 away: ratio 1.25, half way to 1.5
        Vector3f joint = new Vector3f();
        Vector3f end = new Vector3f();
        TwoBoneIK.solve(ROOT, JOINT, END, JOINT_TARGET, effector, 0.5f, 0.5f, true, 1f, 1.5f, joint, end, scratch);
        // scaling = (1.5 − 1) × clamp((1.25 − 1) / 0.5) = 0.25 ⇒ limb 1.25, exactly the reach
        assertVector(0f, -0.25f, 0f, end, "the stretched limb reaches");
        assertEquals(0.625f, joint.distance(ROOT), EPS, "the upper bone grew by a quarter");
        // and without stretching the same goal is short
        TwoBoneIK.solve(ROOT, JOINT, END, JOINT_TARGET, effector, 0.5f, 0.5f, false, 1f, 1.5f, joint, end, scratch);
        assertVector(0f, 0f, 0f, end);
    }

    /** A joint target ON the reach line says nothing about the bend: any perpendicular will do, and one is chosen. */
    @Test
    void aJointTargetOnTheReachLineStillBendsSomewhere() {
        Vector3f effector = new Vector3f(0f, 0.2f, 0f);
        Vector3f onTheLine = new Vector3f(0f, 0.6f, 0f);
        Vector3f joint = new Vector3f();
        Vector3f end = new Vector3f();
        TwoBoneIK.solve(ROOT, JOINT, END, onTheLine, effector, 0.5f, 0.5f, false, 1f, 1.2f, joint, end, scratch);
        assertEquals(0f, end.distance(effector), EPS);
        assertEquals(0.5f, joint.distance(ROOT), EPS);
        assertTrue(Math.abs(joint.x) + Math.abs(joint.z) > 0.1f, "the knee left the line: " + joint);
        assertFalse(Float.isNaN(joint.x + joint.y + joint.z));
    }

    /** The transforms version turns the bones by the rotation that takes the old direction onto the new. */
    @Test
    void theTransformsVersionTurnsTheBonesOntoTheirNewDirections() {
        Vector3f rootPos = new Vector3f(ROOT);
        Quaternionf rootRot = new Quaternionf();
        Vector3f jointPos = new Vector3f(JOINT);
        Quaternionf jointRot = new Quaternionf();
        Vector3f endPos = new Vector3f(END);
        Vector3f effector = new Vector3f(0.3f, 0.2f, 0f);
        Vector3f outJoint = new Vector3f();
        Vector3f outEnd = new Vector3f();
        TwoBoneIK.solve(
                rootPos,
                rootRot,
                jointPos,
                jointRot,
                endPos,
                JOINT_TARGET,
                effector,
                false,
                1f,
                1.2f,
                outJoint,
                outEnd,
                scratch);
        assertVector(ROOT.x, ROOT.y, ROOT.z, rootPos, "the root does not move");
        assertEquals(0f, jointPos.distance(outJoint), EPS, "the joint moved to the solve");
        assertEquals(0f, endPos.distance(outEnd), EPS, "and the end");
        // the upper bone pointed down (0,−1,0); turned by rootRot it points at the new joint
        Vector3f down = rootRot.transform(new Vector3f(0f, -1f, 0f));
        Vector3f toJoint = new Vector3f(outJoint).sub(ROOT).normalize();
        assertEquals(0f, down.distance(toJoint), 1e-3f, "the upper bone's rotation follows its new direction");
        Vector3f lower = jointRot.transform(new Vector3f(0f, -1f, 0f));
        Vector3f toEnd = new Vector3f(outEnd).sub(outJoint).normalize();
        assertEquals(0f, lower.distance(toEnd), 1e-3f, "and the lower's");
    }

    // ---- IkMath

    @Test
    void findBetweenNormalsTakesOneDirectionOntoTheOther() {
        Quaternionf q =
                IkMath.findBetweenNormals(new Vector3f(0f, -1f, 0f), new Vector3f(1f, 0f, 0f), new Quaternionf());
        Vector3f turned = q.transform(new Vector3f(0f, -1f, 0f));
        assertVector(1f, 0f, 0f, turned);
        // opposite directions: a half turn about the axis Unreal picks (−X for a vector along Y)
        Quaternionf half =
                IkMath.findBetweenNormals(new Vector3f(0f, 1f, 0f), new Vector3f(0f, -1f, 0f), new Quaternionf());
        assertVector(0f, -1f, 0f, half.transform(new Vector3f(0f, 1f, 0f)));
        assertEquals(180f, Math.toDegrees(half.angle()), 1e-2f);
    }

    @Test
    void swingTwistSplitsARotationAboutAnAxis() {
        Vector3f axis = new Vector3f(0f, 1f, 0f);
        // 90° about Y (twist) then 30° about X (swing)
        Quaternionf twistIn = new Quaternionf().rotateY((float) Math.toRadians(90));
        Quaternionf swingIn = new Quaternionf().rotateX((float) Math.toRadians(30));
        Quaternionf q = new Quaternionf(swingIn).mul(twistIn);
        Quaternionf swing = new Quaternionf();
        Quaternionf twist = new Quaternionf();
        IkMath.toSwingTwist(q, axis, swing, twist);
        assertEquals(90f, Math.toDegrees(twist.angle()), 1e-2f, "the twist is the turn about the axis");
        assertEquals(30f, Math.toDegrees(swing.angle()), 1e-2f, "the swing is the rest");
        Quaternionf back = new Quaternionf(swing).mul(twist);
        assertTrue(back.equals(q, 1e-4f), "swing × twist is the rotation again");
    }

    @Test
    void softeningPullsAGoalNearFullExtensionBack() {
        Vector3f root = new Vector3f();
        Vector3f goal = new Vector3f(0f, -1f, 0f); // exactly full extension of a 1-long chain
        Vector3f scratch = new Vector3f();
        IkMath.softenEffector(root, 1f, 0.9f, 1f, goal, scratch);
        assertTrue(goal.length() < 1f && goal.length() > 0.9f, "short of full extension, past the soft start: " + goal);
        Vector3f inside = new Vector3f(0f, -0.5f, 0f);
        IkMath.softenEffector(root, 1f, 0.9f, 1f, inside, scratch);
        assertVector(0f, -0.5f, 0f, inside, "a goal inside the hard zone is untouched");
        Vector3f off = new Vector3f(0f, -1f, 0f);
        IkMath.softenEffector(root, 1f, 1f, 1f, off, scratch);
        assertVector(0f, -1f, 0f, off, "soft percent 1 is off");
    }

    private static void assertVector(float x, float y, float z, Vector3f actual) {
        assertVector(x, y, z, actual, "");
    }

    private static void assertVector(float x, float y, float z, Vector3f actual, String what) {
        assertEquals(x, actual.x, EPS, what + ": x of " + actual);
        assertEquals(y, actual.y, EPS, what + ": y of " + actual);
        assertEquals(z, actual.z, EPS, what + ": z of " + actual);
    }
}
