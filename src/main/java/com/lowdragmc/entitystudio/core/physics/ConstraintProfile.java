package com.lowdragmc.entitystudio.core.physics;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Objects;

/**
 * Everything a constraint does besides which bodies and where — UE's {@code FConstraintProfileProperties}, what a
 * profile swaps whole. UE's defaults, in blocks, degrees, newtons.
 *
 * <p>Frame A is the parent's, frame B the child's. The twist turns about frame B's x axis, swing 1 about frame A's z, swing
 * 2 about frame A's y — UE's axes.
 */
public final class ConstraintProfile {

    public JointMotion linearXMotion = JointMotion.LOCKED;
    public JointMotion linearYMotion = JointMotion.LOCKED;
    public JointMotion linearZMotion = JointMotion.LOCKED;
    /** How far frame B's anchor may move along the limited axes together: a band, a circle or a sphere; blocks */
    public float linearLimit;
    public final LimitSettings linearLimitSettings = new LimitSettings();

    public JointMotion twistMotion = JointMotion.FREE;
    public JointMotion swing1Motion = JointMotion.FREE;
    public JointMotion swing2Motion = JointMotion.FREE;
    /** Degrees, lower to upper (UE's is ±one value) */
    public float lowerTwistLimit = -45;
    public float upperTwistLimit = 45;
    /** Degrees, either way */
    public float swing1Limit = 45;
    public float swing2Limit = 45;
    public SwingShape swingShape = SwingShape.ELLIPSE;
    public final LimitSettings twistLimitSettings = new LimitSettings();
    public final LimitSettings swingLimitSettings = new LimitSettings();

    /** Along frame A's axes */
    public final DriveSettings linearDriveX = new DriveSettings();
    public final DriveSettings linearDriveY = new DriveSettings();
    public final DriveSettings linearDriveZ = new DriveSettings();
    /** Where the linear drives pull frame B's anchor, in frame A; blocks */
    public final Vector3f linearPositionTarget = new Vector3f();
    /** Blocks per second, in frame A */
    public final Vector3f linearVelocityTarget = new Vector3f();

    public AngularDriveMode angularDriveMode = AngularDriveMode.SLERP;
    public final DriveSettings slerpDrive = new DriveSettings();
    public final DriveSettings twistDrive = new DriveSettings();
    public final DriveSettings swingDrive = new DriveSettings();
    /** Frame B relative to frame A that the angular drive pulls toward */
    public final Quaternionf orientationTarget = new Quaternionf();
    /** Degrees per second: x the twist's, y swing 2's, z swing 1's — a vector in frame A for slerp */
    public final Vector3f angularVelocityTarget = new Vector3f();

    /** The two bodies do not collide with each other */
    public boolean disableCollision;
    /** The child does not move the parent (UE's parent dominates) */
    public boolean parentDominates;
    /** Steadier joints between very different bodies, at the cost of exactness (UE's mass conditioning) */
    public boolean massConditioning = true;
    /** Snaps the child back when it drifts past the tolerances (UE's projection: teleport) */
    public boolean projection = true;
    /** Blocks (UE 5 cm) */
    public float projectionLinearTolerance = 0.05f;
    /** Degrees */
    public float projectionAngularTolerance = 180;
    public boolean linearBreakable;
    /** N (UE 300 in its units) */
    public float linearBreakThreshold = 3;
    public boolean angularBreakable;
    /** N·m (UE 500 in its units) */
    public float angularBreakThreshold = 0.05f;

    public ConstraintProfile set(ConstraintProfile o) {
        linearXMotion = o.linearXMotion;
        linearYMotion = o.linearYMotion;
        linearZMotion = o.linearZMotion;
        linearLimit = o.linearLimit;
        linearLimitSettings.set(o.linearLimitSettings);
        twistMotion = o.twistMotion;
        swing1Motion = o.swing1Motion;
        swing2Motion = o.swing2Motion;
        lowerTwistLimit = o.lowerTwistLimit;
        upperTwistLimit = o.upperTwistLimit;
        swing1Limit = o.swing1Limit;
        swing2Limit = o.swing2Limit;
        swingShape = o.swingShape;
        twistLimitSettings.set(o.twistLimitSettings);
        swingLimitSettings.set(o.swingLimitSettings);
        linearDriveX.set(o.linearDriveX);
        linearDriveY.set(o.linearDriveY);
        linearDriveZ.set(o.linearDriveZ);
        linearPositionTarget.set(o.linearPositionTarget);
        linearVelocityTarget.set(o.linearVelocityTarget);
        angularDriveMode = o.angularDriveMode;
        slerpDrive.set(o.slerpDrive);
        twistDrive.set(o.twistDrive);
        swingDrive.set(o.swingDrive);
        orientationTarget.set(o.orientationTarget);
        angularVelocityTarget.set(o.angularVelocityTarget);
        disableCollision = o.disableCollision;
        parentDominates = o.parentDominates;
        massConditioning = o.massConditioning;
        projection = o.projection;
        projectionLinearTolerance = o.projectionLinearTolerance;
        projectionAngularTolerance = o.projectionAngularTolerance;
        linearBreakable = o.linearBreakable;
        linearBreakThreshold = o.linearBreakThreshold;
        angularBreakable = o.angularBreakable;
        angularBreakThreshold = o.angularBreakThreshold;
        return this;
    }

    public ConstraintProfile copy() {
        return new ConstraintProfile().set(this);
    }

    public ConstraintProfile linearMotion(JointMotion motion) {
        linearXMotion = motion;
        linearYMotion = motion;
        linearZMotion = motion;
        return this;
    }

    public ConstraintProfile angularMotion(JointMotion twist, JointMotion swing1, JointMotion swing2) {
        twistMotion = twist;
        swing1Motion = swing1;
        swing2Motion = swing2;
        return this;
    }

    @Override
    public boolean equals(Object x) {
        return x instanceof ConstraintProfile o && linearXMotion == o.linearXMotion && linearYMotion == o.linearYMotion
                && linearZMotion == o.linearZMotion && Float.compare(linearLimit, o.linearLimit) == 0
                && linearLimitSettings.equals(o.linearLimitSettings) && twistMotion == o.twistMotion
                && swing1Motion == o.swing1Motion && swing2Motion == o.swing2Motion
                && Float.compare(lowerTwistLimit, o.lowerTwistLimit) == 0 && Float.compare(upperTwistLimit, o.upperTwistLimit) == 0
                && Float.compare(swing1Limit, o.swing1Limit) == 0 && Float.compare(swing2Limit, o.swing2Limit) == 0
                && swingShape == o.swingShape && twistLimitSettings.equals(o.twistLimitSettings)
                && swingLimitSettings.equals(o.swingLimitSettings) && linearDriveX.equals(o.linearDriveX)
                && linearDriveY.equals(o.linearDriveY) && linearDriveZ.equals(o.linearDriveZ)
                && linearPositionTarget.equals(o.linearPositionTarget) && linearVelocityTarget.equals(o.linearVelocityTarget)
                && angularDriveMode == o.angularDriveMode && slerpDrive.equals(o.slerpDrive) && twistDrive.equals(o.twistDrive)
                && swingDrive.equals(o.swingDrive) && orientationTarget.equals(o.orientationTarget)
                && angularVelocityTarget.equals(o.angularVelocityTarget) && disableCollision == o.disableCollision
                && parentDominates == o.parentDominates && massConditioning == o.massConditioning
                && projection == o.projection && Float.compare(projectionLinearTolerance, o.projectionLinearTolerance) == 0
                && Float.compare(projectionAngularTolerance, o.projectionAngularTolerance) == 0
                && linearBreakable == o.linearBreakable && Float.compare(linearBreakThreshold, o.linearBreakThreshold) == 0
                && angularBreakable == o.angularBreakable && Float.compare(angularBreakThreshold, o.angularBreakThreshold) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(linearXMotion, linearYMotion, linearZMotion, linearLimit, twistMotion, swing1Motion, swing2Motion,
                lowerTwistLimit, upperTwistLimit, swing1Limit, swing2Limit, swingShape, angularDriveMode);
    }
}
