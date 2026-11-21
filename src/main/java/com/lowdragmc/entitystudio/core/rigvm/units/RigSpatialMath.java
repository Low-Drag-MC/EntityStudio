package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigAxis;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What the vector, rotation and transform nodes share: the working room a node that needs some keeps, and the few
 * pieces of geometry more than one of them does.
 *
 * @implNote Unreal's {@code FRigVMMathLibrary} and {@code FRigVMMirrorSettings}.
 */
public final class RigSpatialMath {

    private RigSpatialMath() {}

    /** What Unreal calls {@code SMALL_NUMBER}. */
    static final float SMALL = 1e-8f;

    /** How a point is kept in or out of a shape: {@link #clampSpatially}. */
    public enum ClampSpatialMode {
        /** Between two planes across the axis. */
        PLANE,
        /** Between two cylinders round the axis. */
        CYLINDER,
        /** Between two spheres. */
        SPHERE,
        /** Outside a capsule along the axis: the least is its radius, the most its whole length. */
        CAPSULE
    }

    /**
     * Working room for a node that needs some: a state of the node's, kept so that running it makes nothing new.
     * Nothing in it lasts from one call to the next.
     */
    public static final class Scratch {
        final Vector3f a = new Vector3f();
        final Vector3f b = new Vector3f();
        final Vector3f c = new Vector3f();
        final Quaternionf q = new Quaternionf();
        final Matrix3f m = new Matrix3f();
        final Trs t = new Trs();
        final Trs u = new Trs();
    }

    static boolean isNearlyZero(Vector3fc v, float tolerance) {
        return Math.abs(v.x()) <= tolerance && Math.abs(v.y()) <= tolerance && Math.abs(v.z()) <= tolerance;
    }

    /** What Unreal's {@code IsNearlyZero} is with no tolerance given. */
    static boolean isNearlyZero(Vector3fc v) {
        return isNearlyZero(v, 1e-4f);
    }

    /**
     * The shortest rotation that turns the direction of one vector to that of another; half a turn about some line
     * across them when they point opposite ways, and no rotation when either is nothing.
     */
    static Quaternionf between(Vector3fc from, Vector3fc to, Quaternionf dest) {
        float lengths = (float) Math.sqrt(from.lengthSquared() * to.lengthSquared());
        if (lengths < SMALL) {
            return dest.identity();
        }
        float ax = from.x(), ay = from.y(), az = from.z();
        float bx = to.x(), by = to.y(), bz = to.z();
        float w = lengths + (ax * bx + ay * by + az * bz);
        if (w < 1e-6f * lengths) {
            // opposite: about any line across the first vector
            if (Math.abs(ax) > Math.abs(az)) {
                dest.set(-ay, ax, 0f, 0f);
            } else {
                dest.set(0f, -az, ay, 0f);
            }
        } else {
            dest.set(ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx, w);
        }
        return dest.normalize();
    }

    /** A rotation's angle about its axis, in radians from nothing to pi. */
    static float angle(Quaternionfc q) {
        float w = Math.min(1f, Math.abs(q.w()));
        return 2f * (float) Math.acos(w);
    }

    /** The rotation whose axes are three unit vectors at right angles. */
    static Quaternionf fromAxes(Vector3fc x, Vector3fc y, Vector3fc z, Matrix3f scratch, Quaternionf dest) {
        scratch.set(x, y, z);
        return dest.setFromNormalized(scratch);
    }

    /**
     * Keeps a point in or out of a shape that stands in a space.
     *
     * @param value   the point, moved where it has to be
     * @param axis    which of the space's axes the shape lies along
     * @param minimum the least the point's distance may be: from the plane across the axis, from the axis, from the
     *                middle; for a capsule, its radius
     * @param maximum the most; none when it is not more than the least. For a capsule, its length end to end
     * @param space   where the shape stands
     */
    static void clampSpatially(
            Vector3f value,
            RigAxis axis,
            ClampSpatialMode mode,
            float minimum,
            float maximum,
            Trs space,
            Scratch scratch) {
        Vector3f local = space.inverseTransformPosition(scratch.a.set(value));
        switch (mode) {
            case PLANE -> axis.set(local, clamp(axis.of(local), minimum, maximum));
            case CYLINDER -> clampAround(local, axis, minimum, maximum);
            case SPHERE -> clampFromMiddle(local, minimum, maximum);
            case CAPSULE -> {
                float radius = minimum;
                if (maximum < radius * 2f) {
                    // shorter than it is wide: a sphere
                    clampFromMiddle(local, minimum, 0f);
                    break;
                }
                float halfCylinder = maximum * 0.5f - radius;
                float along = axis.of(local);
                if (Math.abs(along) < halfCylinder) {
                    clampAround(local, axis, minimum, 0f);
                    break;
                }
                // off one end: out of the half sphere there
                float middle = (along < 0f ? -1f : 1f) * halfCylinder;
                axis.set(local, along - middle);
                clampFromMiddle(local, minimum, 0f);
                axis.set(local, axis.of(local) + middle);
            }
        }
        space.transformPosition(value.set(local));
    }

    private static float clamp(float value, float minimum, float maximum) {
        if (maximum <= minimum || maximum < SMALL) {
            return Math.max(value, minimum);
        }
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static void clampAround(Vector3f local, RigAxis axis, float minimum, float maximum) {
        float along = axis.of(local);
        axis.set(local, 0f);
        if (!isNearlyZero(local)) {
            float length = local.length();
            local.mul(clamp(length, minimum, maximum) / length);
        }
        axis.set(local, along);
    }

    private static void clampFromMiddle(Vector3f local, float minimum, float maximum) {
        if (!isNearlyZero(local)) {
            float length = local.length();
            local.mul(clamp(length, minimum, maximum) / length);
        }
    }

    /**
     * A transform as a mirror across a plane shows it. The place is mirrored. A mirrored rotation is none (it would
     * turn a right hand into a left), so it is made again from two of its mirrored axes, and the third comes out
     * turned the other way.
     *
     * @param mirrorAxis which axis the mirror's plane is across
     * @param axisToFlip which of the rotation's own axes is the one that comes out turned
     */
    static void mirror(Trs transform, RigAxis mirrorAxis, RigAxis axisToFlip, Scratch scratch) {
        mirrorAxis.set(transform.translation, -mirrorAxis.of(transform.translation));
        Quaternionf q = transform.rotation;
        // where the rotation puts each axis
        Vector3f x = q.transform(scratch.a.set(1f, 0f, 0f));
        Vector3f y = q.transform(scratch.b.set(0f, 1f, 0f));
        Vector3f z = q.transform(scratch.c.set(0f, 0f, 1f));
        mirrorAxis.set(x, -mirrorAxis.of(x));
        mirrorAxis.set(y, -mirrorAxis.of(y));
        mirrorAxis.set(z, -mirrorAxis.of(z));
        // two of them are kept, and the third is whatever makes a rotation of them
        switch (axisToFlip) {
            case X -> {
                y.cross(z, x).normalize();
                x.cross(y, z).normalize();
            }
            case Y -> {
                z.cross(x, y).normalize();
                x.cross(y, z).normalize();
            }
            case Z -> {
                x.cross(y, z).normalize();
                z.cross(x, y).normalize();
            }
        }
        fromAxes(x, y, z, scratch.m, q);
    }
}
