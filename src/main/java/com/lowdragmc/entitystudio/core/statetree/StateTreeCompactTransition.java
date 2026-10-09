package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ReactivateRule;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionFallback;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;

/**
 * <b>A compiled transition</b> — Unreal's {@code FCompactStateTransition} ({@code StateTreeTypes.h:668-747}): when (its trigger
 * bits and, for an event trigger, which event), how urgent, under what conditions, after how long, and to which state —
 * resolved at compile from the editor's "next state", "parent"…
 */
public final class StateTreeCompactTransition {

    int trigger = StateTreeTypes.TransitionTrigger.ON_STATE_COMPLETED;
    TransitionPriority priority = TransitionPriority.NORMAL;
    int state = StateTreeStateHandle.INVALID;
    SelectionFallback fallback = SelectionFallback.NONE;
    int conditionsBegin;
    int conditionsNum;
    StateTreeRandomTimeDuration delay = StateTreeRandomTimeDuration.EMPTY;
    StateTreeEventDesc requiredEvent = StateTreeEventDesc.NONE;
    boolean consumeEventOnSelect = true;
    ReactivateRule reactivateRule = ReactivateRule.DEFAULT;
    boolean enabled = true;

    public int trigger() {
        return trigger;
    }

    public TransitionPriority priority() {
        return priority;
    }

    public int state() {
        return state;
    }

    public boolean hasDelay() {
        return !delay.isEmpty();
    }

    /** Unreal's {@code GetStateSelectionRulesForTransition}. */
    int selectionRules(int rules) {
        return StateTreeTypes.SelectionRules.forTransition(reactivateRule, rules);
    }
}
