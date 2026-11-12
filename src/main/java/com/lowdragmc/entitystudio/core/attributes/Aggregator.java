package com.lowdragmc.entitystudio.core.attributes;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;

/**
 * Every modifier currently on one attribute, and the single number they come to — Unreal's {@code FAggregator} /
 * {@code FAggregatorModChannel} ({@code GameplayEffectAggregator.cpp:76-98}). The "seen through" part of an
 * attribute's current value (see {@link AttributeContainer}).
 *
 * <p>The formula, verbatim:
 *
 * <pre>
 *   the first OVERRIDE short-circuits and wins outright
 *   otherwise: ((base + ADD_BASE) × MULTIPLY_ADDITIVE ÷ DIVIDE_ADDITIVE × MULTIPLY_COMPOUND) + ADD_FINAL
 *
 *   ADD_BASE / MULTIPLY_ADDITIVE / DIVIDE_ADDITIVE / ADD_FINAL:  bias + Σ(magnitude − bias)
 *   MULTIPLY_COMPOUND:                                           Π magnitude          ← no bias
 * </pre>
 *
 * <p>A {@link ModOp#DIVIDE_ADDITIVE} pile that sums to zero is replaced by 1 and warned about rather than producing
 * an infinity, as Unreal does ({@code :92-96}).
 *
 * <p>Not here: evaluation channels ({@code EGameplayModEvaluationChannel}) — Unreal ships them switched off
 * ({@code bAllowGameplayModEvaluationChannels = false}) and doc 33 §4.2 keeps one channel. Tag filters (Unreal's
 * {@code Qualifies()}) are asked as a modifier is installed ({@code EffectModifier.qualifies}), so what sits here
 * already qualified.
 */
public final class Aggregator {

    /** Unreal's {@code FMath::IsNearlyZero} default, and the threshold the divide-by-zero guard uses. */
    private static final float NEARLY_ZERO = 1e-8f;

    /**
     * One modifier on this attribute.
     *
     * @param source    what put it here — an effect's handle, so removing the effect removes exactly its own
     * @param magnitude ⚠️ the multiplier for the multiply ops ({@code 1.5}, not {@code 0.5}) — see
     *                  {@link ModOp#bias()}
     */
    public record Mod(int source, ModOp op, float magnitude) {}

    private final List<Mod> mods = new ArrayList<>(0);

    /** Adds a modifier owned by {@code source}. */
    public void add(int source, ModOp op, float magnitude) {
        mods.add(new Mod(source, op, magnitude));
    }

    /**
     * Drops every modifier {@code source} put here.
     *
     * @return true if anything was dropped, so a caller can skip a recompute that cannot change
     */
    public boolean removeAll(int source) {
        return mods.removeIf(mod -> mod.source == source);
    }

    public boolean isEmpty() {
        return mods.isEmpty();
    }

    /** How many modifiers are on this attribute, for a debug line or a test. */
    public int size() {
        return mods.size();
    }

    /** The modifier at {@code index}, in the order they were added. */
    public Mod mod(int index) {
        return mods.get(index);
    }

    /**
     * The current value of an attribute whose base is {@code base}.
     *
     * <p>Allocation-free, one walk. Unreal keeps a list per op; one list keeps the modifiers in the order they were
     * added, which a debug readout wants.
     */
    public float evaluate(float base) {
        float additive = ModOp.ADD_BASE.bias();
        float multiplicative = ModOp.MULTIPLY_ADDITIVE.bias();
        float division = ModOp.DIVIDE_ADDITIVE.bias();
        float finalAdd = ModOp.ADD_FINAL.bias();
        float compound = 1f;
        for (int i = 0; i < mods.size(); i++) {
            Mod mod = mods.get(i);
            switch (mod.op) {
                // ⚠️ First override wins outright — not the largest, not the last.
                case OVERRIDE -> {
                    return mod.magnitude;
                }
                case ADD_BASE -> additive += mod.magnitude - ModOp.ADD_BASE.bias();
                case MULTIPLY_ADDITIVE -> multiplicative += mod.magnitude - ModOp.MULTIPLY_ADDITIVE.bias();
                case DIVIDE_ADDITIVE -> division += mod.magnitude - ModOp.DIVIDE_ADDITIVE.bias();
                case ADD_FINAL -> finalAdd += mod.magnitude - ModOp.ADD_FINAL.bias();
                case MULTIPLY_COMPOUND -> compound *= mod.magnitude;
            }
        }
        if (Math.abs(division) < NEARLY_ZERO) {
            WarnOnce.warn(
                    "attribute-divide-by-zero",
                    "[es] the Divide (Additive) modifiers on an attribute summed to 0; using 1 instead");
            division = 1f;
        }
        return ((base + additive) * multiplicative / division * compound) + finalAdd;
    }
}
