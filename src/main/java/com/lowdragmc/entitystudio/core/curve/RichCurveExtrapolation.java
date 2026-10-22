package com.lowdragmc.entitystudio.core.curve;

/**
 * <b>What a curve does before its first key and after its last</b> — Unreal's {@code ERichCurveExtrapolation}
 * ({@code RealCurve.h:25-40}), in its order (the ordinals are what is saved).
 */
public enum RichCurveExtrapolation {
    /** The keys over again. */
    CYCLE,
    /** The keys over again, each time moved by the difference between the last key's value and the first's. */
    CYCLE_WITH_OFFSET,
    /** The keys forwards, then backwards, and so on. */
    OSCILLATE,
    /** On along the first (or last) segment's straight line, key to key — whatever its interpolation, never a tangent. */
    LINEAR,
    /** The first (or last) key's value. */
    CONSTANT,
    /**
     * Unreal's "None" — which cycles: Unreal remaps the time for anything that is neither Linear nor Constant
     * ({@code RichCurve.cpp:1115, 1139}).
     */
    NONE
}
