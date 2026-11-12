package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The timers of one prefab tree — Unreal's {@code FTimerManager}, one per tree as Unreal keeps
 * one per world</b> (design doc 24 §14.3).
 *
 * <p>This is the Java API; the {@code Delay} functions and {@code TimerLibrary}'s {@code Set Timer by Event} are
 * thin shells over it and its steering and asking methods are script functions themselves, so a component
 * written in Java schedules exactly what a blueprint does, in one line:
 * <pre>{@code
 * timers().set(this, 1.5f, this::explode);                 // once, in a second and a half
 * handle = timers().set(this, 0.25f, true, -1f, this::pulse); // every quarter second
 * timers().clear(handle);
 * }</pre>
 *
 * <p><b>The tick clock, both sides, before the components.</b> Timers advance by {@link #tick}
 * once per simulation tick — on the server and on every client alike, the way {@code Begin Play}
 * and {@code Tick} run on both — and they are advanced before the tree's components tick, where
 * Unreal advances its timer manager at the top of {@code UWorld::Tick}. An editor tree is never
 * ticked, so its timers never fire: nothing runs in the editor.
 *
 * <p><b>Owned.</b> Every timer names an owner — the component or object it belongs to — and
 * {@link #clearAll} takes the owner's timers away when it goes ({@code ESComponent.destroy}
 * does this for a component; a script forgets its latent timers when its graph is retired).
 * Unreal's {@code ClearAllTimersForObject}.
 *
 * <p><b>Safe from inside a callback.</b> The timers due this tick are collected first and run
 * afterwards, so a callback may set, clear or pause timers — its own included — without
 * disturbing the pass. A timer set from a callback is not run in the same pass. A callback that
 * throws is logged once and its timer cleared, rather than taking the tick with it.
 *
 * <p>From a script (doc 47) the timers are always the tree the script runs on, with no target pin — as
 * Unreal's timer functions take a hidden world context ({@code BuiltInMemberTargets}).
 */
@ScriptClass(category = "es_script")
public final class ESTimers {

    /**
     * A timer, by number. Numbers are never reused within one tree, so a handle kept past its
     * timer's end answers {@link #exists} false rather than naming a newer timer.
     * {@link #NONE} is "no timer", which every query answers false / 0 to — and a handle past its timer, false / -1.
     */
    public record Handle(int id) {
        public static final Handle NONE = new Handle(0);

        public boolean isSet() {
            return id != 0;
        }
    }

    private static final class Timer {
        final int id;
        final Object owner;
        /** What the owner set it for — another timer set for the same replaces it; null for none. */
        @Nullable
        final Object key;

        final Runnable callback;
        final float rate;
        final boolean looping;
        final boolean maxOncePerTick;
        float remaining;
        float elapsed;
        boolean paused;
        boolean cleared;

        Timer(
                int id,
                Object owner,
                @Nullable Object key,
                Runnable callback,
                float rate,
                boolean looping,
                boolean maxOncePerTick,
                float firstDelay) {
            this.id = id;
            this.owner = owner;
            this.key = key;
            this.callback = callback;
            this.rate = rate;
            this.looping = looping;
            this.maxOncePerTick = maxOncePerTick;
            this.remaining = firstDelay;
        }
    }

    private final List<Timer> timers = new ArrayList<>();
    private final List<Timer> due = new ArrayList<>();
    private int nextId = 1;

    /**
     * ⚠️ Due within a tenth of a millisecond, not at exactly zero: the clock is 1/20 s in float,
     * and five of those do not sum to 0.25 f exactly — a 0.25 s timer would otherwise fire on the
     * sixth tick, and "a quarter second is five ticks" is what every author will count on.
     */
    private static final float DUE_EPSILON = 1e-4f;

    // ---- setting ----

    /**
     * Unreal's {@code SetTimer}: {@code callback} after {@code rate} seconds, and — looping —
     * every {@code rate} seconds after that. {@code firstDelay} below zero means "the rate";
     * given, it is how long the first firing waits instead (a looping timer that should start at
     * once is {@code firstDelay = 0}).
     *
     * @return the handle, or {@link Handle#NONE} for a rate that is not above zero — as Unreal
     *         clears rather than sets such a timer; a timer for the very next tick is
     *         {@link #setForNextTick}
     */
    public Handle set(Object owner, float rate, boolean looping, float firstDelay, Runnable callback) {
        return set(owner, null, rate, looping, false, firstDelay, callback);
    }

    /**
     * The same, with Unreal's other two timer parameters ({@code FTimerManagerTimerParameters}):
     * <ul>
     *   <li>{@code key}: what the owner sets it for — a timer the owner already set for an equal key is cleared
     *       first, as Unreal's {@code Set Timer by Event} resets the timer already set for the same delegate
     *       ({@code KismetSystemLibrary.cpp:752-753}, {@code K2_FindDynamicTimerHandle}). Null for none: every call is
     *       a timer of its own. A rate that is not above zero still clears the old one, and sets nothing.</li>
     *   <li>{@code maxOncePerTick}: a looping timer whose rate is shorter than a tick fires once in a tick that it
     *       came due in several times — Unreal's {@code bMaxOncePerFrame}; without it, it fires as many times as it
     *       came due, as Unreal's does ({@code TimerManager.cpp:1235-1237}). Its next firing is set from all of them
     *       either way, so it does not fall behind.</li>
     * </ul>
     */
    public Handle set(
            Object owner,
            @Nullable Object key,
            float rate,
            boolean looping,
            boolean maxOncePerTick,
            float firstDelay,
            Runnable callback) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(callback, "callback");
        if (key != null) {
            for (int i = timers.size() - 1; i >= 0; i--) {
                Timer old = timers.get(i);
                if (old.owner == owner && key.equals(old.key)) {
                    old.cleared = true;
                    timers.remove(i);
                }
            }
        }
        if (!(rate > 0f)) {
            return Handle.NONE;
        }
        Timer timer = new Timer(
                nextId++, owner, key, callback, rate, looping, maxOncePerTick, firstDelay >= 0f ? firstDelay : rate);
        timers.add(timer);
        return new Handle(timer.id);
    }

    /** {@code callback} once, {@code seconds} from now. */
    public Handle set(Object owner, float seconds, Runnable callback) {
        return set(owner, seconds, false, -1f, callback);
    }

    /**
     * Unreal's {@code SetTimerForNextTick}: {@code callback} on the next tick, before the
     * components — the one-tick deferral {@code Delay Until Next Tick} is.
     */
    public Handle setForNextTick(Object owner, Runnable callback) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(callback, "callback");
        Timer timer = new Timer(nextId++, owner, null, callback, 0f, false, false, 0f);
        timers.add(timer);
        return new Handle(timer.id);
    }

    // ---- steering ----

    /**
     * Stops the timer — Unreal's {@code Clear and Invalidate Timer by Handle}.
     *
     * @param handle what {@code Set Timer by Event} handed back
     * @return false when there was none by that handle
     */
    @ScriptCallable(name = "clearTimer")
    public boolean clear(Handle handle) {
        Timer timer = find(handle);
        if (timer == null) {
            return false;
        }
        timer.cleared = true;
        timers.remove(timer);
        return true;
    }

    /** Unreal's {@code ClearAllTimersForObject}: every timer {@code owner} set. */
    public void clearAll(Object owner) {
        for (int i = timers.size() - 1; i >= 0; i--) {
            Timer timer = timers.get(i);
            if (timer.owner == owner) {
                timer.cleared = true;
                timers.remove(i);
            }
        }
    }

    /** Every timer of every owner — the tree is going away. */
    public void clear() {
        for (Timer timer : timers) {
            timer.cleared = true;
        }
        timers.clear();
    }

    /**
     * Stops the timer counting until it is unpaused — Unreal's {@code Pause Timer by Handle}.
     *
     * @param handle what {@code Set Timer by Event} handed back
     * @return false when there was none by that handle
     */
    @ScriptCallable(name = "pauseTimer")
    public boolean pause(Handle handle) {
        Timer timer = find(handle);
        if (timer == null) {
            return false;
        }
        timer.paused = true;
        return true;
    }

    /**
     * Lets a paused timer go on from where it was paused — Unreal's {@code Unpause Timer by Handle}.
     *
     * @param handle what {@code Set Timer by Event} handed back
     * @return false when there was none by that handle
     */
    @ScriptCallable(name = "unpauseTimer")
    public boolean unpause(Handle handle) {
        Timer timer = find(handle);
        if (timer == null) {
            return false;
        }
        timer.paused = false;
        return true;
    }

    // ---- asking ----

    /**
     * Whether a timer by that handle is still set, paused or not — Unreal's {@code Does Timer Exist by Handle}.
     *
     * @param handle what {@code Set Timer by Event} handed back
     */
    @ScriptCallable(name = "doesTimerExist", pure = true)
    public boolean exists(Handle handle) {
        return find(handle) != null;
    }

    /**
     * Whether the timer is set and not paused — Unreal's {@code Is Timer Active by Handle}.
     *
     * @param handle what {@code Set Timer by Event} handed back
     */
    @ScriptCallable(name = "isTimerActive", pure = true)
    public boolean isActive(Handle handle) {
        Timer timer = find(handle);
        return timer != null && !timer.paused;
    }

    /**
     * Whether the timer is set and paused — Unreal's {@code Is Timer Paused by Handle}.
     *
     * @param handle what {@code Set Timer by Event} handed back
     */
    @ScriptCallable(name = "isTimerPaused", pure = true)
    public boolean isPaused(Handle handle) {
        Timer timer = find(handle);
        return timer != null && timer.paused;
    }

    /**
     * Seconds until it next fires — Unreal's {@code Get Timer Remaining Time by Handle}, and its answers where there
     * is none: 0 for a handle never set, -1 for a timer that is gone ({@code KismetSystemLibrary.cpp:1131-1143}, the
     * timer manager's -1 behind it).
     *
     * @param handle what {@code Set Timer by Event} handed back
     */
    @ScriptCallable(name = "getTimerRemaining", pure = true)
    public float remaining(Handle handle) {
        if (handle == null || !handle.isSet()) {
            return 0f;
        }
        Timer timer = find(handle);
        return timer == null ? -1f : Math.max(0f, timer.remaining);
    }

    /**
     * Seconds since it was set or last fired — Unreal's {@code Get Timer Elapsed Time by Handle}: 0 for a handle
     * never set, -1 for a timer that is gone ({@code KismetSystemLibrary.cpp:1086-1098}, {@code TimerManager.cpp:949}).
     *
     * @param handle what {@code Set Timer by Event} handed back
     */
    @ScriptCallable(name = "getTimerElapsed", pure = true)
    public float elapsed(Handle handle) {
        if (handle == null || !handle.isSet()) {
            return 0f;
        }
        Timer timer = find(handle);
        return timer == null ? -1f : timer.elapsed;
    }

    /** The interval a looping timer fires at (a one-shot's delay), or -1 for no such timer. */
    public float rate(Handle handle) {
        Timer timer = find(handle);
        return timer == null ? -1f : timer.rate;
    }

    /** How many timers are set, for tests and diagnostics. */
    public int size() {
        return timers.size();
    }

    /**
     * Seconds this clock has ticked — the tree's age in game time, Unreal's
     * {@code GetGameTimeSinceCreation}. Zero in the editor, where nothing ticks, and from zero again when the
     * prefab is instantiated again. The world's time of day is the blueprint library's level node.
     */
    @ScriptCallable(name = "getTimeSinceCreation", pure = true)
    public float now() {
        return now;
    }

    private float now;

    // ---- the clock ----

    /**
     * One simulation tick. Collects what came due, then runs it, in the order the timers were
     * set; a looping timer re-arms by its rate from the moment it was due, so it does not drift.
     * Timers set during the pass wait for the next one.
     */
    public void tick(float deltaSeconds) {
        now += deltaSeconds;
        if (timers.isEmpty()) {
            return;
        }
        // the callbacks run only after this loop, so a timer one of them sets is never counted in
        // the pass that set it — no snapshot of the size needed
        for (int i = 0; i < timers.size(); i++) {
            Timer timer = timers.get(i);
            if (timer.paused) {
                continue;
            }
            timer.remaining -= deltaSeconds;
            timer.elapsed += deltaSeconds;
            if (timer.remaining <= DUE_EPSILON) {
                due.add(timer);
            }
        }
        if (due.isEmpty()) {
            return;
        }
        for (int i = 0; i < due.size(); i++) {
            Timer timer = due.get(i);
            if (timer.cleared) {
                continue; // a callback earlier in this pass cleared it
            }
            int calls = 1;
            if (timer.looping) {
                // as many times as it came due — a rate shorter than the tick — and re-armed from all of them, as
                // Unreal's CallCount (TimerManager.cpp:1235-1237, 1348)
                calls = Math.max(1, (int) ((DUE_EPSILON - timer.remaining) / timer.rate) + 1);
                timer.remaining += calls * timer.rate;
                timer.elapsed = 0f;
                if (timer.maxOncePerTick) {
                    calls = 1;
                }
            } else {
                timer.cleared = true;
                timers.remove(timer);
            }
            for (int call = 0; call < calls; call++) {
                try {
                    timer.callback.run();
                } catch (Exception | LinkageError e) {
                    // an exception, or a class the callback reaches that is not there (an optional mod missing) — that
                    // timer broken and nothing else, as a script member's call is kept (MemberCall); any other Error
                    // goes on out
                    WarnOnce.warn(
                            "timer-threw:" + timer.owner.getClass().getName(),
                            "a timer of {} threw and was cleared: {}",
                            timer.owner,
                            e.toString());
                    if (!timer.cleared) {
                        timer.cleared = true;
                        timers.remove(timer);
                    }
                }
                // cleared, paused or set again by its own callback: Unreal stops calling it too
                if (timer.cleared || timer.paused) {
                    break;
                }
            }
        }
        due.clear();
    }

    @Nullable
    private Timer find(Handle handle) {
        if (handle == null || !handle.isSet()) {
            return null;
        }
        for (int i = 0; i < timers.size(); i++) {
            Timer timer = timers.get(i);
            if (timer.id == handle.id) {
                return timer;
            }
        }
        return null;
    }
}
