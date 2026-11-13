package com.lowdragmc.entitystudio.core.curve;

/**
 * What a curve does before its first key and after its last — Unreal's {@code ERichCurveExtrapolation}, in its order (the
 * ordinals are what is saved).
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
     * Unreal's "None" — which cycles: Unreal's {@code RemapTimeValue} remaps the time for anything that is neither Linear nor
     * Constant.
     */
    NONE
}
