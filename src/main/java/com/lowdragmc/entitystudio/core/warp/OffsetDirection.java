package com.lowdragmc.entitystudio.core.warp;

/**
 * How a {@link WarpTarget}'s location offset is read — Unreal's
 * {@code EWarpTargetLocationOffsetDirection} ({@code RootMotionModifier.h:195-203}), which 5.8 added
 * beside the offset so that "stop one block short of the enemy" can be said without knowing which
 * way the enemy faces.
 *
 * <p>The offset itself is one vector whose axes mean different things per mode, as Unreal's
 * {@code LocationOffset} does: {@code x} is <b>forward</b>, {@code y} is <b>up</b>, {@code z} is
 * <b>right</b> for the two body-relative modes, and plain world axes for {@link #WORLD}.
 */
public enum OffsetDirection {

    /** Along the target's own facing — {@code TargetsForwardVector}. */
    TARGET_FORWARD,

    /**
     * Along the line from the target to the body being warped — {@code VectorFromTargetToOwner}.
     * "Forward" points at the warped body, so a positive forward offset stops short of the target
     * on whichever side the body comes from.
     */
    TARGET_TO_OWNER,

    /** World axes — {@code WorldSpace}. */
    WORLD;

    private static final OffsetDirection[] VALUES = values();

    /** The value at a wire ordinal, or {@link #TARGET_FORWARD} for one this build does not have. */
    public static OffsetDirection byOrdinal(int ordinal) {
        return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : TARGET_FORWARD;
    }
}
