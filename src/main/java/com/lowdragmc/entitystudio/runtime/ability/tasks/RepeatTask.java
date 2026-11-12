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
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Does something a number of times, a while apart</b> — Unreal's {@code UAbilityTask_Repeat}
 * ({@code AbilityTask_Repeat.cpp:14-73}): the first at once, as it starts, then one each interval; after the last,
 * {@code On Finished}, and the task ends. With no actions to do, {@code On Finished} straight away.
 *
 * <p>⚠️ {@code On Perform Action} is told whether or not the ability still lets its tasks broadcast, as Unreal's is
 * ({@code :16}); {@code On Finished} only while it does.
 *
 * <p>⚠️ Not Unreal's: with no time between actions, Unreal's timer is never set ({@code TimerManager.cpp:673, 730-733}),
 * so only the first action is done and the task never finishes. Here each further action comes a tick after the one
 * before.
 */
@ScriptClass(category = "es_ability_task")
public final class RepeatTask implements AbilityTask {

    /**
     * Which action — Unreal's {@code FRepeatedActionDelegate} parameter.
     *
     * @param actionNumber the action's number, from 0; -1 for the end
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record Action(@ScriptProperty int actionNumber) {}

    /** One of the actions — its number, from 0. */
    @ScriptDelegate
    public final MulticastDelegate<Action> onPerformAction = new MulticastDelegate<>();

    /** The last action is done, or there were none — its number is -1, as Unreal's. */
    @ScriptDelegate
    public final MulticastDelegate<Action> onFinished = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final float timeBetweenActions;
    private final int totalActionCount;
    private int actionCounter;

    @Nullable
    private ESTimers.Handle timer;

    private RepeatTask(AbilityActivation run, float timeBetweenActions, int totalActionCount) {
        this.run = run;
        this.timeBetweenActions = timeBetweenActions;
        this.totalActionCount = totalActionCount;
    }

    /**
     * Does something a number of times, a while apart — Unreal's {@code RepeatAction}.
     *
     * @param owningAbility      the ability it waits in
     * @param timeBetweenActions seconds between one action and the next
     * @param totalActionCount   how many actions; none at all finishes at once
     * @return the task
     */
    @ScriptCallable
    public static RepeatTask repeatAction(
            @ScriptPin(hidden = true) AbilityActivation owningAbility, float timeBetweenActions, int totalActionCount) {
        return new RepeatTask(owningAbility, timeBetweenActions, totalActionCount);
    }

    @Override
    public void activate() {
        if (actionCounter < totalActionCount) {
            performAction();
            // ⚠️ and not once the action's chain ended it — or the ability
            if (actionCounter < totalActionCount && run.hasTask(this)) {
                scheduleNext();
            }
        } else {
            if (run.shouldBroadcastTaskDelegates()) {
                onFinished.broadcast(new Action(-1));
            }
            run.endTask(this);
        }
    }

    /** Unreal's {@code PerformAction} ({@code :14-25}). */
    private void performAction() {
        onPerformAction.broadcast(new Action(actionCounter));
        ++actionCounter;
        if (actionCounter >= totalActionCount) {
            if (run.shouldBroadcastTaskDelegates()) {
                onFinished.broadcast(new Action(-1));
            }
            run.endTask(this);
        }
    }

    private void scheduleNext() {
        ESTimers timers = run.timers();
        if (timers == null) {
            return;
        }
        if (timeBetweenActions > 0f) {
            timer = timers.set(run, timeBetweenActions, true, -1f, this::performAction);
        } else {
            timer = timers.setForNextTick(run, this::nextTickAction);
        }
    }

    /** One action a tick, when there is no time between them. */
    private void nextTickAction() {
        timer = null;
        performAction();
        if (actionCounter < totalActionCount && run.hasTask(this)) {
            scheduleNext();
        }
    }

    @Override
    public void cancel() {
        ESTimers timers = run.timers();
        if (timer != null && timers != null) {
            timers.clear(timer);
        }
        timer = null;
    }

    /** Unreal's: the interval and how many it has done ({@code AbilityTask_Repeat.cpp:75-78}). */
    @Override
    public String debugString() {
        return String.format(
                Locale.ROOT,
                "RepeatAction. TimeBetweenActions: %.2f. ActionCounter: %d",
                timeBetweenActions,
                actionCounter);
    }
}
