package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigAxis;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.units.RigSpatialMath.ClampSpatialMode;
import com.lowdragmc.entitystudio.core.rigvm.units.RigSpatialMath.Scratch;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Transforms: a place, a rotation and a size together.
 *
 * <p>A transform applied to a point scales it, then turns it, then moves it. Two multiplied, {@code a} by
 * {@code b}, are {@code a} as it stands in the space of {@code b}: what is at {@code a} under a parent at
 * {@code b}. (The other way round from two rotations multiplied, which is how Unreal has both.)
 *
 * @implNote Unreal's {@code RigVMFunction_MathTransform}, node for node, but for the two that go to and from its
 *     {@code FEulerTransform}, a type this has none of (Transform from SRT gives the transform alone). Its Clamp
 *     Spatially can draw the shape it clamps to; this one, which asks for no context, does not.
 */
public final class RigTransformUnits {

    private RigTransformUnits() {}

    private static final String CATEGORY = "Math|Transform";

    /** A transform from where, which way and how big. */
    @RigUnit(id = "math.transform.make", name = "Make Transform", category = CATEGORY, pure = true)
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
    @RigUnit(id = "math.transform.break", name = "Break Transform", category = CATEGORY, pure = true)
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
     * A transform from where, three angles and how big.
     *
     * @param rotation      the angles about x, y and z, in degrees
     * @param rotationOrder the order they are composed in
     */
    @RigUnit(
            id = "math.transform.from_srt",
            name = "Transform from SRT",
            category = CATEGORY,
            keywords = "euler,angles",
            pure = true)
    public static void fromSrt(
            Vector3fc location,
            Vector3fc rotation,
            EulerRotationOrder rotationOrder,
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc scale,
            @RigUnit.Out Trs transform) {
        transform.translation.set(location);
        rotationOrder.toQuaternion(rotation, transform.rotation);
        transform.scale.set(scale);
    }

    /**
     * Where a transform's rotation turns the three axes to.
     *
     * @param x where the x axis points once turned
     * @param y where the y axis points
     * @param z where the z axis points
     */
    @RigUnit(
            id = "math.transform.to_vectors",
            name = "To Vectors",
            category = CATEGORY,
            keywords = "axes,forward,right,up",
            pure = true)
    public static void toVectors(Trs value, @RigUnit.Out Vector3f x, @RigUnit.Out Vector3f y, @RigUnit.Out Vector3f z) {
        RigQuatUnits.toVectors(value.rotation, x, y, z);
    }

    /** Two transforms one after the other: {@code a} as it stands in the space of {@code b}. */
    @RigUnit(
            id = "math.transform.multiply",
            name = "Multiply",
            category = CATEGORY,
            keywords = "combine,*",
            pure = true)
    public static void multiplyTransforms(Trs a, Trs b, @RigUnit.Out Trs result) {
        result.mul(b, a);
    }

    /** One transform as seen from another: what {@code global} is in the space of {@code parent}. */
    @RigUnit(
            id = "math.transform.make_relative",
            name = "Make Relative",
            category = CATEGORY,
            keywords = "local",
            pure = true)
    public static void makeRelative(Trs global, Trs parent, @RigUnit.Out Trs local) {
        local.relativeTo(global, parent);
        local.rotation.normalize();
    }

    /** A transform given in the space of another, out of it: where {@code local} under {@code parent} is. */
    @RigUnit(
            id = "math.transform.make_absolute",
            name = "Make Absolute",
            category = CATEGORY,
            keywords = "global",
            pure = true)
    public static void makeAbsolute(Trs local, Trs parent, @RigUnit.Out Trs global) {
        global.mul(parent, local);
    }

    /**
     * Turns a chain of transforms from each being given in the rig's space to each being given from its parent,
     * or the other way.
     *
     * @param transforms    the transforms, each one's parent before it in the array
     * @param targetSpace   what they are to be when done: {@code LOCAL} takes them as global and makes each
     *                      relative to its parent; {@code GLOBAL} takes them as local and works each out
     * @param root          the parent of those that have none in the array
     * @param parentIndices for each transform, where in the array its parent is; -1, or an index not before its
     *                      own, for one whose parent is the root. Left empty, each one's parent is the one before
     *                      it. Given, there has to be one for each transform, or nothing is done
     */
    @RigUnit(
            id = "math.transform.accumulate_array",
            name = "Make Transform Array Relative",
            category = CATEGORY,
            keywords = "absolute,global,local,chain,accumulate")
    public static void accumulateArray(
            @RigUnit.InOut @RigUnit.Pin(elements = Trs.class) RigArray transforms,
            @RigUnit.Pin(value = "GLOBAL") RigSpace targetSpace,
            Trs root,
            @RigUnit.Pin(elements = int.class) RigArray parentIndices) {
        int count = transforms.size();
        boolean chained = parentIndices.isEmpty();
        if (count == 0 || (!chained && parentIndices.size() != count)) {
            return;
        }
        if (targetSpace == RigSpace.LOCAL) {
            // from the last back, so that each parent is still global when its child is made relative to it
            for (int i = count - 1; i >= 0; i--) {
                Trs transform = transforms.get(i);
                transform.relativeTo(transform, parentOf(transforms, parentIndices, chained, i, root));
            }
        } else {
            for (int i = 0; i < count; i++) {
                Trs transform = transforms.get(i);
                transform.mul(parentOf(transforms, parentIndices, chained, i, root), transform);
            }
        }
    }

    private static Trs parentOf(RigArray transforms, RigArray parentIndices, boolean chained, int index, Trs root) {
        int parent = chained ? index - 1 : parentIndices.getInt(index);
        return parent < 0 || parent >= index ? root : transforms.get(parent);
    }

    /** The transform that undoes a transform. */
    @RigUnit(
            id = "math.transform.inverse",
            name = "Inverse",
            category = CATEGORY,
            keywords = "invert,undo",
            pure = true)
    public static void inverseTransform(Trs value, @RigUnit.Out Trs result) {
        result.invert(value);
    }

    /**
     * A transform between two others: the place and the size in a straight line, the rotation the short way round.
     *
     * @param t how far from {@code a} to {@code b}: 0 is {@code a}, 1 is {@code b}
     */
    @RigUnit(
            id = "math.transform.lerp",
            name = "Interpolate",
            category = CATEGORY,
            keywords = "lerp,blend",
            pure = true)
    public static void lerpTransforms(Trs a, Trs b, float t, @RigUnit.Out Trs result) {
        float tx = a.translation.x + (b.translation.x - a.translation.x) * t;
        float ty = a.translation.y + (b.translation.y - a.translation.y) * t;
        float tz = a.translation.z + (b.translation.z - a.translation.z) * t;
        float sx = a.scale.x + (b.scale.x - a.scale.x) * t;
        float sy = a.scale.y + (b.scale.y - a.scale.y) * t;
        float sz = a.scale.z + (b.scale.z - a.scale.z) * t;
        a.rotation.slerp(b.rotation, t, result.rotation);
        result.translation.set(tx, ty, tz);
        result.scale.set(sx, sy, sz);
    }

    /**
     * A direction as a transform turns and sizes it, without moving it: for a vector that is an offset, not a
     * place. (A rotation's own Rotate Vector only turns.)
     */
    @RigUnit(
            id = "math.transform.rotate_vector",
            name = "Rotate Vector",
            category = CATEGORY,
            keywords = "direction",
            pure = true)
    public static void rotateVector(Trs transform, Vector3fc vector, @RigUnit.Out Vector3f result) {
        result.set(vector).mul(transform.scale);
        transform.rotation.transform(result);
    }

    /** A point put where a transform puts it: scaled, turned, then moved. */
    @RigUnit(
            id = "math.transform.transform_position",
            name = "Transform Location",
            category = CATEGORY,
            keywords = "point,position",
            pure = true)
    public static void transformLocation(Trs transform, Vector3fc location, @RigUnit.Out Vector3f result) {
        transform.transformPosition(result.set(location));
    }

    /**
     * An array of transforms as three arrays: their places, their rotations, their sizes. Left as they were when
     * there are no transforms.
     */
    @RigUnit(
            id = "math.transform.array_to_srt",
            name = "Transform Array to SRT",
            category = CATEGORY,
            keywords = "break,split",
            pure = true)
    public static void arrayToSrt(
            @RigUnit.Pin(elements = Trs.class) RigArray transforms,
            @RigUnit.Out @RigUnit.Pin(elements = Vector3f.class) RigArray translations,
            @RigUnit.Out @RigUnit.Pin(elements = Quaternionf.class) RigArray rotations,
            @RigUnit.Out @RigUnit.Pin(elements = Vector3f.class) RigArray scales) {
        int count = transforms.size();
        if (count == 0) {
            return;
        }
        translations.resize(count);
        rotations.resize(count);
        scales.resize(count);
        for (int i = 0; i < count; i++) {
            Trs transform = transforms.get(i);
            translations.<Vector3f>get(i).set(transform.translation);
            rotations.<Quaternionf>get(i).set(transform.rotation);
            scales.<Vector3f>get(i).set(transform.scale);
        }
    }

    /**
     * A transform with its place kept in or out of a shape; its rotation and size are as they were.
     *
     * @param axis    which of the space's axes the shape lies along
     * @param type    the shape: between two planes across the axis, between two cylinders round it, between two
     *                spheres, or outside a capsule along it
     * @param minimum the least the place's distance may be: from the plane across the axis, from the axis, from
     *                the middle; for a capsule, its radius
     * @param maximum the most; none when it is not more than the least. For a capsule, its length end to end
     * @param space   where the shape stands
     */
    @RigUnit(
            id = "math.transform.clamp_spatially",
            name = "Clamp Spatially",
            category = CATEGORY,
            keywords = "collide,limit,plane,sphere,cylinder,capsule",
            pure = true)
    public static void clampSpatially(
            Trs value,
            RigAxis axis,
            ClampSpatialMode type,
            float minimum,
            @RigUnit.Pin(value = "100") float maximum,
            Trs space,
            @RigUnit.Out Trs result,
            @RigUnit.State Scratch scratch) {
        result.set(value);
        RigSpatialMath.clampSpatially(result.translation, axis, type, minimum, maximum, space, scratch);
    }

    /**
     * A transform as a mirror standing somewhere shows it. Its place is mirrored. A mirrored rotation is not one,
     * so it is made again from two of its mirrored axes, and the third comes out turned the other way.
     *
     * @param mirrorAxis       which of the mirror's axes its plane is across
     * @param axisToFlip       which of the rotation's own axes is the one that comes out turned
     * @param centralTransform where the mirror stands
     */
    @RigUnit(
            id = "math.transform.mirror",
            name = "Mirror",
            category = CATEGORY,
            keywords = "reflect,symmetry",
            pure = true)
    public static void mirror(
            Trs value,
            RigAxis mirrorAxis,
            @RigUnit.Pin(value = "Z") RigAxis axisToFlip,
            Trs centralTransform,
            @RigUnit.Out Trs result,
            @RigUnit.State Scratch scratch) {
        result.relativeTo(value, centralTransform);
        RigSpatialMath.mirror(result, mirrorAxis, axisToFlip, scratch);
        result.mul(centralTransform, result);
        result.rotation.normalize();
    }
}
