package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * Which of a control's values: what it holds now, what it goes back to on a reset, or one end of its range.
 *
 * @implNote Unreal's {@code ERigControlValueType}.
 */
public enum RigControlValueType {
    INITIAL,
    CURRENT,
    MINIMUM,
    MAXIMUM
}
