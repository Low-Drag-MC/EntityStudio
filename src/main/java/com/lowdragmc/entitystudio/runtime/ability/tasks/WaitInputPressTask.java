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
 * <b>Waits for the grant's input to be pressed</b> — Unreal's {@code UAbilityTask_WaitInputPress}
 * ({@code AbilityTask_WaitInputPress.cpp:16-81}), and its companion {@link WaitInputReleaseTask}.
 *
 * <p>Both sides wait, for different things: the owner's client for its own next press, which it tells the server
 * of under a key of its own; the server's run of a player's body for that message — at once if it came first. A
 * body the server steers itself waits until something presses its input there ({@code abilityLocalInputPressed}).
 * Each side times the wait by its own clock, as Unreal's does; the client's is never sent.
 */
public final class WaitInputPressTask implements AbilityTask {

    private final AbilityActivation run;
    private final boolean testAlreadyPressed;
    private final DoubleConsumer onPress;
    private final List<Runnable> unbind = new ArrayList<>(1);
    private double startTime;
    private boolean waitingOnPlayer;
    private boolean done;

    /**
     * @param testAlreadyPressed fire at once if the input is already held when the wait starts — Unreal's
     *                           {@code bTestAlreadyPressed}, asked only where the input is held
     * @param onPress            told the seconds it waited
     */
    public WaitInputPressTask(AbilityActivation run, boolean testAlreadyPressed, DoubleConsumer onPress) {
        this.run = run;
        this.testAlreadyPressed = testAlreadyPressed;
        this.onPress = onPress;
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = run.system();
        startTime = system.worldTimeSeconds();
        if (testAlreadyPressed && system.isLocallyControlled() && run.spec().isInputPressed()) {
            onPressCallback();
            return;
        }
        unbind.add(system.addReplicatedEventListener(GenericReplicatedEvent.INPUT_PRESSED, run.spec().handle(),
                run.activationKey(), this::onPressCallback));
        if (run.isForRemoteClient() && !system.callReplicatedEventDelegateIfSet(GenericReplicatedEvent.INPUT_PRESSED,
                run.spec().handle(), run.activationKey())) {
            waitingOnPlayer = true;
            run.notifyTaskWaitingOnPlayerData();
        }
    }

    private void onPressCallback() {
        if (done) {
            return;
        }
        done = true;
        AbilitySystemComponent system = run.system();
        double waited = system.worldTimeSeconds() - startTime;
        cancel();
        boolean predicting = run.isPredictingClient();
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(system, predicting)) {
            if (predicting) {
                system.sendServerSetReplicatedEvent(GenericReplicatedEvent.INPUT_PRESSED, run.spec().handle(),
                        run.activationKey(), system.scopedPredictionKey());
            } else {
                system.consumeGenericReplicatedEvent(GenericReplicatedEvent.INPUT_PRESSED, run.spec().handle(),
                        run.activationKey());
            }
            onPress.accept(waited);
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
