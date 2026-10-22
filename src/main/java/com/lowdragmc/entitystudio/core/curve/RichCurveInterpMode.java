package com.lowdragmc.entitystudio.core.curve;

/**
 * <b>How a key goes on to the next one</b> — Unreal's {@code ERichCurveInterpMode} ({@code RealCurve.h:11-22}), in its order
 * (the ordinals are what is saved).
 */
public enum RichCurveInterpMode {
    /** A straight line to the next key's value. */
    LINEAR,
    /** This key's value until the next key: steps. */
    CONSTANT,
    /** A cubic through the key's tangents; how they are set is the key's {@link RichCurveTangentMode}. */
    CUBIC,
    /**
     * Hidden in Unreal's editors. Read as {@link #CUBIC}: Unreal's {@code EvalForTwoKeys} tests "not Constant", then "Linear",
     * and everything else takes the cubic way ({@code CurveEvaluation.cpp:211-238}).
     */
    NONE
}
