package com.lowdragmc.entitystudio.core.animgraph.ir;

/**
 * One blueprint variable declaration.
 *
 * <p>The default is an array because a vector's components are independent: an author setting a
 * default facing of {@code (0, 0, 1)} cannot express that with one number, and "one number applied
 * to all three" quietly yields {@code (1, 1, 1)} — a value that is wrong for essentially every use
 * a vector has. Scalars carry a one-element array (bool = 0/1).
 *
 * <p>A {@link VarType#isReference() reference} variable carries no numbers at all — its array is
 * empty. Nothing declares its value here either: a reference is filled in at runtime by whatever
 * decides which object this graph is about.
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

    /** A reference declaration: no numbers. */
    public static IRVariable reference(String name, VarType type) {
        if (!type.isReference()) {
            throw new IllegalArgumentException(name + ": " + type + " is not a reference type");
        }
        return new IRVariable(name, type, new float[0]);
    }

    private static float[] spread(VarType type, float value) {
        if (type.width() == 0) {
            return new float[0];
        }
        return type == VarType.VECTOR ? new float[]{0f, 0f, 0f} : new float[]{value};
    }

    /** First component — the whole value for a scalar, X for a vector, {@code 0} for a reference. */
    public float defaultValue() {
        return defaults.length == 0 ? 0f : defaults[0];
    }

    public float defaultValue(int component) {
        return component >= 0 && component < defaults.length ? defaults[component] : 0f;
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
        // ⚠️ type.equals, not ==. It was identity while every VarType came from a registry, so one
        // id meant one instance; types are derived now and a round trip legitimately produces a
        // different instance of the same type. Identity here made the codec's own round-trip test
        // pass for the wrong reason and fail for no reason.
        return other instanceof IRVariable variable
                && name.equals(variable.name)
                && type.equals(variable.type)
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
