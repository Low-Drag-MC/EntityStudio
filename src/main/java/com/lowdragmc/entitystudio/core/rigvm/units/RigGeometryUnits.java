package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigBox;
import com.lowdragmc.entitystudio.core.rigvm.RigColor;
import com.lowdragmc.entitystudio.core.rigvm.RigRay;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Boxes, rays, matrices and colours.
 *
 * @implNote Unreal's {@code RigVMFunction_MathBox}, {@code _MathRay}, {@code _MathMatrix} and {@code _MathColor},
 *     node for node. The Make and Break of a box, a ray and a colour are extra: Unreal makes and breaks any of its
 *     structs with one generic pair of nodes, which there is no counterpart of here. Two things differ on purpose.
 *     Intersect Ray takes the two rays as lines without end, where Unreal takes a stretch of each ten thousand
 *     units either way. And the plane a ray is intersected with faces up y when it is given no normal, as Unreal's
 *     faces up its z.
 */
public final class RigGeometryUnits {

    private RigGeometryUnits() {}

    private static final String BOX = "Math|Box";
    private static final String RAY = "Math|Ray";
    private static final String MATRIX = "Math|Matrix";
    private static final String COLOR = "Math|Color";
    private static final float SMALL = RigSpatialMath.SMALL;

    // ---------------------------------------------------------------------------------------------------- boxes

    /** A box from its least corner and its most. */
    @RigUnit(id = "math.box.make", name = "Make Box", category = BOX, pure = true)
    public static void makeBox(Vector3fc minimum, Vector3fc maximum, @RigUnit.Out RigBox result) {
        result.set(minimum, maximum);
    }

    /**
     * The smallest box that holds every point of an array; of no points, the box that holds the point of nothing.
     *
     * @param minimum its least corner
     * @param maximum its most
     * @param center  its middle
     * @param size    how big it is along each axis
     */
    @RigUnit(id = "math.box.from_array", name = "Box from Array", category = BOX, keywords = "bounds,aabb", pure = true)
    public static void boxFromArray(
            @RigUnit.Pin(elements = Vector3f.class) RigArray array,
            @RigUnit.Out RigBox box,
            @RigUnit.Out Vector3f minimum,
            @RigUnit.Out Vector3f maximum,
            @RigUnit.Out Vector3f center,
            @RigUnit.Out Vector3f size) {
        box.clear();
        for (int i = 0, n = array.size(); i < n; i++) {
            Vector3f point = array.get(i);
            box.add(point.x, point.y, point.z);
        }
        if (array.isEmpty()) {
            box.add(0f, 0f, 0f);
        }
        minimum.set(box.min);
        maximum.set(box.max);
        box.min.add(box.max, center).mul(0.5f);
        box.max.sub(box.min, size);
    }

    /** Whether a box holds anything: whether it has had a point put in it. */
    @RigUnit(id = "math.box.is_valid", name = "Is Box Valid", category = BOX, pure = true, result = "valid")
    public static boolean isBoxValid(RigBox box) {
        return box.valid;
    }

    /** A box's middle; the point of nothing for a box that holds nothing. */
    @RigUnit(id = "math.box.get_center", name = "Get Box Center", category = BOX, pure = true)
    public static void boxCenter(RigBox box, @RigUnit.Out Vector3f center) {
        if (box.valid) {
            box.min.add(box.max, center).mul(0.5f);
        } else {
            center.zero();
        }
    }

    /**
     * How big a box is.
     *
     * @param size   along each axis, from side to side
     * @param extent along each axis, from the middle to a side: half the size
     */
    @RigUnit(id = "math.box.get_size", name = "Get Box Size", category = BOX, pure = true)
    public static void boxSize(RigBox box, @RigUnit.Out Vector3f size, @RigUnit.Out Vector3f extent) {
        if (box.valid) {
            box.max.sub(box.min, size);
            size.mul(0.5f, extent);
        } else {
            size.zero();
            extent.zero();
        }
    }

    /** A box moved by an amount. */
    @RigUnit(id = "math.box.shift", name = "Shift Box", category = BOX, keywords = "move,offset", pure = true)
    public static void shiftBox(RigBox box, Vector3fc amount, @RigUnit.Out RigBox result) {
        if (!box.valid) {
            result.clear();
            return;
        }
        result.set(box);
        result.min.add(amount);
        result.max.add(amount);
    }

    /** A box moved so that its middle is at a point. */
    @RigUnit(id = "math.box.move_to", name = "Move Box To", category = BOX, pure = true)
    public static void moveBoxTo(RigBox box, Vector3fc center, @RigUnit.Out RigBox result) {
        if (!box.valid) {
            result.clear();
            return;
        }
        float dx = center.x() - (box.min.x + box.max.x) * 0.5f;
        float dy = center.y() - (box.min.y + box.max.y) * 0.5f;
        float dz = center.z() - (box.min.z + box.max.z) * 0.5f;
        result.set(box);
        result.min.add(dx, dy, dz);
        result.max.add(dx, dy, dz);
    }

    /** A box grown by an amount on every side: each side moved out that far along its axis. */
    @RigUnit(id = "math.box.expand", name = "Expand Box", category = BOX, keywords = "grow,inflate", pure = true)
    public static void expandBox(RigBox box, Vector3fc amount, @RigUnit.Out RigBox result) {
        if (!box.valid) {
            result.clear();
            return;
        }
        result.set(box);
        result.min.sub(amount);
        result.max.add(amount);
    }

    /** The smallest box along the axes that holds a box once a transform has moved, turned and sized it. */
    @RigUnit(id = "math.box.transform", name = "Transform Box", category = BOX, pure = true)
    public static void transformBox(RigBox box, Trs transform, @RigUnit.Out RigBox result) {
        if (!box.valid) {
            result.clear();
            return;
        }
        float ex = (box.max.x - box.min.x) * 0.5f * transform.scale.x;
        float ey = (box.max.y - box.min.y) * 0.5f * transform.scale.y;
        float ez = (box.max.z - box.min.z) * 0.5f * transform.scale.z;
        float cx = (box.min.x + box.max.x) * 0.5f;
        float cy = (box.min.y + box.max.y) * 0.5f;
        float cz = (box.min.z + box.max.z) * 0.5f;
        float qx = transform.rotation.x,
                qy = transform.rotation.y,
                qz = transform.rotation.z,
                qw = transform.rotation.w;
        // how far the turned box reaches along each axis: each of its half sides, as the rotation turns it
        float hx = Math.abs(ex * (1f - 2f * (qy * qy + qz * qz)))
                + Math.abs(ey * 2f * (qx * qy - qw * qz))
                + Math.abs(ez * 2f * (qx * qz + qw * qy));
        float hy = Math.abs(ex * 2f * (qx * qy + qw * qz))
                + Math.abs(ey * (1f - 2f * (qx * qx + qz * qz)))
                + Math.abs(ez * 2f * (qy * qz - qw * qx));
        float hz = Math.abs(ex * 2f * (qx * qz - qw * qy))
                + Math.abs(ey * 2f * (qy * qz + qw * qx))
                + Math.abs(ez * (1f - 2f * (qx * qx + qy * qy)));
        Vector3f middle = transform.transformPosition(result.min.set(cx, cy, cz));
        float mx = middle.x, my = middle.y, mz = middle.z;
        result.min.set(mx - hx, my - hy, mz - hz);
        result.max.set(mx + hx, my + hy, mz + hz);
        result.valid = true;
    }

    /**
     * How far a point is from a box; nothing for a point inside it.
     *
     * @param square   whether to give the distance multiplied by itself, which is cheaper and enough to compare by
     * @param valid    whether the box holds anything
     * @param distance how far
     */
    @RigUnit(id = "math.box.get_distance", name = "Get Distance to Box", category = BOX, pure = true)
    public static void distanceToBox(
            RigBox box,
            Vector3fc position,
            @RigUnit.Pin(value = "true") boolean square,
            @RigUnit.Out BoolRef valid,
            @RigUnit.Out FloatRef distance) {
        if (!box.valid) {
            valid.value = false;
            distance.value = 0f;
            return;
        }
        float dx = Math.max(0f, Math.max(box.min.x - position.x(), position.x() - box.max.x));
        float dy = Math.max(0f, Math.max(box.min.y - position.y(), position.y() - box.max.y));
        float dz = Math.max(0f, Math.max(box.min.z - position.z(), position.z() - box.max.z));
        float squared = dx * dx + dy * dy + dz * dz;
        distance.value = square ? squared : (float) Math.sqrt(squared);
        valid.value = true;
    }

    /** Whether a point is in a box, its sides included. */
    @RigUnit(id = "math.box.is_inside", name = "Is Inside Box", category = BOX, keywords = "contains", pure = true)
    public static boolean isInsideBox(RigBox box, Vector3fc position) {
        return box.valid
                && position.x() >= box.min.x
                && position.x() <= box.max.x
                && position.y() >= box.min.y
                && position.y() <= box.max.y
                && position.z() >= box.min.z
                && position.z() <= box.max.z;
    }

    /** How much room a box holds: its three sizes multiplied. */
    @RigUnit(id = "math.box.get_volume", name = "Get Box Volume", category = BOX, pure = true, result = "volume")
    public static float boxVolume(RigBox box) {
        return box.valid ? (box.max.x - box.min.x) * (box.max.y - box.min.y) * (box.max.z - box.min.z) : 0f;
    }

    // ----------------------------------------------------------------------------------------------------- rays

    /** A ray from where it starts and the direction it goes in, which is made one long. */
    @RigUnit(id = "math.ray.make", name = "Make Ray", category = RAY, pure = true)
    public static void makeRay(
            Vector3fc origin, @RigUnit.Pin(value = "0, 0, 1") Vector3fc direction, @RigUnit.Out RigRay result) {
        result.origin.set(origin);
        if (direction.lengthSquared() < SMALL) {
            result.direction.set(0f, 0f, 1f);
        } else {
            direction.normalize(result.direction);
        }
    }

    /** Where a ray starts and the direction it goes in. */
    @RigUnit(id = "math.ray.break", name = "Break Ray", category = RAY, pure = true)
    public static void breakRay(RigRay ray, @RigUnit.Out Vector3f origin, @RigUnit.Out Vector3f direction) {
        origin.set(ray.origin);
        direction.set(ray.direction);
    }

    /**
     * Where two rays come nearest each other, each taken as a line without end.
     *
     * @param result   the point halfway between the two nearest points: where they cross, when they do
     * @param distance how far apart the two nearest points are; nothing when the rays cross
     * @param ratioA   how far along the first ray its nearest point is
     * @param ratioB   how far along the second ray its nearest point is
     */
    @RigUnit(
            id = "math.ray.intersect_ray",
            name = "Intersect Ray",
            category = RAY,
            keywords = "closest,cross",
            pure = true)
    public static void intersectRay(
            RigRay a,
            RigRay b,
            @RigUnit.Out Vector3f result,
            @RigUnit.Out FloatRef distance,
            @RigUnit.Out FloatRef ratioA,
            @RigUnit.Out FloatRef ratioB) {
        Vector3f da = a.direction;
        Vector3f db = b.direction;
        float wx = a.origin.x - b.origin.x, wy = a.origin.y - b.origin.y, wz = a.origin.z - b.origin.z;
        float aa = da.dot(da);
        float ab = da.dot(db);
        float bb = db.dot(db);
        float aw = da.x * wx + da.y * wy + da.z * wz;
        float bw = db.x * wx + db.y * wy + db.z * wz;
        float denominator = aa * bb - ab * ab;
        float s;
        float t;
        if (denominator < 1e-9f * Math.max(1f, aa * bb)) {
            // side by side: from where the first starts
            s = 0f;
            t = bb < SMALL ? 0f : bw / bb;
        } else {
            s = (ab * bw - bb * aw) / denominator;
            t = (aa * bw - ab * aw) / denominator;
        }
        float ax = a.origin.x + da.x * s, ay = a.origin.y + da.y * s, az = a.origin.z + da.z * s;
        float bx = b.origin.x + db.x * t, by = b.origin.y + db.y * t, bz = b.origin.z + db.z * t;
        float apart = (float) Math.sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by) + (az - bz) * (az - bz));
        distance.value = apart < 1e-4f ? 0f : apart;
        ratioA.value = s * aa;
        ratioB.value = t * bb;
        result.set((ax + bx) * 0.5f, (ay + by) * 0.5f, (az + bz) * 0.5f);
    }

    /**
     * Where a ray meets a plane.
     *
     * @param planePoint  a point on the plane
     * @param planeNormal the direction the plane faces; up, when given none
     * @param result      the meeting, on whichever side of the ray's start it is; the point of nothing when the
     *                    ray runs along the plane
     * @param distance    how far from the ray's start the meeting is
     * @param ratio       how far along the ray: below nothing for a meeting behind its start
     */
    @RigUnit(id = "math.ray.intersect_plane", name = "Intersect Plane", category = RAY, keywords = "hit", pure = true)
    public static void intersectPlane(
            RigRay ray,
            Vector3fc planePoint,
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc planeNormal,
            @RigUnit.Out Vector3f result,
            @RigUnit.Out FloatRef distance,
            @RigUnit.Out FloatRef ratio) {
        float length = planeNormal.length();
        float nx = 0f, ny = 1f, nz = 0f;
        if (length >= SMALL) {
            nx = planeNormal.x() / length;
            ny = planeNormal.y() / length;
            nz = planeNormal.z() / length;
        }
        float along = nx * ray.direction.x + ny * ray.direction.y + nz * ray.direction.z;
        if (Math.abs(along) <= SMALL) {
            result.zero();
            distance.value = 0f;
            ratio.value = 0f;
            return;
        }
        float t = ((planePoint.x() - ray.origin.x) * nx
                        + (planePoint.y() - ray.origin.y) * ny
                        + (planePoint.z() - ray.origin.z) * nz)
                / along;
        ratio.value = t;
        result.set(
                ray.origin.x + ray.direction.x * t,
                ray.origin.y + ray.direction.y * t,
                ray.origin.z + ray.direction.z * t);
        float apart = result.distance(ray.origin);
        distance.value = apart < 1e-4f ? 0f : apart;
    }

    /** The point a distance along a ray from where it starts. */
    @RigUnit(id = "math.ray.get_at", name = "Get At", category = RAY, keywords = "point,along", pure = true)
    public static void rayAt(RigRay ray, float ratio, @RigUnit.Out Vector3f result) {
        result.set(
                ray.origin.x + ray.direction.x * ratio,
                ray.origin.y + ray.direction.y * ratio,
                ray.origin.z + ray.direction.z * ratio);
    }

    /**
     * A ray as a transform moves, turns and sizes it. Its direction is sized with the rest, and so is only one long
     * afterwards when the transform has no size to it.
     */
    @RigUnit(id = "math.ray.transform", name = "Transform Ray", category = RAY, pure = true)
    public static void transformRay(RigRay ray, Trs transform, @RigUnit.Out RigRay result) {
        float dx = ray.direction.x * transform.scale.x;
        float dy = ray.direction.y * transform.scale.y;
        float dz = ray.direction.z * transform.scale.z;
        transform.transformPosition(result.origin.set(ray.origin));
        transform.rotation.transform(result.direction.set(dx, dy, dz));
    }

    // ------------------------------------------------------------------------------------------------- matrices

    /** A matrix as a transform: its place, its rotation and its size. */
    @RigUnit(
            id = "math.matrix.to_transform",
            name = "To Transform",
            category = MATRIX,
            keywords = "convert,cast",
            pure = true)
    public static void matrixToTransform(Matrix4fc value, @RigUnit.Out Trs result) {
        result.set(value);
    }

    /** A transform as a matrix. */
    @RigUnit(
            id = "math.matrix.from_transform",
            name = "From Transform",
            category = MATRIX,
            keywords = "convert,cast",
            pure = true)
    public static void matrixFromTransform(Trs value, @RigUnit.Out Matrix4f result) {
        value.toMatrix(result);
    }

    /**
     * What a matrix does to each axis, and where it puts the middle of things.
     *
     * @param origin where it puts the point of nothing
     * @param x      what it turns and sizes the x axis to
     * @param y      the y axis
     * @param z      the z axis
     */
    @RigUnit(
            id = "math.matrix.to_vectors",
            name = "To Vectors",
            category = MATRIX,
            keywords = "axes,break",
            pure = true)
    public static void matrixToVectors(
            Matrix4fc value,
            @RigUnit.Out Vector3f origin,
            @RigUnit.Out Vector3f x,
            @RigUnit.Out Vector3f y,
            @RigUnit.Out Vector3f z) {
        origin.set(value.m30(), value.m31(), value.m32());
        x.set(value.m00(), value.m01(), value.m02());
        y.set(value.m10(), value.m11(), value.m12());
        z.set(value.m20(), value.m21(), value.m22());
    }

    /** The matrix that turns and sizes the three axes to three vectors and puts the point of nothing at a fourth. */
    @RigUnit(
            id = "math.matrix.from_vectors",
            name = "From Vectors",
            category = MATRIX,
            keywords = "axes,make",
            pure = true)
    public static void matrixFromVectors(
            Vector3fc origin,
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc x,
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc y,
            @RigUnit.Pin(value = "0, 0, 1") Vector3fc z,
            @RigUnit.Out Matrix4f result) {
        result.set(
                x.x(),
                x.y(),
                x.z(),
                0f,
                y.x(),
                y.y(),
                y.z(),
                0f,
                z.x(),
                z.y(),
                z.z(),
                0f,
                origin.x(),
                origin.y(),
                origin.z(),
                1f);
    }

    /** Two matrices one after the other: what {@code a} does, and then what {@code b} does to that. */
    @RigUnit(id = "math.matrix.multiply", name = "Multiply", category = MATRIX, keywords = "combine,*", pure = true)
    public static void multiplyMatrices(Matrix4fc a, Matrix4fc b, @RigUnit.Out Matrix4f result) {
        b.mul(a, result);
    }

    /** The matrix that undoes a matrix; the matrix that does nothing, for one that cannot be undone. */
    @RigUnit(id = "math.matrix.inverse", name = "Inverse", category = MATRIX, keywords = "invert,undo", pure = true)
    public static void inverseMatrix(Matrix4fc value, @RigUnit.Out Matrix4f result) {
        if (Math.abs(value.determinant()) < SMALL) {
            result.identity();
        } else {
            value.invert(result);
        }
    }

    // -------------------------------------------------------------------------------------------------- colours

    /** A colour from how much red, green and blue, and how opaque. */
    @RigUnit(id = "math.color.make", name = "Make Color", category = COLOR, pure = true)
    public static void makeColor(
            float r, float g, float b, @RigUnit.Pin(value = "1") float a, @RigUnit.Out RigColor result) {
        result.set(r, g, b, a);
    }

    /** A colour's red, green and blue, and how opaque it is. */
    @RigUnit(id = "math.color.break", name = "Break Color", category = COLOR, pure = true)
    public static void breakColor(
            RigColor color,
            @RigUnit.Out FloatRef r,
            @RigUnit.Out FloatRef g,
            @RigUnit.Out FloatRef b,
            @RigUnit.Out FloatRef a) {
        r.value = color.r;
        g.value = color.g;
        b.value = color.b;
        a.value = color.a;
    }

    /** The grey that is one number of red, green and blue, and wholly opaque. */
    @RigUnit(
            id = "math.color.from_float",
            name = "From Float",
            category = COLOR,
            keywords = "convert,cast,grey",
            pure = true)
    public static void colorFromFloat(float value, @RigUnit.Out RigColor result) {
        result.set(value, value, value, 1f);
    }

    /** Two colours added, part by part. */
    @RigUnit(id = "math.color.add", name = "Add", category = COLOR, keywords = "sum,plus,+", pure = true)
    public static void addColors(
            @RigUnit.Pin(value = "0, 0, 0, 1") RigColor a,
            @RigUnit.Pin(value = "0, 0, 0, 1") RigColor b,
            @RigUnit.Out RigColor result) {
        result.set(a.r + b.r, a.g + b.g, a.b + b.b, a.a + b.a);
    }

    /** One colour less another, part by part. */
    @RigUnit(id = "math.color.subtract", name = "Subtract", category = COLOR, keywords = "minus,-", pure = true)
    public static void subtractColors(
            @RigUnit.Pin(value = "0, 0, 0, 1") RigColor a,
            @RigUnit.Pin(value = "0, 0, 0, 1") RigColor b,
            @RigUnit.Out RigColor result) {
        result.set(a.r - b.r, a.g - b.g, a.b - b.b, a.a - b.a);
    }

    /** Two colours multiplied, part by part: one tinted by the other. */
    @RigUnit(id = "math.color.multiply", name = "Multiply", category = COLOR, keywords = "times,tint,*", pure = true)
    public static void multiplyColors(
            @RigUnit.Pin(value = "1, 1, 1, 1") RigColor a,
            @RigUnit.Pin(value = "1, 1, 1, 1") RigColor b,
            @RigUnit.Out RigColor result) {
        result.set(a.r * b.r, a.g * b.g, a.b * b.b, a.a * b.a);
    }

    /**
     * A colour between two others.
     *
     * @param t how far from {@code a} to {@code b}: 0 is {@code a}, 1 is {@code b}
     */
    @RigUnit(id = "math.color.lerp", name = "Interpolate", category = COLOR, keywords = "lerp,mix,blend", pure = true)
    public static void lerpColors(
            @RigUnit.Pin(value = "0, 0, 0, 1") RigColor a,
            @RigUnit.Pin(value = "1, 1, 1, 1") RigColor b,
            float t,
            @RigUnit.Out RigColor result) {
        result.set(a.r + (b.r - a.r) * t, a.g + (b.g - a.g) * t, a.b + (b.b - a.b) * t, a.a + (b.a - a.a) * t);
    }
}
