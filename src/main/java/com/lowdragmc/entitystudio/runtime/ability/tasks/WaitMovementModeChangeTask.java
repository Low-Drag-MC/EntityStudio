package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits until the body's movement mode changes — to one mode, or to any</b> — Unreal's
 * {@code UAbilityTask_WaitMovementModeChange} ({@code AbilityTask_WaitMovementModeChange.cpp:9-61}): the first change
 * into the mode asked for, or any change when none is asked for, tells {@code On Change} with the mode it changed to,
 * and the task ends. The mode the body is in as it starts is not looked at. With no mover it waits for nothing, as
 * Unreal's does on an avatar that is no character.
 *
 * <p>⚠️ Heard where the mover hears it — Mover's {@code OnMovementModeChanged} ({@code MovementModeStateMachine.cpp:841-891})
 * — not a character's: inside the simulation, so again on a client's replay of a tick, for a mode entered again from
 * itself, and for the mode a rollback puts back. A wait for {@code falling} started mid-fall hears a fall entered
 * again. It does not wait on the body ({@code SetWaitingOnAvatar}, {@code :31}): a run here ends with its body (doc 33
 * §37.2).
 */
@ScriptClass(category = "es_ability_task")
public final class WaitMovementModeChangeTask implements AbilityTask {

    /**
     * What {@link #onChange} hands over — Unreal's {@code FMovementModeChangedDelegate} parameter.
     *
     * @param newMovementMode the mode it changed to
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record ModeChange(@ScriptProperty String newMovementMode) {
    }

    /** The movement mode changed — to the one asked for, or to any when none was. */
    @ScriptDelegate
    public final MulticastDelegate<ModeChange> onChange = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final String requiredMode;
    @Nullable
    private MovementComponent mover;
    @Nullable
    private MovementComponent.MovementModeChangedListener listener;

    private WaitMovementModeChangeTask(AbilityActivation run, @Nullable String requiredMode) {
        this.run = run;
        this.requiredMode = requiredMode == null ? "" : requiredMode;
    }

    /**
     * Waits until the body's movement mode changes — Unreal's {@code CreateWaitMovementModeChange}.
     *
     * @param owningAbility the ability it waits in
     * @param newMode       the mode to wait for; none for any change
     * @return the task
     */
    @ScriptCallable(displayName = "Wait Movement Mode Change")
    public static WaitMovementModeChangeTask createWaitMovementModeChange(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            @ScriptPin(kind = "movement_mode") String newMode) {
        return new WaitMovementModeChangeTask(owningAbility, newMode);
    }

    @Override
    public void activate() {
        MovementComponent found = run.getActorInfo().movementComponent();
        if (found != null) {
            listener = (changedOn, previous, next) -> changed(next);
            mover = found;
            found.addMovementModeChangedListener(listener);
        }
    }

    /** Unreal's {@code OnMovementModeChange} ({@code :34-51}). */
    private void changed(String next) {
        if (requiredMode.isEmpty() || requiredMode.equals(next)) {
            if (run.shouldBroadcastTaskDelegates()) {
                onChange.broadcast(new ModeChange(next));
            }
            run.endTask(this);
        }
    }

    @Override
    public void cancel() {
        if (mover != null && listener != null) {
            mover.removeMovementModeChangedListener(listener);
        }
        mover = null;
        listener = null;
    }
}
