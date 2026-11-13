package com.lowdragmc.entitystudio.core.warp;

/**
 * What a rotation warp turns the body toward — Unreal's {@code EMotionWarpRotationType}. The two {@code Opposite*}
 * values 5.8 deprecated are not here: they were "the same plus 180°", which is what {@code additionalRotationOffset}
 * says now (Unreal's {@code URootMotionModifier_Warp::Serialize} migrates old assets exactly that way).
 */
public enum WarpRotationType {

    /** The body ends up facing the way the target faces — {@code Default}. */
    DEFAULT,

    /** The body ends up facing the target — {@code Facing}. */
    FACING;

    private static final WarpRotationType[] VALUES = values();

    public static WarpRotationType byOrdinal(int ordinal) {
        return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : DEFAULT;
    }
}
