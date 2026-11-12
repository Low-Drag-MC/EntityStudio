package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;

/**
 * <b>The waits a script's flow is built from</b> — Unreal's {@code Delay}, {@code Retriggerable Delay} and
 * {@code Delay Until Next Tick} ({@code UKismetSystemLibrary}, {@code Utilities|FlowControl}): latent functions
 * ({@link LatentInfo}), each a shell over the tree's {@link ESTimers}, which is the Java API — a component written in
 * Java sets a timer, not a delay.
 *
 * <p>Their difference is only what reaching the node again while it waits does, exactly Unreal's
 * ({@code KismetSystemLibrary.cpp:2626-2680}): {@code Delay} and {@code Delay Until Next Tick} find their wait and let
 * it run on; {@code Retriggerable Delay} counts it again from the new duration.
 *
 * <p>⚠️ The clock is the tick, not the frame: a delay started from an input handler on the client's frame still ends
 * on a tick, so the two sides of a replicated entity agree on when.
 */
@ScriptClass(category = "es_script")
public final class FlowControlLibrary {

    private FlowControlLibrary() {}

    /**
     * Waits Duration seconds of game time, then goes on from Completed. Reached again while it waits, it lets the wait
     * run on — Unreal's Delay; Retriggerable Delay starts over instead.
     *
     * @param duration seconds of game time to wait; zero, the next tick
     * @implNote The run stops here and the graph is entered again at Completed once the tree's timers have counted
     * Duration — on the tick clock, never in the same run. Only where a run can wait: a notify script cannot, and
     * says so once.
     */
    @ScriptCallable(keywords = {"sleep", "wait"})
    public static void delay(LatentInfo latent, @ScriptPin(defaultValue = "0.2") float duration) {
        if (latent.existing(Wait.class) == null) {
            Wait.begin(latent, duration, "Delay");
        }
    }

    /**
     * Waits Duration seconds, starting over every time it is reached; goes on from Completed only once Duration has
     * passed with nothing reaching it — Unreal's Retriggerable Delay.
     *
     * @param duration seconds of game time to wait, counted from the latest time the node was reached
     * @implNote Fed from Tick it never completes; fed from an input action it completes Duration seconds after the
     * last press — a hold to charge, a combo window, a "nothing happened for a while".
     */
    @ScriptCallable(keywords = {"sleep", "wait", "debounce"})
    public static void retriggerableDelay(LatentInfo latent, @ScriptPin(defaultValue = "0.2") float duration) {
        Wait pending = latent.existing(Wait.class);
        if (pending != null) {
            pending.count(duration);
        } else {
            Wait.begin(latent, duration, "Retriggerable Delay");
        }
    }

    /**
     * Goes on from Completed on the next tick, before the components run — Unreal's Delay Until Next Tick. Reached
     * again while it waits, it lets the wait run on.
     *
     * @implNote A one-tick deferral: what lets Begin Play finish before something acts on what it set up, or an edit
     * made this tick be seen by everything next tick.
     */
    @ScriptCallable(keywords = {"sleep", "wait", "next frame", "defer"})
    public static void delayUntilNextTick(LatentInfo latent) {
        if (latent.existing(Wait.class) == null) {
            Wait.begin(latent, 0f, "Delay Until Next Tick");
        }
    }

    /**
     * One wait on the tree's clock — Unreal's {@code FDelayAction}: the timer it is counting, which finishes it. It is
     * the timer's callback itself, so counting again allocates only the timer.
     */
    private static final class Wait implements LatentAction, Runnable {

        private final LatentInfo latent;
        private final ESTimers timers;
        private ESTimers.Handle handle = ESTimers.Handle.NONE;

        private Wait(LatentInfo latent, ESTimers timers) {
            this.latent = latent;
            this.timers = timers;
        }

        static void begin(LatentInfo latent, float seconds, String what) {
            ESTimers timers = latent.timers();
            if (timers == null) {
                // a run whose host is on no tree: nothing ticks it, so nothing would ever come back
                WarnOnce.warn(
                        "latent-no-clock:" + what,
                        "{} has no clock to count on here — its script is on no " + "tree; it does nothing",
                        what);
                return;
            }
            Wait wait = new Wait(latent, timers);
            // counting first: a host that keeps nothing more lets it go at once, and the cancel clears the timer
            wait.count(seconds);
            latent.start(wait);
        }

        /** Counts {@code seconds} from now, whatever it was counting — zero, or not a number, the next tick. */
        void count(float seconds) {
            timers.clear(handle);
            handle = seconds > 0f
                    ? timers.set(latent.timerOwner(), seconds, this)
                    : timers.setForNextTick(latent.timerOwner(), this);
        }

        @Override
        public void run() {
            handle = ESTimers.Handle.NONE;
            latent.finish(this);
        }

        @Override
        public void cancel() {
            timers.clear(handle);
            handle = ESTimers.Handle.NONE;
        }
    }
}
