package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.jetbrains.annotations.Nullable;

/**
 * An effect another one brings with it — Unreal's {@code FConditionalGameplayEffect}
 * ({@code GameplayEffect.h:494-522}): an execution's (when its calculation says the hit landed) and an Additional Effects
 * component's on application. "When this damage lands and the attacker is on fire, also set them alight."
 *
 * <p>Conditional on the execution, not on the damage: an execution that decided nothing happened
 * ({@link ExecutionOutput#setTriggerConditionalEffects}) takes these with it, and an execution row with no calculation
 * applies them unconditionally — Unreal's default ({@code GameplayEffect.cpp:3275}, "Default to true if there is no
 * CalculationClass specified").
 *
 * @param effect             the effect asset to apply to the same target
 * @param requiredSourceTags ⚠️ the applier's tags, not the target's. Empty means no condition
 * @param removalPolicy      what becomes of the effect it applied when the one that applied it comes off — read only
 *                           by an Additional Effects component's on-application list, as Unreal's is
 *                           ({@code GameplayEffect.h:510-513})
 * @param stackCountToRemove with {@link RemovalPolicy#REMOVE_GRANTED_EFFECT_ON_END}, how many stacks of it come off;
 *                           -1, Unreal's default, for all of them ({@code :515-518})
 */
public record ConditionalEffect(String effect, GameplayTagContainer requiredSourceTags, RemovalPolicy removalPolicy,
                                int stackCountToRemove) {

    /** Unreal's {@code EGameplayEffectGrantedEffectRemovalPolicy} ({@code GameplayEffect.h:480-488}). */
    public enum RemovalPolicy {
        /** The effect it applied lasts as it lasts — Unreal's default. */
        GRANTED_EFFECT_CONTROLS_OWN_LIFETIME,
        /**
         * Taken off as the one that applied it comes off. An instant one never stays, so there is nothing to take off.
         */
        REMOVE_GRANTED_EFFECT_ON_END
    }

    public ConditionalEffect {
        effect = effect == null ? "" : effect;
        requiredSourceTags = requiredSourceTags == null ? GameplayTagContainer.EMPTY : requiredSourceTags;
        removalPolicy = removalPolicy == null ? RemovalPolicy.GRANTED_EFFECT_CONTROLS_OWN_LIFETIME : removalPolicy;
        stackCountToRemove = stackCountToRemove <= 0 ? -1 : stackCountToRemove;
    }

    /** Lasting as it lasts — what an execution's are. */
    public ConditionalEffect(String effect, GameplayTagContainer requiredSourceTags) {
        this(effect, requiredSourceTags, RemovalPolicy.GRANTED_EFFECT_CONTROLS_OWN_LIFETIME, -1);
    }

    /** No condition — apply it whenever the execution says so. */
    public static ConditionalEffect of(String effect) {
        return new ConditionalEffect(effect, GameplayTagContainer.EMPTY);
    }

    /** A half-filled row in an editor — skipped rather than treated as an error. */
    public boolean isEmpty() {
        return effect.isEmpty();
    }

    /**
     * Whether the applier's tags let this one through — Unreal's {@code CanApply}, which looks at nothing else
     * ({@code GameplayEffect.cpp:1507-1511}).
     */
    public boolean canApply(@Nullable GameplayTagContainer sourceTags) {
        if (isEmpty()) {
            return false;
        }
        return requiredSourceTags.isEmpty() || (sourceTags != null && sourceTags.hasAll(requiredSourceTags));
    }

    /** Whether it comes off with the effect that applied it. */
    public boolean removedWithItsApplier() {
        return removalPolicy == RemovalPolicy.REMOVE_GRANTED_EFFECT_ON_END;
    }
}
