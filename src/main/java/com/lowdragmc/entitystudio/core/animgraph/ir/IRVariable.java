package com.lowdragmc.entitystudio.core.animgraph.ir;

/**
 * One blueprint variable declaration.
 *
 * <p>The default is an array because a vector's components are independent: an author setting a
 * default facing of {@code (0, 0, 1)} cannot express that with one number, and "one number applied
 * to all three" quietly yields {@code (1, 1, 1)} — a value that is wrong for essentially every use
 * a vector has. Scalars carry a one-element array (bool = 0/1).
 */
public record IRVariable(String name, VarType type, float[] defaults) {

    public IRVariable {
        if (defaults.length != type.width()) {
            throw new IllegalArgumentException(
                    name + ": " + type + " needs " + type.width() + " defaults, got " + defaults.length);
        }
        defaults = defaults.clone();
    }

    /** Scalar-shaped declaration; a vector built this way starts at the origin. */
    public IRVariable(String name, VarType type, float defaultValue) {
        this(name, type, spread(type, defaultValue));
    }

    private static float[] spread(VarType type, float value) {
        return type == VarType.VECTOR ? new float[]{0f, 0f, 0f} : new float[]{value};
    }

    /** First component — the whole value for a scalar, X for a vector. */
    public float defaultValue() {
        return defaults[0];
    }

    public float defaultValue(int component) {
        return defaults[component];
    }

    @Override
    public float[] defaults() {
        return defaults.clone();
    }

    /* An array component makes the generated equals/hashCode compare by IDENTITY, so two
     * declarations of the same variable would never be equal — which is exactly what a codec
     * round-trip asserts. Compare by value. */

    @Override
    public boolean equals(Object other) {
        return other instanceof IRVariable variable
                && name.equals(variable.name)
                && type == variable.type
                && java.util.Arrays.equals(defaults, variable.defaults);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * name.hashCode() + type.hashCode()) + java.util.Arrays.hashCode(defaults);
    }

    @Override
    public String toString() {
        return "IRVariable[" + name + ":" + type + "=" + java.util.Arrays.toString(defaults) + "]";
    }
}
