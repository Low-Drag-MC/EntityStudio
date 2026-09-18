package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.ModOp;

/**
 * <b>Putting an effect on somebody.</b>
 *
 * <p>M1 knows one duration. {@link EffectDuration#INSTANT} moves base values and is finished;
 * lasting effects hold modifiers and need an active list, a clock, stacking rules and an inhibit
 * state, which is M2 (doc 33 §6.1b).
 */
public final class EffectApplication {

    private EffectApplication() {
    }

    /**
     * Applies every line of {@code effect} to {@code target}.
     *
     * @return true if the effect was applied; false if this build cannot yet apply that duration
     */
    public static boolean apply(AttributeContainer target, EffectDef effect) {
        if (target == null || effect == null) {
            return false;
        }
        if (effect.duration().lasts()) {
            // ⚠️ Refused out loud rather than silently applied as instant. An author who authors a
            // ten-second buff and gets a permanent one has a bug that looks like a balance problem.
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("effect-duration-" + effect.id(),
                    "[es] the effect '%s' lasts, and only instant effects can be applied in this build",
                    effect.id());
            return false;
        }
        for (EffectModifier modifier : effect.modifiers()) {
            String attribute = modifier.attribute().id();
            if (!target.has(attribute)) {
                continue;
            }
            target.setBase(attribute, applyToBase(target.base(attribute), modifier.op(), modifier.magnitude()));
        }
        return true;
    }

    /**
     * One operator applied straight to a base value — Unreal's
     * {@code FAggregator::StaticExecModOnBaseValue} ({@code GameplayEffectAggregator.cpp:447}).
     *
     * <p>⚠️⚠️ <b>This is not the aggregation formula, and the difference is not a simplification.</b>
     * There is no bias and no summing, because there is nothing to sum with: an instant effect is
     * alone with the base value at the moment it lands. So a {@link ModOp#MULTIPLY_ADDITIVE} here
     * multiplies by the magnitude outright — the same {@code 1.5} that would mean "+50% of the
     * shared pile" as a lasting modifier means "×1.5" as an instant one.
     *
     * <p>⚠️ And the divide-by-zero rule is the <b>other</b> one: here a near-zero magnitude makes the
     * line do nothing at all, quietly. The aggregation path instead substitutes 1 and warns. Both
     * are copied as they are; the asymmetry is Unreal's.
     */
    public static float applyToBase(float base, ModOp op, float magnitude) {
        return switch (op) {
            case OVERRIDE -> magnitude;
            case ADD_BASE, ADD_FINAL -> base + magnitude;
            case MULTIPLY_ADDITIVE, MULTIPLY_COMPOUND -> base * magnitude;
            case DIVIDE_ADDITIVE -> Math.abs(magnitude) < 1e-8f ? base : base / magnitude;
        };
    }
}
