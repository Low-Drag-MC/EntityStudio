package com.lowdragmc.entitystudio.core.animdynamics;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.mojang.serialization.Codec;
import org.joml.Vector3f;

/**
 * <b>One body of a chain, as an author sets it up</b> — Unreal's {@code FAnimPhysBodyDefinition}
 * with its {@code FAnimPhysConstraintSetup} folded in: the box the inertia comes from, where the
 * joint sits on it, how the joint may move and turn, and how big the body is against a limit.
 *
 * <p>One per bone of the chain, root first; the editor keeps the list in step with the chain the
 * way Unreal's {@code UpdateChainPhysicsBodyDefinitions} does — a bone that joins the chain gets a
 * row copied from the first one, a bone that leaves it loses its row. A chain the compiler meets
 * with fewer rows than bones uses the first row for the rest, so a definition authored once
 * applies to the whole chain.
 *
 * <h2>Two defaults that are not Unreal's, on purpose</h2>
 *
 * <ul>
 *   <li>{@link #boxExtents} of zero and {@link #localJointOffset} of zero mean <b>fit the body to
 *       the bone</b>: a box as long as the bone, as thick as {@link #sphereCollisionRadius}, hung
 *       half a bone below the joint. Unreal's zero offset puts the body's centre on the joint and
 *       its default box is a ten-centimetre cube, which no bone matches — every Unreal setup starts
 *       by typing extents per body. Type them here and they are used exactly as typed.</li>
 *   <li>{@link #angularConstraintType} starts as {@code Cone} of thirty degrees where Unreal starts
 *       as {@code Angular} with every range at zero, which is a locked joint: a fresh Unreal node
 *       does nothing until it is configured. Switch to {@code Angular} for per-axis ranges.</li>
 * </ul>
 *
 * <p>Every length is in blocks. Persisted as one string per row, like the limits.
 */
public final class AnimPhysBodyDefinition {

    /** Split on {@code |}, which no bone name contains; vectors are {@code x,y,z}. */
    public static final Codec<AnimPhysBodyDefinition> CODEC =
            Codec.STRING.xmap(AnimPhysBodyDefinition::parse, AnimPhysBodyDefinition::write);

    /**
     * The bone this body drives — the row's identity, and so its title rather than a field: the
     * editor keeps one row per bone of the chain, the way Unreal's
     * {@code UpdateChainPhysicsBodyDefinitions} does, and a bone typed into a row would be overwritten
     * by the next sync.
     */
    public BoneName boundBone = BoneName.EMPTY;

    /** Full widths of the inertia box in the bone's own axes, blocks; all zero = fit to the bone. */
    @Configurable(name = "es.anim_dynamics.box_extents", tips = "es.anim_dynamics.box_extents.tips")
    public Vector3f boxExtents = new Vector3f();

    /** Where the body's centre sits from the joint, in the bone's own axes; zero = half a bone down. */
    @Configurable(name = "es.anim_dynamics.local_joint_offset", tips = "es.anim_dynamics.local_joint_offset.tips")
    public Vector3f localJointOffset = new Vector3f();

    // ---- constraint setup ----

    @Configurable(
            name = "es.anim_dynamics.angular_constraint_type",
            tips = "es.anim_dynamics.angular_constraint_type.tips")
    public AnimPhysAngularConstraintType angularConstraintType = AnimPhysAngularConstraintType.Cone;

    /** Which of the bone's axes is the twist axis, for an {@code Angular} range. */
    @Configurable(name = "es.anim_dynamics.twist_axis", tips = "es.anim_dynamics.twist_axis.tips")
    public AnimPhysTwistAxis twistAxis = AnimPhysTwistAxis.AxisX;

    /** Half-angle of the cone, degrees, when the type is {@code Cone}. */
    @Configurable(name = "es.anim_dynamics.cone_angle", tips = "es.anim_dynamics.cone_angle.tips")
    @ConfigNumber(
            range = {0, 180},
            wheel = 1)
    public float coneAngle = 30f;

    /** Per-axis lower bounds, degrees, when the type is {@code Angular}; equal bounds lock an axis. */
    @Configurable(name = "es.anim_dynamics.angular_limits_min", tips = "es.anim_dynamics.angular_limits.tips")
    public Vector3f angularLimitsMin = new Vector3f();

    @Configurable(name = "es.anim_dynamics.angular_limits_max", tips = "es.anim_dynamics.angular_limits.tips")
    public Vector3f angularLimitsMax = new Vector3f();

    @Configurable(name = "es.anim_dynamics.linear_x_limit_type", tips = "es.anim_dynamics.linear_limit_type.tips")
    public AnimPhysLinearConstraintType linearXLimitType = AnimPhysLinearConstraintType.Limited;

    @Configurable(name = "es.anim_dynamics.linear_y_limit_type", tips = "es.anim_dynamics.linear_limit_type.tips")
    public AnimPhysLinearConstraintType linearYLimitType = AnimPhysLinearConstraintType.Limited;

    @Configurable(name = "es.anim_dynamics.linear_z_limit_type", tips = "es.anim_dynamics.linear_limit_type.tips")
    public AnimPhysLinearConstraintType linearZLimitType = AnimPhysLinearConstraintType.Limited;

    /** How far the joint may slide along each of its axes, blocks; zero range = a ball joint. */
    @Configurable(name = "es.anim_dynamics.linear_axes_min", tips = "es.anim_dynamics.linear_axes.tips")
    public Vector3f linearAxesMin = new Vector3f();

    @Configurable(name = "es.anim_dynamics.linear_axes_max", tips = "es.anim_dynamics.linear_axes.tips")
    public Vector3f linearAxesMax = new Vector3f();

    // ---- collision ----

    @Configurable(name = "es.anim_dynamics.collision_type", tips = "es.anim_dynamics.collision_type.tips")
    public AnimPhysCollisionType collisionType = AnimPhysCollisionType.CustomSphere;

    /**
     * The body's radius against a limit sphere or plane, blocks — and, for a fitted body, half the
     * thickness of its box.
     */
    @Configurable(
            name = "es.anim_dynamics.sphere_collision_radius",
            tips = "es.anim_dynamics.sphere_collision_radius.tips")
    @ConfigNumber(
            range = {0.01, 2},
            wheel = 0.01)
    public float sphereCollisionRadius = 0.06f;

    public AnimPhysBodyDefinition() {}

    /** Whether the linear setup is a plain ball joint — Unreal's {@code bLinearFullyLocked}. */
    public boolean linearFullyLocked() {
        return locked(linearXLimitType, linearAxesMin.x, linearAxesMax.x)
                && locked(linearYLimitType, linearAxesMin.y, linearAxesMax.y)
                && locked(linearZLimitType, linearAxesMin.z, linearAxesMax.z);
    }

    private static boolean locked(AnimPhysLinearConstraintType type, float min, float max) {
        return type == AnimPhysLinearConstraintType.Limited && Math.abs(max - min) < 1.0E-6f && Math.abs(min) < 1.0E-6f;
    }

    /** Whether the box is left to be fitted to the bone. */
    public boolean fitsBox() {
        return boxExtents.lengthSquared() < 1.0E-12f;
    }

    /** Whether the body's centre is left to be placed half a bone down. */
    public boolean fitsOffset() {
        return localJointOffset.lengthSquared() < 1.0E-12f;
    }

    public AnimPhysBodyDefinition copy() {
        AnimPhysBodyDefinition copy = new AnimPhysBodyDefinition();
        copy.boundBone = boundBone;
        copy.boxExtents.set(boxExtents);
        copy.localJointOffset.set(localJointOffset);
        copy.angularConstraintType = angularConstraintType;
        copy.twistAxis = twistAxis;
        copy.coneAngle = coneAngle;
        copy.angularLimitsMin.set(angularLimitsMin);
        copy.angularLimitsMax.set(angularLimitsMax);
        copy.linearXLimitType = linearXLimitType;
        copy.linearYLimitType = linearYLimitType;
        copy.linearZLimitType = linearZLimitType;
        copy.linearAxesMin.set(linearAxesMin);
        copy.linearAxesMax.set(linearAxesMax);
        copy.collisionType = collisionType;
        copy.sphereCollisionRadius = sphereCollisionRadius;
        return copy;
    }

    /** The row with every field scaled into the rig's model units — see {@code AnimDynamicsSettings.copyScaledInto}. */
    public AnimPhysBodyDefinition scaled(float modelUnitsPerBlock) {
        AnimPhysBodyDefinition scaled = copy();
        scaled.boxExtents.mul(modelUnitsPerBlock);
        scaled.localJointOffset.mul(modelUnitsPerBlock);
        scaled.linearAxesMin.mul(modelUnitsPerBlock);
        scaled.linearAxesMax.mul(modelUnitsPerBlock);
        scaled.sphereCollisionRadius *= modelUnitsPerBlock;
        return scaled;
    }

    // ---- the row as text ----

    public static AnimPhysBodyDefinition parse(String text) {
        AnimPhysBodyDefinition body = new AnimPhysBodyDefinition();
        String[] parts = text.split("\\|", -1);
        int i = 0;
        if (parts.length > i) body.boundBone = BoneName.of(parts[i++]);
        if (parts.length > i) readVector(parts[i++], body.boxExtents);
        if (parts.length > i) readVector(parts[i++], body.localJointOffset);
        if (parts.length > i)
            body.angularConstraintType =
                    readEnum(parts[i++], AnimPhysAngularConstraintType.class, body.angularConstraintType);
        if (parts.length > i) body.twistAxis = readEnum(parts[i++], AnimPhysTwistAxis.class, body.twistAxis);
        if (parts.length > i) body.coneAngle = parseFloat(parts[i++], body.coneAngle);
        if (parts.length > i) readVector(parts[i++], body.angularLimitsMin);
        if (parts.length > i) readVector(parts[i++], body.angularLimitsMax);
        if (parts.length > i)
            body.linearXLimitType = readEnum(parts[i++], AnimPhysLinearConstraintType.class, body.linearXLimitType);
        if (parts.length > i)
            body.linearYLimitType = readEnum(parts[i++], AnimPhysLinearConstraintType.class, body.linearYLimitType);
        if (parts.length > i)
            body.linearZLimitType = readEnum(parts[i++], AnimPhysLinearConstraintType.class, body.linearZLimitType);
        if (parts.length > i) readVector(parts[i++], body.linearAxesMin);
        if (parts.length > i) readVector(parts[i++], body.linearAxesMax);
        if (parts.length > i)
            body.collisionType = readEnum(parts[i++], AnimPhysCollisionType.class, body.collisionType);
        if (parts.length > i) body.sphereCollisionRadius = parseFloat(parts[i], body.sphereCollisionRadius);
        return body;
    }

    public static String write(AnimPhysBodyDefinition body) {
        return body.boundBone.name()
                + "|" + vector(body.boxExtents)
                + "|" + vector(body.localJointOffset)
                + "|" + body.angularConstraintType.name()
                + "|" + body.twistAxis.name()
                + "|" + body.coneAngle
                + "|" + vector(body.angularLimitsMin)
                + "|" + vector(body.angularLimitsMax)
                + "|" + body.linearXLimitType.name()
                + "|" + body.linearYLimitType.name()
                + "|" + body.linearZLimitType.name()
                + "|" + vector(body.linearAxesMin)
                + "|" + vector(body.linearAxesMax)
                + "|" + body.collisionType.name()
                + "|" + body.sphereCollisionRadius;
    }

    private static String vector(Vector3f v) {
        return v.x + "," + v.y + "," + v.z;
    }

    /** ⚠️ A malformed number leaves the field at its default rather than throwing — a hand-edited row opens with one odd value, not a lost graph. */
    private static void readVector(String text, Vector3f into) {
        String[] xyz = text.split(",");
        if (xyz.length == 3) {
            into.set(parseFloat(xyz[0], into.x), parseFloat(xyz[1], into.y), parseFloat(xyz[2], into.z));
        }
    }

    private static <E extends Enum<E>> E readEnum(String text, Class<E> type, E fallback) {
        try {
            return Enum.valueOf(type, text.trim());
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private static float parseFloat(String text, float fallback) {
        try {
            return Float.parseFloat(text.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
