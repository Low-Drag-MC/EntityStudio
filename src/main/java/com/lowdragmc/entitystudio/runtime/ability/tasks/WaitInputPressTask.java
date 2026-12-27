package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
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
 * Waits for the grant's input to be pressed — Unreal's {@code UAbilityTask_WaitInputPress}, and its companion
 * {@link WaitInputReleaseTask}.
 *
 * <p>Both sides wait, for different things: the owner's client for its own next press, which it tells the server
 * of under a key of its own; the server's run of a player's body for that message — at once if it came first. A
 * body the server steers itself waits until something presses its input there ({@code abilityLocalInputPressed}).
 * Each side times the wait by its own clock, as Unreal's does; the client's is never sent.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitInputPressTask implements AbilityTask {

    /**
     * What On Press hands over.
     *
     * @param timeWaited how long it waited, in seconds, by this side's own clock
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record Pressed(@ScriptProperty float timeWaited) {}

    /** The input went down. */
    @ScriptDelegate
    public final MulticastDelegate<Pressed> onPress = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final boolean testAlreadyPressed;
    private final List<Subscription> unbind = new ArrayList<>(1);
    private double startTime;
    private boolean waitingOnPlayer;
    private boolean done;

    private WaitInputPressTask(AbilityActivation run, boolean testAlreadyPressed) {
        this.run = run;
        this.testAlreadyPressed = testAlreadyPressed;
    }

    /**
     * Waits for the input this grant answers to to go down. The owner's client hears its own press and tells the
     * server; the server's run of a player's body waits for that.
     *
     * @param owningAbility      the ability it waits in
     * @param testAlreadyPressed go on at once if the input is already held — asked only where the input is held
     * @return the task
     */
    @ScriptCallable
    public static WaitInputPressTask waitInputPress(
            @ScriptPin(hidden = true) AbilityActivation owningAbility, boolean testAlreadyPressed) {
        return new WaitInputPressTask(owningAbility, testAlreadyPressed);
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = run.system();
        startTime = system.worldTimeSeconds();
        if (testAlreadyPressed && system.isLocallyControlled() && run.spec().isInputPressed()) {
            onPressCallback();
            return;
        }
        unbind.add(system.addReplicatedEventListener(
                GenericReplicatedEvent.INPUT_PRESSED, run.spec().handle(), run.activationKey(), this::onPressCallback));
        // also of a player who has left: what they sent, or was told in their place, is here
        if ((run.isForRemoteClient() || run.hasPlayerLeft())
                && !system.callReplicatedEventDelegateIfSet(
                        GenericReplicatedEvent.INPUT_PRESSED, run.spec().handle(), run.activationKey())) {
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
                system.sendServerSetReplicatedEvent(
                        GenericReplicatedEvent.INPUT_PRESSED,
                        run.spec().handle(),
                        run.activationKey(),
                        system.scopedPredictionKey());
            } else {
                system.consumeGenericReplicatedEvent(
                        GenericReplicatedEvent.INPUT_PRESSED, run.spec().handle(), run.activationKey());
            }
            if (run.shouldBroadcastTaskDelegates()) {
                onPress.broadcast(new Pressed((float) waited));
            }
            run.endTask(this);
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
