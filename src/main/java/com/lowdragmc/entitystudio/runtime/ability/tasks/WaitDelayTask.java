package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.ability.AbilitySystemCheats;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits a while</b> — Unreal's {@code UAbilityTask_WaitDelay} ({@code AbilityTask_WaitDelay.cpp:14-50}): once the time
 * is up, {@code On Finish}, and the task ends; no time at all is the next tick.
 *
 * <p>Not the script's {@code Delay}, which an ability graph has too: that one, reached again while it waits, lets the
 * first wait run on; this is a task — reached again it waits a second time beside the first, and it can be ended by name
 * and read off its {@code Async Task}. Unreal has both.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitDelayTask implements AbilityTask {

    /** The time is up. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onFinish = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final float time;

    @Nullable
    private ESTimers.Handle timer;

    private WaitDelayTask(AbilityActivation run, float time) {
        this.run = run;
        this.time = time;
    }

    /**
     * Waits a while — Unreal's {@code WaitDelay}; shortened as it is made by the cheats' global ability scale
     * ({@code :17-24}).
     *
     * @param owningAbility the ability it waits in
     * @param time          how long, in seconds; none at all is the next tick
     * @return the task
     */
    @ScriptCallable
    public static WaitDelayTask waitDelay(@ScriptPin(hidden = true) AbilityActivation owningAbility, float time) {
        return new WaitDelayTask(owningAbility, AbilitySystemCheats.scaleDuration(time));
    }

    @Override
    public void activate() {
        ESTimers timers = run.timers();
        if (timers != null) {
            // under the run, as every wait of its is: its end takes the timer with it
            timer = time <= 0f ? timers.setForNextTick(run, this::finish) : timers.set(run, time, this::finish);
        }
    }

    /** Unreal's {@code OnTimeFinish} ({@code :43-50}). */
    private void finish() {
        timer = null;
        if (run.shouldBroadcastTaskDelegates()) {
            onFinish.broadcast(null);
        }
        run.endTask(this);
    }

    @Override
    public void cancel() {
        ESTimers timers = run.timers();
        if (timer != null && timers != null) {
            timers.clear(timer);
        }
        timer = null;
    }

    /** Unreal's: the time and what is left of it ({@code AbilityTask_WaitDelay.cpp:52-63}). */
    @Override
    public String debugString() {
        ESTimers timers = run.timers();
        return timer == null || timers == null
                ? String.format(java.util.Locale.ROOT, "WaitDelay. Time: %.2f", time)
                : String.format(
                        java.util.Locale.ROOT, "WaitDelay. Time: %.2f. TimeLeft: %.2f", time, timers.remaining(timer));
    }
}
