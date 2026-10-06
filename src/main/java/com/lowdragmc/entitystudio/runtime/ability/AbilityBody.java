package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * <b>What an ability actually does</b>, with no opinion about how it was written.
 *
 * <p>Two implementations: {@link GraphAbilityBody} runs the graph on the asset,
 * {@link JavaAbilityBody} calls a {@link GameplayAbility}. {@link AbilityActivation} holds one of
 * these and never asks which.
 *
 * <h2>⚠️⚠️⚠️ Why this interface exists — it is a correction</h2>
 *
 * <p>The first cut put both routes in {@code AbilityActivation} as two nullable fields and
 * <b>four {@code if (java != null)} branches</b> ({@code start}, {@code end}, {@code callCustomScriptEvent},
 * {@code hasEntry}). Its own class note claimed "nothing about the runtime knows which kind it is
 * running", which those four branches made false the moment they were written — and every future
 * route (an ability from a script asset, from a datapack, from another mod) would have added a
 * fifth branch to each of them rather than one class here.
 *
 * <p>A body is built <b>per instance</b>, and how many instances there are is the ability's instancing policy, as in
 * Unreal: one per activation for {@code InstancedPerExecution} (the default), so it may hold per-cast state; one per
 * grant for {@code InstancedPerActor}, so what it holds is kept from one activation to the next.
 *
 * <h2>⚠️ The asymmetry in {@link #onCustomScriptEvent} is real, not an accident of this split</h2>
 *
 * <p>A graph knows its custom script events up front — they are entry nodes — so it can answer "there is
 * no such event" without running anything. A Java ability cannot: {@code onCustomScriptEvent} <i>is</i> the
 * lookup. That is why the contract below is "deliver it if you can, and say whether this body owns
 * such an event", rather than a separate {@code handles(name)} that one of the two could not honour.
 */
public interface AbilityBody {

    /**
     * Whether there is anything to run at all.
     *
     * <p>A Java ability always has one — {@code onActivate} is not optional, which is the whole
     * difference between "an ability that does nothing" and "an ability somebody wrote". A graph
     * needs an {@code Activate Ability} entry.
     */
    boolean hasEntry();

    /**
     * Called once, after the activation exists and before {@link #onActivate}, so a body that needs
     * to reach back at it can.
     *
     * <p>The graph one uses it to keep its exec outputs alive while a wait is pending; the Java one
     * does not need it. It is a separate step because the activation cannot be passed to the body's
     * constructor — the activation is what holds the body.
     */
    default void bind(AbilityActivation run) {
    }

    /**
     * The ability was given to a body — see {@link GameplayAbility#onGiveAbility}. Told on the instance a Per Actor
     * grant keeps, or the one a Per Execution grant is asked things on. A graph has no such entry, as a Blueprint has
     * no such event.
     */
    default void onGiveAbility(AbilityActivation instance) {
    }

    /** It was taken away — see {@link GameplayAbility#onRemoveAbility}. */
    default void onRemoveAbility(AbilityActivation instance) {
    }

    /** Runs it. ⚠️ Reaching the end of this does not end the ability — see {@link GameplayAbility}. */
    void onActivate(AbilityActivation run);

    /** Whether an event should start it — see {@link GameplayAbility#shouldRespondToEvent}. Asked before {@link #onActivate}. */
    default boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
        return true;
    }

    /**
     * Whether {@link #shouldRespondToEvent} may answer anything but yes — a graph with that entry, and any Java
     * ability, whose answer is a method it may have overridden. What decides whether an event is worth an instance
     * to ask on before the gates are checked.
     */
    default boolean asksAboutEvents() {
        return true;
    }

    /**
     * The ability's own answer to whether it may start — see {@link GameplayAbility#canActivateAbility}: asked once
     * every built-in gate passed. Yes, unless it has one.
     *
     * @param relevantTags what it gives as why it says no
     */
    default boolean canActivateAbility(AbilityActivation instance, GameplayTagContainer relevantTags) {
        return true;
    }

    /**
     * Whether {@link #canActivateAbility} may answer anything but yes — a graph with that entry, and any Java ability.
     * With {@link #asksAboutEvents}, what decides whether a Per Execution grant keeps an instance to ask.
     */
    default boolean asksCanActivate() {
        return true;
    }

    /** See {@link GameplayAbility#doesAbilitySatisfyTagRequirements}; built in unless overridden. */
    default boolean doesAbilitySatisfyTagRequirements(AbilityActivation instance, @Nullable GameplayTagContainer sourceTags,
                                                      @Nullable GameplayTagContainer targetTags,
                                                      @Nullable GameplayTagContainer optionalRelevantTags) {
        return instance.system().doesAbilitySatisfyTagRequirements(instance.spec(), sourceTags, targetTags,
                optionalRelevantTags);
    }

    /** See {@link GameplayAbility#checkCooldown}; built in unless overridden. */
    default boolean checkCooldown(AbilityActivation instance, @Nullable GameplayTagContainer optionalRelevantTags) {
        return instance.system().checkCooldownTags(instance.getCooldownTags(), instance.getCooldownGameplayEffect(),
                optionalRelevantTags);
    }

    /** See {@link GameplayAbility#applyCooldown}; built in unless overridden. */
    default void applyCooldown(AbilityActivation run) {
        run.system().applyCooldownEffect(run, run.getCooldownGameplayEffect());
    }

    /** See {@link GameplayAbility#checkCost}; built in unless overridden. */
    default boolean checkCost(AbilityActivation instance, @Nullable GameplayTagContainer optionalRelevantTags) {
        return instance.system().checkCostEffects(instance.spec(), instance.getCostGameplayEffect(), optionalRelevantTags);
    }

    /** See {@link GameplayAbility#applyCost}; built in unless overridden. */
    default void applyCost(AbilityActivation run) {
        run.system().applyCostEffects(run, run.getCostGameplayEffect());
    }

    /** See {@link GameplayAbility#getCooldownTags}; built in unless overridden. */
    @Nullable
    default GameplayTagContainer getCooldownTags(AbilityActivation instance) {
        return AbilitySystemComponent.cooldownTagsOf(instance.getCooldownGameplayEffect());
    }

    /** See {@link GameplayAbility#getCooldownGameplayEffect}; built in unless overridden. */
    @Nullable
    default EffectDef getCooldownGameplayEffect(AbilityActivation instance) {
        return instance.system().cooldownGameplayEffectOf(instance.spec());
    }

    /** See {@link GameplayAbility#getCostGameplayEffect}; built in unless overridden. */
    @Nullable
    default EffectDef getCostGameplayEffect(AbilityActivation instance) {
        return instance.system().costGameplayEffectOf(instance.spec());
    }

    /**
     * Runs the teardown. Called exactly once a run, before its waits are swept — Unreal's {@code K2_OnEndAbility}
     * runs while the ability is still whole ({@code GameplayAbility.cpp:819}).
     *
     * <p>⚠️ Called even when there is nothing to do, so that {@code AbilityActivation.end} has one
     * path rather than a test for "does this body have an end".
     */
    void onEnd(AbilityActivation run, boolean cancelled);

    /** The whole commit went through — see {@link GameplayAbility#onCommitExecute}. */
    default void onCommitExecute(AbilityActivation run) {
    }

    /** A spec it made is to be filled in — see {@link GameplayAbility#editSpecValues}. */
    default void editSpecValues(AbilityActivation run, com.lowdragmc.entitystudio.core.effects.EffectSpec spec) {
    }

    /** What a spec it made carries from it — see {@link GameplayAbility#applyAbilityTagsToGameplayEffectSpec}. */
    default void applyAbilityTagsToGameplayEffectSpec(AbilityActivation run,
                                                      com.lowdragmc.entitystudio.core.effects.EffectSpec spec,
                                                      @Nullable com.lowdragmc.entitystudio.core.ability.AbilitySpec grant) {
        run.applyAbilityTagsToSpec(spec, grant);
    }

    /** A task began waiting on the player's confirm — see {@link GameplayAbility#onWaitingForConfirmInputBegin}. */
    default void onWaitingForConfirmInputBegin(AbilityActivation run) {
    }

    /** And stopped. */
    default void onWaitingForConfirmInputEnd(AbilityActivation run) {
    }

    /** Its input was pressed while it runs — see {@link GameplayAbility#onInputPressed}. */
    default void onInputPressed(AbilityActivation run) {
    }

    /** And released. */
    default void onInputReleased(AbilityActivation run) {
    }

    /**
     * Delivers a custom script event, called by name, to this ability's own handler.
     *
     * @return whether this body owns such an event — <b>whether or not it ran</b>. An activation
     *         that has ended refuses to run one, and the caller still wants to know the difference
     *         between "refused" and "no such event".
     */
    boolean onCustomScriptEvent(AbilityActivation run, String name, Map<String, Object> args);

    /**
     * Continues a chain that was parked on a latent node. No-op for a body that has no nodes.
     *
     * <p>Only called while the activation is still running; the activation owns that gate.
     */
    default void resume(AbilityActivation run, NodeModel node, @Nullable Object extra) {
    }

    /**
     * The same, <b>before returning</b> — even from inside a run of this body's graph: what a task's delegate does,
     * which Unreal's VM runs inside the broadcast. Only called while the activation is still running or ending.
     */
    default void resumeNow(AbilityActivation run, NodeModel node, @Nullable Object extra) {
        resume(run, node, extra);
    }

    /**
     * The runner, for {@code /es attr} and for tests that read a variable back.
     *
     * <p>⚠️ Debug only. Nothing in the runtime may branch on this being null — that is the whole
     * point of this interface. Null for a body with no blackboard, whose state is its own fields.
     */
    @Nullable
    default EsScriptRunner runner() {
        return null;
    }

    /** The Java ability, for tests that assert one instance per activation. ⚠️ Debug only, as above. */
    @Nullable
    default GameplayAbility written() {
        return null;
    }
}
