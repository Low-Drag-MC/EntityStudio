package com.lowdragmc.entitystudio.runtime.ability;

/**
 * <b>Something an activation is waiting on</b> — Unreal's {@code UAbilityTask} (doc 33 §26).
 *
 * <p>A task is the shape every "wait" in an ability has: it is started by a node, it keeps a
 * subscription alive while the ability runs, it resumes the node when the thing it waits for
 * happens, and it has to be able to give the subscription back. The last of those is the whole
 * reason this interface exists rather than the node simply registering a listener — a cancelled
 * cast must not deliver its payoff a second later, and a listener nobody removed is a body that
 * goes on hearing about attributes for the rest of its life.
 *
 * <p>⚠️⚠️ <b>Timers were already handled and subscriptions were not.</b> {@link AbilityActivation}
 * has always cleared the timers set under it ({@code ESTimers.clearAll}), which is why a
 * {@code Delay} inside an ability already behaves like Unreal's {@code WaitDelay}. Nothing did the
 * same for a listener, so every task that waits on an event rather than on the clock needed this
 * before it could be written at all.
 *
 * <p>⚠️ Registered against the <b>node</b> that started it ({@link AbilityActivation#beginTask}):
 * one node waits on one thing at a time, and starting a second wait on a node that is already
 * waiting cancels the first rather than leaking it. That is the same rule
 * {@code LatentHost.rememberLatent} applies to timers.
 *
 * @see AbilityActivation#beginTask
 */
@FunctionalInterface
public interface AbilityTask {

    /**
     * Give back whatever was taken on — remove the listener, clear the timer, stop the montage.
     *
     * <p>⚠️ Must be safe to call twice: the activation cancels every task it holds when the ability
     * ends, and a task that ended itself a moment earlier is still in nobody's way.
     */
    void cancel();
}
