package com.lowdragmc.entitystudio.runtime.input;

/** How several mappings feeding one action combine — Unreal's {@code EInputActionAccumulationBehavior}. */
public enum ActionAccumulation {

    /**
     * The largest by absolute value wins, per component. The default. For "jump on Space or gamepad A": pressing
     * both is still one jump.
     */
    HIGHEST_ABSOLUTE,

    /**
     * Added, per component. For WASD on one 2D action (Unreal's own example): W is +1 and S is −1, so holding both
     * cancels out instead of whichever arrived second winning.
     */
    CUMULATIVE
}
