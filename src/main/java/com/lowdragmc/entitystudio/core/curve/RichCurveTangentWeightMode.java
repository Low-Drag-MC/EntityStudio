package com.lowdragmc.entitystudio.core.curve;

/**
 * <b>Which of a key's tangents have a length of their own</b> — Unreal's {@code ERichCurveTangentWeightMode}
 * ({@code RichCurve.h:31-42}), in its order (the ordinals are what is saved). A weighted side's handle is as long as its weight; an unweighted one is a third of
 * the segment, the plain cubic.
 */
public enum RichCurveTangentWeightMode {
    /** Unreal's "None": neither. */
    WEIGHTED_NONE,
    /** Unreal's "Arrive": the arriving tangent only. */
    WEIGHTED_ARRIVE,
    /** Unreal's "Leave": the leaving tangent only. */
    WEIGHTED_LEAVE,
    /** Unreal's "Both". */
    WEIGHTED_BOTH
}
