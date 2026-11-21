package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A control's value, whatever kind it is, and how each kind is a transform — which is how the hierarchy stores it,
 * as the control's local pose.
 *
 * <p>Nine numbers at most. What they mean depends on the kind:
 * <ul>
 *   <li>bool, float, integer, scale-float: the first one;
 *   <li>vector 2D: the first two;
 *   <li>position, scale: the first three; rotator: three Euler angles in degrees;
 *   <li>the transforms: position, then rotation as Euler angles in degrees, then scale. For the two kinds that keep a
 *       quaternion ({@link RigControlType#TRANSFORM}, {@link RigControlType#TRANSFORM_NO_SCALE}) the rotation is
 *       {@link #rotation} and nothing else: the three angles are filled in when the value is read off a transform,
 *       for whoever wants to show them, and are not read back.
 * </ul>
 *
 * <p>The same layout is the order a limit's components are counted in ({@link RigControlType#limitCount}).
 *
 * @implNote Unreal's {@code FRigControlValue}: {@code GetAsTransform}, {@code SetFromTransform} and
 *     {@code ApplyLimits}. Angles are this project's Euler angles ({@link EulerRotationOrder}) where Unreal has a
 *     rotator.
 */
public final class RigControlValue {

    public final float[] values = new float[9];
    /** The rotation of a {@link RigControlType#TRANSFORM} or {@link RigControlType#TRANSFORM_NO_SCALE} value. */
    public final Quaternionf rotation = new Quaternionf();

    private final Vector3f euler = new Vector3f();

    public RigControlValue() {
        setIdentity(RigControlType.EULER_TRANSFORM);
    }

    /** The value that is "nothing" for {@code type}: zeros, with a scale of one. */
    public RigControlValue setIdentity(RigControlType type) {
        java.util.Arrays.fill(values, 0f);
        rotation.identity();
        switch (type) {
            case SCALE -> values[0] = values[1] = values[2] = 1f;
            case SCALE_FLOAT -> values[0] = 1f;
            case TRANSFORM, EULER_TRANSFORM -> values[6] = values[7] = values[8] = 1f;
            default -> {}
        }
        return this;
    }

    public RigControlValue set(RigControlValue other) {
        System.arraycopy(other.values, 0, values, 0, values.length);
        rotation.set(other.rotation);
        return this;
    }

    public RigControlValue setBool(boolean value) {
        values[0] = value ? 1f : 0f;
        return this;
    }

    public RigControlValue setFloat(float value) {
        values[0] = value;
        return this;
    }

    public RigControlValue setInt(int value) {
        values[0] = value;
        return this;
    }

    public RigControlValue setVector(float x, float y, float z) {
        values[0] = x;
        values[1] = y;
        values[2] = z;
        return this;
    }

    public boolean getBool() {
        return values[0] != 0f;
    }

    public float getFloat() {
        return values[0];
    }

    public int getInt() {
        return (int) values[0];
    }

    /** This value as the local transform a control of {@code type} has. */
    public Trs toTransform(RigControlType type, RigControlAxis axis, EulerRotationOrder order, Trs dest) {
        dest.identity();
        switch (type) {
            case BOOL -> dest.translation.x = values[0] != 0f ? 1f : 0f;
            case FLOAT, INTEGER ->
                setAxis(dest.translation, axis, type == RigControlType.INTEGER ? (int) values[0] : values[0]);
            case SCALE_FLOAT -> dest.scale.set(values[0]);
            case VECTOR2D -> {
                switch (axis) {
                    case X -> dest.translation.set(0f, values[0], values[1]);
                    case Y -> dest.translation.set(values[0], 0f, values[1]);
                    case Z -> dest.translation.set(values[0], values[1], 0f);
                }
            }
            case POSITION -> dest.translation.set(values[0], values[1], values[2]);
            case SCALE -> dest.scale.set(values[0], values[1], values[2]);
            case ROTATOR -> order.toQuaternion(euler.set(values[0], values[1], values[2]), dest.rotation);
            case TRANSFORM -> {
                dest.translation.set(values[0], values[1], values[2]);
                dest.rotation.set(rotation).normalize();
                dest.scale.set(values[6], values[7], values[8]);
            }
            case TRANSFORM_NO_SCALE -> {
                dest.translation.set(values[0], values[1], values[2]);
                dest.rotation.set(rotation).normalize();
            }
            case EULER_TRANSFORM -> {
                dest.translation.set(values[0], values[1], values[2]);
                order.toQuaternion(euler.set(values[3], values[4], values[5]), dest.rotation);
                dest.scale.set(values[6], values[7], values[8]);
            }
        }
        return dest;
    }

    /**
     * Reads a control's local transform back into a value of {@code type}. The Euler kinds keep their winding: the
     * angles become the ones nearest what this value already held, so a control wound to 370° does not read back as
     * 10°.
     */
    public RigControlValue fromTransform(
            Trs transform, RigControlType type, RigControlAxis axis, EulerRotationOrder order) {
        switch (type) {
            case BOOL -> values[0] = transform.translation.x > RigElementWeight.SMALL ? 1f : 0f;
            case FLOAT -> values[0] = getAxis(transform.translation, axis);
            case INTEGER -> values[0] = (int) getAxis(transform.translation, axis);
            case SCALE_FLOAT -> values[0] = transform.scale.x;
            case VECTOR2D -> {
                Vector3f t = transform.translation;
                switch (axis) {
                    case X -> setVector(t.y, t.z, 0f);
                    case Y -> setVector(t.x, t.z, 0f);
                    case Z -> setVector(t.x, t.y, 0f);
                }
            }
            case POSITION -> setVector(transform.translation.x, transform.translation.y, transform.translation.z);
            case SCALE -> setVector(transform.scale.x, transform.scale.y, transform.scale.z);
            case ROTATOR -> {
                order.fromQuaternion(transform.rotation, euler.set(values[0], values[1], values[2]), euler);
                setVector(euler.x, euler.y, euler.z);
            }
            case TRANSFORM, TRANSFORM_NO_SCALE -> {
                setVector(transform.translation.x, transform.translation.y, transform.translation.z);
                rotation.set(transform.rotation);
                order.fromQuaternion(transform.rotation, euler);
                values[3] = euler.x;
                values[4] = euler.y;
                values[5] = euler.z;
                if (type == RigControlType.TRANSFORM) {
                    values[6] = transform.scale.x;
                    values[7] = transform.scale.y;
                    values[8] = transform.scale.z;
                }
            }
            case EULER_TRANSFORM -> {
                setVector(transform.translation.x, transform.translation.y, transform.translation.z);
                order.fromQuaternion(transform.rotation, euler.set(values[3], values[4], values[5]), euler);
                values[3] = euler.x;
                values[4] = euler.y;
                values[5] = euler.z;
                values[6] = transform.scale.x;
                values[7] = transform.scale.y;
                values[8] = transform.scale.z;
            }
        }
        return this;
    }

    /**
     * Clamps each component a limit is enabled on. A minimum above its maximum is read as the two swapped; with one
     * side enabled only that side holds.
     *
     * @return whether anything changed
     */
    public boolean applyLimits(RigControlSettings settings) {
        RigControlType type = settings.controlType;
        int count = Math.min(type.limitCount(), settings.limitEnabled.length);
        boolean quaternion = type == RigControlType.TRANSFORM || type == RigControlType.TRANSFORM_NO_SCALE;
        boolean limitsAngles = false;
        for (int i = 3; quaternion && i < Math.min(count, 6); i++) {
            limitsAngles |= settings.limitEnabled[i].any();
        }
        if (limitsAngles) {
            // the quaternion is what these two kinds hold, so the angles to limit are read off it, whatever the
            // three numbers were left at
            settings.rotationOrder().fromQuaternion(rotation, euler);
            values[3] = euler.x;
            values[4] = euler.y;
            values[5] = euler.z;
        }
        boolean changed = false;
        boolean anglesChanged = false;
        for (int i = 0; i < count; i++) {
            RigControlLimit limit = settings.limitEnabled[i];
            if (!limit.minimum && !limit.maximum) {
                continue;
            }
            float min = settings.minimumValue.values[i];
            float max = settings.maximumValue.values[i];
            if (limit.minimum && limit.maximum && min > max) {
                float swap = min;
                min = max;
                max = swap;
            }
            float before = values[i];
            float after = before;
            if (limit.minimum && after < min) {
                after = min;
            }
            if (limit.maximum && after > max) {
                after = max;
            }
            if (after != before) {
                values[i] = type == RigControlType.INTEGER ? (int) after : after;
                changed = true;
                anglesChanged |= limitsAngles && i >= 3 && i < 6;
            }
        }
        if (anglesChanged) {
            // the quaternion kinds are limited through their Euler angles, as Unreal limits theirs through a rotator
            settings.rotationOrder().toQuaternion(euler.set(values[3], values[4], values[5]), rotation);
        }
        return changed;
    }

    private static void setAxis(Vector3f v, RigControlAxis axis, float value) {
        switch (axis) {
            case X -> v.x = value;
            case Y -> v.y = value;
            case Z -> v.z = value;
        }
    }

    private static float getAxis(Vector3f v, RigControlAxis axis) {
        return switch (axis) {
            case X -> v.x;
            case Y -> v.y;
            case Z -> v.z;
        };
    }
}
