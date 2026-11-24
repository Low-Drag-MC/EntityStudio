package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import org.joml.Vector3f;

/**
 * A control's value as the numbers a timeline keys it by: one for a number or a switch, two for a 2D value, three for
 * a position, a rotation or a scale, nine for a transform (location, rotation in degrees, scale; six without the
 * scale). Channel {@code i} is the value's {@code i}-th number, the transforms' rotation as Euler angles in the
 * control's own order.
 *
 * @implNote Unreal's Control Rig section channels, one per component of each animatable control
 *     ({@code MovieSceneControlRigParameterSection::CacheChannelProxy}).
 */
public final class RigControlChannels {

    /** The most channels a control has. */
    public static final int MAX = 9;

    private RigControlChannels() {}

    /** How many numbers a control of {@code type} is keyed as. */
    public static int count(RigControlType type) {
        return switch (type) {
            case BOOL, FLOAT, INTEGER, SCALE_FLOAT -> 1;
            case VECTOR2D -> 2;
            case POSITION, SCALE, ROTATOR -> 3;
            case TRANSFORM_NO_SCALE -> 6;
            case TRANSFORM, EULER_TRANSFORM -> 9;
        };
    }

    /** What a channel is, for naming it: which part (location, rotation, scale, value) and which axis (0-2). */
    public enum Part {
        VALUE,
        LOCATION,
        ROTATION,
        SCALE
    }

    public static Part part(RigControlType type, int channel) {
        return switch (type) {
            case BOOL, FLOAT, INTEGER, SCALE_FLOAT, VECTOR2D -> Part.VALUE;
            case POSITION -> Part.LOCATION;
            case SCALE -> Part.SCALE;
            case ROTATOR -> Part.ROTATION;
            case TRANSFORM, TRANSFORM_NO_SCALE, EULER_TRANSFORM ->
                channel < 3 ? Part.LOCATION : channel < 6 ? Part.ROTATION : Part.SCALE;
        };
    }

    /** What a channel holds when nothing is added to or taken from it: one for a scale, nothing otherwise. */
    public static float identity(RigControlType type, int channel) {
        return part(type, channel) == Part.SCALE || type == RigControlType.SCALE_FLOAT ? 1f : 0f;
    }

    /** Channel {@code channel} of {@code value}. */
    public static float get(RigControlValue value, RigControlType type, EulerRotationOrder order, int channel) {
        if ((type == RigControlType.TRANSFORM || type == RigControlType.TRANSFORM_NO_SCALE)
                && channel >= 3
                && channel < 6) {
            // the quaternion is what these hold; the three numbers beside it may be left over from before
            Vector3f euler = ANGLES.get().set(value.values[3], value.values[4], value.values[5]);
            order.fromQuaternion(value.rotation, euler, euler);
            return channel == 3 ? euler.x : channel == 4 ? euler.y : euler.z;
        }
        return value.values[channel];
    }

    /**
     * Sets the channels of {@code value} that {@code channels} has a number for, as a control of {@code type} holds
     * them; a channel given as NaN (or any number that is not finite) keeps what {@code value} has.
     *
     * @param channels at least {@link #count} numbers, NaN for one left as it is
     */
    public static RigControlValue set(
            RigControlValue value, RigControlType type, EulerRotationOrder order, float[] channels) {
        int count = count(type);
        anglesFromRotation(value, type, order);
        for (int i = 0; i < count; i++) {
            float keyed = channels[i];
            if (!Float.isFinite(keyed)) {
                continue;
            }
            value.values[i] = type == RigControlType.INTEGER
                    ? Math.round(keyed)
                    : type == RigControlType.BOOL ? keyed > 0.5f ? 1f : 0f : keyed;
        }
        syncRotation(value, type, order);
        return value;
    }

    /**
     * Adds a keyed change to what a control holds: positions, rotations (angle by angle) and numbers added, scales
     * multiplied, a switch taken as keyed. What a layer laid over an animation does with its keys.
     *
     * @param delta at least {@link #count} numbers, each the change to its channel; NaN for none
     */
    public static RigControlValue add(
            RigControlValue value, RigControlType type, EulerRotationOrder order, float[] delta) {
        int count = count(type);
        anglesFromRotation(value, type, order);
        for (int i = 0; i < count; i++) {
            float now = value.values[i];
            if (!Float.isFinite(delta[i])) {
                continue;
            }
            if (type == RigControlType.BOOL) {
                value.values[i] = delta[i] > 0.5f ? 1f : 0f;
            } else if (part(type, i) == Part.SCALE || type == RigControlType.SCALE_FLOAT) {
                value.values[i] = now * delta[i];
            } else if (type == RigControlType.INTEGER) {
                value.values[i] = Math.round(now + delta[i]);
            } else {
                value.values[i] = now + delta[i];
            }
        }
        syncRotation(value, type, order);
        return value;
    }

    /** Run every frame by every layer's keyed transform, on whichever thread poses it. */
    private static final ThreadLocal<Vector3f> ANGLES = ThreadLocal.withInitial(Vector3f::new);

    /** The three angles of the two kinds that hold a quaternion, read off it: what is changed angle by angle. */
    private static void anglesFromRotation(RigControlValue value, RigControlType type, EulerRotationOrder order) {
        if (type == RigControlType.TRANSFORM || type == RigControlType.TRANSFORM_NO_SCALE) {
            Vector3f euler = ANGLES.get().set(value.values[3], value.values[4], value.values[5]);
            order.fromQuaternion(value.rotation, euler, euler);
            value.values[3] = euler.x;
            value.values[4] = euler.y;
            value.values[5] = euler.z;
        }
    }

    /** The quaternion of the two kinds that hold one, from the three angles just written. */
    private static void syncRotation(RigControlValue value, RigControlType type, EulerRotationOrder order) {
        if (type == RigControlType.TRANSFORM || type == RigControlType.TRANSFORM_NO_SCALE) {
            order.toQuaternion(ANGLES.get().set(value.values[3], value.values[4], value.values[5]), value.rotation);
        }
    }
}
