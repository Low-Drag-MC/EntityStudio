package com.lowdragmc.entitystudio.runtime.camera;

/**
 * How the view gets to a new camera: at once, or blended over some time.
 *
 * @param blendTime    seconds; 0 cuts
 * @param function     how the blend paces itself
 * @param exponent     the shape of {@link ViewBlendFunction#EASE_IN}, {@link ViewBlendFunction#EASE_OUT} and
 *                     {@link ViewBlendFunction#EASE_IN_OUT}
 * @param lockOutgoing the view blended away from stays where it was when the blend began, rather than following the
 *                     camera it came from: for a body about to be teleported, which the blend should not show
 * @implNote Unreal's {@code FViewTargetTransitionParams}, with its defaults ({@link #of}).
 */
public record ViewTransition(float blendTime, ViewBlendFunction function, float exponent, boolean lockOutgoing) {

    /** A time that is not a positive number cuts, rather than a blend that never ends or never starts. */
    public ViewTransition {
        if (!(blendTime > 0f) || !Float.isFinite(blendTime)) {
            blendTime = 0f;
        }
        if (function == null) {
            function = ViewBlendFunction.CUBIC;
        }
        if (!Float.isFinite(exponent)) {
            exponent = 2f;
        }
    }

    /** A cut. */
    public static final ViewTransition CUT = new ViewTransition(0f, ViewBlendFunction.CUBIC, 2f, false);

    /** Over {@code seconds}, setting off and settling gently. */
    public static ViewTransition of(float seconds) {
        return new ViewTransition(seconds, ViewBlendFunction.CUBIC, 2f, false);
    }

    public boolean blends() {
        return blendTime > 0f;
    }

    /** 0..1 of the way to the new view, {@code seconds} into the blend. */
    public float alpha(float seconds) {
        return blends() ? function.alpha(seconds / blendTime, exponent) : 1f;
    }
}
