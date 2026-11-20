package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The order three Euler angles are composed in. {@link #XYZ} is this project's own (JOML's {@code rotationXYZ} and
 * {@code getEulerAnglesXYZ}, what every transform row in the editor shows): the rotation is {@code Rx · Ry · Rz}, so
 * a point is turned about Z first.
 *
 * <p>Angles are in degrees throughout, as an editor shows them.
 *
 * @implNote Unreal's {@code EEulerRotationOrder}, which a control's preferred rotation order is one of.
 */
public enum EulerRotationOrder {
    XYZ(0, 1, 2),
    XZY(0, 2, 1),
    YXZ(1, 0, 2),
    YZX(1, 2, 0),
    ZXY(2, 0, 1),
    ZYX(2, 1, 0);

    private static final float DEG = (float) (Math.PI / 180.0);
    private static final float RAD = (float) (180.0 / Math.PI);

    /** The axes in the order their rotations are multiplied: first is outermost. */
    private final int first, second, third;
    /** +1 when the three axes are a cyclic permutation of X, Y, Z; -1 otherwise. */
    private final float parity;

    EulerRotationOrder(int first, int second, int third) {
        this.first = first;
        this.second = second;
        this.third = third;
        this.parity = (second - first + 3) % 3 == 1 ? 1f : -1f;
    }

    /** The rotation of {@code degrees} (x, y, z), composed in this order. {@code dest} may not alias the input. */
    public Quaternionf toQuaternion(Vector3fc degrees, Quaternionf dest) {
        dest.identity();
        rotateAxis(dest, first, degrees.get(first) * DEG);
        rotateAxis(dest, second, degrees.get(second) * DEG);
        rotateAxis(dest, third, degrees.get(third) * DEG);
        return dest;
    }

    private static void rotateAxis(Quaternionf q, int axis, float radians) {
        switch (axis) {
            case 0 -> q.rotateX(radians);
            case 1 -> q.rotateY(radians);
            default -> q.rotateZ(radians);
        }
    }

    /**
     * The angles (x, y, z, in degrees) that compose to {@code q} in this order: the middle angle in
     * {@code [-90, 90]}, the other two in {@code (-180, 180]}.
     */
    public Vector3f fromQuaternion(Quaternionfc q, Vector3f dest) {
        // R = R_first(a) · R_second(b) · R_third(c); with i, j, k the three axes and s their parity:
        // R[i][k] = s·sin b, R[j][k] = -s·sin a·cos b, R[k][k] = cos a·cos b, R[i][j] = -s·cos b·sin c,
        // R[i][i] = cos b·cos c
        float sinB = clampUnit(parity * element(q, first, third));
        float a;
        float b = (float) Math.asin(sinB);
        float c;
        if (Math.abs(sinB) > 0.9999995f) {
            // gimbal lock: a and c turn about the same line, so all of it is given to a
            a = (float) Math.atan2(parity * element(q, third, second), element(q, second, second));
            c = 0f;
        } else {
            a = (float) Math.atan2(-parity * element(q, second, third), element(q, third, third));
            c = (float) Math.atan2(-parity * element(q, first, second), element(q, first, first));
        }
        // called every frame for every control that turns, so no array to order them in
        dest.setComponent(first, a * RAD);
        dest.setComponent(second, b * RAD);
        dest.setComponent(third, c * RAD);
        return dest;
    }

    /**
     * {@code target} moved by whole turns to the angle nearest {@code current} on each axis, so a value an animator
     * has wound past half a turn keeps its winding when it is read back off a quaternion.
     *
     * @implNote Unreal's {@code FRigPreferredEulerAngles::SetAngles} with {@code bFixEulerFlips}.
     */
    public static Vector3f nearest(Vector3fc current, Vector3fc target, Vector3f dest) {
        return dest.set(
                nearest(current.x(), target.x()), nearest(current.y(), target.y()), nearest(current.z(), target.z()));
    }

    private static float nearest(float current, float target) {
        float delta = (target - current) % 360f;
        if (delta > 180f) {
            delta -= 360f;
        } else if (delta < -180f) {
            delta += 360f;
        }
        return current + delta;
    }

    /** Row {@code row}, column {@code col} of the rotation matrix of the unit quaternion {@code q}. */
    private static float element(Quaternionfc q, int row, int col) {
        float x = q.x();
        float y = q.y();
        float z = q.z();
        float w = q.w();
        return switch (row * 3 + col) {
            case 0 -> 1f - 2f * (y * y + z * z);
            case 1 -> 2f * (x * y - w * z);
            case 2 -> 2f * (x * z + w * y);
            case 3 -> 2f * (x * y + w * z);
            case 4 -> 1f - 2f * (x * x + z * z);
            case 5 -> 2f * (y * z - w * x);
            case 6 -> 2f * (x * z - w * y);
            case 7 -> 2f * (y * z + w * x);
            default -> 1f - 2f * (x * x + y * y);
        };
    }

    private static float clampUnit(float v) {
        return v < -1f ? -1f : Math.min(v, 1f);
    }
}
