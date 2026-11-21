package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigAxis;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.units.RigSpatialMath.Scratch;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Rotations.
 *
 * <p>A rotation typed as three angles is in degrees, composed in an {@link EulerRotationOrder}; an angle about an
 * axis is in radians. Two rotations multiplied, {@code a} by {@code b}, turn by {@code b} first and then by
 * {@code a}: {@code b} done in the space {@code a} has turned to.
 *
 * @implNote Unreal's {@code RigVMFunction_MathQuaternion}, node for node, but for three things there is no call for
 *     here: the two that go to and from its {@code FRotator}, a type this has none of, and Rotation Order, which
 *     only holds a value for other pins and is the generic Constant here. Its To Vectors names the three axes
 *     forward, right and up, which is what its own X, Y and Z mean to it; here they go by their letters. Its
 *     Rotation From X Vector keeps its Z upright; here it is Y that is up.
 */
public final class RigQuatUnits {

    private RigQuatUnits() {}

    private static final String CATEGORY = "Math|Quaternion";
    private static final float SMALL = RigSpatialMath.SMALL;

    /** A rotation from its four numbers, as they are: not made one long. */
    @RigUnit(id = "math.quat.make", name = "Make Quat", category = CATEGORY, pure = true)
    public static void makeRotation(
            float x, float y, float z, @RigUnit.Pin(value = "1") float w, @RigUnit.Out Quaternionf result) {
        result.set(x, y, z, w);
    }

    /**
     * A rotation by an angle about an axis.
     *
     * @param axis  the line to turn about; with none there is no rotation
     * @param angle how far, in radians
     */
    @RigUnit(id = "math.quat.from_axis_angle", name = "From Axis And Angle", category = CATEGORY, pure = true)
    public static void fromAxisAngle(
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc axis, float angle, @RigUnit.Out Quaternionf result) {
        float length = axis.length();
        if (length < SMALL) {
            result.identity();
        } else {
            result.fromAxisAngleRad(axis.x() / length, axis.y() / length, axis.z() / length, angle);
        }
    }

    /**
     * A rotation from three angles in degrees.
     *
     * @param euler         the angles about x, y and z
     * @param rotationOrder the order they are composed in
     */
    @RigUnit(
            id = "math.quat.from_euler",
            name = "From Euler",
            category = CATEGORY,
            keywords = "angles,degrees",
            pure = true)
    public static void fromEuler(Vector3fc euler, EulerRotationOrder rotationOrder, @RigUnit.Out Quaternionf result) {
        rotationOrder.toQuaternion(euler, result);
    }

    /** The shortest rotation that turns one vector's direction to another's; none when either is nothing. */
    @RigUnit(
            id = "math.quat.from_two_vectors",
            name = "From Two Vectors",
            category = CATEGORY,
            keywords = "between,align",
            pure = true)
    public static void fromTwoVectors(
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc a,
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc b,
            @RigUnit.Out Quaternionf result) {
        if (RigSpatialMath.isNearlyZero(a) || RigSpatialMath.isNearlyZero(b)) {
            result.identity();
        } else {
            RigSpatialMath.between(a, b, result);
        }
    }

    /**
     * The axis a rotation turns about and how far.
     *
     * @param axis  the line; x for no rotation
     * @param angle how far, in radians from minus pi to pi: the short way round
     */
    @RigUnit(id = "math.quat.to_axis_angle", name = "To Axis And Angle", category = CATEGORY, pure = true)
    public static void toAxisAngle(Quaternionfc value, @RigUnit.Out Vector3f axis, @RigUnit.Out FloatRef angle) {
        float length = (float) Math.sqrt(
                value.x() * value.x() + value.y() * value.y() + value.z() * value.z() + value.w() * value.w());
        float sine = length < SMALL
                ? 0f
                : (float) Math.sqrt(value.x() * value.x() + value.y() * value.y() + value.z() * value.z()) / length;
        if (sine < 1e-4f) {
            axis.set(1f, 0f, 0f);
            angle.value = 0f;
            return;
        }
        float scale = 1f / (sine * length);
        axis.set(value.x() * scale, value.y() * scale, value.z() * scale);
        float turned = 2f * (float) Math.acos(Math.max(-1f, Math.min(1f, value.w() / length)));
        angle.value = turned > (float) Math.PI ? turned - (float) (Math.PI * 2.0) : turned;
    }

    /**
     * Where a rotation turns the three axes to.
     *
     * @param x where the x axis points once turned
     * @param y where the y axis points
     * @param z where the z axis points
     */
    @RigUnit(
            id = "math.quat.to_vectors",
            name = "To Vectors",
            category = CATEGORY,
            keywords = "axes,forward,right,up",
            pure = true)
    public static void toVectors(
            Quaternionfc value, @RigUnit.Out Vector3f x, @RigUnit.Out Vector3f y, @RigUnit.Out Vector3f z) {
        float length = (float) Math.sqrt(
                value.x() * value.x() + value.y() * value.y() + value.z() * value.z() + value.w() * value.w());
        if (length < SMALL) {
            x.set(1f, 0f, 0f);
            y.set(0f, 1f, 0f);
            z.set(0f, 0f, 1f);
            return;
        }
        float qx = value.x() / length, qy = value.y() / length, qz = value.z() / length, qw = value.w() / length;
        x.set(1f - 2f * (qy * qy + qz * qz), 2f * (qx * qy + qw * qz), 2f * (qx * qz - qw * qy));
        y.set(2f * (qx * qy - qw * qz), 1f - 2f * (qx * qx + qz * qz), 2f * (qy * qz + qw * qx));
        z.set(2f * (qx * qz + qw * qy), 2f * (qy * qz - qw * qx), 1f - 2f * (qx * qx + qy * qy));
    }

    /**
     * A rotation about the same axis, turned a factor as far.
     *
     * @param factor 0.5 is half the rotation, 2 the rotation twice, -1 the other way
     */
    @RigUnit(id = "math.quat.scale", name = "Scale", category = CATEGORY, keywords = "multiply,amount", pure = true)
    public static void scaleRotation(
            Quaternionfc value, @RigUnit.Pin(value = "1") float factor, @RigUnit.Out Quaternionf result) {
        float w = Math.max(-1f, Math.min(1f, value.w()));
        float sine = (float) Math.sqrt(1f - w * w);
        if (sine < 1e-6f) {
            result.identity();
            return;
        }
        float angle = 2f * (float) Math.acos(w);
        result.fromAxisAngleRad(value.x() / sine, value.y() / sine, value.z() / sine, angle * factor);
    }

    /**
     * A rotation as three angles in degrees.
     *
     * @param rotationOrder the order they are composed in
     */
    @RigUnit(
            id = "math.quat.to_euler",
            name = "To Euler",
            category = CATEGORY,
            keywords = "angles,degrees",
            pure = true)
    public static void toEuler(Quaternionfc value, EulerRotationOrder rotationOrder, @RigUnit.Out Vector3f result) {
        rotationOrder.fromQuaternion(value, result);
    }

    /** Two rotations one after the other: by {@code b} first and then by {@code a}. */
    @RigUnit(id = "math.quat.multiply", name = "Multiply", category = CATEGORY, keywords = "combine,*", pure = true)
    public static void multiplyRotations(Quaternionfc a, Quaternionfc b, @RigUnit.Out Quaternionf result) {
        a.mul(b, result);
    }

    /** The rotation that undoes a rotation. */
    @RigUnit(id = "math.quat.inverse", name = "Inverse", category = CATEGORY, keywords = "invert,undo", pure = true)
    public static void inverseRotation(Quaternionfc value, @RigUnit.Out Quaternionf result) {
        value.invert(result);
    }

    /**
     * A rotation between two others, the short way round.
     *
     * @param t how far from {@code a} to {@code b}: 0 is {@code a}, 1 is {@code b}
     */
    @RigUnit(id = "math.quat.slerp", name = "Interpolate", category = CATEGORY, keywords = "slerp,blend", pure = true)
    public static void slerp(Quaternionfc a, Quaternionfc b, float t, @RigUnit.Out Quaternionf result) {
        a.slerp(b, t, result);
    }

    /** How alike two rotations are: 1 or -1 for the same, 0 for half a turn apart. */
    @RigUnit(id = "math.quat.dot", name = "Dot", category = CATEGORY, pure = true)
    public static float dot(Quaternionfc a, Quaternionfc b) {
        return a.x() * b.x() + a.y() * b.y() + a.z() * b.z() + a.w() * b.w();
    }

    /** A rotation's four numbers made one long, as a rotation's have to be; no rotation for four nothings. */
    @RigUnit(id = "math.quat.normalize", name = "Unit", category = CATEGORY, keywords = "normalize", pure = true)
    public static void normalizeRotation(Quaternionfc value, @RigUnit.Out Quaternionf result) {
        float lengthSquared =
                value.x() * value.x() + value.y() * value.y() + value.z() * value.z() + value.w() * value.w();
        if (lengthSquared < SMALL) {
            result.identity();
        } else {
            value.normalize(result);
        }
    }

    /** A vector turned by a rotation. */
    @RigUnit(id = "math.quat.rotate_vector", name = "Rotate Vector", category = CATEGORY, pure = true)
    public static void rotateVector(Quaternionfc transform, Vector3fc vector, @RigUnit.Out Vector3f result) {
        transform.transform(vector, result);
    }

    /** Where a rotation turns one of the three axes to. */
    @RigUnit(id = "math.quat.axis", name = "Axis", category = CATEGORY, pure = true)
    public static void axis(Quaternionfc quaternion, RigAxis axis, @RigUnit.Out Vector3f result) {
        switch (axis) {
            case X -> result.set(1f, 0f, 0f);
            case Y -> result.set(0f, 1f, 0f);
            case Z -> result.set(0f, 0f, 1f);
        }
        quaternion.transform(result);
    }

    /**
     * A rotation as two: a turn about an axis, and whatever else it does. Turning by the twist and then by the
     * swing is the rotation.
     *
     * @param twistAxis the axis; with none both answers are no rotation
     * @param swing     what turns the axis itself
     * @param twist     the turn about the axis
     */
    @RigUnit(
            id = "math.quat.swing_twist",
            name = "To Swing & Twist",
            category = CATEGORY,
            keywords = "decompose,roll",
            pure = true)
    public static void swingTwist(
            Quaternionfc input,
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc twistAxis,
            @RigUnit.Out Quaternionf swing,
            @RigUnit.Out Quaternionf twist) {
        float length = twistAxis.length();
        if (length < 1e-4f) {
            swing.identity();
            twist.identity();
            return;
        }
        float ax = twistAxis.x() / length, ay = twistAxis.y() / length, az = twistAxis.z() / length;
        float along = ax * input.x() + ay * input.y() + az * input.z();
        float tx = ax * along, ty = ay * along, tz = az * along, tw = input.w();
        float size = tx * tx + ty * ty + tz * tz + tw * tw;
        if (size < SMALL) {
            // half a turn about a line across the axis: no twist in it
            twist.identity();
        } else {
            twist.set(tx, ty, tz, tw).normalize();
        }
        float sx = input.x(), sy = input.y(), sz = input.z(), sw = input.w();
        // input times the twist undone
        swing.set(sx, sy, sz, sw).mul(-twist.x, -twist.y, -twist.z, twist.w);
    }

    /** A rotation as it is in the space of another: what turned by {@code parent} gives {@code global}. */
    @RigUnit(
            id = "math.quat.make_relative",
            name = "Make Relative",
            category = CATEGORY,
            keywords = "local",
            pure = true)
    public static void makeRelative(Quaternionfc global, Quaternionfc parent, @RigUnit.Out Quaternionf local) {
        float gx = global.x(), gy = global.y(), gz = global.z(), gw = global.w();
        parent.invert(local).mul(gx, gy, gz, gw).normalize();
    }

    /** A rotation given in the space of another, out of it: {@code local} then {@code parent}. */
    @RigUnit(
            id = "math.quat.make_absolute",
            name = "Make Absolute",
            category = CATEGORY,
            keywords = "global",
            pure = true)
    public static void makeAbsolute(Quaternionfc local, Quaternionfc parent, @RigUnit.Out Quaternionf global) {
        parent.mul(local, global).normalize();
    }

    /**
     * A rotation as a mirror standing somewhere shows it. A mirrored rotation is not one, so it is made again from
     * two of its mirrored axes, and the third comes out turned the other way.
     *
     * @param mirrorAxis       which of the mirror's axes its plane is across
     * @param axisToFlip       which of the rotation's own axes is the one that comes out turned
     * @param centralTransform where the mirror stands
     */
    @RigUnit(id = "math.quat.mirror", name = "Mirror", category = CATEGORY, keywords = "reflect,symmetry", pure = true)
    public static void mirror(
            Quaternionfc value,
            RigAxis mirrorAxis,
            @RigUnit.Pin(value = "Z") RigAxis axisToFlip,
            Trs centralTransform,
            @RigUnit.Out Quaternionf result,
            @RigUnit.State Scratch scratch) {
        Trs whole = scratch.u.identity();
        whole.rotation.set(value);
        RigTransformUnits.mirror(whole, mirrorAxis, axisToFlip, centralTransform, scratch.t, scratch);
        result.set(scratch.t.rotation);
    }

    /**
     * The rotation that turns the x axis to point along a vector, without rolling about it: its z axis stays level.
     * No rotation for the vector of nothing.
     */
    @RigUnit(
            id = "math.quat.from_x_vector",
            name = "Rotation From X Vector",
            category = CATEGORY,
            keywords = "look,aim,orientation",
            pure = true)
    public static void fromXVector(@RigUnit.Pin(value = "1, 0, 0") Vector3fc value, @RigUnit.Out Quaternionf result) {
        float flat = (float) Math.sqrt(value.x() * value.x() + value.z() * value.z());
        if (flat < SMALL && Math.abs(value.y()) < SMALL) {
            result.identity();
            return;
        }
        float yaw = (float) Math.atan2(-value.z(), value.x());
        float pitch = (float) Math.atan2(value.y(), flat);
        result.rotationY(yaw).rotateZ(pitch);
    }
}
