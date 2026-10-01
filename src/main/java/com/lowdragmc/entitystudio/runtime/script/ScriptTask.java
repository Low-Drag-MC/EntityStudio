package com.lowdragmc.entitystudio.runtime.script;

/**
 * <b>Something a run waits on</b> — Unreal's {@code UGameplayTask} / {@code UBlueprintAsyncActionBase}: made by a
 * script function, handed to the run's {@link ScriptTaskHost}, activated, and given back when the run lets go. What a
 * function returning one with {@code @ScriptDelegate}s is placed as: a latent node with an output per delegate.
 *
 * <p>An ability's tasks are {@code AbilityTask}s, which this is the general half of.
 */
public interface ScriptTask {

    /**
     * Starts the wait, once the task is registered with its host — Unreal's {@code Activate} after
     * {@code ReadyForActivation}. After, not before: a wait answered at once ends itself from in here, and a task not
     * yet registered would be ended before it was added and then added as if still waiting.
     */
    default void activate() {
    }

    /**
     * Gives back whatever was taken on — the listener, the timer. ⚠️ Safe to call twice: the host cancels every task it
     * holds when the run ends, and a task that ended itself a moment earlier is still in nobody's way.
     */
    void cancel();

    /**
     * The name its host finds it by — Unreal's {@code UGameplayTask::InstanceName}, which a factory such as
     * {@code WaitTargetData} takes ({@code Confirm Task By Instance Name}). Empty for none.
     */
    default String instanceName() {
        return "";
    }

    /**
     * Confirmed from outside, by name — Unreal's {@code ExternalConfirm}: what that means is the task's, and by default
     * nothing; ending it, when asked, is the host's.
     */
    default void externalConfirm() {
    }

    /** Cancelled from outside, by name — Unreal's {@code ExternalCancel}, before its host ends it: by default nothing. */
    default void externalCancel() {
    }
}
