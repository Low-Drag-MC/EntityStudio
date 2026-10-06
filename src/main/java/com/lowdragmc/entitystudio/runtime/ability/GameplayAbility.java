package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An ability written in Java</b> — Unreal's {@code UGameplayAbility} subclass, the half of that
 * class that is <i>not</i> a Blueprint (doc 33 §4.4).
 *
 * <h2>Why this exists beside the graph</h2>
 *
 * <p>Because in Unreal it does. {@code UGameplayAbility} is a C++ class that a project subclasses;
 * Blueprint is the <b>other</b> way of writing one, offered because designers want it, and the
 * engine's own abilities are C++. An ability layer where the only way to write one is a graph is not
 * the same shape — it is a graph editor with an ability system underneath, and anything that wants
 * to ship a hundred abilities, or to unit-test one, or to generate them, has nowhere to stand.
 *
 * <p>⭐ <b>The two routes meet at {@link AbilityActivation}.</b> Every node in the ability graph
 * library is a thin call onto that object — {@code Commit Ability} is
 * {@code activation.commitAbility()}, {@code End Ability} is {@code activation.end(false)},
 * a {@code Wait} parks a timer on it. So a Java ability is handed the same object and has the same
 * powers, in the same order, with the same gates already applied. Nothing about the runtime knows
 * which kind it is running.
 *
 * <h2>⚠️ What is still true of both</h2>
 *
 * <ul>
 *   <li><b>Reaching the end of {@link #onActivate} does not end the ability.</b> Unreal's contract,
 *       and the reason is waiting: an ability that ended when its body returned could not wait for a
 *       montage, and waiting is what most abilities do. Call {@link AbilityActivation#end} — or
 *       park a timer and end later.</li>
 *   <li><b>Activating does not commit.</b> The gates were <i>checked</i> before you were called;
 *       they are <i>paid</i> by {@code run.commitAbility()}, which is what lets an
 *       ability begin, look around and decide not to happen without charging for it.</li>
 *   <li><b>How many objects there are is the ability's instancing policy</b>, as in Unreal — the registry takes
 *       a factory and calls it as the policy says. {@code InstancedPerExecution} (Unreal's default): once per
 *       activation, so per-cast state in fields is the cast's own, and several casts may run at once.
 *       {@code InstancedPerActor}: once per grant, as it is granted, so fields are kept from one activation to the
 *       next and one runs at a time. The hooks asked before any cast exists — {@link #onGiveAbility},
 *       {@link #onRemoveAbility}, {@link #shouldRespondToEvent} — are asked of that one object, or for a Per
 *       Execution ability of one made for the grant, where Unreal asks its class default object.</li>
 * </ul>
 */
public interface GameplayAbility {

    /**
     * It was given to a body — Unreal's {@code OnGiveAbility} ({@code GameplayAbility.cpp:2009-2018}), told on the
     * server as it grants it and on the owner's client as it hears of the grant. Unreal's own calls
     * {@link #onAvatarSet}, as this one does: an override that does not call it skips that too.
     *
     * @param instance the object a Per Actor grant keeps, or the one made for a Per Execution grant to be asked
     *                 things on — not a run: nothing is running yet
     */
    default void onGiveAbility(AbilityActivation instance) {
        onAvatarSet(instance);
    }

    /**
     * It was taken away — Unreal's {@code OnRemoveAbility} ({@code AbilitySystemComponent_Abilities.cpp:675-680}),
     * after every run of it has been ended.
     */
    default void onRemoveAbility(AbilityActivation instance) {
    }

    /**
     * The body it acts through was set — Unreal's {@code OnAvatarSet}. The ability system is on the body here and
     * never changes it, so this is told once, from {@link #onGiveAbility}: what Unreal says suits a passive that
     * starts itself the moment it is given.
     */
    default void onAvatarSet(AbilityActivation instance) {
    }

    /**
     * The ability begins. Unreal's {@code ActivateAbility}.
     *
     * @param run this cast — the same object the graph's nodes act on
     */
    void onActivate(AbilityActivation run);

    /**
     * Whether an event that names this ability's trigger should start it — Unreal's
     * {@code ShouldAbilityRespondToEvent} ({@code GameplayAbility.cpp:578}): asked with the event before it starts.
     * Every event, unless overridden.
     *
     * <p>⚠️ Asked before any cast begins — answer, do not act: nothing here should commit, wait or end anything.
     * Asked first of the questions, as Unreal asks it, before the ability's tag requirements, its cost and its
     * cooldown ({@code AbilitySystemComponent_Abilities.cpp:1799-1810}).
     *
     * @param run     the object a Per Actor grant keeps (which may be running), or the one made for a Per Execution
     *                grant to be asked things on — Unreal's {@code AbilitySource}
     * @param payload the event
     */
    default boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
        return true;
    }

    /**
     * <b>The ability's own say in whether it may start</b> — Unreal's {@code K2_CanActivateAbility}
     * ({@code GameplayAbility.h:543-545}), and what a C++ override of {@code CanActivateAbility} that asks
     * {@code Super} first adds: asked <b>only once every built-in gate passed</b> — its cooldown, its cost, its tags, its
     * input — and last ({@code GameplayAbility.cpp:549-573}). Saying no refuses the start, and whoever hears refusals
     * ({@link AbilitySystemComponent#onAbilityFailed}) is given
     * {@link com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings#activateFailCanActivateAbilityTag} and what
     * this put in {@code relevantTags}. Yes, unless overridden.
     *
     * <p>⚠️ Asked before any cast begins — answer, do not act — of the object a Per Actor grant keeps (which may be
     * running) or the one a Per Execution grant keeps for questions: Unreal's {@code AbilitySource}. Asked also by the
     * attribute debugger, as Unreal's {@code showdebug abilitysystem} asks it. What it throws refuses the start, said once.
     *
     * @param source       the instance that answers for the grant
     * @param relevantTags put here what made it say no — a fresh container, Unreal's {@code K2FailTags}
     */
    default boolean canActivateAbility(AbilityActivation source, GameplayTagContainer relevantTags) {
        return true;
    }

    /**
     * <b>Whether its tags let it start</b> — Unreal's {@code DoesAbilitySatisfyTagRequirements}
     * ({@code GameplayAbility.cpp:349-443}), a C++ virtual: what the gates and Try Activate Abilities By Tag ask. Built
     * in: blocked first, then missing, every check made — {@link AbilitySystemComponent#doesAbilitySatisfyTagRequirements}.
     * An override that adds rules of its own calls {@code GameplayAbility.super.doesAbilitySatisfyTagRequirements}, as a
     * C++ one calls {@code Super}.
     *
     * @param sourceTags           what an event's instigator held, or null when no event started it
     * @param targetTags           the same of its target
     * @param optionalRelevantTags given what failed, when not null
     */
    default boolean doesAbilitySatisfyTagRequirements(AbilityActivation source, @Nullable GameplayTagContainer sourceTags,
                                                      @Nullable GameplayTagContainer targetTags,
                                                      @Nullable GameplayTagContainer optionalRelevantTags) {
        return source.system().doesAbilitySatisfyTagRequirements(source.spec(), sourceTags, targetTags,
                optionalRelevantTags);
    }

    // ---- its cost and its cooldown: Unreal's C++ virtuals, which a Blueprint cannot override (GameplayAbility.h:350-366) ----
    //
    // Asked of the instance that answers for the grant by the start's gates, and of the run by its commits. Each default is
    // the built-in one; an override calls GameplayAbility.super.x(...) where a C++ one calls Super::X.

    /**
     * Whether it is off cooldown — Unreal's {@code CheckCooldown} ({@code GameplayAbility.cpp:1064-1104}). Built in:
     * while the body holds none of its {@link #getCooldownTags}.
     *
     * @param optionalRelevantTags given why it is not, when not null
     */
    default boolean checkCooldown(AbilityActivation instance, @Nullable GameplayTagContainer optionalRelevantTags) {
        return instance.system().checkCooldownTags(instance.getCooldownTags(), instance.getCooldownGameplayEffect(),
                optionalRelevantTags);
    }

    /** Starts its cooldown — Unreal's {@code ApplyCooldown} ({@code :1106-1113}). Built in: its {@link #getCooldownGameplayEffect}. */
    default void applyCooldown(AbilityActivation run) {
        run.system().applyCooldownEffect(run, run.getCooldownGameplayEffect());
    }

    /**
     * Whether the body could pay — Unreal's {@code CheckCost} ({@code :1115-1136}). Built in: its
     * {@link #getCostGameplayEffect} and its Additional Costs.
     *
     * @param optionalRelevantTags given why it could not, when not null
     */
    default boolean checkCost(AbilityActivation instance, @Nullable GameplayTagContainer optionalRelevantTags) {
        return instance.system().checkCostEffects(instance.spec(), instance.getCostGameplayEffect(), optionalRelevantTags);
    }

    /** Spends its cost — Unreal's {@code ApplyCost} ({@code :1138-1145}). Built in: its cost effect, then the extras. */
    default void applyCost(AbilityActivation run) {
        run.system().applyCostEffects(run, run.getCostGameplayEffect());
    }

    /**
     * The tags it is cooling down by — Unreal's {@code GetCooldownTags} ({@code :1216-1220}): what checking, and how long
     * is left, look for. Built in: what its cooldown effect grants; null with none.
     */
    @Nullable
    default GameplayTagContainer getCooldownTags(AbilityActivation instance) {
        return AbilitySystemComponent.cooldownTagsOf(instance.getCooldownGameplayEffect());
    }

    /** Its cooldown effect — Unreal's {@code GetCooldownGameplayEffect} ({@code :1040-1050}). Built in: the one it names. */
    @Nullable
    default EffectDef getCooldownGameplayEffect(AbilityActivation instance) {
        return instance.system().cooldownGameplayEffectOf(instance.spec());
    }

    /** Its cost effect — Unreal's {@code GetCostGameplayEffect} ({@code :1052-1062}). Built in: the one it names. */
    @Nullable
    default EffectDef getCostGameplayEffect(AbilityActivation instance) {
        return instance.system().costGameplayEffectOf(instance.spec());
    }

    /**
     * It finished, however it finished — once it had begun: a run whose {@link #onActivate} threw, or that was given up
     * on while it was being set up, is let go of without it ({@code AbilityActivation.abandon}). Unreal's
     * {@code OnEndAbility}.
     *
     * <p>⚠️ <b>One method with a flag, not two.</b> Almost everything an ability has to undo — a tag
     * it took, a camera it moved — has to be undone both ways, and two entry points make "undo it
     * whatever happened" the thing an author has to remember to write twice. The half they forget is
     * always the interrupted one.
     *
     * @param cancelled whether it was cancelled — interrupted, cancelled by another ability or an effect, by its own
     *                  cancel — rather than ended; taken away while it ran is ended, as in Unreal, not cancelled, and
     *                  one that something hearing its cancel ended first is told what that end said
     */
    default void onEnd(AbilityActivation run, boolean cancelled) {
    }

    /**
     * The whole commit went through — Unreal's {@code K2_CommitExecute}, called by {@code CommitAbility}
     * after the cooldown and the cost were applied ({@code GameplayAbility.cpp:600–603}). ⚠️ Not by
     * {@code Commit Ability Cost} or {@code Commit Ability Cooldown} alone, as in Unreal.
     */
    default void onCommitExecute(AbilityActivation run) {
    }

    /**
     * <b>Fills in a spec this ability made, before anything is done with it</b> — Unreal's {@code BP_EditSpecValues}
     * ({@code GameplayAbility.h:623-625}), called at the end of {@code MakeOutgoingGameplayEffectSpec}
     * ({@code GameplayAbility.cpp:1376}): for every effect it makes — Make Outgoing Gameplay Effect Spec, Apply Gameplay
     * Effect To Owner and To Target, its cost and its cooldown — but not one a caller made elsewhere and handed it. A
     * set-by-caller number, a dynamic tag; not its stacks, which those applying it set after, as Unreal's do
     * ({@code :2047}, {@code :2112}).
     *
     * <p>⚠️ Unreal's is {@code const}: change the spec, not the ability — and nothing that waits. A spec made in here is
     * not edited again ({@link AbilityActivation#makeOutgoingGameplayEffectSpec}). What it throws is said once, and the
     * spec goes on as it was left.
     *
     * @param run  the run making it
     * @param spec the spec, its context this ability's
     */
    default void editSpecValues(AbilityActivation run, com.lowdragmc.entitystudio.core.effects.EffectSpec spec) {
    }

    /**
     * <b>What a spec this ability makes carries from it</b> — Unreal's {@code ApplyAbilityTagsToGameplayEffectSpec}
     * ({@code GameplayAbility.h:212-213}, a C++ virtual "likely to be overridden per project"; {@code GameplayAbility.cpp:1381-1403}),
     * asked before {@link #editSpecValues} for every spec the ability makes. Built in
     * ({@link AbilityActivation#applyAbilityTagsToSpec}): its asset tags, its grant's dynamic source tags and source
     * object's tags as the spec's source tags, and the grant's set-by-caller numbers it has not got. An override that adds
     * to that calls {@code GameplayAbility.super.applyAbilityTagsToGameplayEffectSpec}, as a C++ one calls {@code Super}.
     * ⚠️ The grant's set-by-caller numbers replace the spec's tag numbers right after, as Unreal's do
     * ({@code :1372-1375}): put set-by-caller numbers in {@link #editSpecValues}.
     *
     * @param run   the run making it
     * @param spec  the spec
     * @param grant the run's grant, or null when it has gone
     */
    default void applyAbilityTagsToGameplayEffectSpec(AbilityActivation run,
                                                      com.lowdragmc.entitystudio.core.effects.EffectSpec spec,
                                                      @Nullable com.lowdragmc.entitystudio.core.ability.AbilitySpec grant) {
        run.applyAbilityTagsToSpec(spec, grant);
    }

    /**
     * A task of this run began waiting on the player's confirm or cancel ({@code Wait Confirm Cancel}) —
     * Unreal's {@code OnWaitingForConfirmInputBegin}, the moment a HUD shows "click to confirm".
     */
    default void onWaitingForConfirmInputBegin(AbilityActivation run) {
    }

    /** It stopped waiting — Unreal's {@code OnWaitingForConfirmInputEnd}. */
    default void onWaitingForConfirmInputEnd(AbilityActivation run) {
    }

    /**
     * The input this grant answers to was pressed while it runs — Unreal's {@code InputPressed}
     * ({@code GameplayAbility.h:372-376}). Always on the owner's client; on the server only when the ability
     * replicates its input directly ({@link com.lowdragmc.entitystudio.core.ability.AbilityNetSettings#replicateInputDirectly}).
     * A graph ability waits for it with {@code Wait Input Press} instead, as a Blueprint does.
     */
    default void onInputPressed(AbilityActivation run) {
    }

    /** And released — Unreal's {@code InputReleased}. */
    default void onInputReleased(AbilityActivation run) {
    }

    /**
     * A custom script event called on this run by name — {@code run.callCustomScriptEvent(name, args)}, a
     * {@code Call Custom Script Event} or a timer set by event — which a graph ability answers with its
     * {@code Custom Script Event} entry of that name. The arguments are by parameter name.
     *
     * <p>⚠️ A Java ability that parks a timer with {@code run.timers()}, or listens to an event with
     * {@code ESEvent.listen}, gets its callback directly and does not need this.
     *
     * @return whether it was handled, so that "nobody listened" can be told from "it did nothing"
     */
    default boolean onCustomScriptEvent(AbilityActivation run, String name, java.util.Map<String, Object> args) {
        return false;
    }
}
