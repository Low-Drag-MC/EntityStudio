package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.ScopedPredictionWindow;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Waits for the player to confirm or cancel</b> — Unreal's {@code UAbilityTask_WaitConfirmCancel}
 * ({@code AbilityTask_WaitConfirmCancel.cpp}).
 *
 * <ul>
 *   <li><b>On the copy the player steers</b> it hears the ability system's generic confirm and cancel —
 *       what {@code Input Confirm} / {@code Input Cancel} fire — and, on a predicting client, sends the
 *       press up as a generic replicated event under a fresh prediction key before answering it here.</li>
 *   <li><b>On the server's copy of a player's run</b> it waits for that event instead: one that already
 *       arrived is answered at once, and while it waits it says it is waiting on the player, so the run is
 *       cancelled if the player's own run ends first.</li>
 * </ul>
 *
 * <p>Two endings, and the first one ends it: {@code onConfirm} or {@code onCancel}. Register it with
 * {@link AbilityActivation#beginTask}, which starts it.
 */
public final class WaitConfirmCancelTask implements AbilityTask {

    private final AbilityActivation run;
    private final Runnable onConfirm;
    private final Runnable onCancel;
    private final List<Runnable> unbind = new ArrayList<>(2);
    private boolean waitingOnPlayer;
    private boolean localBound;
    private boolean done;

    public WaitConfirmCancelTask(AbilityActivation run, Runnable onConfirm, Runnable onCancel) {
        this.run = run;
        this.onConfirm = onConfirm;
        this.onCancel = onCancel;
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = run.system();
        if (system.isLocallyControlled()) {
            unbind.add(system.addGenericLocalConfirmCallback(this::onLocalConfirm));
            unbind.add(system.addGenericLocalCancelCallback(this::onLocalCancel));
            localBound = true;
            run.onWaitingForConfirmInputBegin();
            return;
        }
        // "GenericConfirm was already received from the client and we just called OnConfirmCallback"
        if (callOrAdd(GenericReplicatedEvent.GENERIC_CONFIRM, this::onConfirmCallback)) {
            return;
        }
        callOrAdd(GenericReplicatedEvent.GENERIC_CANCEL, this::onCancelCallback);
    }

    /** Unreal's {@code UAbilityTask::CallOrAddReplicatedDelegate}: waiting means waiting on the player. */
    private boolean callOrAdd(GenericReplicatedEvent type, Runnable callback) {
        var registration = run.system().callOrAddReplicatedDelegate(type, run.spec().handle(), run.activationKey(), callback);
        if (registration.calledNow()) {
            return true;
        }
        unbind.add(registration.remove());
        waitingOnPlayer = true;
        run.notifyTaskWaitingOnPlayerData();
        return false;
    }

    private void onConfirmCallback() {
        finish(GenericReplicatedEvent.GENERIC_CONFIRM, onConfirm);
    }

    private void onCancelCallback() {
        finish(GenericReplicatedEvent.GENERIC_CANCEL, onCancel);
    }

    /**
     * Unreal's {@code OnConfirmCallback}: the signal is used up (a later wait in the same run does not hear
     * it again), told, and the task ends — {@code EndTask}, whose {@code OnDestroy} lets go of the player's
     * buttons and the server's waits even when nobody took the task away.
     */
    private void finish(GenericReplicatedEvent type, Runnable ending) {
        if (done) {
            return;
        }
        done = true;
        run.system().consumeGenericReplicatedEvent(type, run.spec().handle(), run.activationKey());
        ending.run();
        run.endTask(this);
    }

    private void onLocalConfirm() {
        sendAndFinish(GenericReplicatedEvent.GENERIC_CONFIRM, this::onConfirmCallback);
    }

    private void onLocalCancel() {
        sendAndFinish(GenericReplicatedEvent.GENERIC_CANCEL, this::onCancelCallback);
    }

    /** Unreal's {@code OnLocalConfirmCallback}: a predicting client's press goes up under a key of its own. */
    private void sendAndFinish(GenericReplicatedEvent type, Runnable callback) {
        AbilitySystemComponent system = run.system();
        boolean predicting = run.isPredictingClient();
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(system, predicting)) {
            if (predicting) {
                PredictionKey current = system.scopedPredictionKey();
                system.sendServerSetReplicatedEvent(type, run.spec().handle(), run.activationKey(), current);
            }
            callback.run();
        }
    }

    /** Unreal's {@code OnDestroy}: the player's buttons and the server's waits are let go. */
    @Override
    public void cancel() {
        unbind.forEach(Runnable::run);
        unbind.clear();
        waitingOnPlayer = false;
        if (localBound) {
            localBound = false;
            run.onWaitingForConfirmInputEnd();
        }
    }

    @Override
    public boolean isWaitingOnRemotePlayerData() {
        return waitingOnPlayer;
    }
}
