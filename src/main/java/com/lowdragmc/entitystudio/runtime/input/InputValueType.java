package com.lowdragmc.entitystudio.runtime.input;

/**
 * What shape an action's value is — Unreal's {@code EInputActionValueType}.
 *
 * <p>Declared in increasing width. Unreal widens by that order when two mappings feed one action; here the action's
 * declared type wins instead ({@link ActionRuntime} converts every contribution to it), so a mapping cannot silently
 * widen the action an author configured. The order is documentation, not arithmetic.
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
     * How many components are meaningful. {@link #BOOL} has one, like {@link #AXIS1}: they differ in what the editor
     * shows and what a consumer expects, not in size.
     */
    public int components() {
        return components;
    }
}
