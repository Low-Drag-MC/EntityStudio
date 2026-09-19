package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An effect an execution brings with it</b> — Unreal's {@code FConditionalGameplayEffect}
 * ({@code GameplayEffect.h:494}).
 *
 * <p>"When this damage lands and the attacker is on fire, also set them alight." The pair is one
 * thing rather than two because the condition is about the <b>attacker</b>, and an effect applied
 * to the victim has no other way to ask about them.
 *
 * <p>⚠️ Conditional on the <b>execution</b>, not on the damage: an execution that ran and decided
 * nothing happened ({@link ExecutionOutput#setTriggerConditionalEffects}) takes these with it. And
 * an execution row with <b>no calculation at all</b> applies them unconditionally — Unreal's own
 * default ({@code GameplayEffect.cpp:3275}, "Default to true if there is no CalculationClass
 * specified"), which is what makes a calculation-less row a usable "and also apply these" list.
 *
 * @param effect             the effect asset to apply to the same target
 * @param requiredSourceTags ⚠️ the <b>applier</b>'s tags, not the target's. Empty means no condition
 */
public record ConditionalEffect(String effect, GameplayTagContainer requiredSourceTags) {

    public ConditionalEffect {
        effect = effect == null ? "" : effect;
        requiredSourceTags = requiredSourceTags == null ? GameplayTagContainer.EMPTY : requiredSourceTags;
    }

    /** No condition — apply it whenever the execution says so. */
    public static ConditionalEffect of(String effect) {
        return new ConditionalEffect(effect, GameplayTagContainer.EMPTY);
    }

    /** A half-filled row in an editor — skipped rather than treated as an error. */
    public boolean isEmpty() {
        return effect.isEmpty();
    }

    /** Whether the applier's tags let this one through. */
    public boolean canApply(@Nullable GameplayTagContainer sourceTags) {
        if (isEmpty()) {
            return false;
        }
        return requiredSourceTags.isEmpty() || (sourceTags != null && sourceTags.hasAll(requiredSourceTags));
    }
}
