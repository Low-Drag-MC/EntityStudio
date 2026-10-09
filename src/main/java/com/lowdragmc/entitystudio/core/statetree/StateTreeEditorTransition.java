package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ReactivateRule;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * <b>A transition as edited</b> — Unreal's {@code FStateTreeTransition} ({@code StateTreeState.h:70-199}), defaults kept: on state
 * completed, Normal priority, no delay, enabled.
 */
public final class StateTreeEditorTransition {

    /** {@link TransitionTrigger} bits. */
    public int trigger = TransitionTrigger.ON_STATE_COMPLETED;
    /** For an On Event trigger. */
    public final StateTreeEditorEventDesc requiredEvent = new StateTreeEditorEventDesc();
    /** Where it goes. */
    public StateTreeStateLink state = new StateTreeStateLink();
    public UUID id = UUID.randomUUID();
    public TransitionPriority priority = TransitionPriority.NORMAL;
    public boolean delayTransition;
    /** Seconds, 0–25. */
    public float delayDuration;
    /** Seconds, 0–25. */
    public float delayRandomVariance;
    public final List<StateTreeEditorNode<?>> conditions = new ArrayList<>();
    public ReactivateRule reactivateTargetState = ReactivateRule.DEFAULT;
    public boolean transitionEnabled = true;

    public StateTreeEditorTransition() {
    }

    /** Unreal's constructor: a state given wins over the kind ({@code StateTreeState.cpp:52-56}). */
    public StateTreeEditorTransition(int trigger, TransitionType type, StateTreeEditorState target) {
        this.trigger = trigger;
        this.state = target != null ? StateTreeStateLink.to(target) : new StateTreeStateLink(type);
    }

    /** What a binding to the event this transition is tested with names — Unreal's {@code GetEventID}. */
    public UUID eventId() {
        return StateTreeEditorNode.combine(id, "Event");
    }

    /** Adds a condition; returns its editor node. */
    public <T extends StateTreeConditionBase> StateTreeEditorNode<T> addCondition(T condition) {
        StateTreeEditorNode<T> node = new StateTreeEditorNode<>(condition);
        conditions.add(node);
        return node;
    }

    @Override
    public String toString() {
        return "Transition(" + state + ")";
    }
}
