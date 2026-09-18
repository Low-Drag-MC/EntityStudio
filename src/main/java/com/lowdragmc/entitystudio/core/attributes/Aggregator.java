package com.lowdragmc.entitystudio.core.attributes;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Every modifier currently sitting on one attribute, and the single number they come to</b> —
 * Unreal's {@code FAggregator} / {@code FAggregatorModChannel}
 * ({@code GameplayEffectAggregator.cpp:76-98}).
 *
 * <p>An attribute has two numbers: a <b>base</b>, which only a permanent change moves, and a
 * <b>current</b>, which is the base seen through every modifier on it right now. This class is the
 * "seen through" part. A buff does not write the attribute; it adds a modifier here and the current
 * value is recomputed. That is what makes a buff removable without remembering what the value was
 * before it — the commonest bug in an ad-hoc stats system.
 *
 * <h2>The formula, verbatim</h2>
 *
 * <pre>
 *   the first qualifying OVERRIDE short-circuits and wins outright
 *   otherwise: ((base + ADD_BASE) × MULTIPLY_ADDITIVE ÷ DIVIDE_ADDITIVE × MULTIPLY_COMPOUND) + ADD_FINAL
 *
 *   ADD_BASE / MULTIPLY_ADDITIVE / DIVIDE_ADDITIVE / ADD_FINAL:  bias + Σ(magnitude − bias)
 *   MULTIPLY_COMPOUND:                                           Π magnitude          ← no bias
 * </pre>
 *
 * <p>⚠️ A {@link ModOp#DIVIDE_ADDITIVE} pile that sums to zero is replaced by 1 and warned about
 * rather than producing an infinity, exactly as Unreal does ({@code :92-96}). Dividing an attribute
 * by nothing is an authoring mistake, and a character whose health became {@code NaN} three frames
 * later is a much worse way to find out about it.
 *
 * <h2>What is deliberately not here yet</h2>
 *
 * <p><b>Evaluation channels.</b> Unreal can run the whole formula ten times over, each channel
 * feeding the next ({@code EGameplayModEvaluationChannel}), so that a designer can force "armour is
 * applied after every percentage". It ships <b>switched off</b>
 * ({@code bAllowGameplayModEvaluationChannels = false}) and doc 33 §4.2 keeps it that way — one
 * channel, with the field reserved.
 *
 * <p><b>Tag filters.</b> Unreal's {@code Qualifies()} lets a modifier apply only while its source or
 * target carries certain tags. The hook is {@link Mod#qualifies} here and always answers true until
 * M2 wires the containers in; the shape is kept so that the call site does not move.
 */
public final class Aggregator {

    /** Unreal's {@code FMath::IsNearlyZero} default, and the threshold the divide-by-zero guard uses. */
    private static final float NEARLY_ZERO = 1e-8f;

    /**
     * One modifier on this attribute.
     *
     * @param source    what put it here — an effect's handle, so that removing the effect removes
     *                  exactly its own modifiers and not another effect's identical-looking one
     * @param op        how it combines with the rest
     * @param magnitude ⚠️ the <b>multiplier</b> for the multiply ops ({@code 1.5}, not {@code 0.5}),
     *                  because of the bias in {@link ModOp#bias()}
     */
    public record Mod(int source, ModOp op, float magnitude) {

        /** Unreal's {@code FAggregatorMod::Qualifies} — see the class note; always true until M2. */
        public boolean qualifies() {
            return true;
        }
    }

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

    public void clear() {
        mods.clear();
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
     * <p>Allocation-free: the sums are four floats and a product, walked once per op. Unreal keeps
     * a list per op and walks five of them; one walk with a switch costs the same and keeps the
     * modifiers in the order an author added them, which is what a debug readout wants.
     */
    public float evaluate(float base) {
        float additive = ModOp.ADD_BASE.bias();
        float multiplicative = ModOp.MULTIPLY_ADDITIVE.bias();
        float division = ModOp.DIVIDE_ADDITIVE.bias();
        float finalAdd = ModOp.ADD_FINAL.bias();
        float compound = 1f;
        for (int i = 0; i < mods.size(); i++) {
            Mod mod = mods.get(i);
            if (!mod.qualifies()) {
                continue;
            }
            switch (mod.op) {
                // ⚠️ First qualifying override wins outright — not the largest, not the last. The
                // order modifiers were added in is therefore part of the answer.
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
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("attribute-divide-by-zero",
                    "[es] the Divide (Additive) modifiers on an attribute summed to 0; using 1 instead");
            division = 1f;
        }
        return ((base + additive) * multiplicative / division * compound) + finalAdd;
    }
}
