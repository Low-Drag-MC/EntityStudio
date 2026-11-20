package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * What kind of value a control holds. Whatever the kind, the hierarchy stores it as the control's local transform
 * ({@link RigControlValue} says how each kind maps onto one), which is what lets a number be dragged in the viewport
 * like any other control.
 *
 * @implNote Unreal's {@code ERigControlType}. Its {@code Transform} and {@code TransformNoScale} hold a quaternion and
 *     are hidden from authors there in favour of {@code EulerTransform}; they are kept for a rig that wants a rotation
 *     with no Euler angles behind it.
 */
public enum RigControlType {
    BOOL(0),
    FLOAT(1),
    INTEGER(1),
    VECTOR2D(2),
    POSITION(3),
    SCALE(3),
    /** Euler angles, in degrees. */
    ROTATOR(3),
    TRANSFORM(9),
    TRANSFORM_NO_SCALE(6),
    EULER_TRANSFORM(9),
    /** One number scaling all three axes. */
    SCALE_FLOAT(1);

    private final int limitCount;

    RigControlType(int limitCount) {
        this.limitCount = limitCount;
    }

    /**
     * How many components a limit can be set on: one per number, with a transform counted as its position, its
     * rotation as three Euler angles, and its scale, in that order.
     */
    public int limitCount() {
        return limitCount;
    }

    /** Whether the value is, or includes, a rotation. */
    public boolean hasRotation() {
        return this == ROTATOR || this == TRANSFORM || this == TRANSFORM_NO_SCALE || this == EULER_TRANSFORM;
    }

    /** Whether the rotation is kept as Euler angles, which may be wound past half a turn. */
    public boolean isEuler() {
        return this == ROTATOR || this == EULER_TRANSFORM;
    }
}
