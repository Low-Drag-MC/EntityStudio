package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.runtime.script.ScriptTask;

/**
 * Something an activation is waiting on — Unreal's {@code UAbilityTask} (doc 33 §26).
 *
 * <p>Held by the activation ({@link AbilityActivation#beginTask}) until it ends itself
 * ({@link AbilityActivation#endTask}) or the ability ends — as many as were started, as Unreal's
 * {@code ActiveTasks}.
 *
 * @see AbilityActivation#beginTask
 */
@FunctionalInterface
public interface AbilityTask extends ScriptTask {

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
