package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.ScopedPredictionWindow;
import java.util.ArrayList;
import java.util.List;

/**
 * Waits for the player to cancel — Unreal's {@code UAbilityTask_WaitCancel}: {@link WaitConfirmCancelTask}'s cancel
 * half alone, and like Unreal's without the "waiting for confirm input" notice.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitCancelTask implements AbilityTask {

    /** The player cancelled. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onCancel = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final List<Subscription> unbind = new ArrayList<>(1);
    private boolean waitingOnPlayer;
    private boolean done;

    private WaitCancelTask(AbilityActivation run) {
        this.run = run;
    }

    /**
     * Waits for the player to cancel: {@code Input Cancel} on the copy the player steers, what that copy tells the
     * server on the server's.
     *
     * @param owningAbility the ability it waits in
     * @return the task
     */
    @ScriptCallable
    public static WaitCancelTask waitCancel(@ScriptPin(hidden = true) AbilityActivation owningAbility) {
        return new WaitCancelTask(owningAbility);
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = run.system();
        if (run.hearsPlayerHere()) {
            unbind.add(system.addGenericLocalCancelCallback(this::onLocalCancel));
            return;
        }
        var registration = system.callOrAddReplicatedDelegate(
                GenericReplicatedEvent.GENERIC_CANCEL,
                run.spec().handle(),
                run.activationKey(),
                this::onCancelCallback);
        if (!registration.calledNow()) {
            unbind.add(registration.remove());
            waitingOnPlayer = true;
            run.notifyTaskWaitingOnPlayerData();
        }
    }

    private void onCancelCallback() {
        if (done) {
            return;
        }
        done = true;
        run.system()
                .consumeGenericReplicatedEvent(
                        GenericReplicatedEvent.GENERIC_CANCEL, run.spec().handle(), run.activationKey());
        if (run.shouldBroadcastTaskDelegates()) {
            onCancel.broadcast(null);
        }
        run.endTask(this);
    }

    private void onLocalCancel() {
        AbilitySystemComponent system = run.system();
        boolean predicting = run.isPredictingClient();
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(system, predicting)) {
            if (predicting) {
                system.sendServerSetReplicatedEvent(
                        GenericReplicatedEvent.GENERIC_CANCEL,
                        run.spec().handle(),
                        run.activationKey(),
                        system.scopedPredictionKey());
            }
            onCancelCallback();
        }
    }

    @Override
    public void cancel() {
        unbind.forEach(Subscription::close);
        unbind.clear();
        waitingOnPlayer = false;
    }

    @Override
    public boolean isWaitingOnRemotePlayerData() {
        return waitingOnPlayer;
    }

    @Override
    public boolean isWaitingOnPlayer() {
        return !unbind.isEmpty();
    }
}
