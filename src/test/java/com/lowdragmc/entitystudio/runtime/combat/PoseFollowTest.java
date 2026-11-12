package com.lowdragmc.entitystudio.runtime.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * {@link PoseFollow}: a blade on a joint chain, captured at two poses, rebuilt in between the way an animation is
 * between two keys — so a swing about the shoulder comes back on its arc, not on the chord through the body.
 */
class PoseFollowTest {

    private static final float EPS = 1e-4f;

    /** A hip, a shoulder a block above it, and a hand a block out along the shoulder's +Z. */
    private static final Skeleton ARM =
            new Skeleton(new Joint[] {new Joint("hip", -1), new Joint("shoulder", 0), new Joint("hand", 1)}, bind());

    private static LocalPose bind() {
        LocalPose pose = new LocalPose(3);
        pose.identity();
        pose.setTranslation(1, 0f, 1f, 0f);
        pose.setTranslation(2, 0f, 0f, 1f);
        return pose;
    }

    /** The arm with the shoulder turned {@code degrees} about +Y. */
    private static ModelPose swungBy(float degrees) {
        LocalPose pose = bind();
        Quaternionf turn = new Quaternionf().rotationY((float) Math.toRadians(degrees));
        pose.setRotation(1, turn.x, turn.y, turn.z, turn.w);
        ModelPose model = new ModelPose(3);
        model.computeFrom(ARM, pose);
        return model;
    }

    /** The blade half a block further out from the hand, where the rig stands at {@code rigZ}, captured. */
    private static void capture(PoseFollow follow, float degrees, float rigZ) {
        ModelPose pose = swungBy(degrees);
        Matrix4f rig = new Matrix4f().translation(0f, 0f, rigZ);
        Matrix4f volume = new Matrix4f(rig).mul(pose.matrix(2)).translate(0f, 0f, 0.5f);
        // the volume as a collider gives it: its place and its turn, no size
        Vector3f at = volume.getTranslation(new Vector3f());
        Quaternionf turn = volume.getUnnormalizedRotation(new Quaternionf()).normalize();
        follow.capture(ARM, pose, 2, rig, new Matrix4f().translation(at).rotate(turn), 100.0, 64.0, -50.0);
    }

    @Test
    void theEndsAreTheTwoCaptures() {
        PoseFollow follow = new PoseFollow();
        capture(follow, 0f, 0f);
        capture(follow, 150f, 0.6f);
        double[] at = new double[3];
        Quaternionf turn = new Quaternionf();

        assertTrue(follow.at(0f, at, turn));
        assertEquals(100.0, at[0], EPS);
        assertEquals(65.0, at[1], EPS, "a block up, at the shoulder's height");
        assertEquals(-48.5, at[2], EPS, "a block and a half out along +Z, from the origin it was measured from");

        assertTrue(follow.at(1f, at, turn));
        double angle = Math.toRadians(150);
        assertEquals(100.0 + 1.5 * Math.sin(angle), at[0], EPS);
        assertEquals(-50.0 + 0.6 + 1.5 * Math.cos(angle), at[2], EPS, "turned, and carried with the rig");
        assertEquals(150f, (float) Math.toDegrees(turn.angle()), 0.01f, "turned with the shoulder");
    }

    /**
     * ⭐ The point of it: half way through a 150° swing the blade is half way round the arc — a block and a half from
     * the shoulder — where the straight line between the two ends passes 0.39 from it.
     */
    @Test
    void halfWayThroughASwingIsHalfWayRoundTheArc() {
        PoseFollow follow = new PoseFollow();
        capture(follow, 0f, 0f);
        capture(follow, 150f, 0.6f);
        double[] at = new double[3];
        Quaternionf turn = new Quaternionf();
        assertTrue(follow.at(0.5f, at, turn));

        double shoulderZ = -50.0 + 0.3;
        double out = Math.hypot(at[0] - 100.0, at[2] - shoulderZ);
        assertEquals(1.5, out, EPS, "on the arc, a block and a half from the shoulder carried half way");
        assertEquals(75.0, Math.toDegrees(Math.atan2(at[0] - 100.0, at[2] - shoulderZ)), 0.01, "half way round it");
        assertEquals(75f, (float) Math.toDegrees(turn.angle()), 0.01f);
    }

    /** The arm with the shoulder turned {@code shoulder}° and the hand {@code hand}° about +Y. */
    private static ModelPose posed(float shoulder, float hand) {
        LocalPose pose = bind();
        Quaternionf at = new Quaternionf().rotationY((float) Math.toRadians(shoulder));
        pose.setRotation(1, at.x, at.y, at.z, at.w);
        at.rotationY((float) Math.toRadians(hand));
        pose.setRotation(2, at.x, at.y, at.z, at.w);
        ModelPose model = new ModelPose(3);
        model.computeFrom(ARM, pose);
        return model;
    }

    /** Where the volume is with the rig at {@code rig} turned {@code rigYaw}°, the arm posed, the tail under the hand. */
    private static Matrix4f volumeAt(float rigYaw, Vector3f rig, float shoulder, float hand, Matrix4f tail) {
        return new Matrix4f()
                .translation(rig)
                .rotateY((float) Math.toRadians(rigYaw))
                .mul(posed(shoulder, hand).matrix(2))
                .mul(tail);
    }

    /**
     * ⭐ Everything turning at once — the rig turned and carried, both joints of the chain turning, the volume hung off
     * the hand turned and offset — comes back, a quarter, a half and three quarters of the way, as the animation
     * would have it there with every angle a quarter, a half and three quarters of the way: what an animation's
     * in-between is when each joint turns about one axis.
     */
    @Test
    void aTurnedRigTwoTurningJointsAndATurnedTailComeBackAsTheInBetween() {
        Matrix4f tail = new Matrix4f().translation(0.1f, 0.2f, 0.5f).rotateX(0.4f);
        Vector3f rig0 = new Vector3f();
        Vector3f rig1 = new Vector3f(0.4f, 0f, 0.9f);
        PoseFollow follow = new PoseFollow();
        for (float[] pose : new float[][] {{0f, 0f, 10f}, {60f, 120f, 70f}}) {
            Vector3f rig = pose[0] == 0f ? rig0 : rig1;
            Matrix4f rigMatrix = new Matrix4f().translation(rig).rotateY((float) Math.toRadians(pose[0]));
            Matrix4f volume = volumeAt(pose[0], rig, pose[1], pose[2], tail);
            Vector3f at = volume.getTranslation(new Vector3f());
            Quaternionf turn = volume.getUnnormalizedRotation(new Quaternionf()).normalize();
            follow.capture(
                    ARM,
                    posed(pose[1], pose[2]),
                    2,
                    rigMatrix,
                    new Matrix4f().translation(at).rotate(turn),
                    -30.0,
                    70.0,
                    12.0);
        }
        for (float alpha : new float[] {0.25f, 0.5f, 0.75f}) {
            double[] at = new double[3];
            Quaternionf turn = new Quaternionf();
            assertTrue(follow.at(alpha, at, turn));
            Matrix4f expected =
                    volumeAt(60f * alpha, new Vector3f(rig0).lerp(rig1, alpha), 120f * alpha, 10f + 60f * alpha, tail);
            Vector3f place = expected.getTranslation(new Vector3f());
            assertEquals(-30.0 + place.x, at[0], EPS, alpha + ": x");
            assertEquals(70.0 + place.y, at[1], EPS, alpha + ": y");
            assertEquals(12.0 + place.z, at[2], EPS, alpha + ": z");
            Quaternionf want =
                    expected.getUnnormalizedRotation(new Quaternionf()).normalize();
            assertEquals(1f, Math.abs(want.dot(turn)), 1e-5f, alpha + ": turned as the in-between is");
        }
    }

    @Test
    void twoCapturesOfDifferentJointsAreNotFollowed() {
        PoseFollow follow = new PoseFollow();
        capture(follow, 0f, 0f);
        ModelPose pose = swungBy(30f);
        Matrix4f rig = new Matrix4f();
        follow.capture(ARM, pose, 1, rig, new Matrix4f(rig).mul(pose.matrix(1)), 0, 0, 0);
        assertFalse(follow.ready(), "the shoulder after the hand is not one chain moving");
        assertFalse(follow.at(0.5f, new double[3], new Quaternionf()));
    }

    @Test
    void aCaptureOfNothingBreaksThePair() {
        PoseFollow follow = new PoseFollow();
        capture(follow, 0f, 0f);
        follow.capture(null, null, -1, new Matrix4f(), new Matrix4f(), 0, 0, 0);
        capture(follow, 90f, 0f);
        assertFalse(follow.ready(), "a tick it could not be captured is not followed through");
        capture(follow, 120f, 0f);
        assertTrue(follow.ready(), "and the next two are again");
    }
}
