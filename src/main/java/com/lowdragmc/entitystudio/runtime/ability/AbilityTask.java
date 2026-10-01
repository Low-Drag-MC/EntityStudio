package com.lowdragmc.entitystudio.runtime.ability;

/**
 * <b>Something an activation is waiting on</b> — Unreal's {@code UAbilityTask} (doc 33 §26).
 *
 * <p>⚠️⚠️ <b>Timers were already handled and subscriptions were not.</b> {@link AbilityActivation}
 * has always cleared the timers set under it ({@code ESTimers.clearAll}), which is why a
 * {@code Delay} inside an ability already behaves like Unreal's {@code WaitDelay}. Nothing did the
 * same for a listener, so every task that waits on an event rather than on the clock needed this
 * before it could be written at all.
 *
 * <p>Held by the activation ({@link AbilityActivation#beginTask}) until it ends itself
 * ({@link AbilityActivation#endTask}) or the ability ends — as many as were started, as Unreal's
 * {@code ActiveTasks}.
 *
 * @see AbilityActivation#beginTask
 */
@FunctionalInterface
public interface AbilityTask extends com.lowdragmc.entitystudio.runtime.script.ScriptTask {

    /**
     * Give back whatever was taken on — remove the listener, clear the timer, stop the montage.
     *
     * <p>⚠️ Must be safe to call twice: the activation cancels every task it holds when the ability
     * ends, and a task that ended itself a moment earlier is still in nobody's way.
     */
    @Override
    void cancel();

    /**
     * Starts the wait, once the task is registered with its activation — Unreal's {@code Activate} after
     * {@code ReadyForActivation}. ⚠️ After, not before: a wait that is answered at once (a confirm that
     * already arrived) ends itself from in here, and a task not yet registered would be ended before it was
     * added and then added as if still waiting. A task that did its subscribing when it was made has
     * nothing to do here.
     */
    @Override
    default void activate() {
    }

    /**
     * The name the ability finds it by — Unreal's {@code InstanceName}, which a factory such as
     * {@code WaitTargetData} takes ({@link AbilityActivation#confirmTaskByInstanceName}). Empty for none.
     */
    default String instanceName() {
        return "";
    }

    /**
     * The ability confirmed it by name — Unreal's {@code ExternalConfirm}: what that means is the task's, and by
     * default nothing; ending it, when asked, is the activation's.
     */
    default void externalConfirm() {
    }

    /**
     * The ability cancelled it by name — Unreal's {@code ExternalCancel}, before the activation ends it: by default
     * nothing more.
     */
    default void externalCancel() {
    }

    /**
     * Whether this task is waiting on something the player's client has to send — Unreal's
     * {@code IsWaitingOnRemotePlayerdata} (the {@code WaitingOnUser} bit). An ability whose client run
     * ends while one of its tasks says so is cancelled, because nothing is coming
     * ({@link AbilityActivation#setRemoteInstanceHasEnded}).
     */
    default boolean isWaitingOnRemotePlayerData() {
        return false;
    }
}
