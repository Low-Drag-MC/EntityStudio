package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * An ability written in Java — Unreal's C++ route. Thin on purpose: the behaviour is on the {@link GameplayAbility};
 * this lets {@link AbilityActivation} hold it without knowing it is not a graph.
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
    public boolean canActivateAbility(AbilityActivation instance, GameplayTagContainer relevantTags) {
        return ability.canActivateAbility(instance, relevantTags);
    }

    @Override
    public boolean doesAbilitySatisfyTagRequirements(AbilityActivation instance, @Nullable GameplayTagContainer sourceTags,
                                                     @Nullable GameplayTagContainer targetTags,
                                                     @Nullable GameplayTagContainer optionalRelevantTags) {
        return ability.doesAbilitySatisfyTagRequirements(instance, sourceTags, targetTags, optionalRelevantTags);
    }

    @Override
    public boolean checkCooldown(AbilityActivation instance, @Nullable GameplayTagContainer optionalRelevantTags) {
        return ability.checkCooldown(instance, optionalRelevantTags);
    }

    @Override
    public void applyCooldown(AbilityActivation run) {
        ability.applyCooldown(run);
    }

    @Override
    public boolean checkCost(AbilityActivation instance, @Nullable GameplayTagContainer optionalRelevantTags) {
        return ability.checkCost(instance, optionalRelevantTags);
    }

    @Override
    public void applyCost(AbilityActivation run) {
        ability.applyCost(run);
    }

    @Override
    @Nullable
    public GameplayTagContainer getCooldownTags(AbilityActivation instance) {
        return ability.getCooldownTags(instance);
    }

    @Override
    @Nullable
    public EffectDef getCooldownGameplayEffect(AbilityActivation instance) {
        return ability.getCooldownGameplayEffect(instance);
    }

    @Override
    @Nullable
    public EffectDef getCostGameplayEffect(AbilityActivation instance) {
        return ability.getCostGameplayEffect(instance);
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
    public void editSpecValues(AbilityActivation run, com.lowdragmc.entitystudio.core.effects.EffectSpec spec) {
        ability.editSpecValues(run, spec);
    }

    @Override
    public void applyAbilityTagsToGameplayEffectSpec(AbilityActivation run,
                                                     com.lowdragmc.entitystudio.core.effects.EffectSpec spec,
                                                     @Nullable com.lowdragmc.entitystudio.core.ability.AbilitySpec grant) {
        ability.applyAbilityTagsToGameplayEffectSpec(run, spec, grant);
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
    public void onComboMoveStarting(AbilityActivation run, String move, String from) {
        ability.onComboMoveStarting(run, move, from);
    }

    @Override
    public void onComboMoveStarted(AbilityActivation run, String move, String from) {
        ability.onComboMoveStarted(run, move, from);
    }

    @Override
    public void onComboMoveNotify(AbilityActivation run, String move, String notify) {
        ability.onComboMoveNotify(run, move, notify);
    }

    @Override
    public void onComboMoveEnded(AbilityActivation run, String move, boolean interrupted) {
        ability.onComboMoveEnded(run, move, interrupted);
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
     * ⚠️ Unlike the graph, this cannot answer "no such event" without calling, so an ended activation reports "not
     * handled" — see {@link AbilityBody}.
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
