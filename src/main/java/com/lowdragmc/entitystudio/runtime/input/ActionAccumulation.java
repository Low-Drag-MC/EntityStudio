package com.lowdragmc.entitystudio.runtime.input;

/**
 * How several mappings feeding one action combine — Unreal's
 * {@code EInputActionAccumulationBehavior} ({@code InputAction.h:24}).
 */
public enum ActionAccumulation {

    /**
     * The largest by absolute value wins, per component. The default.
     *
     * <p>Right for "jump on Space or on gamepad A": pressing both is still one jump, not two.
     */
    HIGHEST_ABSOLUTE,

    /**
     * Added, per component.
     *
     * <p>Right for WASD on one 2D action, and it is the example Epic's own comment gives: W is +1
     * and S is −1, so holding both cancels out instead of one of them winning by arriving second.
     */
    CUMULATIVE
}
