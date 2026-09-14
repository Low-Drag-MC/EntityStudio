package com.lowdragmc.entitystudio.core.warp;

/**
 * How a rotation warp gets there — Unreal's {@code EMotionWarpRotationMethod}
 * ({@code RootMotionModifier.h:315-326}). The arithmetic of each is in
 * {@link WarpModifier#warpRotation}, transcribed from {@code URootMotionModifier_Warp::WarpRotation}.
 */
public enum WarpRotationMethod {

    /** Interpolate over what is left of the window — {@code Slerp}. */
    SLERP,

    /** The same, but never faster than {@code warpMaxRotationRate} — {@code SlerpWithClampedRate}. */
    SLERP_WITH_CLAMPED_RATE,

    /** Turn at exactly {@code warpMaxRotationRate} until there — {@code ConstantRate}. */
    CONSTANT_RATE,

    /**
     * Scale the animation's own turn so that it lands on the target by the end of the window —
     * {@code Scale}. Needs the animation to turn at all: a clip with no yaw curve has nothing to
     * scale, and this method then turns nothing.
     */
    SCALE;

    private static final WarpRotationMethod[] VALUES = values();

    public static WarpRotationMethod byOrdinal(int ordinal) {
        return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : SLERP;
    }
}
