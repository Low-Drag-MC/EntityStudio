package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Timers that run a script's event</b> — Unreal's {@code Set Timer by Event} and {@code Set Timer by Function Name}
 * and their next-tick forms ({@code UKismetSystemLibrary}, {@code Utilities|Time}), over the tree's {@link ESTimers},
 * the Java API. What they hand back is what the timer functions on {@link ESTimers} take — Clear, Pause, Unpause, Is
 * Timer Active.
 *
 * <p>The timer is the event's tree's and is set under its script, so it goes with that script: a timer set on another
 * object's event ends when that object does.
 */
@ScriptClass(category = "es_script")
public final class TimerLibrary {

    private TimerLibrary() {}

    /**
     * Runs an event every Time seconds, or once after Time seconds — Unreal's Set Timer by Event. Setting a timer for
     * an event that already has one replaces it; a Time that is not above zero clears it and sets nothing.
     *
     * @param event                     the event to run — what Create Event makes, with the values it hands over
     * @param time                      seconds between firings
     * @param looping                   run it every Time seconds rather than once
     * @param maxOncePerFrame           a looping timer shorter than a tick runs once in a tick it came due in several
     *                                  times, not every time
     * @param initialStartDelay         seconds added to Time before the first firing
     * @param initialStartDelayVariance at most this many seconds more or less, at random, added to the first firing
     * @return the timer, for the timer functions; none when nothing was set
     * @implNote {@code KismetSystemLibrary.cpp:735-764}: the first firing waits Time + Initial Start Delay, the delay
     * moved by a random amount within the variance; the event's existing timer is found and set again
     * ({@code K2_FindDynamicTimerHandle}). Time on the tick clock, as every timer here.
     */
    @ScriptCallable(
            displayName = "Set Timer by Event",
            keywords = {"delegate", "repeat", "every"})
    public static ESTimers.Handle setTimerByEvent(
            ScriptContext run,
            @Nullable ScriptEventRef event,
            @ScriptPin(defaultValue = "1") float time,
            boolean looping,
            boolean maxOncePerFrame,
            float initialStartDelay,
            float initialStartDelayVariance) {
        ESTimers timers = timersOf(event, "Set Timer by Event");
        if (timers == null) {
            return ESTimers.Handle.NONE;
        }
        float startDelay = initialStartDelay;
        if (initialStartDelayVariance != 0f) {
            float variance = Math.abs(initialStartDelayVariance);
            startDelay += (float) ThreadLocalRandom.current().nextDouble(-variance, variance);
        }
        if (!(time > 0f) || time + startDelay < 0f) {
            WarnOnce.warn(
                    "timer-bad-time:" + event.event(),
                    "[es] Set Timer by Event for '{}' was given a time that "
                            + "is not above zero ({} s, first firing in {} s) — the timer may not be set or may not fire",
                    event.event(),
                    time,
                    time + startDelay);
        }
        ScriptEventRef ref = event;
        return timers.set(
                event.host().timerOwner(), event.event(), time, looping, maxOncePerFrame, time + startDelay, ref::call);
    }

    /**
     * Runs an event on the next tick, before the components — Unreal's Set Timer for Next Tick by Event.
     *
     * @param event the event to run — what Create Event makes, with the values it hands over
     * @return the timer, for the timer functions; none when nothing was set
     */
    @ScriptCallable(
            displayName = "Set Timer for Next Tick by Event",
            keywords = {"delegate", "defer", "next frame"})
    public static ESTimers.Handle setTimerForNextTickByEvent(ScriptContext run, @Nullable ScriptEventRef event) {
        ESTimers timers = timersOf(event, "Set Timer for Next Tick by Event");
        if (timers == null) {
            return ESTimers.Handle.NONE;
        }
        ScriptEventRef ref = event;
        return timers.setForNextTick(event.host().timerOwner(), ref::call);
    }

    /**
     * Runs an object's event by its name every Time seconds, or once after Time seconds — Unreal's Set Timer by
     * Function Name. The event is the first of the object's scripts' Custom Script Events by that name, and takes no
     * parameters, as Unreal's function may not.
     *
     * @param object                    whose event; unwired, this script's own object
     * @param functionName              the Custom Script Event's name
     * @param time                      seconds between firings
     * @param looping                   run it every Time seconds rather than once
     * @param maxOncePerFrame           a looping timer shorter than a tick runs once in a tick it came due in several
     *                                  times, not every time
     * @param initialStartDelay         seconds added to Time before the first firing
     * @param initialStartDelayVariance at most this many seconds more or less, at random, added to the first firing
     * @return the timer, for the timer functions; none when nothing was set
     * @implNote {@code KismetSystemLibrary.cpp:691-711}, which refuses a function with parameters. Unreal leaves the
     * variance out on its way to Set Timer by Event (its own bug); it is passed on here.
     */
    @ScriptCallable(
            displayName = "Set Timer by Function Name",
            keywords = {"repeat", "every"})
    public static ESTimers.Handle setTimerByFunctionName(
            ScriptContext run,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject object,
            String functionName,
            @ScriptPin(defaultValue = "1") float time,
            boolean looping,
            boolean maxOncePerFrame,
            float initialStartDelay,
            float initialStartDelayVariance) {
        ScriptEventRef event = byName(object, functionName, "Set Timer by Function Name");
        return event == null
                ? ESTimers.Handle.NONE
                : setTimerByEvent(
                        run, event, time, looping, maxOncePerFrame, initialStartDelay, initialStartDelayVariance);
    }

    /**
     * Runs an object's event by its name on the next tick — Unreal's Set Timer for Next Tick by Function Name.
     *
     * @param object       whose event; unwired, this script's own object
     * @param functionName the Custom Script Event's name
     * @return the timer, for the timer functions; none when nothing was set
     */
    @ScriptCallable(
            displayName = "Set Timer for Next Tick by Function Name",
            keywords = {"defer", "next frame"})
    public static ESTimers.Handle setTimerForNextTickByFunctionName(
            ScriptContext run, @ScriptPin(defaultToSelf = true) @Nullable ESObject object, String functionName) {
        ScriptEventRef event = byName(object, functionName, "Set Timer for Next Tick by Function Name");
        return event == null ? ESTimers.Handle.NONE : setTimerForNextTickByEvent(run, event);
    }

    /** The timers an event's script counts on, or null — said once — when it names nothing or its script is on no tree. */
    @Nullable
    private static ESTimers timersOf(@Nullable ScriptEventRef event, String what) {
        if (event == null || !event.isBound()) {
            WarnOnce.warn(
                    "timer-unbound:" + what, "[es] {} was given no event — wire Create Event into its Event pin", what);
            return null;
        }
        ESTimers timers = event.host().timers();
        if (timers == null) {
            WarnOnce.warn(
                    "timer-no-clock:" + what,
                    "[es] {} for '{}': its script is on no tree, so nothing would ever " + "count the timer",
                    what,
                    event.event());
        }
        return timers;
    }

    /** The first of {@code object}'s scripts that declares {@code name} with no parameters, as an event; null, said once, for none. */
    @Nullable
    private static ScriptEventRef byName(@Nullable ESObject object, @Nullable String name, String what) {
        if (object == null || name == null || name.isBlank()) {
            return null;
        }
        String event = name.strip();
        for (ESComponent component : object.components()) {
            if (component instanceof ScriptComponent script
                    && !script.customScriptEventParams(event).isEmpty()) {
                WarnOnce.warn(
                        "timer-params:" + event,
                        "[es] {} was given '{}', which takes parameters — a timer runs "
                                + "it with none, as Unreal refuses such a function; give it to Set Timer by Event through "
                                + "Create Event instead",
                        what,
                        event);
                return null;
            }
            if (component instanceof ScriptComponent script && script.declaresCustomScriptEvent(event)) {
                return new ScriptEventRef(script, event, Map.of());
            }
        }
        WarnOnce.warn(
                "timer-no-event:" + event,
                "[es] {}: no script of {} declares a Custom Script Event '{}'",
                what,
                object,
                event);
        return null;
    }
}
