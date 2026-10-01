package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;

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
 * {@code activation.system().commitAbility(...)}, {@code End Ability} is {@code activation.end(false)},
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
 *       they are <i>paid</i> by {@code system().commitAbility(handle)}, which is what lets an
 *       ability begin, look around and decide not to happen without charging for it.</li>
 *   <li><b>One instance per activation</b>, like Unreal's {@code InstancedPerActor} default — the
 *       registry takes a factory, so an ability may keep per-cast state in fields without two casts
 *       treading on each other.</li>
 * </ul>
 */
public interface GameplayAbility {

    /**
     * The ability begins. Unreal's {@code ActivateAbility}.
     *
     * @param run this cast — the same object the graph's nodes act on
     */
    void onActivate(AbilityActivation run);

    /**
     * Whether an event that names this ability's trigger should start it — Unreal's
     * {@code ShouldAbilityRespondToEvent} ({@code GameplayAbility.cpp:578}): asked with the event before it starts,
     * after its tag requirements, its cost and its cooldown were found met. Every event, unless overridden.
     *
     * <p>⚠️ Asked of a cast that has not begun — answer, do not act: nothing here should commit, wait or end it.
     *
     * @param run     the cast the event would start, not yet running
     * @param payload the event
     */
    default boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
        return true;
    }

    /**
     * It finished, however it finished. Unreal's {@code OnEndAbility}.
     *
     * <p>⚠️ <b>One method with a flag, not two.</b> Almost everything an ability has to undo — a tag
     * it took, a camera it moved — has to be undone both ways, and two entry points make "undo it
     * whatever happened" the thing an author has to remember to write twice. The half they forget is
     * always the interrupted one.
     *
     * @param cancelled whether something took it away rather than it finishing of its own accord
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
