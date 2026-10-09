package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One execution an effect runs — Unreal's {@code FGameplayEffectExecutionDefinition} ({@code GameplayEffect.h:529}):
 * "read several, write several, once". A damage formula reads the attacker's power, the victim's armour and a part
 * multiplier, and lands one number as a single change — not as several modifiers that each clamp and notify.
 *
 * @param calculation        the registered name of what runs — see {@link Executions}. Empty is legal: a row with no
 *                           calculation is an unconditional "and also apply these" list ({@link #conditionalEffects})
 * @param passedInTags       handed to the calculation as-is, for it to branch on ({@code GameplayEffect.h:548}), so
 *                           one shared execution serves several effects
 * @param scopedModifiers    numbers folded in for this calculation only — see {@link ScopedModifier}
 * @param conditionalEffects effects applied to the same target when the execution succeeds
 */
public record ExecutionDef(String calculation, GameplayTagContainer passedInTags,
                           List<ScopedModifier> scopedModifiers,
                           List<ConditionalEffect> conditionalEffects) {

    public ExecutionDef {
        calculation = calculation == null ? "" : calculation;
        passedInTags = passedInTags == null ? GameplayTagContainer.EMPTY : passedInTags;
        scopedModifiers = copyOf(scopedModifiers);
        conditionalEffects = copyOf(conditionalEffects);
    }

    /** The commonest row: a calculation and nothing else. */
    public static ExecutionDef of(String calculation) {
        return new ExecutionDef(calculation, GameplayTagContainer.EMPTY, List.of(), List.of());
    }

    /** Whether anything at all would happen — a row with neither is a row to skip. */
    public boolean isEmpty() {
        return calculation.isEmpty() && conditionalEffects.isEmpty();
    }

    public boolean hasCalculation() {
        return !calculation.isEmpty();
    }

    private static <T> List<T> copyOf(List<T> rows) {
        return rows == null || rows.isEmpty() ? List.of()
                : Collections.unmodifiableList(new ArrayList<>(rows));
    }
}
