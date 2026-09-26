package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.ScopedPredictionWindow;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Waits for the player to cancel</b> — Unreal's {@code UAbilityTask_WaitCancel}
 * ({@code AbilityTask_WaitCancel.cpp}): {@link WaitConfirmCancelTask}'s cancel half alone, and like
 * Unreal's without the "waiting for confirm input" notice.
 */
public final class WaitCancelTask implements AbilityTask {

    private final AbilityActivation run;
    private final Runnable onCancel;
    private final List<Runnable> unbind = new ArrayList<>(1);
    private boolean waitingOnPlayer;
    private boolean done;

    public WaitCancelTask(AbilityActivation run, Runnable onCancel) {
        this.run = run;
        this.onCancel = onCancel;
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = run.system();
        if (system.isLocallyControlled()) {
            unbind.add(system.addGenericLocalCancelCallback(this::onLocalCancel));
            return;
        }
        var registration = system.callOrAddReplicatedDelegate(GenericReplicatedEvent.GENERIC_CANCEL,
                run.spec().handle(), run.activationKey(), this::onCancelCallback);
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
        run.system().consumeGenericReplicatedEvent(GenericReplicatedEvent.GENERIC_CANCEL, run.spec().handle(),
                run.activationKey());
        onCancel.run();
        run.endTask(this);   // Unreal's EndTask
    }

    private void onLocalCancel() {
        AbilitySystemComponent system = run.system();
        boolean predicting = run.isPredictingClient();
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(system, predicting)) {
            if (predicting) {
                system.sendServerSetReplicatedEvent(GenericReplicatedEvent.GENERIC_CANCEL, run.spec().handle(),
                        run.activationKey(), system.scopedPredictionKey());
            }
            onCancelCallback();
        }
    }

    @Override
    public void cancel() {
        unbind.forEach(Runnable::run);
        unbind.clear();
        waitingOnPlayer = false;
    }

    @Override
    public boolean isWaitingOnRemotePlayerData() {
        return waitingOnPlayer;
    }
}
