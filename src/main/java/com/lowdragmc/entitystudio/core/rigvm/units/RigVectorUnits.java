package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigAxis;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.units.RigSpatialMath.ClampSpatialMode;
import com.lowdragmc.entitystudio.core.rigvm.units.RigSpatialMath.Scratch;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Vectors of three numbers: arithmetic a number at a time, lengths and directions, and where points stand to planes.
 *
 * <p>Asked for what has no answer (a vector divided by one with a nothing in it, the direction of no vector at all),
 * a node gives the vector of nothing.
 *
 * @implNote Unreal's {@code RigVMFunction_MathVector}, node for node, without the two Bezier nodes it has given up
 *     and without From Double. Unreal also warns where it gives nothing for want of an answer. Its Clamp Spatially
 *     can draw the shape it clamps to; this one, which asks for no context, does not. Two more places where this
 *     departs from it:
 *     <ul>
 *       <li>Parallel and Orthogonal go by the angle between the two vectors whatever their lengths. Unreal hands
 *           them as they are to a test written for vectors of length one, so that two long vectors well apart
 *           count as parallel and two long ones nearly at right angles do not count as orthogonal.
 *       <li>Clamp Spatially with a capsule only ever pushes a point out of it. Unreal's, for a point beyond one
 *           end, also pulls it in to within the capsule's length of that end's centre, which it does nowhere else
 *           on the capsule.
 *     </ul>
 */
public final class RigVectorUnits {

    private RigVectorUnits() {}

    private static final String CATEGORY = "Math|Vector";
    private static final float SMALL = RigSpatialMath.SMALL;

    /** A vector of three numbers. */
    @RigUnit(id = "math.vector.make", name = "Make Vector", category = CATEGORY, pure = true)
    public static void makeVector(float x, float y, float z, @RigUnit.Out Vector3f result) {
        result.set(x, y, z);
    }

    /** A vector's three numbers. */
    @RigUnit(id = "math.vector.break", name = "Break Vector", category = CATEGORY, pure = true)
    public static void breakVector(
            Vector3fc vector, @RigUnit.Out FloatRef x, @RigUnit.Out FloatRef y, @RigUnit.Out FloatRef z) {
        x.value = vector.x();
        y.value = vector.y();
        z.value = vector.z();
    }

    /** The vector whose three numbers are all one number. */
    @RigUnit(
            id = "math.vector.from_float",
            name = "From Float",
            category = CATEGORY,
            keywords = "convert,cast",
            pure = true)
    public static void fromFloat(float value, @RigUnit.Out Vector3f result) {
        result.set(value);
    }

    /** The sum of two vectors. */
    @RigUnit(id = "math.vector.add", name = "Add", category = CATEGORY, keywords = "sum,plus,+", pure = true)
    public static void addVectors(Vector3fc a, Vector3fc b, @RigUnit.Out Vector3f result) {
        a.add(b, result);
    }

    /** One vector less another. */
    @RigUnit(id = "math.vector.subtract", name = "Subtract", category = CATEGORY, keywords = "minus,-", pure = true)
    public static void subtractVectors(Vector3fc a, Vector3fc b, @RigUnit.Out Vector3f result) {
        a.sub(b, result);
    }

    /** Two vectors multiplied, each number by the other's. */
    @RigUnit(id = "math.vector.multiply", name = "Multiply", category = CATEGORY, keywords = "times,*", pure = true)
    public static void multiplyVectors(
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc a,
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc b,
            @RigUnit.Out Vector3f result) {
        a.mul(b, result);
    }

    /** A vector made longer or shorter by a factor. */
    @RigUnit(id = "math.vector.scale", name = "Scale", category = CATEGORY, keywords = "multiply,times,*", pure = true)
    public static void scaleVector(
            Vector3fc value, @RigUnit.Pin(value = "1") float factor, @RigUnit.Out Vector3f result) {
        value.mul(factor, result);
    }

    /** One vector divided by another, number by number; the vector of nothing when any of the second's is nothing. */
    @RigUnit(id = "math.vector.divide", name = "Divide", category = CATEGORY, keywords = "over,/", pure = true)
    public static void divideVectors(
            Vector3fc a, @RigUnit.Pin(value = "1, 1, 1") Vector3fc b, @RigUnit.Out Vector3f result) {
        if (Math.abs(b.x()) <= SMALL || Math.abs(b.y()) <= SMALL || Math.abs(b.z()) <= SMALL) {
            result.zero();
        } else {
            a.div(b, result);
        }
    }

    /**
     * What is left of each number of one vector after taking the other's out of it as many whole times as it goes;
     * the vector of nothing unless all the second's are above nothing.
     */
    @RigUnit(id = "math.vector.modulo", name = "Modulo", category = CATEGORY, keywords = "remainder,%", pure = true)
    public static void moduloVectors(
            Vector3fc a, @RigUnit.Pin(value = "1, 1, 1") Vector3fc b, @RigUnit.Out Vector3f result) {
        if (b.x() <= SMALL || b.y() <= SMALL || b.z() <= SMALL) {
            result.zero();
        } else {
            result.set(a.x() % b.x(), a.y() % b.y(), a.z() % b.z());
        }
    }

    /** The smaller of each pair of numbers of two vectors. */
    @RigUnit(id = "math.vector.min", name = "Minimum", category = CATEGORY, pure = true)
    public static void minVectors(Vector3fc a, Vector3fc b, @RigUnit.Out Vector3f result) {
        a.min(b, result);
    }

    /** The larger of each pair of numbers of two vectors. */
    @RigUnit(id = "math.vector.max", name = "Maximum", category = CATEGORY, pure = true)
    public static void maxVectors(Vector3fc a, Vector3fc b, @RigUnit.Out Vector3f result) {
        a.max(b, result);
    }

    /** A vector pointing the other way. */
    @RigUnit(id = "math.vector.negate", name = "Negate", category = CATEGORY, keywords = "invert,-", pure = true)
    public static void negateVector(Vector3fc value, @RigUnit.Out Vector3f result) {
        value.negate(result);
    }

    /** A vector with none of its numbers below nothing. */
    @RigUnit(id = "math.vector.abs", name = "Absolute", category = CATEGORY, pure = true)
    public static void absVector(Vector3fc value, @RigUnit.Out Vector3f result) {
        value.absolute(result);
    }

    /** Each number of a vector as the whole number at or below it. */
    @RigUnit(id = "math.vector.floor", name = "Floor", category = CATEGORY, keywords = "round", pure = true)
    public static void floorVector(Vector3fc value, @RigUnit.Out Vector3f result) {
        value.floor(result);
    }

    /** Each number of a vector as the whole number at or above it. */
    @RigUnit(id = "math.vector.ceil", name = "Ceiling", category = CATEGORY, keywords = "round", pure = true)
    public static void ceilVector(Vector3fc value, @RigUnit.Out Vector3f result) {
        value.ceil(result);
    }

    /** Each number of a vector as the whole number nearest it; a number halfway between two goes up. */
    @RigUnit(id = "math.vector.round", name = "Round", category = CATEGORY, pure = true)
    public static void roundVector(Vector3fc value, @RigUnit.Out Vector3f result) {
        result.set((float) Math.floor(value.x() + 0.5f), (float) Math.floor(value.y() + 0.5f), (float)
                Math.floor(value.z() + 0.5f));
    }

    /** For each number of a vector, -1 when it is below nothing and 1 otherwise. */
    @RigUnit(id = "math.vector.sign", name = "Sign", category = CATEGORY, pure = true)
    public static void signVector(Vector3fc value, @RigUnit.Out Vector3f result) {
        result.set(value.x() < 0f ? -1f : 1f, value.y() < 0f ? -1f : 1f, value.z() < 0f ? -1f : 1f);
    }

    /** A vector with each of its numbers kept between a least and a most. */
    @RigUnit(id = "math.vector.clamp", name = "Clamp", category = CATEGORY, keywords = "limit,range", pure = true)
    public static void clampVector(
            Vector3fc value,
            Vector3fc minimum,
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc maximum,
            @RigUnit.Out Vector3f result) {
        result.set(
                RigMathUnits.clamp(value.x(), minimum.x(), maximum.x()),
                RigMathUnits.clamp(value.y(), minimum.y(), maximum.y()),
                RigMathUnits.clamp(value.z(), minimum.z(), maximum.z()));
    }

    /**
     * A vector between two others.
     *
     * @param t how far from {@code a} to {@code b}: 0 is {@code a}, 1 is {@code b}; not limited to between them
     */
    @RigUnit(
            id = "math.vector.lerp",
            name = "Interpolate",
            category = CATEGORY,
            keywords = "lerp,mix,blend",
            pure = true)
    public static void lerpVectors(
            Vector3fc a, @RigUnit.Pin(value = "1, 1, 1") Vector3fc b, float t, @RigUnit.Out Vector3f result) {
        a.lerp(b, t, result);
    }

    /**
     * A vector moved from one range to another, number by number. When the source range has no width in any one
     * of the three, the answer is the start of the target.
     *
     * @param clamp whether the answer stays inside the target range when the vector is outside the source's
     */
    @RigUnit(id = "math.vector.remap", name = "Remap", category = CATEGORY, keywords = "range,map", pure = true)
    public static void remapVector(
            Vector3fc value,
            Vector3fc sourceMinimum,
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc sourceMaximum,
            Vector3fc targetMinimum,
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc targetMaximum,
            boolean clamp,
            @RigUnit.Out Vector3f result) {
        float sx = sourceMaximum.x() - sourceMinimum.x();
        float sy = sourceMaximum.y() - sourceMinimum.y();
        float sz = sourceMaximum.z() - sourceMinimum.z();
        float tx = 0f;
        float ty = 0f;
        float tz = 0f;
        if (Math.abs(sx) > SMALL && Math.abs(sy) > SMALL && Math.abs(sz) > SMALL) {
            tx = (value.x() - sourceMinimum.x()) / sx;
            ty = (value.y() - sourceMinimum.y()) / sy;
            tz = (value.z() - sourceMinimum.z()) / sz;
        }
        if (clamp) {
            tx = Math.max(0f, Math.min(1f, tx));
            ty = Math.max(0f, Math.min(1f, ty));
            tz = Math.max(0f, Math.min(1f, tz));
        }
        result.set(
                targetMinimum.x() + (targetMaximum.x() - targetMinimum.x()) * tx,
                targetMinimum.y() + (targetMaximum.y() - targetMinimum.y()) * ty,
                targetMinimum.z() + (targetMaximum.z() - targetMinimum.z()) * tz);
    }

    /**
     * Whether every number of a vector is nothing, near enough.
     *
     * @param tolerance how far from nothing each may be and still count
     */
    @RigUnit(id = "math.vector.is_nearly_zero", name = "Is Nearly Zero", category = CATEGORY, pure = true)
    public static boolean isNearlyZero(Vector3fc value, float tolerance) {
        return RigSpatialMath.isNearlyZero(value, Math.max(tolerance, SMALL));
    }

    /**
     * Whether two vectors are the same, near enough.
     *
     * @param tolerance how far apart each pair of their numbers may be and still count
     */
    @RigUnit(
            id = "math.vector.is_nearly_equal",
            name = "Is Nearly Equal",
            category = CATEGORY,
            keywords = "==,same",
            pure = true)
    public static boolean isNearlyEqual(Vector3fc a, Vector3fc b, float tolerance) {
        float t = Math.max(tolerance, SMALL);
        return Math.abs(a.x() - b.x()) <= t && Math.abs(a.y() - b.y()) <= t && Math.abs(a.z() - b.z()) <= t;
    }

    /** Three angles in radians as degrees. */
    @RigUnit(id = "math.vector.degrees", name = "Degrees", category = CATEGORY, keywords = "angle,convert", pure = true)
    public static void degreesVector(Vector3fc value, @RigUnit.Out Vector3f result) {
        result.set((float) Math.toDegrees(value.x()), (float) Math.toDegrees(value.y()), (float)
                Math.toDegrees(value.z()));
    }

    /** Three angles in degrees as radians. */
    @RigUnit(id = "math.vector.radians", name = "Radians", category = CATEGORY, keywords = "angle,convert", pure = true)
    public static void radiansVector(Vector3fc value, @RigUnit.Out Vector3f result) {
        result.set((float) Math.toRadians(value.x()), (float) Math.toRadians(value.y()), (float)
                Math.toRadians(value.z()));
    }

    /** A vector's length multiplied by itself: cheaper than the length, and enough to tell which of two is longer. */
    @RigUnit(id = "math.vector.length_squared", name = "Length Squared", category = CATEGORY, pure = true)
    public static float lengthSquared(Vector3fc value) {
        return value.lengthSquared();
    }

    /** A vector's length. */
    @RigUnit(id = "math.vector.length", name = "Length", category = CATEGORY, keywords = "size,magnitude", pure = true)
    public static float length(Vector3fc value) {
        return value.length();
    }

    /** How far apart two points are. */
    @RigUnit(id = "math.vector.distance", name = "Distance Between", category = CATEGORY, pure = true)
    public static float distance(Vector3fc a, Vector3fc b) {
        return a.distance(b);
    }

    /** The vector at right angles to two others, as long as the area of the parallelogram they make. */
    @RigUnit(id = "math.vector.cross", name = "Cross", category = CATEGORY, keywords = "perpendicular,^", pure = true)
    public static void cross(Vector3fc a, Vector3fc b, @RigUnit.Out Vector3f result) {
        a.cross(b, result);
    }

    /** How much two vectors point the same way: the product of their lengths and the cosine of the angle between. */
    @RigUnit(id = "math.vector.dot", name = "Dot", category = CATEGORY, keywords = "project,|", pure = true)
    public static float dot(Vector3fc a, Vector3fc b) {
        return a.dot(b);
    }

    /** A vector's direction: the same vector made one long. The vector of nothing has none. */
    @RigUnit(
            id = "math.vector.normalize",
            name = "Unit",
            category = CATEGORY,
            keywords = "normalize,direction",
            pure = true)
    public static void unit(Vector3fc value, @RigUnit.Out Vector3f result) {
        if (RigSpatialMath.isNearlyZero(value)) {
            result.zero();
        } else {
            value.normalize(result);
        }
    }

    /** A vector made a length, pointing as it did. The vector of nothing points nowhere and stays nothing. */
    @RigUnit(
            id = "math.vector.set_length",
            name = "Set Length",
            category = CATEGORY,
            keywords = "resize,scale",
            pure = true)
    public static void setLength(
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc value,
            @RigUnit.Pin(value = "1") float length,
            @RigUnit.Out Vector3f result) {
        if (RigSpatialMath.isNearlyZero(value)) {
            result.zero();
        } else {
            value.normalize(length, result);
        }
    }

    /** A vector with its length kept between a least and a most, pointing as it did. */
    @RigUnit(
            id = "math.vector.clamp_length",
            name = "Clamp Length",
            category = CATEGORY,
            keywords = "limit",
            pure = true)
    public static void clampLength(
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc value,
            float minimumLength,
            @RigUnit.Pin(value = "1") float maximumLength,
            @RigUnit.Out Vector3f result) {
        if (RigSpatialMath.isNearlyZero(value)) {
            result.zero();
            return;
        }
        float length = value.length();
        value.mul(RigMathUnits.clamp(length, minimumLength, maximumLength) / length, result);
    }

    /**
     * A vector as a mirror shows it.
     *
     * @param normal the direction the mirror faces; with none, the answer is the vector of nothing
     */
    @RigUnit(
            id = "math.vector.mirror_on_normal",
            name = "Mirror on Normal",
            category = CATEGORY,
            keywords = "reflect",
            pure = true)
    public static void mirrorOnNormal(
            Vector3fc value, @RigUnit.Pin(value = "1, 0, 0") Vector3fc normal, @RigUnit.Out Vector3f result) {
        float lengthSquared = normal.lengthSquared();
        if (lengthSquared < SMALL) {
            result.zero();
            return;
        }
        float twice = 2f * value.dot(normal) / lengthSquared;
        result.set(value.x() - normal.x() * twice, value.y() - normal.y() * twice, value.z() - normal.z() * twice);
    }

    /** The angle between two vectors, in radians; nothing when either is the vector of nothing. */
    @RigUnit(id = "math.vector.angle", name = "Angle Between", category = CATEGORY, pure = true)
    public static float angle(Vector3fc a, Vector3fc b) {
        if (RigSpatialMath.isNearlyZero(a) || RigSpatialMath.isNearlyZero(b)) {
            return 0f;
        }
        return a.angle(b);
    }

    /** Whether two vectors lie along one line, the same way or opposite, to within about a degree. */
    @RigUnit(id = "math.vector.parallel", name = "Parallel", category = CATEGORY, pure = true)
    public static boolean parallel(
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc a, @RigUnit.Pin(value = "1, 0, 0") Vector3fc b) {
        if (RigSpatialMath.isNearlyZero(a) || RigSpatialMath.isNearlyZero(b)) {
            return false;
        }
        return Math.abs(a.dot(b)) >= 0.999845f * a.length() * b.length();
    }

    /** Whether two vectors are at right angles, to within about a degree. */
    @RigUnit(
            id = "math.vector.orthogonal",
            name = "Orthogonal",
            category = CATEGORY,
            keywords = "perpendicular",
            pure = true)
    public static boolean orthogonal(
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc a, @RigUnit.Pin(value = "0, 1, 0") Vector3fc b) {
        if (RigSpatialMath.isNearlyZero(a) || RigSpatialMath.isNearlyZero(b)) {
            return false;
        }
        return Math.abs(a.dot(b)) <= 0.017455f * a.length() * b.length();
    }

    /**
     * A point kept in or out of a shape.
     *
     * @param value   the point
     * @param axis    which of the space's axes the shape lies along
     * @param type    the shape: between two planes across the axis, between two cylinders round it, between two
     *                spheres, or outside a capsule along it
     * @param minimum the least the point's distance may be: from the plane across the axis, from the axis, from the
     *                middle; for a capsule, its radius
     * @param maximum the most; none when it is not more than the least. For a capsule, its length end to end
     * @param space   where the shape stands
     */
    @RigUnit(
            id = "math.vector.clamp_spatially",
            name = "Clamp Spatially",
            category = CATEGORY,
            keywords = "collide,limit,plane,sphere,cylinder,capsule",
            pure = true)
    public static void clampSpatially(
            Vector3fc value,
            RigAxis axis,
            ClampSpatialMode type,
            float minimum,
            @RigUnit.Pin(value = "100") float maximum,
            Trs space,
            @RigUnit.Out Vector3f result,
            @RigUnit.State Scratch scratch) {
        RigSpatialMath.clampSpatially(result.set(value), axis, type, minimum, maximum, space, scratch);
    }

    /**
     * Where a line meets a plane.
     *
     * @param start      a point on the line
     * @param direction  which way the line runs
     * @param planePoint a point on the plane
     * @param planeNormal the direction the plane faces
     * @param distance   how far from the start the meeting is
     * @param result     the meeting, on whichever side of the start it is; the vector of nothing when the line
     *                   runs along the plane
     */
    @RigUnit(
            id = "math.vector.intersect_plane",
            name = "Intersect Plane",
            category = CATEGORY,
            keywords = "ray,line,hit",
            pure = true)
    public static void intersectPlane(
            Vector3fc start,
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc direction,
            Vector3fc planePoint,
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc planeNormal,
            @RigUnit.Out Vector3f result,
            @RigUnit.Out FloatRef distance) {
        float along = planeNormal.dot(direction);
        if (Math.abs(along) <= SMALL) {
            result.zero();
            distance.value = 0f;
            return;
        }
        float t = ((planePoint.x() - start.x()) * planeNormal.x()
                        + (planePoint.y() - start.y()) * planeNormal.y()
                        + (planePoint.z() - start.z()) * planeNormal.z())
                / along;
        float sx = start.x();
        float sy = start.y();
        float sz = start.z();
        result.set(sx + direction.x() * t, sy + direction.y() * t, sz + direction.z() * t);
        distance.value = result.distance(sx, sy, sz);
    }

    /**
     * How far a point is from a plane.
     *
     * @param planePoint          a point on the plane
     * @param planeNormal         the direction the plane faces; with none, both answers are nothing
     * @param closestPointOnPlane the point of the plane nearest
     * @param signedDistance      how far, below nothing behind the plane
     */
    @RigUnit(
            id = "math.vector.distance_to_plane",
            name = "Distance To Plane",
            category = CATEGORY,
            keywords = "project",
            pure = true)
    public static void distanceToPlane(
            Vector3fc point,
            Vector3fc planePoint,
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc planeNormal,
            @RigUnit.Out Vector3f closestPointOnPlane,
            @RigUnit.Out FloatRef signedDistance) {
        float length = planeNormal.length();
        if (length < SMALL) {
            closestPointOnPlane.zero();
            signedDistance.value = 0f;
            return;
        }
        float nx = planeNormal.x() / length;
        float ny = planeNormal.y() / length;
        float nz = planeNormal.z() / length;
        float d = (point.x() - planePoint.x()) * nx
                + (point.y() - planePoint.y()) * ny
                + (point.z() - planePoint.z()) * nz;
        closestPointOnPlane.set(point.x() - nx * d, point.y() - ny * d, point.z() - nz * d);
        signedDistance.value = d;
    }

    /** A point as an offset from another: the one less the other. */
    @RigUnit(
            id = "math.vector.make_relative",
            name = "Make Relative",
            category = CATEGORY,
            keywords = "local,offset",
            pure = true)
    public static void makeRelative(Vector3fc global, Vector3fc parent, @RigUnit.Out Vector3f local) {
        global.sub(parent, local);
    }

    /** A point from its offset from another: the two added. */
    @RigUnit(
            id = "math.vector.make_absolute",
            name = "Make Absolute",
            category = CATEGORY,
            keywords = "global",
            pure = true)
    public static void makeAbsolute(Vector3fc local, Vector3fc parent, @RigUnit.Out Vector3f global) {
        local.add(parent, global);
    }

    /**
     * A point as a mirror standing somewhere shows it.
     *
     * @param mirrorAxis       which of the mirror's axes its plane is across
     * @param axisToFlip       not used for a point: for a rotation, which of its axes comes out turned
     * @param centralTransform where the mirror stands
     */
    @RigUnit(
            id = "math.vector.mirror",
            name = "Mirror",
            category = CATEGORY,
            keywords = "reflect,symmetry",
            pure = true)
    public static void mirror(
            Vector3fc value,
            RigAxis mirrorAxis,
            @RigUnit.Pin(value = "Z") RigAxis axisToFlip,
            Trs centralTransform,
            @RigUnit.Out Vector3f result,
            @RigUnit.State Scratch scratch) {
        Vector3f local = centralTransform.inverseTransformPosition(scratch.a.set(value));
        mirrorAxis.set(local, -mirrorAxis.of(local));
        centralTransform.transformPosition(result.set(local));
    }

    /** All the vectors of an array added up. */
    @RigUnit(id = "math.vector.array_sum", name = "Array Sum", category = CATEGORY, keywords = "total", pure = true)
    public static void arraySum(@RigUnit.Pin(elements = Vector3f.class) RigArray array, @RigUnit.Out Vector3f sum) {
        float x = 0f;
        float y = 0f;
        float z = 0f;
        for (int i = 0, n = array.size(); i < n; i++) {
            Vector3f v = array.get(i);
            x += v.x;
            y += v.y;
            z += v.z;
        }
        sum.set(x, y, z);
    }

    /** The mean of the vectors of an array; the vector of nothing for an empty one. */
    @RigUnit(
            id = "math.vector.array_average",
            name = "Array Average",
            category = CATEGORY,
            keywords = "mean,centre",
            pure = true)
    public static void arrayAverage(
            @RigUnit.Pin(elements = Vector3f.class) RigArray array, @RigUnit.Out Vector3f average) {
        arraySum(array, average);
        if (!array.isEmpty()) {
            average.div(array.size());
        }
    }
}
