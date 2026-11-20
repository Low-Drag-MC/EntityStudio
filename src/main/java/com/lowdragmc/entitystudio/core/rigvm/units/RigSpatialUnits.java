package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Vectors, rotations and transforms.
 *
 * <p>A rotation typed as angles is in degrees about x, then y, then z, as everywhere an author types one. A
 * transform applied to a point scales it, then turns it, then moves it; two multiplied, {@code a} then {@code b},
 * is the transform that puts a point where {@code b} would in the space {@code a} stands in.
 *
 * @implNote Unreal's {@code RigVMFunction_MathVector}, {@code _MathQuaternion} and {@code _MathTransform}.
 */
public final class RigSpatialUnits {

    private RigSpatialUnits() {}

    // ------------------------------------------------------------------------------------------------ vectors

    /** A vector of three numbers. */
    @RigUnit(id = "math.vector.make", name = "Make Vector", category = "Math|Vector", pure = true)
    public static void makeVector(float x, float y, float z, @RigUnit.Out Vector3f result) {
        result.set(x, y, z);
    }

    /** A vector's three numbers. */
    @RigUnit(id = "math.vector.break", name = "Break Vector", category = "Math|Vector", pure = true)
    public static void breakVector(
            Vector3fc vector, @RigUnit.Out FloatRef x, @RigUnit.Out FloatRef y, @RigUnit.Out FloatRef z) {
        x.value = vector.x();
        y.value = vector.y();
        z.value = vector.z();
    }

    /** The sum of two vectors. */
    @RigUnit(id = "math.vector.add", name = "Add", category = "Math|Vector", keywords = "sum,plus,+", pure = true)
    public static void addVectors(Vector3fc a, Vector3fc b, @RigUnit.Out Vector3f result) {
        a.add(b, result);
    }

    /** One vector less another: the way from {@code b} to {@code a}. */
    @RigUnit(
            id = "math.vector.subtract",
            name = "Subtract",
            category = "Math|Vector",
            keywords = "minus,-",
            pure = true)
    public static void subtractVectors(Vector3fc a, Vector3fc b, @RigUnit.Out Vector3f result) {
        a.sub(b, result);
    }

    /** A vector made longer or shorter. */
    @RigUnit(
            id = "math.vector.scale",
            name = "Scale",
            category = "Math|Vector",
            keywords = "multiply,times,*",
            pure = true)
    public static void scaleVector(
            Vector3fc vector, @RigUnit.Pin(value = "1") float factor, @RigUnit.Out Vector3f result) {
        vector.mul(factor, result);
    }

    /** Two vectors multiplied number by number. */
    @RigUnit(
            id = "math.vector.multiply",
            name = "Multiply",
            category = "Math|Vector",
            keywords = "times,*",
            pure = true)
    public static void multiplyVectors(
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc a,
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc b,
            @RigUnit.Out Vector3f result) {
        a.mul(b, result);
    }

    /** A vector turned to point the other way. */
    @RigUnit(id = "math.vector.negate", name = "Negate", category = "Math|Vector", pure = true)
    public static void negateVector(Vector3fc vector, @RigUnit.Out Vector3f result) {
        vector.negate(result);
    }

    /** How long a vector is. */
    @RigUnit(
            id = "math.vector.length",
            name = "Length",
            category = "Math|Vector",
            keywords = "magnitude,size",
            pure = true)
    public static float length(Vector3fc vector) {
        return vector.length();
    }

    /** How far apart two points are. */
    @RigUnit(id = "math.vector.distance", name = "Distance", category = "Math|Vector", pure = true)
    public static float distance(Vector3fc a, Vector3fc b) {
        return a.distance(b);
    }

    /** A vector of the same direction and a length of one; nothing for a vector with no length. */
    @RigUnit(
            id = "math.vector.normalize",
            name = "Normalize",
            category = "Math|Vector",
            keywords = "unit,direction",
            pure = true)
    public static void normalize(Vector3fc vector, @RigUnit.Out Vector3f result) {
        float length = vector.length();
        if (length < 1e-8f) {
            result.zero();
        } else {
            vector.div(length, result);
        }
    }

    /** How much two vectors point the same way: their lengths multiplied by the cosine of the angle between. */
    @RigUnit(id = "math.vector.dot", name = "Dot", category = "Math|Vector", pure = true)
    public static float dot(Vector3fc a, Vector3fc b) {
        return a.dot(b);
    }

    /** The vector at right angles to two others. */
    @RigUnit(id = "math.vector.cross", name = "Cross", category = "Math|Vector", pure = true)
    public static void cross(Vector3fc a, Vector3fc b, @RigUnit.Out Vector3f result) {
        a.cross(b, result);
    }

    /**
     * A point between two others.
     *
     * @param t how far from {@code a} to {@code b}: 0 is {@code a}, 1 is {@code b}
     */
    @RigUnit(
            id = "math.vector.lerp",
            name = "Interpolate",
            category = "Math|Vector",
            keywords = "lerp,mix,blend",
            pure = true)
    public static void lerpVectors(Vector3fc a, Vector3fc b, float t, @RigUnit.Out Vector3f result) {
        a.lerp(b, t, result);
    }

    // ---------------------------------------------------------------------------------------------- rotations

    /** A rotation from angles in degrees about x, then y, then z. */
    @RigUnit(
            id = "math.quat.from_euler",
            name = "From Euler",
            category = "Math|Rotation",
            keywords = "angles,degrees",
            pure = true)
    public static void fromEuler(Vector3fc degrees, @RigUnit.Out Quaternionf result) {
        result.rotationXYZ((float) Math.toRadians(degrees.x()), (float) Math.toRadians(degrees.y()), (float)
                Math.toRadians(degrees.z()));
    }

    /** A rotation as angles in degrees about x, then y, then z. */
    @RigUnit(
            id = "math.quat.to_euler",
            name = "To Euler",
            category = "Math|Rotation",
            keywords = "angles,degrees",
            pure = true)
    public static void toEuler(Quaternionfc rotation, @RigUnit.Out Vector3f degrees) {
        rotation.getEulerAnglesXYZ(degrees);
        degrees.set((float) Math.toDegrees(degrees.x), (float) Math.toDegrees(degrees.y), (float)
                Math.toDegrees(degrees.z));
    }

    /** A rotation by an angle in degrees about an axis. */
    @RigUnit(id = "math.quat.from_axis_angle", name = "From Axis and Angle", category = "Math|Rotation", pure = true)
    public static void fromAxisAngle(
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc axis, float degrees, @RigUnit.Out Quaternionf result) {
        float length = axis.length();
        if (length < 1e-8f) {
            result.identity();
        } else {
            result.fromAxisAngleRad(
                    axis.x() / length, axis.y() / length, axis.z() / length, (float) Math.toRadians(degrees));
        }
    }

    /**
     * Two rotations one after the other: the rotation that turns by {@code b} and then by {@code a}, which is
     * {@code b} done in the space {@code a} has turned to.
     */
    @RigUnit(
            id = "math.quat.multiply",
            name = "Multiply",
            category = "Math|Rotation",
            keywords = "combine,*",
            pure = true)
    public static void multiplyRotations(Quaternionfc a, Quaternionfc b, @RigUnit.Out Quaternionf result) {
        a.mul(b, result);
    }

    /** The rotation that undoes another. */
    @RigUnit(id = "math.quat.inverse", name = "Inverse", category = "Math|Rotation", pure = true)
    public static void inverseRotation(Quaternionfc rotation, @RigUnit.Out Quaternionf result) {
        rotation.conjugate(result);
    }

    /** A rotation made a rotation again: of length one, after sums that may have left it otherwise. */
    @RigUnit(id = "math.quat.normalize", name = "Normalize", category = "Math|Rotation", pure = true)
    public static void normalizeRotation(Quaternionfc rotation, @RigUnit.Out Quaternionf result) {
        rotation.normalize(result);
    }

    /** A vector turned by a rotation. */
    @RigUnit(id = "math.quat.rotate_vector", name = "Rotate Vector", category = "Math|Rotation", pure = true)
    public static void rotateVector(Quaternionfc rotation, Vector3fc vector, @RigUnit.Out Vector3f result) {
        rotation.transform(vector, result);
    }

    /**
     * A rotation between two others, the short way round.
     *
     * @param t how far from {@code a} to {@code b}: 0 is {@code a}, 1 is {@code b}
     */
    @RigUnit(
            id = "math.quat.slerp",
            name = "Interpolate",
            category = "Math|Rotation",
            keywords = "slerp,blend",
            pure = true)
    public static void slerp(Quaternionfc a, Quaternionfc b, float t, @RigUnit.Out Quaternionf result) {
        a.slerp(b, t, result);
    }

    // --------------------------------------------------------------------------------------------- transforms

    /** A transform from where, which way and how big. */
    @RigUnit(id = "math.transform.make", name = "Make Transform", category = "Math|Transform", pure = true)
    public static void makeTransform(
            Vector3fc translation,
            Quaternionfc rotation,
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc scale,
            @RigUnit.Out Trs result) {
        result.translation.set(translation);
        result.rotation.set(rotation);
        result.scale.set(scale);
    }

    /** A transform's where, which way and how big. */
    @RigUnit(id = "math.transform.break", name = "Break Transform", category = "Math|Transform", pure = true)
    public static void breakTransform(
            Trs transform,
            @RigUnit.Out Vector3f translation,
            @RigUnit.Out Quaternionf rotation,
            @RigUnit.Out Vector3f scale) {
        translation.set(transform.translation);
        rotation.set(transform.rotation);
        scale.set(transform.scale);
    }

    /**
     * Two transforms one after the other: {@code child} as it stands in the space of {@code parent}, which is where
     * a thing at {@code child} under a parent at {@code parent} ends up.
     */
    @RigUnit(
            id = "math.transform.multiply",
            name = "Multiply",
            category = "Math|Transform",
            keywords = "combine,*",
            pure = true)
    public static void multiplyTransforms(Trs parent, Trs child, @RigUnit.Out Trs result) {
        result.mul(parent, child);
    }

    /**
     * One transform as seen from another: what {@code global} is in the space of {@code parent}, the opposite of
     * {@link #multiplyTransforms}.
     */
    @RigUnit(id = "math.transform.make_relative", name = "Make Relative", category = "Math|Transform", pure = true)
    public static void makeRelative(Trs global, Trs parent, @RigUnit.Out Trs result) {
        result.relativeTo(global, parent);
    }

    /** A point put where a transform puts it: scaled, turned, then moved. */
    @RigUnit(
            id = "math.transform.transform_position",
            name = "Transform Position",
            category = "Math|Transform",
            pure = true)
    public static void transformPosition(Trs transform, Vector3fc position, @RigUnit.Out Vector3f result) {
        transform.transformPosition(result.set(position));
    }

    /**
     * A transform between two others: the place and the size in a straight line, the rotation the short way round.
     *
     * @param t how far from {@code a} to {@code b}: 0 is {@code a}, 1 is {@code b}
     */
    @RigUnit(
            id = "math.transform.lerp",
            name = "Interpolate",
            category = "Math|Transform",
            keywords = "lerp,blend",
            pure = true)
    public static void lerpTransforms(Trs a, Trs b, float t, @RigUnit.Out Trs result) {
        result.lerp(a, b, t);
    }
}
