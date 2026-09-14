package com.lowdragmc.entitystudio.core.warp;

/**
 * Where a warp window's <b>warp point</b> comes from — Unreal's {@code EWarpPointAnimProvider}
 * ({@code RootMotionModifier.h:328-340}).
 *
 * <p>A warp target says where a point in the world is; the warp point says where in the
 * <i>animation</i> that point sits relative to the root. With {@link #NONE} the root itself goes to
 * the target. With the other two the root goes to wherever it is in the animation relative to the
 * warp point, and the warp point goes to the target — a climb whose hands must land on a ledge is
 * authored with the ledge as the warp point, and the root ends up the right distance below it.
 */
public enum WarpPointProvider {

    /** The root is the warp point. */
    NONE,

    /** A transform typed on the notify, in the animation's model space — {@code Static}. */
    STATIC,

    /** A bone's transform at the end of the window — {@code Bone}. */
    BONE;

    private static final WarpPointProvider[] VALUES = values();

    public static WarpPointProvider byOrdinal(int ordinal) {
        return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : NONE;
    }
}
