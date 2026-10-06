package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Waits until the body moves fast enough along a direction</b> — Unreal's {@code UAbilityTask_WaitVelocityChange}
 * ({@code AbilityTask_WaitVelocityChange.cpp:9-53}): a ticking task that, each tick, takes the body's velocity along the
 * direction — the mover's, in blocks per second — and once that is <b>more</b> than the minimum tells
 * {@code On Velocity Change} and ends. A direction of nothing reads 0 along it, so is met only by a minimum below
 * zero, as Unreal's. With no mover it ends on its first tick, saying so, without telling anyone.
 *
 * <p>⚠️ Unreal's pin is spelt {@code OnVelocityChage}; this one is not. Nor does it wait on the body
 * ({@code SetWaitingOnAvatar}, {@code :52}), which cancels an ability whose avatar is gone: a run here ends with its
 * body (doc 33 §37.2).
 */
@ScriptClass(category = "es_ability_task")
public final class WaitVelocityChangeTask implements AbilityTask {

    /** The body's velocity along the direction went over the minimum. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onVelocityChange = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final Vector3f direction;
    private final float minimumMagnitude;
    @Nullable
    private MovementComponent mover;

    private WaitVelocityChangeTask(AbilityActivation run, @Nullable Vector3f direction, float minimumMagnitude) {
        this.run = run;
        // Unreal's GetSafeNormal: nothing for a direction too short to have one
        Vector3f along = direction == null ? new Vector3f() : new Vector3f(direction);
        this.direction = along.lengthSquared() < 1.0e-8f ? new Vector3f() : along.normalize();
        this.minimumMagnitude = minimumMagnitude;
    }

    /**
     * Waits until the body moves fast enough along a direction — Unreal's {@code CreateWaitVelocityChange}.
     *
     * @param owningAbility    the ability it waits in
     * @param direction        the direction, any length
     * @param minimumMagnitude how fast along it, in blocks per second, it has to be going — more than this
     * @return the task
     */
    @ScriptCallable(displayName = "Wait Velocity Change")
    public static WaitVelocityChangeTask createWaitVelocityChange(@ScriptPin(hidden = true) AbilityActivation owningAbility,
                                                                  Vector3f direction, float minimumMagnitude) {
        return new WaitVelocityChangeTask(owningAbility, direction, minimumMagnitude);
    }

    @Override
    public void activate() {
        mover = run.getActorInfo().movementComponent();
    }

    @Override
    public boolean isTickingTask() {
        return true;
    }

    /** Unreal's {@code TickTask} ({@code :15-35}). */
    @Override
    public void tickTask(float deltaSeconds) {
        if (mover == null) {
            WarnOnce.warn("ability-task-velocity-no-mover", "[es] Wait Velocity Change ticked on a body with no mover; "
                    + "it has ended without telling anyone");
            run.endTask(this);
            return;
        }
        if (direction.dot(mover.getVelocity()) > minimumMagnitude) {
            if (run.shouldBroadcastTaskDelegates()) {
                onVelocityChange.broadcast(null);
            }
            run.endTask(this);
        }
    }

    @Override
    public void cancel() {
        mover = null;
    }
}
