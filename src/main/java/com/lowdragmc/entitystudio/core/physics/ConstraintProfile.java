package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Objects;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Everything a constraint does besides which bodies and where — UE's {@code FConstraintProfileProperties}, what a
 * profile swaps whole. UE's defaults, in blocks, degrees, newtons.
 *
 * <p>Frame A is the parent's, frame B the child's. The twist turns about frame B's x axis, swing 1 about frame A's z, swing
 * 2 about frame A's y — UE's axes.
 */
public final class ConstraintProfile {

    @Configurable(name = "es.physics.constraint.linear_x_motion", tips = "es.physics.constraint.linear_motion.tips")
    public JointMotion linearXMotion = JointMotion.LOCKED;

    @Configurable(name = "es.physics.constraint.linear_y_motion", tips = "es.physics.constraint.linear_motion.tips")
    public JointMotion linearYMotion = JointMotion.LOCKED;

    @Configurable(name = "es.physics.constraint.linear_z_motion", tips = "es.physics.constraint.linear_motion.tips")
    public JointMotion linearZMotion = JointMotion.LOCKED;
    /** How far frame B's anchor may move along the limited axes together: a band, a circle or a sphere; blocks */
    @Configurable(name = "es.physics.constraint.linear_limit", tips = "es.physics.constraint.linear_limit.tips")
    @ConfigNumber(
            range = {0, 16},
            wheel = 0.01)
    public float linearLimit;

    public final LimitSettings linearLimitSettings = new LimitSettings();

    @Configurable(name = "es.physics.constraint.twist_motion", tips = "es.physics.constraint.twist_motion.tips")
    public JointMotion twistMotion = JointMotion.FREE;

    @Configurable(name = "es.physics.constraint.swing1_motion", tips = "es.physics.constraint.swing1_motion.tips")
    public JointMotion swing1Motion = JointMotion.FREE;

    @Configurable(name = "es.physics.constraint.swing2_motion", tips = "es.physics.constraint.swing2_motion.tips")
    public JointMotion swing2Motion = JointMotion.FREE;
    /** Degrees, lower to upper (UE's is ±one value) */
    @Configurable(name = "es.physics.constraint.lower_twist_limit", tips = "es.physics.constraint.twist_limit.tips")
    @ConfigNumber(
            range = {-180, 180},
            wheel = 1)
    public float lowerTwistLimit = -45;

    @Configurable(name = "es.physics.constraint.upper_twist_limit", tips = "es.physics.constraint.twist_limit.tips")
    @ConfigNumber(
            range = {-180, 180},
            wheel = 1)
    public float upperTwistLimit = 45;
    /** Degrees, either way */
    @Configurable(name = "es.physics.constraint.swing1_limit", tips = "es.physics.constraint.swing1_limit.tips")
    @ConfigNumber(
            range = {0, 180},
            wheel = 1)
    public float swing1Limit = 45;

    @Configurable(name = "es.physics.constraint.swing2_limit", tips = "es.physics.constraint.swing2_limit.tips")
    @ConfigNumber(
            range = {0, 180},
            wheel = 1)
    public float swing2Limit = 45;

    @Configurable(name = "es.physics.constraint.swing_shape", tips = "es.physics.constraint.swing_shape.tips")
    public SwingShape swingShape = SwingShape.ELLIPSE;

    public final LimitSettings twistLimitSettings = new LimitSettings();
    public final LimitSettings swingLimitSettings = new LimitSettings();

    /** Along frame A's axes */
    public final DriveSettings linearDriveX = new DriveSettings();

    public final DriveSettings linearDriveY = new DriveSettings();
    public final DriveSettings linearDriveZ = new DriveSettings();
    /** Where the linear drives pull frame B's anchor, in frame A; blocks */
    @Configurable(
            name = "es.physics.constraint.linear_position_target",
            tips = "es.physics.constraint.linear_position_target.tips")
    @ConfigNumber(
            range = {-16, 16},
            wheel = 0.01)
    public final Vector3f linearPositionTarget = new Vector3f();
    /** Blocks per second, in frame A */
    @Configurable(
            name = "es.physics.constraint.linear_velocity_target",
            tips = "es.physics.constraint.linear_velocity_target.tips")
    @ConfigNumber(
            range = {-100, 100},
            wheel = 0.1)
    public final Vector3f linearVelocityTarget = new Vector3f();

    @Configurable(
            name = "es.physics.constraint.angular_drive_mode",
            tips = "es.physics.constraint.angular_drive_mode.tips")
    public AngularDriveMode angularDriveMode = AngularDriveMode.SLERP;

    public final DriveSettings slerpDrive = new DriveSettings();
    public final DriveSettings twistDrive = new DriveSettings();
    public final DriveSettings swingDrive = new DriveSettings();
    /** Frame B relative to frame A that the angular drive pulls toward */
    public final Quaternionf orientationTarget = new Quaternionf();
    /** Degrees per second: x the twist's, y swing 2's, z swing 1's — a vector in frame A for slerp */
    @Configurable(
            name = "es.physics.constraint.angular_velocity_target",
            tips = "es.physics.constraint.angular_velocity_target.tips")
    @ConfigNumber(
            range = {-3600, 3600},
            wheel = 1)
    public final Vector3f angularVelocityTarget = new Vector3f();

    /** The two bodies do not collide with each other */
    @Configurable(
            name = "es.physics.constraint.disable_collision",
            tips = "es.physics.constraint.disable_collision.tips")
    public boolean disableCollision;
    /** The child does not move the parent (UE's parent dominates) */
    @Configurable(name = "es.physics.constraint.parent_dominates", tips = "es.physics.constraint.parent_dominates.tips")
    public boolean parentDominates;
    /** Steadier joints between very different bodies, at the cost of exactness (UE's mass conditioning) */
    @Configurable(
            name = "es.physics.constraint.mass_conditioning",
            tips = "es.physics.constraint.mass_conditioning.tips")
    public boolean massConditioning = true;
    /** Snaps the child back when it drifts past the tolerances (UE's projection: teleport) */
    @Configurable(name = "es.physics.constraint.projection", tips = "es.physics.constraint.projection.tips")
    public boolean projection = true;
    /** Blocks (UE 5 cm) */
    @Configurable(
            name = "es.physics.constraint.projection_linear_tolerance",
            tips = "es.physics.constraint.projection_linear_tolerance.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.01)
    public float projectionLinearTolerance = 0.05f;
    /** Degrees */
    @Configurable(
            name = "es.physics.constraint.projection_angular_tolerance",
            tips = "es.physics.constraint.projection_angular_tolerance.tips")
    @ConfigNumber(
            range = {0, 180},
            wheel = 1)
    public float projectionAngularTolerance = 180;
    /**
     * How much of what is left of the joint's linear error after the solve the child is moved by, each tick: 1 all of
     * it, 0 none (UE's {@code ProjectionLinearAlpha}). Ours defaults to 0, UE's to 1: Box3D's joints are soft, so a
     * contact's push on a chain is partly joint stretch, which this takes back every step — at 1 a stone could not lift
     * a braid's tip (Chaos's are hard, and leave little to take). Doc 56 §21.11.3.
     */
    @Configurable(
            name = "es.physics.constraint.projection_linear_alpha",
            tips = "es.physics.constraint.projection_linear_alpha.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float projectionLinearAlpha = 0;
    /** And of its angular error past a locked or limited angle (UE's {@code ProjectionAngularAlpha}, 0) */
    @Configurable(
            name = "es.physics.constraint.projection_angular_alpha",
            tips = "es.physics.constraint.projection_angular_alpha.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float projectionAngularAlpha = 0;

    @Configurable(name = "es.physics.constraint.linear_breakable", tips = "es.physics.constraint.linear_breakable.tips")
    public boolean linearBreakable;
    /** N (UE 300 in its units) */
    @Configurable(
            name = "es.physics.constraint.linear_break_threshold",
            tips = "es.physics.constraint.linear_break_threshold.tips")
    @ConfigNumber(
            range = {0, 1000000},
            wheel = 0.5)
    public float linearBreakThreshold = 3;

    @Configurable(
            name = "es.physics.constraint.angular_breakable",
            tips = "es.physics.constraint.angular_breakable.tips")
    public boolean angularBreakable;
    /** N·m (UE 500 in its units) */
    @Configurable(
            name = "es.physics.constraint.angular_break_threshold",
            tips = "es.physics.constraint.angular_break_threshold.tips")
    @ConfigNumber(
            range = {0, 1000000},
            wheel = 0.01)
    public float angularBreakThreshold = 0.05f;
    /**
     * Bent further than its threshold from where its position drive pulls, the drive pulls toward where it is now: it
     * stays bent (UE's {@code bLinearPlasticity}, Chaos only). Only along axes with a position drive, not locked.
     */
    @Configurable(
            name = "es.physics.constraint.linear_plasticity",
            tips = "es.physics.constraint.linear_plasticity.tips")
    public boolean linearPlasticity;
    /** A share of how far the joint is from the child body's origin, else the parent's; above 1 too (UE 0.1) */
    @Configurable(
            name = "es.physics.constraint.linear_plasticity_threshold",
            tips = "es.physics.constraint.linear_plasticity_threshold.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.01)
    public float linearPlasticityThreshold = 0.1f;

    @Configurable(
            name = "es.physics.constraint.linear_plasticity_type",
            tips = "es.physics.constraint.linear_plasticity_type.tips")
    public PlasticityType linearPlasticityType = PlasticityType.FREE;
    /** UE's {@code bAngularPlasticity} (Chaos only): turned further than its threshold from its target, it keeps the turn. */
    @Configurable(
            name = "es.physics.constraint.angular_plasticity",
            tips = "es.physics.constraint.angular_plasticity.tips")
    public boolean angularPlasticity;
    /** Degrees (UE 10) */
    @Configurable(
            name = "es.physics.constraint.angular_plasticity_threshold",
            tips = "es.physics.constraint.angular_plasticity_threshold.tips")
    @ConfigNumber(
            range = {0, 180},
            wheel = 1)
    public float angularPlasticityThreshold = 10;

    /** UE's {@code EConstraintPlasticityType}: when a linear target moves. */
    public enum PlasticityType {
        /** Whenever it is pulled past the threshold */
        FREE,
        /** Only when the child came nearer */
        SHRINK,
        /** Only when the child went further */
        GROW
    }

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
        projectionLinearAlpha = o.projectionLinearAlpha;
        projectionAngularAlpha = o.projectionAngularAlpha;
        linearBreakable = o.linearBreakable;
        linearBreakThreshold = o.linearBreakThreshold;
        angularBreakable = o.angularBreakable;
        angularBreakThreshold = o.angularBreakThreshold;
        linearPlasticity = o.linearPlasticity;
        linearPlasticityThreshold = o.linearPlasticityThreshold;
        linearPlasticityType = o.linearPlasticityType;
        angularPlasticity = o.angularPlasticity;
        angularPlasticityThreshold = o.angularPlasticityThreshold;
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
        return x instanceof ConstraintProfile o
                && linearXMotion == o.linearXMotion
                && linearYMotion == o.linearYMotion
                && linearZMotion == o.linearZMotion
                && Float.compare(linearLimit, o.linearLimit) == 0
                && linearLimitSettings.equals(o.linearLimitSettings)
                && twistMotion == o.twistMotion
                && swing1Motion == o.swing1Motion
                && swing2Motion == o.swing2Motion
                && Float.compare(lowerTwistLimit, o.lowerTwistLimit) == 0
                && Float.compare(upperTwistLimit, o.upperTwistLimit) == 0
                && Float.compare(swing1Limit, o.swing1Limit) == 0
                && Float.compare(swing2Limit, o.swing2Limit) == 0
                && swingShape == o.swingShape
                && twistLimitSettings.equals(o.twistLimitSettings)
                && swingLimitSettings.equals(o.swingLimitSettings)
                && linearDriveX.equals(o.linearDriveX)
                && linearDriveY.equals(o.linearDriveY)
                && linearDriveZ.equals(o.linearDriveZ)
                && linearPositionTarget.equals(o.linearPositionTarget)
                && linearVelocityTarget.equals(o.linearVelocityTarget)
                && angularDriveMode == o.angularDriveMode
                && slerpDrive.equals(o.slerpDrive)
                && twistDrive.equals(o.twistDrive)
                && swingDrive.equals(o.swingDrive)
                && orientationTarget.equals(o.orientationTarget)
                && angularVelocityTarget.equals(o.angularVelocityTarget)
                && disableCollision == o.disableCollision
                && parentDominates == o.parentDominates
                && massConditioning == o.massConditioning
                && projection == o.projection
                && Float.compare(projectionLinearTolerance, o.projectionLinearTolerance) == 0
                && Float.compare(projectionAngularTolerance, o.projectionAngularTolerance) == 0
                && Float.compare(projectionLinearAlpha, o.projectionLinearAlpha) == 0
                && Float.compare(projectionAngularAlpha, o.projectionAngularAlpha) == 0
                && linearBreakable == o.linearBreakable
                && Float.compare(linearBreakThreshold, o.linearBreakThreshold) == 0
                && angularBreakable == o.angularBreakable
                && Float.compare(angularBreakThreshold, o.angularBreakThreshold) == 0
                && linearPlasticity == o.linearPlasticity
                && Float.compare(linearPlasticityThreshold, o.linearPlasticityThreshold) == 0
                && linearPlasticityType == o.linearPlasticityType
                && angularPlasticity == o.angularPlasticity
                && Float.compare(angularPlasticityThreshold, o.angularPlasticityThreshold) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                linearXMotion,
                linearYMotion,
                linearZMotion,
                linearLimit,
                twistMotion,
                swing1Motion,
                swing2Motion,
                lowerTwistLimit,
                upperTwistLimit,
                swing1Limit,
                swing2Limit,
                swingShape,
                angularDriveMode);
    }
}
