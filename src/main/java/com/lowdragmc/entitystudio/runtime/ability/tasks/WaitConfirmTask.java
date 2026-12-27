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
 * Waits for the server to confirm this run — Unreal's {@code UAbilityTask_WaitConfirm}: on a client still predicting,
 * until the server says yes ({@code ClientActivateAbilitySucceed}); anywhere else — the server's own run, one already
 * confirmed — at once.
 *
 * <p>A refusal never reaches it: a rejected run is ended, and its tasks with it.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitConfirmTask implements AbilityTask {

    /** The server confirmed the run — at once where it was not predicting. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onConfirm = new MulticastDelegate<>();

    private final AbilityActivation run;

    @Nullable
    private Subscription unbind;

    private boolean done;

    private WaitConfirmTask(AbilityActivation run) {
        this.run = run;
    }

    /**
     * Waits until the server confirms this run. At once where the run is not a prediction waiting on one.
     *
     * @param owningAbility the ability it waits in
     * @return the task
     */
    @ScriptCallable
    public static WaitConfirmTask waitConfirm(@ScriptPin(hidden = true) AbilityActivation owningAbility) {
        return new WaitConfirmTask(owningAbility);
    }

    @Override
    public void activate() {
        if (run.mode() == AbilityActivation.ActivationMode.PREDICTING) {
            unbind = run.onConfirm(this::confirmed);
            if (run.hasPlayerLeft()) {
                run.notifyTaskWaitingOnPlayerData();
            }
        } else {
            confirmed();
        }
    }

    private void confirmed() {
        if (!done) {
            done = true;
            if (run.shouldBroadcastTaskDelegates()) {
                onConfirm.broadcast(null);
            }
            run.endTask(this); // as Unreal's, so it is not told again
        }
    }

    @Override
    public void cancel() {
        if (unbind != null) {
            unbind.close();
            unbind = null;
        }
    }

    /** The server answers the client of whoever steers the body. */
    @Override
    public boolean isWaitingOnPlayer() {
        return unbind != null;
    }
}
