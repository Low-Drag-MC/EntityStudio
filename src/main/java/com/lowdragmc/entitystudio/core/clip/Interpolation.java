package com.lowdragmc.entitystudio.core.clip;

/**
 * Keyframe interpolation mode, exactly the three glTF 2.0 sampler modes.
 * CUBIC is glTF's CUBICSPLINE: each keyframe stores (inTangent, value, outTangent).
 */
public enum Interpolation {
    STEP,
    LINEAR,
    CUBIC
}
