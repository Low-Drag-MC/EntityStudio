package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.util.WarnOnce;

/**
 * The instant arithmetic, for a caller that has attributes and no body. An effect that lasts needs an active list, a
 * clock, stacking and inhibition — {@link ActiveEffects} — and is turned away here with a warning.
 */
public final class EffectApplication {

    private EffectApplication() {}

    /**
     * Applies an instant effect straight to a set of attributes, with no active list, no components and no stacking —
     * for a test or a tool. Everything with a body goes through {@link ActiveEffects#apply}.
     *
     * @return true if it was applied; false for an effect that lasts, which needs an active list
     */
    public static boolean apply(AttributeContainer target, EffectDef effect) {
        if (target == null || effect == null) {
            return false;
        }
        if (effect.duration().lasts()) {
            WarnOnce.warn(
                    "effect-duration-" + effect.id(),
                    "[es] the effect '%s' lasts, so it needs a body to live on — apply it through an "
                            + "ability system rather than to bare attributes",
                    effect.id());
            return false;
        }
        EffectSpec spec = EffectSpec.of(effect);
        for (EffectModifier modifier : effect.modifiers()) {
            String attribute = modifier.attribute().id();
            if (!target.has(attribute)) {
                continue;
            }
            target.setBase(
                    attribute, applyToBase(target.base(attribute), modifier.op(), spec.magnitudeOf(modifier, target)));
        }
        return true;
    }

    /**
     * One operator applied straight to a base value — Unreal's
     * {@code FAggregator::StaticExecModOnBaseValue} ({@code GameplayEffectAggregator.cpp:447}).
     *
     * <p>⚠️ Not the aggregation formula: no bias and no summing, as an instant effect is alone with the base value. So
     * {@link ModOp#MULTIPLY_ADDITIVE} multiplies outright — {@code 1.5} means "×1.5" here and "+50% of the shared pile"
     * as a lasting modifier. A near-zero divisor makes the line do nothing, where the aggregation path substitutes 1
     * and warns; the asymmetry is Unreal's.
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
