package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * What a control is for.
 *
 * @implNote Unreal's {@code ERigControlAnimationType}.
 */
public enum RigControlAnimationType {
    /** A control with a shape in the viewport, that can be selected, moved and keyed. */
    ANIMATION_CONTROL,
    /** A number under another control, with no shape of its own: listed and keyed with its host. */
    ANIMATION_CHANNEL,
    /** A control that drives other controls and is not keyed itself. */
    PROXY_CONTROL,
    /** A shape that only shows something: not selectable, not keyed. */
    VISUAL_CUE;

    /** Whether its value is something an animation holds. */
    public boolean isAnimatable() {
        return this == ANIMATION_CONTROL || this == ANIMATION_CHANNEL;
    }
}
