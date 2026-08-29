package com.lowdragmc.entitystudio.runtime.input;

/**
 * What shape an action's value is — Unreal's {@code EInputActionValueType}
 * ({@code InputActionValue.h:10}).
 *
 * <p><b>Declared in increasing width.</b> Unreal uses that order to widen when two mappings feed one
 * action ({@code FInputActionValue::operator+=} does {@code FMath::Max(ValueType, Rhs.ValueType)});
 * here the action's declared type wins instead — {@link ActionRuntime} converts every contribution
 * to it on the way in, so a mapping cannot silently widen the action an author configured. The order
 * is therefore documentation rather than arithmetic, and the {@code widest} helper that went with it
 * is gone along with its one caller.
 */
public enum InputValueType {

    /** A button. Non-zero is true; the magnitude is still carried, so a trigger can threshold it. */
    BOOL(1),

    /** One axis — a trigger pedal, a scroll wheel, a key mapped to ±1. */
    AXIS1(1),

    /** Two — a stick, a mouse delta, WASD composed into a plane. */
    AXIS2(2),

    /** Three — a stick plus a vertical, or a device that genuinely has three. */
    AXIS3(3);

    private final int components;

    InputValueType(int components) {
        this.components = components;
    }

    /**
     * How many components are meaningful. {@link #BOOL} has one, like {@link #AXIS1}: the difference
     * between them is what the editor shows and what a consumer expects, not how much room it takes.
     */
    public int components() {
        return components;
    }
}
