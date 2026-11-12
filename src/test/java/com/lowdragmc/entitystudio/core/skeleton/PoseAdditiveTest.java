package com.lowdragmc.entitystudio.core.skeleton;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/**
 * Golden-data tests for the additive operators on {@link LocalPose} — design doc 30 §3.1.
 *
 * <p>Every expected value here comes from Unreal's formula, not from running our own code:
 * {@code FTransform::BlendFromIdentityAndAccumulate} ({@code TransformNonVectorized.h:1082-1099}),
 * {@code FAnimationRuntime::ConvertTransformToAdditive} ({@code AnimationRuntime.cpp:1109-1119})
 * and the two mesh-rotation walks ({@code :1171-1177} / {@code :1201-1208}).
 */
public class PoseAdditiveTest {

    private static final float EPS = 1e-5f;

    /** root → spine → arm, the shape every per-bone test in this project uses. */
    private static Skeleton rig() {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        return new Skeleton(joints, new LocalPose(3), Map.of());
    }

    private static LocalPose rotated(int size, int joint, float degrees, float ax, float ay, float az) {
        LocalPose pose = new LocalPose(size);
        Quaternionf q = new Quaternionf().fromAxisAngleDeg(ax, ay, az, degrees);
        pose.setRotation(joint, q.x, q.y, q.z, q.w);
        return pose;
    }

    private static float angleDeg(LocalPose pose, int joint) {
        Quaternionf q = pose.getRotation(joint, new Quaternionf());
        return (float) Math.toDegrees(2.0 * Math.acos(Math.min(1f, Math.abs(q.w))));
    }

    private static void assertRotation(LocalPose expected, LocalPose actual, int joint) {
        Quaternionf e = expected.getRotation(joint, new Quaternionf());
        Quaternionf a = actual.getRotation(joint, new Quaternionf());
        // a quaternion and its negation are the same rotation
        float dot = e.x * a.x + e.y * a.y + e.z * a.z + e.w * a.w;
        assertEquals(1f, Math.abs(dot), 1e-4f, "rotation of joint " + joint + ": " + e + " vs " + a);
    }

    // ============================================================ the additive identity

    /**
     * ⚠️⚠️ The whole reason {@link LocalPose#additiveIdentity()} exists: an additive pose's neutral
     * scale is <b>zero</b>, because applying it multiplies by {@code (1 + delta)}. A pose reset the
     * ordinary way and then accumulated doubles every joint's scale.
     */
    @Test
    void anAdditiveIdentityLeavesTheBasePoseExactlyWhereItWas() {
        LocalPose base = new LocalPose(2);
        base.setTranslation(0, 1, 2, 3);
        base.setScale(0, 2, 3, 4);
        LocalPose delta = new LocalPose(2);
        delta.additiveIdentity();

        base.accumulateAdditive(delta, 1f);

        assertEquals(1f, base.tx(0), EPS);
        assertEquals(2f, base.sx(0), EPS, "an additive identity must not scale the base");
        assertEquals(3f, base.sy(0), EPS);
        assertEquals(4f, base.sz(0), EPS);
        assertEquals(1f, base.rw(0), EPS);
    }

    @Test
    void theOrdinaryIdentityIsNotAnAdditiveIdentity() {
        LocalPose delta = new LocalPose(1);
        delta.identity();
        assertEquals(1f, delta.sx(0), EPS, "the ordinary identity has unit scale");
        delta.additiveIdentity();
        assertEquals(0f, delta.sx(0), EPS, "the additive one has zero scale");
    }

    // ============================================================ accumulate, full weight

    @Test
    void atFullWeightTranslationAddsRotationComposesAndScaleMultipliesOnePlusDelta() {
        LocalPose base = rotated(1, 0, 30f, 0, 1, 0);
        base.setTranslation(0, 1, 0, 0);
        base.setScale(0, 2, 2, 2);

        LocalPose delta = rotated(1, 0, 20f, 0, 1, 0);
        delta.setTranslation(0, 0.5f, 0, 0);
        delta.setScale(0, 0.5f, 0f, -0.5f);

        base.accumulateAdditive(delta, 1f);

        assertEquals(1.5f, base.tx(0), EPS, "translation adds");
        assertEquals(50f, angleDeg(base, 0), 1e-3f, "rotations compose: 30 + 20 about the same axis");
        assertEquals(3f, base.sx(0), EPS, "2 * (1 + 0.5)");
        assertEquals(2f, base.sy(0), EPS, "a zero delta leaves the scale alone");
        assertEquals(1f, base.sz(0), EPS, "2 * (1 - 0.5)");
    }

    /** The delta goes on the left: base first, then delta ({@code TransformNonVectorized.h:1094}). */
    @Test
    void theDeltaIsAppliedAfterTheBaseNotBeforeIt() {
        LocalPose base = rotated(1, 0, 90f, 0, 1, 0);
        LocalPose delta = rotated(1, 0, 90f, 1, 0, 0);

        LocalPose accumulated = new LocalPose(1);
        accumulated.copyFrom(base);
        accumulated.accumulateAdditive(delta, 1f);

        Quaternionf d = delta.getRotation(0, new Quaternionf());
        Quaternionf b = base.getRotation(0, new Quaternionf());
        LocalPose expected = new LocalPose(1);
        Quaternionf composed = new Quaternionf(d).mul(b);
        expected.setRotation(0, composed.x, composed.y, composed.z, composed.w);
        assertRotation(expected, accumulated, 0);

        Quaternionf wrongWay = new Quaternionf(b).mul(d);
        assertTrue(
                Math.abs(composed.x - wrongWay.x)
                                + Math.abs(composed.y - wrongWay.y)
                                + Math.abs(composed.z - wrongWay.z)
                        > 1e-3f,
                "the fixture must be able to tell the two orders apart, or it proves nothing");
    }

    // ============================================================ accumulate, partial weight

    /**
     * ⚠️ A partial weight blends the delta down from the additive identity and only then composes
     * — it does not scale the quaternion's components. Half of a 90° delta is 45°, which component
     * scaling would not give.
     */
    @Test
    void halfWeightIsHalfTheRotationNotHalfTheQuaternion() {
        LocalPose pose = new LocalPose(1);
        LocalPose delta = rotated(1, 0, 90f, 0, 1, 0);

        pose.accumulateAdditive(delta, 0.5f);

        assertEquals(45f, angleDeg(pose, 0), 0.3f, "nlerp from identity at 0.5 is very near 45°");
    }

    @Test
    void halfWeightHalvesTheTranslationAndTheScaleDelta() {
        LocalPose pose = new LocalPose(1);
        pose.setScale(0, 2, 2, 2);
        LocalPose delta = new LocalPose(1);
        delta.additiveIdentity();
        delta.setTranslation(0, 4, 0, 0);
        delta.setScale(0, 1f, 0f, 0f);

        pose.accumulateAdditive(delta, 0.5f);

        assertEquals(2f, pose.tx(0), EPS, "4 * 0.5");
        assertEquals(3f, pose.sx(0), EPS, "2 * (1 + 1 * 0.5)");
    }

    @Test
    void aWeightAtOrBelowTheThresholdContributesNothing() {
        LocalPose pose = new LocalPose(1);
        pose.setTranslation(0, 1, 1, 1);
        LocalPose delta = new LocalPose(1);
        delta.additiveIdentity();
        delta.setTranslation(0, 10, 10, 10);

        pose.accumulateAdditive(delta, 1e-5f);

        assertEquals(1f, pose.tx(0), EPS, "below the relevance threshold the pose is untouched");
    }

    /** A delta whose rotation is on the far side of the hypersphere still shortens, not lengthens. */
    @Test
    void aNegatedDeltaQuaternionTakesTheShortArc() {
        LocalPose delta = rotated(1, 0, 90f, 0, 1, 0);
        delta.setRotation(0, -delta.rx(0), -delta.ry(0), -delta.rz(0), -delta.rw(0));

        LocalPose pose = new LocalPose(1);
        pose.accumulateAdditive(delta, 0.5f);

        assertEquals(45f, angleDeg(pose, 0), 0.3f, "the negated delta is the same rotation");
    }

    // ============================================================ per-joint weights

    @Test
    void perJointWeightsScaleEachJointsDeltaOnItsOwn() {
        LocalPose pose = new LocalPose(3);
        LocalPose delta = new LocalPose(3);
        delta.additiveIdentity();
        delta.setTranslation(0, 10, 0, 0);
        delta.setTranslation(1, 10, 0, 0);
        delta.setTranslation(2, 10, 0, 0);

        pose.accumulateAdditivePerJoint(delta, new float[] {0f, 0.25f, 1f});

        assertEquals(0f, pose.tx(0), EPS, "weight 0 leaves the joint alone");
        assertEquals(2.5f, pose.tx(1), EPS);
        assertEquals(10f, pose.tx(2), EPS);
    }

    @Test
    void aPerJointWeightArrayOfTheWrongLengthIsRejected() {
        LocalPose pose = new LocalPose(3);
        LocalPose delta = new LocalPose(3);
        assertThrows(IllegalArgumentException.class, () -> pose.accumulateAdditivePerJoint(delta, new float[2]));
        LocalPose other = new LocalPose(2);
        assertThrows(IllegalArgumentException.class, () -> pose.accumulateAdditive(other, 1f));
    }

    // ============================================================ convert to additive

    @Test
    void convertToAdditiveIsTheExactInverseOfAccumulatingAtFullWeight() {
        LocalPose target = rotated(3, 1, 37f, 0.3f, 0.5f, 0.8f);
        target.setTranslation(1, 3, -2, 7);
        target.setScale(1, 2f, 0.5f, 4f);
        LocalPose base = rotated(3, 1, -12f, 0.1f, 0.9f, 0.2f);
        base.setTranslation(1, 1, 1, 1);
        base.setScale(1, 1f, 2f, 2f);

        LocalPose delta = new LocalPose(3);
        delta.copyFrom(target);
        delta.convertToAdditive(base);

        LocalPose rebuilt = new LocalPose(3);
        rebuilt.copyFrom(base);
        rebuilt.accumulateAdditive(delta, 1f);

        assertEquals(target.tx(1), rebuilt.tx(1), EPS);
        assertEquals(target.ty(1), rebuilt.ty(1), EPS);
        assertEquals(target.tz(1), rebuilt.tz(1), EPS);
        assertEquals(target.sx(1), rebuilt.sx(1), EPS);
        assertEquals(target.sy(1), rebuilt.sy(1), EPS);
        assertEquals(target.sz(1), rebuilt.sz(1), EPS);
        assertRotation(target, rebuilt, 1);
    }

    /** The scale delta is a ratio minus one, so "same size" is zero and "twice" is one. */
    @Test
    void theScaleDeltaIsARatioMinusOne() {
        LocalPose target = new LocalPose(1);
        target.setScale(0, 4, 2, 1);
        LocalPose base = new LocalPose(1);
        base.setScale(0, 2, 2, 2);

        target.convertToAdditive(base);

        assertEquals(1f, target.sx(0), EPS, "4 / 2 - 1");
        assertEquals(0f, target.sy(0), EPS, "same size is a zero delta");
        assertEquals(-0.5f, target.sz(0), EPS, "1 / 2 - 1");
    }

    @Test
    void aZeroBaseScaleGivesAZeroDeltaRatherThanAnInfinity() {
        LocalPose target = new LocalPose(1);
        target.setScale(0, 3, 3, 3);
        LocalPose base = new LocalPose(1);
        base.setScale(0, 0, 0, 0);

        target.convertToAdditive(base);

        assertEquals(0f, target.sx(0), EPS);
        assertTrue(Float.isFinite(target.sy(0)));
    }

    @Test
    void aPoseConvertedAgainstItselfIsTheAdditiveIdentity() {
        LocalPose pose = rotated(3, 2, 45f, 1, 0, 0);
        pose.setTranslation(2, 5, 6, 7);
        pose.setScale(2, 3, 3, 3);
        LocalPose base = new LocalPose(3);
        base.copyFrom(pose);

        pose.convertToAdditive(base);

        assertEquals(0f, pose.tx(2), EPS);
        assertEquals(0f, pose.sx(2), EPS, "the neutral scale delta is zero");
        assertEquals(1f, Math.abs(pose.rw(2)), 1e-4f, "and the neutral rotation delta is identity");
    }

    // ============================================================ mesh-space rotation

    @Test
    void meshRotationCompoundsDownTheChainAndComesBackUnchanged() {
        Skeleton rig = rig();
        LocalPose pose = new LocalPose(3);
        Quaternionf root = new Quaternionf().fromAxisAngleDeg(0, 1, 0, 20f);
        Quaternionf spine = new Quaternionf().fromAxisAngleDeg(0, 1, 0, 30f);
        Quaternionf arm = new Quaternionf().fromAxisAngleDeg(0, 1, 0, 40f);
        pose.setRotation(0, root.x, root.y, root.z, root.w);
        pose.setRotation(1, spine.x, spine.y, spine.z, spine.w);
        pose.setRotation(2, arm.x, arm.y, arm.z, arm.w);
        pose.setTranslation(2, 1, 2, 3);
        pose.setScale(2, 2, 2, 2);

        LocalPose original = new LocalPose(3);
        original.copyFrom(pose);

        pose.toMeshRotation(rig);

        assertEquals(20f, angleDeg(pose, 0), 1e-3f, "a root joint's local rotation is already mesh space");
        assertEquals(50f, angleDeg(pose, 1), 1e-3f, "20 + 30");
        assertEquals(90f, angleDeg(pose, 2), 1e-3f, "20 + 30 + 40");
        assertEquals(1f, pose.tx(2), EPS, "translation is not touched");
        assertEquals(2f, pose.sx(2), EPS, "nor is scale");

        pose.meshRotationToLocal(rig);

        for (int i = 0; i < 3; i++) {
            assertRotation(original, pose, i);
        }
    }

    /**
     * The point of a rotation-offset additive: the same delta means "turn in the character's frame"
     * regardless of how the parent chain happens to be posed. Applied in mesh space the arm ends up
     * 30° from where the character faces; applied in local space it would be 30° from its parent.
     */
    @Test
    void aMeshSpaceRotationAdditiveTurnsTheJointInTheRigsFrameNotItsParents() {
        Skeleton rig = rig();
        LocalPose base = new LocalPose(3);
        Quaternionf spine = new Quaternionf().fromAxisAngleDeg(0, 1, 0, 60f);
        base.setRotation(1, spine.x, spine.y, spine.z, spine.w);
        Quaternionf armLocal = new Quaternionf().fromAxisAngleDeg(0, 1, 0, -60f);
        base.setRotation(2, armLocal.x, armLocal.y, armLocal.z, armLocal.w);
        // the arm's mesh rotation is 60 - 60 = 0: it points where the rig points

        LocalPose delta = new LocalPose(3);
        delta.additiveIdentity();
        Quaternionf offset = new Quaternionf().fromAxisAngleDeg(0, 1, 0, 30f);
        delta.setRotation(2, offset.x, offset.y, offset.z, offset.w);

        base.toMeshRotation(rig);
        base.accumulateAdditive(delta, 1f);
        base.meshRotationToLocal(rig);

        assertEquals(
                30f,
                angleDeg(base, 2) + 0f,
                1e-2f,
                "the arm's LOCAL rotation is now -60 + 90 = 30 off its parent, i.e. 30 in mesh space");
        assertEquals(60f, angleDeg(base, 1), 1e-2f, "the spine did not move");
    }

    @Test
    void aRigOfTheWrongSizeIsRejectedByBothConversions() {
        Skeleton rig = rig();
        LocalPose pose = new LocalPose(2);
        assertThrows(IllegalArgumentException.class, () -> pose.toMeshRotation(rig));
        assertThrows(IllegalArgumentException.class, () -> pose.meshRotationToLocal(rig));
    }
}
