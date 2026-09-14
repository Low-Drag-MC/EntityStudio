package com.lowdragmc.entitystudio.core.warp;

/**
 * The montage's travel between two track positions — Unreal's
 * {@code UMotionWarpingUtilities::ExtractRootMotionFromAnimation} ({@code MotionWarpingComponent.cpp:66-100}),
 * which a warp asks three times a tick: what is left to the end of the window, what this tick
 * covers inside it, and what this tick covers past it.
 *
 * <p>An interface so that the modifiers are pure functions of it: a test hands in a lambda over
 * a straight line and asserts the arithmetic; the move hands in {@code MontageRootMotion.accumulate}
 * over the real segments.
 */
@FunctionalInterface
public interface RootMotionExtractor {

    /**
     * <b>Adds</b> the travel over {@code (from, to]} into {@code out}: {@code [dx, dy, dz, dyaw]},
     * model space, yaw in radians about {@code +Y}. The caller zeroes {@code out} first — the same
     * contract as {@code MontageRootMotion.accumulate}, so that call can be the implementation.
     */
    void accumulate(float from, float to, float[] out);
}
