package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * <b>One execution an effect runs</b> — Unreal's {@code FGameplayEffectExecutionDefinition}
 * ({@code GameplayEffect.h:529}).
 *
 * <h2>What an execution is for, and why a modifier is not enough</h2>
 *
 * <p>A modifier moves <b>one</b> attribute by a number worked out from at most one other. A damage
 * formula is not that shape: it reads the attacker's power and the victim's armour and resistances
 * and a part multiplier, produces <b>one</b> number, and that number has to land on health as a
 * single change — not as four modifiers that each clamp and notify on their own. The four
 * {@link MagnitudeType}s cover the one-number case ({@link CustomMagnitudes} is the open-ended one);
 * this covers "read several, write several, once".
 *
 * @param calculation        the registered name of what runs — see {@link Executions}. ⚠️ Empty is
 *                           legal and useful: a row with no calculation is an unconditional
 *                           "and also apply these" list ({@link #conditionalEffects})
 * @param passedInTags       handed to the calculation as-is, for it to branch on
 *                           ({@code GameplayEffect.h:548}). This is how one shared execution serves
 *                           several effects that want slightly different behaviour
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
