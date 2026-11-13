package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ConstraintDrive;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import com.lowdragmc.minebox3d.physics.ConstraintJointDef;
import com.lowdragmc.minebox3d.physics.ConstraintJointSettings;
import com.lowdragmc.minebox3d.physics.ConstraintMotion;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;

/**
 * Holding a body by a point — UE's {@code UPhysicsHandleComponent} ({@code PhysicsHandleComponent.cpp}): a kinematic
 * point the body is tied to where it was grabbed, by springs (soft) or rigidly, its turn held too when asked, moved to where
 * it is wanted and followed there at {@link #interpolationSpeed}. What the physics asset editor grabs and pins with
 * (doc 56 §17.13); gameplay can carry things with it. Numbers per unit of mass, as UE's (Chaos's default acceleration
 * drives), so they are UE's. On the scene's thread.
 */
public final class PhysicsHandle implements PhysicsScene.Participant {

    public float linearStiffness = 750;
    public float linearDamping = 200;
    public float angularStiffness = 1500;
    public float angularDamping = 500;
    /** How fast the held point catches up with the target, per second; UE's 50 is all of the way in a frame or two */
    public float interpolationSpeed = 50;

    public boolean interpolateTarget = true;
    /** Springs toward the point; off, the body is tied to it rigidly */
    public boolean softLinearConstraint = true;

    public boolean softAngularConstraint = true;

    private final PhysicsScene scene;

    @Nullable
    private Body grabbed;

    @Nullable
    private Body kinematic;

    @Nullable
    private ConstraintJoint joint;

    private boolean rotationConstrained;
    /** The point held, on the body */
    private final Vector3f heldLocal = new Vector3f();

    private final Vector3d targetAt = new Vector3d();
    private final Quaternionf targetTurn = new Quaternionf();
    private final Vector3d currentAt = new Vector3d();
    private final Quaternionf currentTurn = new Quaternionf();

    public PhysicsHandle(PhysicsScene scene) {
        this.scene = scene;
    }

    /**
     * UE's {@code GrabComponentAtLocationWithRotation}: holds {@code body} at {@code location} with the handle turned to
     * {@code rotation}; with {@code constrainRotation} the body keeps the turn it has to the handle now. Lets go of what was
     * held before.
     */
    public void grab(Body body, Vector3dc location, Quaternionfc rotation, boolean constrainRotation) {
        release();
        grabbed = body;
        rotationConstrained = constrainRotation;
        targetAt.set(location);
        currentAt.set(location);
        targetTurn.set(rotation);
        currentTurn.set(rotation);
        kinematic = body.world()
                .createBody(new BodyDef()
                        .type(BodyType.KINEMATIC)
                        .position(location.x(), location.y(), location.z())
                        .rotation(rotation)
                        .name("physics handle"));
        body.toLocal(location.x(), location.y(), location.z(), heldLocal);
        Quaternionf localTurn = body.rotation(new Quaternionf()).conjugate().mul(rotation);
        ConstraintJointDef def = new ConstraintJointDef()
                .bodies(kinematic, body)
                .localFrameB(heldLocal.x, heldLocal.y, heldLocal.z, localTurn)
                .collideConnected(false);
        settings(def.settings);
        joint = body.world().createJoint(def);
        body.setAwake(true);
        scene.add(this);
    }

    /** UE's {@code ReleaseComponent}: the body let go, awake, with the speed it had. */
    public void release() {
        scene.remove(this);
        if (joint != null && joint.isValid()) {
            joint.destroy(false);
        }
        if (kinematic != null && kinematic.isValid()) {
            kinematic.destroy();
        }
        if (grabbed != null && grabbed.isValid()) {
            grabbed.setAwake(true);
        }
        joint = null;
        kinematic = null;
        grabbed = null;
    }

    /** What is held, or null — also once the body is gone. */
    @Nullable
    public Body grabbed() {
        return grabbed != null && grabbed.isValid() ? grabbed : null;
    }

    public void setTargetLocation(Vector3dc location) {
        targetAt.set(location);
    }

    public void setTargetRotation(Quaternionfc rotation) {
        targetTurn.set(rotation);
    }

    public Vector3d targetLocation(Vector3d out) {
        return out.set(targetAt);
    }

    /** Where the handle is now, catching up with the target. */
    public Vector3d location(Vector3d out) {
        return out.set(currentAt);
    }

    /** The point held, where the body is drawn {@code partial} of the way through the tick; null when nothing is held. */
    @Nullable
    public Vector3d heldPoint(float partial, Vector3d out) {
        Body body = grabbed();
        if (body == null) {
            return null;
        }
        Quaternionf turn = body.renderRotation(partial, new Quaternionf());
        Vector3f offset = turn.transform(new Vector3f(heldLocal));
        return body.renderPosition(partial, out).add(offset.x, offset.y, offset.z);
    }

    /** UE's {@code UpdateDriveSettings}: the stiffness and damping as they are now, on what is held. */
    public void updateDriveSettings() {
        if (joint != null && joint.isValid()) {
            ConstraintJointSettings settings = new ConstraintJointSettings();
            settings(settings);
            joint.setSettings(settings);
        }
    }

    private void settings(ConstraintJointSettings s) {
        ConstraintMotion linear = softLinearConstraint ? ConstraintMotion.FREE : ConstraintMotion.LOCKED;
        ConstraintMotion angular =
                softAngularConstraint || !rotationConstrained ? ConstraintMotion.FREE : ConstraintMotion.LOCKED;
        s.linearMotion(linear).angularMotion(angular);
        for (ConstraintDrive drive : new ConstraintDrive[] {s.linearDriveX, s.linearDriveY, s.linearDriveZ}) {
            drive.drive(
                    linear == ConstraintMotion.FREE ? linearStiffness : 0,
                    linear == ConstraintMotion.FREE ? linearDamping : 0,
                    0);
            drive.accelerationMode = true;
        }
        boolean turned = rotationConstrained && angular == ConstraintMotion.FREE;
        s.slerpDrive.drive(turned ? angularStiffness : 0, turned ? angularDamping : 0, 0);
        s.slerpDrive.accelerationMode = true;
        s.parentInverseMassScale = 0;
    }

    /** UE's {@code TickComponent}: the handle a step of the way to the target over the tick; the body woken when it moves. */
    @Override
    public void beforeTick(float tickSeconds) {
        if (grabbed() == null || joint == null || !joint.isValid() || kinematic == null || !kinematic.isValid()) {
            release();
            return;
        }
        Vector3d wasAt = new Vector3d(currentAt);
        Quaternionf wasTurn = new Quaternionf(currentTurn);
        if (interpolateTarget) {
            float alpha = Math.max(0, Math.min(1, tickSeconds * interpolationSpeed));
            currentAt.lerp(targetAt, alpha);
            currentTurn.nlerp(targetTurn, alpha);
        } else {
            currentAt.set(targetAt);
            currentTurn.set(targetTurn);
        }
        kinematic.setTargetTransform(currentAt.x, currentAt.y, currentAt.z, currentTurn, tickSeconds);
        // woken here: the handle moving does not wake a body asleep where it held it (UE wakes it on every drag)
        if (currentAt.distanceSquared(wasAt) > 1e-12 || Math.abs(currentTurn.dot(wasTurn)) < 1 - 1e-7f) {
            grabbed.setAwake(true);
        }
    }

    @Override
    public void afterTick() {}
}
