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
 * Waits for the grant's input to be released — Unreal's {@code UAbilityTask_WaitInputRelease}; how it waits is
 * {@link WaitInputPressTask}'s.
 *
 * <p>What it reports is the time since the wait began, not since the press — Unreal's {@code TimeHeld} is the same, and
 * a charge that starts with the ability starts its wait there.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitInputReleaseTask implements AbilityTask {

    /**
     * What On Release hands over.
     *
     * @param timeHeld seconds since the wait began, by this side's own clock
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record Released(@ScriptProperty float timeHeld) {}

    /** The input came up. */
    @ScriptDelegate
    public final MulticastDelegate<Released> onRelease = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final boolean testAlreadyReleased;
    private final List<Subscription> unbind = new ArrayList<>(1);
    private double startTime;
    private boolean waitingOnPlayer;
    private boolean done;

    private WaitInputReleaseTask(AbilityActivation run, boolean testAlreadyReleased) {
        this.run = run;
        this.testAlreadyReleased = testAlreadyReleased;
    }

    /**
     * Waits for the input this grant answers to to come up: what a charge-and-release attack waits on.
     *
     * @param owningAbility       the ability it waits in
     * @param testAlreadyReleased go on at once if the input is not held — asked only where the input is held
     * @return the task
     */
    @ScriptCallable
    public static WaitInputReleaseTask waitInputRelease(
            @ScriptPin(hidden = true) AbilityActivation owningAbility, boolean testAlreadyReleased) {
        return new WaitInputReleaseTask(owningAbility, testAlreadyReleased);
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = run.system();
        startTime = system.worldTimeSeconds();
        if (testAlreadyReleased && system.isLocallyControlled() && !run.spec().isInputPressed()) {
            onReleaseCallback();
            return;
        }
        unbind.add(system.addReplicatedEventListener(
                GenericReplicatedEvent.INPUT_RELEASED,
                run.spec().handle(),
                run.activationKey(),
                this::onReleaseCallback));
        // also of a player who has left: what they sent, or was told in their place, is here
        if ((run.isForRemoteClient() || run.hasPlayerLeft())
                && !system.callReplicatedEventDelegateIfSet(
                        GenericReplicatedEvent.INPUT_RELEASED, run.spec().handle(), run.activationKey())) {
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
                system.sendServerSetReplicatedEvent(
                        GenericReplicatedEvent.INPUT_RELEASED,
                        run.spec().handle(),
                        run.activationKey(),
                        system.scopedPredictionKey());
            } else {
                system.consumeGenericReplicatedEvent(
                        GenericReplicatedEvent.INPUT_RELEASED, run.spec().handle(), run.activationKey());
            }
            if (run.shouldBroadcastTaskDelegates()) {
                onRelease.broadcast(new Released((float) held));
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
