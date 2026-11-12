package com.lowdragmc.entitystudio.core.ik;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>Two bones, one goal</b> — Unreal's {@code AnimationCore::SolveTwoBoneIK}
 * ({@code TwoBoneIK.cpp}), the law-of-cosines solve every two-bone limb uses: given the root, the
 * joint and the end of a limb, a point the joint should bend towards and a point the end should
 * reach, where does the joint go?
 *
 * <p>Ported line for line, deviations none: the bend plane comes from the joint target and falls
 * back to {@link IkMath#findBestAxisVectors} when the target sits on the reach line; a goal beyond
 * the limb straightens it; a goal so close the upper bone has to point <i>away</i> from it is the
 * {@code bReverseUpperBone} branch; stretching lengthens both bones past {@code startStretchRatio}
 * of the reach up to {@code maxStretchScale}.
 *
 * <p>⚠️ <b>No joint limit of any kind</b>: the knee will fold backwards if the goal asks it to. That
 * is Unreal's Two Bone IK too; the leg-shaped one with the minimum angle is {@code LegIK}.
 */
public final class TwoBoneIK {

    private TwoBoneIK() {}

    /** The vectors the solve works in, owned by whoever calls it so a frame allocates nothing. */
    public static final class Scratch {
        final Vector3f desiredDir = new Vector3f();
        final Vector3f jointTargetDelta = new Vector3f();
        final Vector3f planeNormal = new Vector3f();
        final Vector3f bendDir = new Vector3f();
        final Vector3f oldDir = new Vector3f();
        final Vector3f newDir = new Vector3f();
        final Quaternionf delta = new Quaternionf();
    }

    /**
     * The positions version ({@code SolveTwoBoneIK(RootPos, JointPos, EndPos, JointTarget, Effector,
     * OutJointPos, OutEndPos, UpperLimbLength, LowerLimbLength, …)}).
     *
     * @param upperLength root→joint, measured by the caller from the pose (Unreal's note: "use actual
     *                    sizes instead of ref skeleton, so we take into account translation and
     *                    scaling from other bone controllers")
     * @param lowerLength joint→end, the same
     */
    public static void solve(
            Vector3fc root,
            Vector3fc joint,
            Vector3fc end,
            Vector3fc jointTarget,
            Vector3fc effector,
            float upperLength,
            float lowerLength,
            boolean allowStretching,
            float startStretchRatio,
            float maxStretchScale,
            Vector3f outJoint,
            Vector3f outEnd,
            Scratch s) {
        // this is our reach goal
        Vector3f desiredDir = s.desiredDir.set(effector).sub(root);
        float desiredLength = desiredDir.length();

        float maxLimbLength = lowerLength + upperLength;

        // handle the case where the goal IS the root
        if (desiredLength < IkMath.KINDA_SMALL) {
            desiredLength = IkMath.KINDA_SMALL;
            desiredDir.set(1f, 0f, 0f);
        } else {
            desiredDir.div(desiredLength);
        }

        // the joint target defines the plane the joint bends in
        Vector3f jointTargetDelta = s.jointTargetDelta.set(jointTarget).sub(root);
        float jointTargetLengthSqr = jointTargetDelta.lengthSquared();
        Vector3f planeNormal = s.planeNormal;
        Vector3f bendDir = s.bendDir;
        if (jointTargetLengthSqr < IkMath.KINDA_SMALL * IkMath.KINDA_SMALL) {
            bendDir.set(0f, 1f, 0f);
            planeNormal.set(0f, 0f, 1f);
        } else {
            desiredDir.cross(jointTargetDelta, planeNormal);
            // the joint target on the reach line itself: any two perpendicular axes will do
            if (planeNormal.lengthSquared() < IkMath.KINDA_SMALL * IkMath.KINDA_SMALL) {
                IkMath.findBestAxisVectors(desiredDir, planeNormal, bendDir);
            } else {
                planeNormal.normalize();
                // the bend direction is the target's offset with its component along the reach removed
                float along = jointTargetDelta.dot(desiredDir);
                bendDir.set(jointTargetDelta).fma(-along, desiredDir).normalize();
            }
        }

        if (allowStretching) {
            float scaleRange = maxStretchScale - startStretchRatio;
            if (scaleRange > IkMath.KINDA_SMALL && maxLimbLength > IkMath.KINDA_SMALL) {
                float reachRatio = desiredLength / maxLimbLength;
                float t = (reachRatio - startStretchRatio) / scaleRange;
                float scalingFactor = (maxStretchScale - 1f) * (t < 0f ? 0f : Math.min(t, 1f));
                if (scalingFactor > IkMath.KINDA_SMALL) {
                    lowerLength *= 1f + scalingFactor;
                    upperLength *= 1f + scalingFactor;
                    maxLimbLength *= 1f + scalingFactor;
                }
            }
        }

        outEnd.set(effector);
        outJoint.set(joint);

        if (desiredLength >= maxLimbLength) {
            // beyond reach: clamp to something solvable and extend the limb fully
            outEnd.set(root).fma(maxLimbLength, desiredDir);
            outJoint.set(root).fma(upperLength, desiredDir);
        } else {
            // a triangle whose three sides are known: the angle between the reach and the upper bone
            float twoAB = 2f * upperLength * desiredLength;
            float cosAngle = twoAB != 0f
                    ? (upperLength * upperLength + desiredLength * desiredLength - lowerLength * lowerLength) / twoAB
                    : 0f;
            // below 0 the upper bone points away from the goal
            boolean reverseUpperBone = cosAngle < 0f;
            float angle = (float) Math.acos(cosAngle < -1f ? -1f : Math.min(cosAngle, 1f));
            // the joint's distance from the root→goal line: a right triangle with the upper bone as hypotenuse
            float jointLineDist = upperLength * (float) Math.sin(angle);
            float projJointDistSqr = upperLength * upperLength - jointLineDist * jointLineDist;
            float projJointDist = projJointDistSqr > 0f ? (float) Math.sqrt(projJointDistSqr) : 0f;
            if (reverseUpperBone) {
                projJointDist = -projJointDist;
            }
            outJoint.set(root).fma(projJointDist, desiredDir).fma(jointLineDist, bendDir);
        }
    }

    /**
     * The transforms version ({@code SolveTwoBoneIK(FTransform& Root, Joint, End, …)}): solves for
     * positions, then turns the root and the joint by the rotation that takes their old bone
     * direction onto the new one, and puts every bone where it now belongs. The end keeps its
     * rotation — Unreal's, and the reason a foot needs a node after this to point anywhere.
     *
     * <p>Each bone is a (position, rotation) pair the caller decomposed from its matrix and will
     * compose back.
     */
    public static void solve(
            Vector3f rootPos,
            Quaternionf rootRot,
            Vector3f jointPos,
            Quaternionf jointRot,
            Vector3f endPos,
            Vector3fc jointTarget,
            Vector3fc effector,
            boolean allowStretching,
            float startStretchRatio,
            float maxStretchScale,
            Vector3f outJoint,
            Vector3f outEnd,
            Scratch s) {
        float lowerLength = endPos.distance(jointPos);
        float upperLength = jointPos.distance(rootPos);
        solve(
                rootPos,
                jointPos,
                endPos,
                jointTarget,
                effector,
                upperLength,
                lowerLength,
                allowStretching,
                startStretchRatio,
                maxStretchScale,
                outJoint,
                outEnd,
                s);
        // the upper bone: turned from its old direction to the new one, position unchanged
        s.oldDir.set(jointPos).sub(rootPos);
        s.newDir.set(outJoint).sub(rootPos);
        rotateBetween(s, rootRot);
        // the lower bone: the same, then moved to the solved joint
        s.oldDir.set(endPos).sub(jointPos);
        s.newDir.set(outEnd).sub(outJoint);
        rotateBetween(s, jointRot);
        jointPos.set(outJoint);
        endPos.set(outEnd);
    }

    /** {@code rot = FindBetweenNormals(old, new) × rot}, with both directions made safe first. */
    private static void rotateBetween(Scratch s, Quaternionf rot) {
        IkMath.safeNormalize(s.oldDir);
        IkMath.safeNormalize(s.newDir);
        IkMath.findBetweenNormals(s.oldDir, s.newDir, s.delta);
        s.delta.mul(rot, rot);
    }
}
