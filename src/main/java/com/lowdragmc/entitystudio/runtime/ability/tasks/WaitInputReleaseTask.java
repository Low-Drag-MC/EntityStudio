package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.ScopedPredictionWindow;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/**
 * <b>Waits for the grant's input to be released</b> — Unreal's {@code UAbilityTask_WaitInputRelease}
 * ({@code AbilityTask_WaitInputRelease.cpp:16-81}); how it waits is {@link WaitInputPressTask}'s.
 *
 * <p>⚠️ What it reports is the time since the wait <b>began</b>, not since the press — Unreal's {@code TimeHeld}
 * is the same, and a charge that starts with the ability starts its wait there.
 */
public final class WaitInputReleaseTask implements AbilityTask {

    private final AbilityActivation run;
    private final boolean testAlreadyReleased;
    private final DoubleConsumer onRelease;
    private final List<Runnable> unbind = new ArrayList<>(1);
    private double startTime;
    private boolean waitingOnPlayer;
    private boolean done;

    /**
     * @param testAlreadyReleased fire at once if the input is not held when the wait starts — Unreal's
     *                            {@code bTestAlreadyReleased}, asked only where the input is held
     * @param onRelease           told the seconds since the wait began
     */
    public WaitInputReleaseTask(AbilityActivation run, boolean testAlreadyReleased, DoubleConsumer onRelease) {
        this.run = run;
        this.testAlreadyReleased = testAlreadyReleased;
        this.onRelease = onRelease;
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = run.system();
        startTime = system.worldTimeSeconds();
        if (testAlreadyReleased && system.isLocallyControlled() && !run.spec().isInputPressed()) {
            onReleaseCallback();
            return;
        }
        unbind.add(system.addReplicatedEventListener(GenericReplicatedEvent.INPUT_RELEASED, run.spec().handle(),
                run.activationKey(), this::onReleaseCallback));
        if (run.isForRemoteClient() && !system.callReplicatedEventDelegateIfSet(GenericReplicatedEvent.INPUT_RELEASED,
                run.spec().handle(), run.activationKey())) {
            waitingOnPlayer = true;
            run.notifyTaskWaitingOnPlayerData();
        }
    }

    private void onReleaseCallback() {
        if (done) {
            return;
        }
        done = true;
        AbilitySystemComponent system = run.system();
        double held = system.worldTimeSeconds() - startTime;
        cancel();
        boolean predicting = run.isPredictingClient();
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(system, predicting)) {
            if (predicting) {
                system.sendServerSetReplicatedEvent(GenericReplicatedEvent.INPUT_RELEASED, run.spec().handle(),
                        run.activationKey(), system.scopedPredictionKey());
            } else {
                system.consumeGenericReplicatedEvent(GenericReplicatedEvent.INPUT_RELEASED, run.spec().handle(),
                        run.activationKey());
            }
            onRelease.accept(held);
            run.endTask(this);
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
