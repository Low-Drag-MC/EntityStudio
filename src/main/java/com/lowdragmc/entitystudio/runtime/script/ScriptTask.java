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
     * Gives back whatever was taken on — the listener, the timer. The host calls it once, for a task it still holds — as
     * the task ends itself ({@link ScriptTaskHost#endTask}), or as the run lets go of what it holds — as Unreal's
     * {@code EndTask} does nothing to a task already finished ({@code GameplayTask.cpp:171}); or straight away when it
     * refuses to begin one. ⚠️ Best safe to call twice all the same: the task's own code may come back to it.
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
     * What a debugger says of it while it runs — Unreal's {@code UGameplayTask::GetDebugString}: what it is and the name
     * it goes by ({@code GameplayTask.cpp:223-226}); a task with more to say — how long a delay has left — says it.
     */
    default String debugString() {
        String what = getClass().getSimpleName();
        // an anonymous class has no name and a lambda a made-up one: what it is is all there is to say
        if (what.isEmpty() || what.contains("$$Lambda")) {
            what = "Task";
        } else if (what.endsWith("Task") && what.length() > 4) {
            what = what.substring(0, what.length() - 4);
        }
        String name = instanceName();
        return name == null || name.isEmpty() ? what : what + " (" + name + ")";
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

    /**
     * Whether its host ticks it — Unreal's {@code bTickingTask} ({@code GameplayTask.h:343-344}): asked each tick of a
     * task the host still holds.
     */
    default boolean isTickingTask() {
        return false;
    }

    /**
     * One tick of a ticking task — Unreal's {@code TickTask} ({@code GameplayTask.h:170-171}): from its host's tick, as
     * Unreal's tasks component ticks its ticking tasks ({@code GameplayTasksComponent.cpp:258-307}), on whichever side
     * the task runs — never from {@link #activate}.
     */
    default void tickTask(float deltaSeconds) {
    }
}
