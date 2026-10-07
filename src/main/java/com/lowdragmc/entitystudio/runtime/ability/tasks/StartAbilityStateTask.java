package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A named state of the ability, ended or interrupted</b> — Unreal's {@code UAbilityTask_StartAbilityState}
 * ({@code AbilityTask_StartAbilityState.cpp:9-97}): an ability "charging" or "aiming" until {@code End Ability State}
 * ends it, by its name or every state at once, or a cancel cuts it short. As the task goes it says which: {@code On State
 * Interrupted} when the ability was cancelled or the task cancelled by name, else {@code On State Ended} when the state
 * was ended or the ability ends — <b>said as the ability ends too</b>, its chain still run though the ability is no longer
 * active, as Unreal's asks whether its ability is still there rather than whether it is active ({@code :46-74}).
 *
 * <p>Started with {@code End Current State}, it first ends every state the ability is in. Its name is its instance name.
 *
 * <p>⚠️ Unreal's own gap, kept: ended or confirmed by name ({@code EndTaskByInstanceName},
 * {@code ConfirmTaskByInstanceName}), the task goes saying neither, though its header promises one of the two
 * ({@code AbilityTask_StartAbilityState.h:18}).
 */
@ScriptClass(category = "es_ability_task")
public final class StartAbilityStateTask implements AbilityTask {

    /** The state was ended, or the ability ended while in it. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onStateEnded = new MulticastDelegate<>();

    /** The ability was cancelled while in the state, or the task cancelled by name. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onStateInterrupted = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final String stateName;
    private final boolean endCurrentState;
    @Nullable
    private Subscription endedListener;
    @Nullable
    private Subscription cancelledListener;
    private boolean wasEnded;
    private boolean wasInterrupted;
    private boolean gone;

    private StartAbilityStateTask(AbilityActivation run, @Nullable String stateName, boolean endCurrentState) {
        this.run = run;
        this.stateName = stateName == null ? "" : stateName;
        this.endCurrentState = endCurrentState;
    }

    /**
     * Puts the ability in a named state until it is ended or interrupted — Unreal's {@code StartAbilityState}.
     *
     * @param owningAbility   the ability it waits in
     * @param stateName       the state's name, which is also the task's
     * @param endCurrentState end every state the ability is in first
     * @return the task
     */
    @ScriptCallable
    public static StartAbilityStateTask startAbilityState(@ScriptPin(hidden = true) AbilityActivation owningAbility,
                                                          String stateName,
                                                          @ScriptPin(defaultValue = "true") boolean endCurrentState) {
        return new StartAbilityStateTask(owningAbility, stateName, endCurrentState);
    }

    @Override
    public String instanceName() {
        return stateName;
    }

    /** Unreal's: the state's name ({@code AbilityTask_StartAbilityState.cpp:99-102}). */
    @Override
    public String debugString() {
        return stateName + " (AbilityState)";
    }

    /** Unreal's {@code Activate} ({@code :32-44}): the other states ended first, then this one listens. */
    @Override
    public void activate() {
        if (endCurrentState) {
            run.onGameplayAbilityStateEnded.broadcast("");
            if (!run.hasTask(this)) {
                return;
            }
        }
        endedListener = run.onGameplayAbilityStateEnded.add(this::stateEnded);
        cancelledListener = run.onGameplayAbilityCancelled.add(cancel -> wasInterrupted = true);
    }

    /**
     * Unreal's {@code OnEndState} ({@code :76-85}): every state, or this one by name — an {@code FName}, whose case does
     * not count, as a task's instance name's does not here either.
     */
    private void stateEnded(String name) {
        if (name.isEmpty() || name.equalsIgnoreCase(stateName)) {
            wasEnded = true;
            run.endTask(this);
        }
    }

    /** Unreal's {@code ExternalCancel} ({@code :92-97}): interrupted; the ability then ends the task. */
    @Override
    public void externalCancel() {
        wasInterrupted = true;
    }

    /**
     * Unreal's {@code OnDestroy} ({@code :46-74}): says which, once — interrupted, else ended when the state was or the
     * ability is ending.
     */
    @Override
    public void cancel() {
        if (gone) {
            return;
        }
        gone = true;
        if (endedListener != null) {
            endedListener.close();
            endedListener = null;
        }
        if (cancelledListener != null) {
            cancelledListener.close();
            cancelledListener = null;
        }
        if (wasInterrupted) {
            onStateInterrupted.broadcast(null);
        } else if (wasEnded || !run.isRunnable()) {
            onStateEnded.broadcast(null);
        }
    }
}
