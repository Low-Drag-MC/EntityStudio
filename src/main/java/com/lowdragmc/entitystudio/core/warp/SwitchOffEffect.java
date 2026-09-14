package com.lowdragmc.entitystudio.core.warp;

/**
 * What a {@link SwitchOffCondition} does to its warp target when it holds — Unreal's
 * {@code ESwitchOffConditionEffect} ({@code MotionWarpingSwitchOffCondition.h:41-57}), applied
 * by {@link SwitchOffConditions#evaluate} the way {@code UpdateSwitchOffConditions} applies it
 * ({@code MotionWarpingComponent.cpp:359-424}).
 */
public enum SwitchOffEffect {

    /** A following target stops following and stays where it was this tick — {@code CancelFollow}. */
    CANCEL_FOLLOW,

    /** The target is removed, with its conditions; the window goes quiet — {@code CancelWarping}. */
    CANCEL_WARPING,

    /** While the condition holds, the animation plays as authored — {@code PauseWarping}. */
    PAUSE_WARPING,

    /** While the condition holds, the animation plays in place — {@code PauseRootMotion}. */
    PAUSE_ROOT_MOTION;

    private static final SwitchOffEffect[] VALUES = values();

    public static SwitchOffEffect byOrdinal(int ordinal) {
        return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : CANCEL_WARPING;
    }
}
