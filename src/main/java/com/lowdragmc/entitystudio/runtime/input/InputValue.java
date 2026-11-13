package com.lowdragmc.entitystudio.runtime.input;

/**
 * What an action is worth this tick — Unreal's {@code FInputActionValue}.
 *
 * <p>Three floats and a type, always. A boolean action is a value whose {@code x} is 0 or 1, so one modifier chain
 * and one trigger implementation serve buttons and sticks alike: "the magnitude crossed the actuation threshold" is
 * true of a key and of a trigger pedal at 60%.
 *
 * <p>Immutable: a modifier chain is a fold, and a mutable buffer passed down it would lose the raw value, which a
 * trigger needs (it reads the previous evaluation's value to find an edge).
 *
 * <p>{@link #as} zeroes the components the target type does not have, as Unreal's constructor does: reading {@code y}
 * off a value promoted from 1D must give zero.
 */
public record InputValue(float x, float y, float z, InputValueType type) {

    public static final InputValue ZERO = new InputValue(0f, 0f, 0f, InputValueType.BOOL);

    public static InputValue of(boolean on) {
        return new InputValue(on ? 1f : 0f, 0f, 0f, InputValueType.BOOL);
    }

    public static InputValue of(float x) {
        return new InputValue(x, 0f, 0f, InputValueType.AXIS1);
    }

    public static InputValue of(float x, float y) {
        return new InputValue(x, y, 0f, InputValueType.AXIS2);
    }

    public static InputValue of(float x, float y, float z) {
        return new InputValue(x, y, z, InputValueType.AXIS3);
    }

    /**
     * The same components as a well-formed value of {@code target} — everything that type does not have becomes zero.
     *
     * <p>No short-circuit when the type already matches: {@link #withComponents} keeps the type, so a swizzle on a 1D
     * value leaves something in Y, and only rebuilding clears it — otherwise the narrowing after each modifier step
     * would be a no-op. Unreal's {@code ApplyModifiers} likewise rebuilds through the {@code FInputActionValue}
     * constructor, which always clears, not through {@code ConvertToType}, which short-circuits.
     */
    public InputValue as(InputValueType target) {
        return switch (target) {
            case BOOL, AXIS1 -> new InputValue(x, 0f, 0f, target);
            case AXIS2 -> new InputValue(x, y, 0f, target);
            case AXIS3 -> new InputValue(x, y, z, target);
        };
    }

    public InputValue times(float scale) {
        return new InputValue(x * scale, y * scale, z * scale, type);
    }

    /**
     * Length, counting only the components this type has, as Unreal's {@code GetMagnitudeSq}: a modifier may leave
     * a stale {@code y} on a 1D value, which must not make it read as actuated.
     */
    public float magnitudeSquared() {
        return switch (type) {
            case BOOL, AXIS1 -> x * x;
            case AXIS2 -> x * x + y * y;
            case AXIS3 -> x * x + y * y + z * z;
        };
    }

    public float magnitude() {
        return (float) Math.sqrt(magnitudeSquared());
    }

    /** Whether anything at all is being asked for. */
    public boolean isNonZero() {
        return magnitudeSquared() > 1e-8f;
    }

    /** Component by index, 0..2, whatever the type — what a per-axis modifier walks. */
    public float component(int index) {
        return switch (index) {
            case 0 -> x;
            case 1 -> y;
            default -> z;
        };
    }

    /** Same type, components replaced — how a per-axis modifier returns its answer. */
    public InputValue withComponents(float x, float y, float z) {
        return new InputValue(x, y, z, type);
    }
}
