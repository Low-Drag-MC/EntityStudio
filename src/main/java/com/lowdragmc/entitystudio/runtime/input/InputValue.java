package com.lowdragmc.entitystudio.runtime.input;

/**
 * What an action is worth this tick — Unreal's {@code FInputActionValue}
 * ({@code InputActionValue.h:23}).
 *
 * <p>Three floats and a type, always. A boolean action is a value whose {@code x} is 0 or 1, which
 * is what lets one modifier chain and one trigger implementation serve buttons and sticks alike:
 * {@code Pressed} is "the magnitude crossed the actuation threshold", and that sentence is true of a
 * key and of a trigger pedal at 60%.
 *
 * <p><b>Immutable.</b> A modifier chain is a fold — each step takes the previous value and returns a
 * new one — and the alternative, a mutable buffer passed down the chain, makes "what was the raw
 * value" unanswerable the moment anything writes to it. That question is asked: a trigger reads the
 * previous tick's value to find an edge.
 *
 * <p><b>Converting narrows rather than reinterprets.</b> {@link #as} zeroes the components the
 * target type does not have, which is what Unreal's constructor does, and it matters because a
 * consumer reading {@code y} off a value that was promoted from 1D must get zero rather than
 * whatever was there before.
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
     * The same components as a well-formed value of {@code target} — everything that type does not
     * have becomes zero.
     *
     * <p>⚠️ <b>No short-circuit when the type already matches, and that is the whole point.</b>
     * {@link #withComponents} keeps the type, so a modifier that writes into a component its type
     * does not have — which is exactly what a swizzle does — produces a value that <i>claims</i> to
     * be 1D while carrying something in Y. Returning it unchanged because "it is already AXIS1"
     * leaves the rubbish in place, and the narrowing the modifier chain performs after every step
     * becomes a no-op. Unreal has the same requirement and meets it the same way: {@code
     * ApplyModifiers} rebuilds through {@code FInputActionValue(RawValue.GetValueType(), …)}, whose
     * constructor always clears, rather than through {@code ConvertToType}, which does short-circuit.
     *
     * <p>Cost is one small record per step. It bought a silent bug the first time it was skipped.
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
     * Length, counting only the components this type has.
     *
     * <p>⚠️ Type-sensitive on purpose ({@code FInputActionValue::GetMagnitudeSq}). A 1D value whose
     * {@code y} is stale rubbish must not read as actuated because of it — and stale components are
     * possible, since a modifier may write a component the type does not use.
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
