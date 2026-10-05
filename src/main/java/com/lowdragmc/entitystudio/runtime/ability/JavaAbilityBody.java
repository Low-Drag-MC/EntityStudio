package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;

import java.util.Map;

/**
 * <b>An ability written in Java</b> — Unreal's C++ route, which is the one its own engine abilities
 * take.
 *
 * <p>Thin on purpose: the whole of the behaviour is on the {@link GameplayAbility}, and this exists
 * so that {@link AbilityActivation} can hold it without knowing it is not a graph.
 */
public final class JavaAbilityBody implements AbilityBody {

    private final GameplayAbility ability;

    public JavaAbilityBody(GameplayAbility ability) {
        this.ability = ability;
    }

    /** Always. The interface's {@code onActivate} is not optional — see {@link AbilityBody}. */
    @Override
    public boolean hasEntry() {
        return true;
    }

    @Override
    public void onActivate(AbilityActivation run) {
        ability.onActivate(run);
    }

    @Override
    public void onGiveAbility(AbilityActivation instance) {
        ability.onGiveAbility(instance);
    }

    @Override
    public void onRemoveAbility(AbilityActivation instance) {
        ability.onRemoveAbility(instance);
    }

    @Override
    public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
        return ability.shouldRespondToEvent(run, payload);
    }

    @Override
    public void onEnd(AbilityActivation run, boolean cancelled) {
        ability.onEnd(run, cancelled);
    }

    @Override
    public void onCommitExecute(AbilityActivation run) {
        ability.onCommitExecute(run);
    }

    @Override
    public void onWaitingForConfirmInputBegin(AbilityActivation run) {
        ability.onWaitingForConfirmInputBegin(run);
    }

    @Override
    public void onWaitingForConfirmInputEnd(AbilityActivation run) {
        ability.onWaitingForConfirmInputEnd(run);
    }

    @Override
    public void onInputPressed(AbilityActivation run) {
        ability.onInputPressed(run);
    }

    @Override
    public void onInputReleased(AbilityActivation run) {
        ability.onInputReleased(run);
    }

    /**
     * ⚠️ Unlike the graph, this cannot answer "no such event" without calling — {@code onCustomScriptEvent}
     * <i>is</i> the lookup — so an activation that has ended reports "not handled" rather than
     * asking and discarding the answer. {@link AbilityBody#onCustomScriptEvent} says why that asymmetry stays.
     */
    @Override
    public boolean onCustomScriptEvent(AbilityActivation run, String name, Map<String, Object> args) {
        return run.isRunnable() && ability.onCustomScriptEvent(run, name, args);
    }

    @Override
    public GameplayAbility written() {
        return ability;
    }
}
