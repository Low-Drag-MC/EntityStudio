package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.SwingShape;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import com.lowdragmc.minebox3d.physics.MassData;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A joint's child put back on it (doc 56 §21.11.3) — Unreal's projection as Chaos's joint solver runs it
 * ({@code FPBDJointCachedSolver::ApplyProjections} and {@code ApplyTeleports}): the child alone (body B) moves, its
 * parent as if immovable.
 * <ol>
 *     <li>Teleport: pulled further than the linear tolerance off a joint locked in place, it is put back whole.</li>
 *     <li>Then the semi-physical part: what is left of the error — along locked axes, and limited ones past their limit —
 *     taken away by the linear alpha, split between moving and turning it by its mass and inertia as the solver splits a
 *     correction; past a locked or limited angle, turned back by the angular alpha and stopped turning further out. A
 *     tenth of the move becomes velocity ({@code Chaos_Joint_VelProjectionAlpha}).</li>
 * </ol>
 * Unreal's angular teleport is not run: Chaos's (default) linear joint solver does not have it either.
 *
 * <p>Chaos's after each step; ours after each step of a Rigid Body node's world and after a tick's steps of the
 * level's; and nothing under half a millimetre or half a degree, so that a body at rest still goes to sleep.
 *
 * <p>Ours: the angle is put back only where the chain hangs off a body the animation moves (doc 56 §33.10). That is
 * what it is for — an animated anchor jerked faster than gravity (a landing's crouch) stretches a light chain's limits
 * past what Box3D's soft joints hold, and hair flipped over the head (§23). In a ragdoll nothing jerks the chains: what
 * holds a link past its limit there is the ground or the body lying on it, and putting it back every tick against that
 * made the clothes of one lying still twitch.
 */
final class JointProjection {

    /** The level's step, three a tick */
    static final float LEVEL_STEP = 1 / 60f;
    /** Chaos's {@code Chaos_Joint_VelProjectionAlpha} */
    private static final float VELOCITY_ALPHA = 0.1f;

    private static final float LINEAR_DEAD = 5e-4f;
    private static final float ANGULAR_DEAD = (float) Math.toRadians(0.5);

    private JointProjection() {}

    /**
     * The child alone, as Chaos's: what hangs below it is left where it is. Carrying it along with the child's correction
     * (doc 56 §32.3) made a sleeve held on its limits shake every other frame, and with the child's change of speed carried
     * too, swing about as one stiff piece.
     *
     * @param step    the step just taken, seconds: what a tenth of the correction becomes velocity over. A Rigid Body node
     *                steps at the frame rate, so a fixed step made the same correction twice as fast at 30 fps as at 60.
     * @param angular whether its angle is put back past its limits: the chain it is in hangs off a body the animation
     *                moves (the class's last paragraph)
     */
    static void project(ConstraintJoint joint, ConstraintProfile p, float step, boolean angular) {
        Body parent = joint.bodyA();
        Body child = joint.bodyB();
        // nor a client's copy of a body the server simulates: the server's place is where it is
        if (!p.projection
                || child.type() != BodyType.DYNAMIC
                || !parent.isEnabled()
                || !child.isEnabled()
                || SyncedBodies.isReplica(child)) {
            return;
        }
        if (teleport(joint, p)) {
            return;
        }
        if (!child.isAwake()) {
            return;
        }
        if (p.projectionLinearAlpha > 0) {
            linear(joint, p, step);
        }
        if (angular && p.projectionAngularAlpha > 0) {
            angular(joint, p, step);
        }
    }

    /** The anchors put together whole: a joint locked in place, pulled further than the tolerance. */
    private static boolean teleport(ConstraintJoint joint, ConstraintProfile p) {
        // right for a joint locked in place, which is what a ragdoll's are — not one out of the simulation (a body
        // switched off, or parked off loaded ground): it holds nothing, and its body stays
        boolean locked = p.linearXMotion == JointMotion.LOCKED
                && p.linearYMotion == JointMotion.LOCKED
                && p.linearZMotion == JointMotion.LOCKED;
        if (!locked || joint.linearSeparation() <= p.projectionLinearTolerance) {
            return false;
        }
        Body child = joint.bodyB();
        Vector3d at = child.position(new Vector3d()).add(anchor(joint, true)).sub(anchor(joint, false));
        // part of the step's result, as Chaos's teleport is the solver's: drawn moving there over the tick. Teleported
        // in Box3D's sense it stood where it was put for the rest of the tick — a stretched cloth chain, put back most
        // ticks while swung, moved in jumps 20 times a second (doc 56 §33.10)
        child.correctTransform(at.x, at.y, at.z, child.rotation(new Quaternionf()), true);
        return true;
    }

    /** Where an anchor is in the level: the parent's (body A) or the child's. */
    private static Vector3d anchor(ConstraintJoint joint, boolean parent) {
        Vector3f local = parent ? joint.localPositionA(new Vector3f()) : joint.localPositionB(new Vector3f());
        return (parent ? joint.bodyA() : joint.bodyB()).toWorld(local.x, local.y, local.z, new Vector3d());
    }

    /** The parent's joint frame in the level: its turn. */
    private static Quaternionf frameA(ConstraintJoint joint) {
        return joint.bodyA().rotation(new Quaternionf()).mul(joint.localRotationA(new Quaternionf()));
    }

    private static void linear(ConstraintJoint joint, ConstraintProfile p, float step) {
        Vector3d a = anchor(joint, true);
        Vector3d b = anchor(joint, false);
        Quaternionf frame = frameA(joint);
        // the child's anchor from the parent's, in the parent's frame
        Vector3f off = frame.conjugate(new Quaternionf())
                .transform(new Vector3f((float) (b.x - a.x), (float) (b.y - a.y), (float) (b.z - a.z)));
        JointMotion[] motions = {p.linearXMotion, p.linearYMotion, p.linearZMotion};
        Vector3f error = new Vector3f();
        Vector3f limited = new Vector3f();
        for (int axis = 0; axis < 3; axis++) {
            if (motions[axis] == JointMotion.LOCKED) {
                error.setComponent(axis, off.get(axis));
            } else if (motions[axis] == JointMotion.LIMITED) {
                limited.setComponent(axis, off.get(axis));
            }
        }
        // the limited axes together are a band, a circle or a ball (UE's); a soft limit is the solver's, not projected
        float reach = limited.length();
        if (!p.linearLimitSettings.soft && reach > Math.max(0, p.linearLimit)) {
            error.add(limited.mul(1 - Math.max(0, p.linearLimit) / reach));
        }
        if (error.length() < LINEAR_DEAD) {
            return;
        }
        // back toward the parent's anchor, in the level
        Vector3f fix = frame.transform(error).negate();
        Body child = joint.bodyB();
        MassData mass = child.massData(new MassData());
        if (mass.mass <= 0) {
            return;
        }
        Vector3d centre = child.toWorld(mass.centerX, mass.centerY, mass.centerZ, new Vector3d());
        Vector3f arm = new Vector3f((float) (b.x - centre.x), (float) (b.y - centre.y), (float) (b.z - centre.z));
        Matrix3f inverseInertia = worldInverseInertia(child, mass);
        // Chaos's split of one correction along its direction: IM = 1/m + (r × n)·I⁻¹(r × n)
        float length = fix.length();
        Vector3f n = new Vector3f(fix).div(length);
        Vector3f rn = new Vector3f(arm).cross(n);
        Vector3f turnPerLambda = inverseInertia.transform(new Vector3f(rn));
        float im = 1 / mass.mass + rn.dot(turnPerLambda);
        float lambda = p.projectionLinearAlpha * length / im;
        Vector3f move = new Vector3f(n).mul(lambda / mass.mass);
        Vector3f turn = turnPerLambda.mul(lambda);
        shift(child, centre, move, turn, step);
    }

    private static void angular(ConstraintJoint joint, ConstraintProfile p, float step) {
        Quaternionf frame = frameA(joint);
        Quaternionf child = joint.bodyB().rotation(new Quaternionf()).mul(joint.localRotationB(new Quaternionf()));
        Quaternionf relative = frame.conjugate(new Quaternionf()).mul(child).normalize();
        if (relative.w < 0) {
            relative.set(-relative.x, -relative.y, -relative.z, -relative.w);
        }
        Quaternionf twist = new Quaternionf(relative.x, 0, 0, relative.w);
        twist = twist.lengthSquared() < 1e-12f ? twist.identity() : twist.normalize();
        Quaternionf swing = new Quaternionf(relative).mul(new Quaternionf(twist).conjugate());
        // the turn it may have: its twist (about its own X) and its swing clamped to their limits; a soft limit is the
        // solver's, as Chaos's projection leaves it
        float twistAngle = (float) (2 * Math.atan2(twist.x, twist.w));
        float twistAllowed = p.twistLimitSettings.soft
                ? twistAngle
                : switch (p.twistMotion) {
                    case LOCKED -> 0;
                    case LIMITED ->
                        Math.max(
                                (float) Math.toRadians(Math.min(p.lowerTwistLimit, p.upperTwistLimit)),
                                Math.min(
                                        (float) Math.toRadians(Math.max(p.lowerTwistLimit, p.upperTwistLimit)),
                                        twistAngle));
                    case FREE -> twistAngle;
                };
        float half = (float) Math.sqrt(swing.y * swing.y + swing.z * swing.z);
        float swingAngle = 2 * (float) Math.atan2(half, swing.w);
        float swing2 = half > 1e-6f ? swing.y / half * swingAngle : 0;
        float swing1 = half > 1e-6f ? swing.z / half * swingAngle : 0;
        float[] allowed = p.swingLimitSettings.soft ? new float[] {swing1, swing2} : allowedSwing(p, swing1, swing2);
        Vector3f swingVector = new Vector3f(0, allowed[1], allowed[0]);
        Quaternionf clamped = rotationOf(swingVector).mul(new Quaternionf().rotationX(twistAllowed));
        // from where it is to where it may be, in the level: frameA · clamped · relative⁻¹ · frameA⁻¹ — so a twist is
        // turned back about the child's own axis, not the parent's
        Quaternionf delta = new Quaternionf(frame)
                .mul(clamped)
                .mul(new Quaternionf(relative).conjugate())
                .mul(new Quaternionf(frame).conjugate())
                .normalize();
        if (delta.w < 0) {
            delta.set(-delta.x, -delta.y, -delta.z, -delta.w);
        }
        float angle = 2 * (float) Math.acos(Math.min(1f, delta.w));
        if (angle < ANGULAR_DEAD) {
            return;
        }
        float axisLength = (float) Math.sqrt(delta.x * delta.x + delta.y * delta.y + delta.z * delta.z);
        // turned that way by the alpha; a joint locked in place keeps its anchor
        Vector3f turn = new Vector3f(delta.x, delta.y, delta.z).div(axisLength).mul(angle * p.projectionAngularAlpha);
        Body body = joint.bodyB();
        MassData mass = body.massData(new MassData());
        Vector3d centre = body.toWorld(mass.centerX, mass.centerY, mass.centerZ, new Vector3d());
        Vector3f move = new Vector3f();
        boolean locked = p.linearXMotion == JointMotion.LOCKED
                && p.linearYMotion == JointMotion.LOCKED
                && p.linearZMotion == JointMotion.LOCKED;
        Vector3f arm = null;
        if (locked) {
            // Chaos's DP1 = -α (DR1 × arm): turned about its centre of mass, moved so its anchor stays
            Vector3d b = anchor(joint, false);
            arm = new Vector3f((float) (b.x - centre.x), (float) (b.y - centre.y), (float) (b.z - centre.z));
            move.set(arm).sub(rotated(arm, turn));
        }
        stopGoingOut(joint, turn, p.projectionAngularAlpha, arm);
        shift(body, centre, move, turn, step);
    }

    /**
     * The child stops turning further out past the limit it was put back to, as at a hard limit: Chaos's limits are hard
     * and its velocity solve leaves nothing going out of one. Put back alone, a child kept the speed that took it out,
     * went out again the next step and was put back again — a chain held past its limits by gravity (a sleeve hanging
     * off a raised arm) shook.
     *
     * @param arm from the child's centre of mass to its anchor when the joint is locked in place: the child turns about
     *            the anchor, so the anchor keeps its speed
     */
    private static void stopGoingOut(ConstraintJoint joint, Vector3f turn, float alpha, @Nullable Vector3f arm) {
        Vector3f in = new Vector3f(turn).normalize();
        Body child = joint.bodyB();
        Vector3f spin = child.angularVelocity(new Vector3f());
        Vector3f relative = new Vector3f(spin).sub(joint.bodyA().angularVelocity(new Vector3f()));
        float out = -relative.dot(in);
        if (!(out > 0)) {
            return;
        }
        Vector3f added = in.mul(out * alpha);
        child.setAngularVelocity(spin.x + added.x, spin.y + added.y, spin.z + added.z);
        if (arm != null) {
            Vector3f velocity = child.linearVelocity(new Vector3f()).sub(added.cross(arm));
            child.setLinearVelocity(velocity.x, velocity.y, velocity.z);
        }
    }

    /**
     * Swing 1 and swing 2 as their limits allow, radians: locked is nothing, both limited an ellipse (back along its own
     * direction onto it) or a pyramid (each on its own). With one free, the other is clamped as an angle about its own
     * axis — MineBox3D's solver measures it as a dual cone; near enough for a projection, not the same.
     */
    private static float[] allowedSwing(ConstraintProfile p, float swing1, float swing2) {
        float limit1 = p.swing1Motion == JointMotion.LOCKED ? 0 : (float) Math.toRadians(Math.abs(p.swing1Limit));
        float limit2 = p.swing2Motion == JointMotion.LOCKED ? 0 : (float) Math.toRadians(Math.abs(p.swing2Limit));
        boolean free1 = p.swing1Motion == JointMotion.FREE;
        boolean free2 = p.swing2Motion == JointMotion.FREE;
        boolean ellipse = p.swingShape != SwingShape.PYRAMID;
        if (!free1 && !free2 && limit1 > 0 && limit2 > 0 && ellipse) {
            float outside = (swing1 / limit1) * (swing1 / limit1) + (swing2 / limit2) * (swing2 / limit2);
            float keep = outside <= 1 ? 1 : (float) (1 / Math.sqrt(outside));
            return new float[] {swing1 * keep, swing2 * keep};
        }
        return new float[] {free1 ? swing1 : clamp(swing1, limit1), free2 ? swing2 : clamp(swing2, limit2)};
    }

    private static float clamp(float angle, float limit) {
        return Math.max(-limit, Math.min(limit, angle));
    }

    /** The turn a rotation vector stands for. */
    private static Quaternionf rotationOf(Vector3f vector) {
        float angle = vector.length();
        return angle < 1e-9f
                ? new Quaternionf()
                : new Quaternionf().rotationAxis(angle, vector.x / angle, vector.y / angle, vector.z / angle);
    }

    private static Vector3f rotated(Vector3f v, Vector3f turn) {
        float angle = turn.length();
        return angle < 1e-9f
                ? new Vector3f(v)
                : new Quaternionf()
                        .rotationAxis(angle, turn.x / angle, turn.y / angle, turn.z / angle)
                        .transform(new Vector3f(v));
    }

    /** I⁻¹ in the level: R · I⁻¹ · Rᵀ, about the centre of mass. */
    private static Matrix3f worldInverseInertia(Body body, MassData mass) {
        Matrix3f rotation = new Matrix3f().set(body.rotation(new Quaternionf()));
        Matrix3f inverse = new Matrix3f(mass.inertia);
        if (Math.abs(inverse.determinant()) < 1e-12f) {
            return new Matrix3f().zero();
        }
        inverse.invert();
        return rotation.mul(inverse, new Matrix3f()).mul(rotation.transpose(new Matrix3f()));
    }

    /** The child moved and turned about {@code centre} — its centre of mass — now, a tenth of it as velocity (Chaos's). */
    private static void shift(Body child, Vector3d centre, Vector3f move, Vector3f turn, float step) {
        Vector3d origin = child.position(new Vector3d());
        Vector3f fromCentre = rotated(
                new Vector3f(
                        (float) (origin.x - centre.x), (float) (origin.y - centre.y), (float) (origin.z - centre.z)),
                turn);
        Vector3d at = new Vector3d(centre)
                .add(fromCentre.x, fromCentre.y, fromCentre.z)
                .add(move.x, move.y, move.z);
        Quaternionf rotation = child.rotation(new Quaternionf());
        float angle = turn.length();
        if (angle > 1e-9f) {
            rotation.premul(new Quaternionf().rotationAxis(angle, turn.x / angle, turn.y / angle, turn.z / angle))
                    .normalize();
        }
        // a correction, not a teleport: drawn moving there over the tick
        child.correctTransform(at.x, at.y, at.z, rotation, false);
        float scale = VELOCITY_ALPHA / step;
        Vector3f velocity = child.linearVelocity(new Vector3f()).fma(scale, move);
        child.setLinearVelocity(velocity.x, velocity.y, velocity.z);
        Vector3f spin = child.angularVelocity(new Vector3f()).fma(scale, turn);
        child.setAngularVelocity(spin.x, spin.y, spin.z);
    }
}
