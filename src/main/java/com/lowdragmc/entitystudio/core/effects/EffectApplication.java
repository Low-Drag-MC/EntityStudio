package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.ModOp;

/**
 * <b>The instant arithmetic, for a caller that has attributes and no body.</b>
 *
 * <p>{@link EffectDuration#INSTANT} moves base values and is finished, which is the one case that
 * needs nothing but a container. Everything that <b>lasts</b> holds modifiers instead and needs an
 * active list, a clock, stacking rules and an inhibit state — that is {@link ActiveEffects}, and an
 * effect with a duration handed to this class is turned away with a warning rather than quietly
 * applied as if it were instant.
 */
public final class EffectApplication {

    private EffectApplication() {
    }

    /**
     * Applies an <b>instant</b> effect straight to a set of attributes, with no active list, no
     * components and no stacking.
     *
     * <p>⚠️ This is the raw arithmetic, for a caller that has attributes and nothing else — a test,
     * a tool. Everything with a body behind it goes through {@link ActiveEffects#apply}, which is
     * where immunity, requirements, stacking, duration and the components live.
     *
     * @return true if it was applied; false for an effect that lasts, which needs an active list
     */
    public static boolean apply(AttributeContainer target, EffectDef effect) {
        if (target == null || effect == null) {
            return false;
        }
        if (effect.duration().lasts()) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("effect-duration-" + effect.id(),
                    "[es] the effect '%s' lasts, so it needs a body to live on — apply it through an "
                            + "ability system rather than to bare attributes", effect.id());
            return false;
        }
        EffectSpec spec = EffectSpec.of(effect);
        for (EffectModifier modifier : effect.modifiers()) {
            String attribute = modifier.attribute().id();
            if (!target.has(attribute)) {
                continue;
            }
            target.setBase(attribute, applyToBase(target.base(attribute), modifier.op(),
                    spec.magnitudeOf(modifier, target)));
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
