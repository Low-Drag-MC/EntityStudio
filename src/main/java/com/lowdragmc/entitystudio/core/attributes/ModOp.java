package com.lowdragmc.entitystudio.core.attributes;

import java.util.Locale;

/**
 * How a modifier combines with the others on the same attribute — Unreal's {@code EGameplayModOp}, all six (the engine
 * still carries the old names {@code Additive}, {@code Multiplicitive}, {@code Division}, and uses them in its
 * aggregator).
 *
 * <p>Same-op modifiers add, they do not compose — except {@link #MULTIPLY_COMPOUND}. Two +50% buffs give ×2.0, not
 * ×2.25 (Unreal's README: "10% + 30% is 40%, not 43%").
 *
 * <p>Persisted by name, not ordinal (Unreal's header warns {@code "!!! Override is 3 !!!"} after a reorder).
 *
 * <p>Below, {@code m} is a modifier's magnitude, which for the multiply and divide ops is the factor itself
 * ({@code 1.5}), not the fraction ({@link #bias()}).
 */
public enum ModOp {

    /** {@code base + Σ m} — the plain one. Unreal's {@code AddBase}, formerly {@code Additive}. */
    ADD_BASE,
    /**
     * {@code × (1 + Σ(m − 1))} — several of these add their fractions before multiplying. Unreal's
     * {@code MultiplyAdditive}.
     */
    MULTIPLY_ADDITIVE,
    /** {@code ÷ (1 + Σ(m − 1))}. A divisor that lands on zero is replaced by 1 and warned about, as Unreal does. */
    DIVIDE_ADDITIVE,
    /** Wins outright: the first qualifying override short-circuits the whole evaluation. */
    OVERRIDE,
    /** {@code × Π m} — these compose with each other, which the additive multiply does not. */
    MULTIPLY_COMPOUND,
    /** {@code + Σ}, but after every multiply — a flat bonus no percentage can scale. Unreal's {@code AddFinal}. */
    ADD_FINAL;

    /**
     * The op with this name, or {@link #ADD_BASE} for anything unknown.
     *
     * <p>Unknown reads as the plain add rather than throwing, so a file from a build with an op this one lacks keeps
     * the rest of its modifier.
     */
    public static ModOp byName(String name) {
        if (name != null) {
            for (ModOp op : values()) {
                if (op.name().equalsIgnoreCase(name)) {
                    return op;
                }
            }
        }
        return ADD_BASE;
    }

    /** The lower-case name, for a lang key or a log line. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * What an empty pile of this op evaluates to, and the amount each modifier has subtracted from it before being
     * summed — Unreal's {@code GetModifierBiasByModifierOp}, whose table is {@code {0, 1, 1, 0, 0, 0}}.
     *
     * <p>The sum is {@code bias + Σ(magnitude − bias)}, so a multiply's magnitude is the multiplier ({@code 1.5}), not
     * the fraction: two give {@code 1 + 0.5 + 0.5 = 2.0}.
     *
     * <p>{@link #MULTIPLY_COMPOUND}'s bias is 0, not 1: it is a plain {@code Π magnitude}, but stacking applies
     * {@code bias + (magnitude − bias) ^ n} to it and {@code bias + (magnitude − bias) × n} to every other op but
     * {@link #OVERRIDE} ({@code ComputeStackedModifierMagnitude}), so a 1 here would be wrong.
     */
    public float bias() {
        return switch (this) {
            case MULTIPLY_ADDITIVE, DIVIDE_ADDITIVE -> 1f;
            default -> 0f;
        };
    }
}
