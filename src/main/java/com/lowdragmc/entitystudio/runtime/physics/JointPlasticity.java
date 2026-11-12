package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>A joint that stays bent</b> (doc 56 §21.11.3) — Unreal's plasticity, as Chaos runs it after a step
 * ({@code PBDJointConstraints.cpp:1140-1240}, {@code ApplyPlasticityLimits}): pulled further from its position drive's
 * target than the profile's threshold, the target is moved to where the joint is now. Only what a position drive pulls
 * counts, and nothing locked. The same for a physics asset's joints and a Physics Constraint component's.
 *
 * <p>Ours runs once a tick, after the tick's steps; Chaos's after each step.
 */
final class JointPlasticity {

    private JointPlasticity() {}

    /**
     * Whether {@code p} has plasticity to run and the joint is one the solver runs — Chaos moves targets only from a
     * solve's results, which a joint between bodies none of which simulates (kinematic, following the animation; held)
     * has none of.
     */
    static boolean applies(ConstraintJoint joint, ConstraintProfile p) {
        if (!p.linearPlasticity && !p.angularPlasticity) {
            return false;
        }
        Body a = joint.bodyA();
        Body b = joint.bodyB();
        return a.isEnabled() && b.isEnabled() && (a.type() == BodyType.DYNAMIC || b.type() == BodyType.DYNAMIC);
    }

    /**
     * How far the joint is from the child body's origin, squared — what a linear threshold is a share of; from the parent's
     * when the joint is at the child's (Chaos's {@code ConnectorTransforms[0]}, then {@code [1]}): a ragdoll's joint is at
     * its child bone, so it is a share of the parent bone's length, as in Unreal.
     */
    static float arm(ConstraintJoint joint) {
        float child = joint.localPositionB(new Vector3f()).lengthSquared();
        return child > 1e-8f ? child : joint.localPositionA(new Vector3f()).lengthSquared();
    }

    /**
     * Moves {@code p}'s drive targets where the joint is bent to, past its thresholds, and hands them to the joint.
     *
     * @param arm what {@link #arm} measured when the joint was made
     * @return whether a target moved — Unreal's On Plastic Deformation
     */
    static boolean apply(ConstraintJoint joint, ConstraintProfile p, float arm) {
        if (!p.linearPlasticity && !p.angularPlasticity) {
            return false;
        }
        boolean moved = p.linearPlasticity && linear(joint, p, arm);
        moved |= p.angularPlasticity && angular(joint, p);
        if (moved) {
            Quaternionf orientation = new Quaternionf(p.orientationTarget).normalize();
            float toRadians = (float) Math.toRadians(1);
            joint.setDriveTargets(
                    p.linearPositionTarget.x,
                    p.linearPositionTarget.y,
                    p.linearPositionTarget.z,
                    p.linearVelocityTarget.x,
                    p.linearVelocityTarget.y,
                    p.linearVelocityTarget.z,
                    orientation,
                    p.angularVelocityTarget.x * toRadians,
                    p.angularVelocityTarget.y * toRadians,
                    p.angularVelocityTarget.z * toRadians);
        }
        return moved;
    }

    /** The child's anchor from the parent's, in the parent's frame, along what a position drive pulls and nothing locked. */
    private static boolean linear(ConstraintJoint joint, ConstraintProfile p, float arm) {
        if (arm <= 1e-8f) {
            // Chaos's: a joint at both bodies' centres has no length to take a share of
            return false;
        }
        Vector3f at = joint.linearOffset(new Vector3f());
        DriveSettings[] drives = {p.linearDriveX, p.linearDriveY, p.linearDriveZ};
        JointMotion[] motions = {p.linearXMotion, p.linearYMotion, p.linearZMotion};
        for (int axis = 0; axis < 3; axis++) {
            if (!drives[axis].positionDrive || motions[axis] == JointMotion.LOCKED) {
                at.setComponent(axis, 0);
            }
        }
        float limit = p.linearPlasticityThreshold;
        if (at.distanceSquared(p.linearPositionTarget) <= limit * limit * arm) {
            return false;
        }
        // Shrink and Grow: ours read as the child's anchor nearer to or further from the parent's than the target has
        // it
        boolean take =
                switch (p.linearPlasticityType) {
                    case FREE -> true;
                    case SHRINK -> at.lengthSquared() < p.linearPositionTarget.lengthSquared();
                    case GROW -> at.lengthSquared() > p.linearPositionTarget.lengthSquared();
                };
        if (take) {
            p.linearPositionTarget.set(at);
        }
        return take;
    }

    /** The child's frame relative to the parent's, as swing × twist, each only where a position drive pulls it. */
    private static boolean angular(ConstraintJoint joint, ConstraintProfile p) {
        Quaternionf parent = joint.bodyA().rotation(new Quaternionf()).mul(joint.localRotationA(new Quaternionf()));
        Quaternionf child = joint.bodyB().rotation(new Quaternionf()).mul(joint.localRotationB(new Quaternionf()));
        Quaternionf relative = parent.conjugate().mul(child).normalize();
        if (relative.w < 0) {
            relative.set(-relative.x, -relative.y, -relative.z, -relative.w);
        }
        // Chaos's DecomposeSwingTwistLocal: the twist about X, the swing the rest
        Quaternionf twist = new Quaternionf(relative.x, 0, 0, relative.w);
        if (twist.lengthSquared() < 1e-12f) {
            twist.identity();
        } else {
            twist.normalize();
        }
        Quaternionf swing = new Quaternionf(relative).mul(new Quaternionf(twist).conjugate());
        boolean slerp = p.slerpDrive.positionDrive;
        if (!slerp && !p.twistDrive.positionDrive || p.twistMotion == JointMotion.LOCKED) {
            twist.identity();
        }
        if (!slerp && !p.swingDrive.positionDrive
                || p.swing1Motion == JointMotion.LOCKED && p.swing2Motion == JointMotion.LOCKED) {
            swing.identity();
        }
        Quaternionf displacement = swing.mul(twist);
        Quaternionf target = new Quaternionf(p.orientationTarget).normalize();
        float dot = Math.min(1f, Math.abs(target.dot(displacement)));
        double angle = 2 * Math.acos(dot);
        if (angle <= Math.toRadians(p.angularPlasticityThreshold)) {
            return false;
        }
        p.orientationTarget.set(displacement);
        return true;
    }
}
