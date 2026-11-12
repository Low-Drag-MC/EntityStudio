package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The tree's timers, the Java API under the Delay and timer nodes (design doc 24 §14.3) —
 * Unreal's {@code FTimerManager} rules, each pinned where it is easy to get subtly wrong.
 */
class ESTimersTest {

    private static final float TICK = 1f / 20f;
    private static final float EPS = 1e-5f;

    private final ESTimers timers = new ESTimers();
    private final List<String> fired = new ArrayList<>();
    private final Object owner = new Object();

    private void ticks(int n) {
        for (int i = 0; i < n; i++) {
            timers.tick(TICK);
        }
    }

    @Test
    void aOneShotFiresOnceWhenItsSecondsArePastAndIsGoneAfterwards() {
        ESTimers.Handle handle = timers.set(owner, 0.25f, () -> fired.add("bang"));
        ticks(4); // 0.20
        assertTrue(fired.isEmpty(), "not yet: " + fired);
        assertTrue(timers.exists(handle));
        assertEquals(0.05f, timers.remaining(handle), EPS);
        assertEquals(0.20f, timers.elapsed(handle), EPS);
        ticks(1); // 0.25 — due on the tick that reaches it, not the one after
        assertEquals(List.of("bang"), fired);
        assertFalse(timers.exists(handle), "a one-shot is gone once it fired");
        assertEquals(-1f, timers.remaining(handle), "and answers -1, as Unreal does");
        assertEquals(-1f, timers.elapsed(handle), "both ways");
        assertEquals(
                0f,
                timers.remaining(ESTimers.Handle.NONE),
                "a handle never set answers 0, as Unreal's Blueprint " + "call does");
        assertEquals(0f, timers.elapsed(ESTimers.Handle.NONE));
        ticks(20);
        assertEquals(List.of("bang"), fired, "and does not fire again");
    }

    @Test
    void aLoopingTimerReArmsFromWhenItWasDueSoItDoesNotDrift() {
        // 0.07 does not divide the tick: without re-arming from the due moment the loop would
        // slip by the overshoot every lap
        timers.set(owner, 0.07f, true, -1f, () -> fired.add("tick"));
        ticks(20); // 1.00 s: due at 0.07, 0.14, ..., 0.98 → 14 firings
        assertEquals(14, fired.size(), "fired " + fired.size());
    }

    @Test
    void aFirstDelayIsWhenTheFirstFiringWaitsAndTheRateIsEveryOneAfter() {
        timers.set(owner, 0.5f, true, 0f, () -> fired.add("x"));
        ticks(1);
        assertEquals(1, fired.size(), "a first delay of zero fires on the first tick");
        ticks(10); // 0.55 in total: the second firing at 0.50
        assertEquals(2, fired.size());
    }

    @Test
    void aRateThatIsNotAboveZeroSetsNothing() {
        assertSame(ESTimers.Handle.NONE, timers.set(owner, 0f, () -> fired.add("never")));
        assertSame(ESTimers.Handle.NONE, timers.set(owner, -1f, true, -1f, () -> fired.add("never")));
        assertEquals(0, timers.size());
        assertFalse(timers.exists(ESTimers.Handle.NONE));
        ticks(5);
        assertTrue(fired.isEmpty());
    }

    @Test
    void nextTickFiresOnTheVeryNextTickAndNotInTheSamePass() {
        timers.set(owner, 0.05f, () -> {
            fired.add("outer");
            // set from inside a callback: waits for the next pass, whatever its delay
            timers.setForNextTick(owner, () -> fired.add("inner"));
        });
        ticks(1);
        assertEquals(List.of("outer"), fired, "the inner one is not run in the pass that set it");
        ticks(1);
        assertEquals(List.of("outer", "inner"), fired);
    }

    @Test
    void clearingStopsATimerAndClearAllTakesOnlyTheOwnersOwn() {
        Object other = new Object();
        ESTimers.Handle mine = timers.set(owner, 0.1f, () -> fired.add("mine"));
        timers.set(owner, 0.1f, () -> fired.add("mine too"));
        timers.set(other, 0.1f, () -> fired.add("theirs"));
        assertTrue(timers.clear(mine));
        assertFalse(timers.clear(mine), "a second clear finds nothing");
        timers.clearAll(owner);
        ticks(3);
        assertEquals(List.of("theirs"), fired);
    }

    @Test
    void pausedTimeDoesNotCountAndUnpausingResumesWhereItStopped() {
        ESTimers.Handle handle = timers.set(owner, 0.2f, () -> fired.add("go"));
        ticks(2); // 0.10 elapsed
        assertTrue(timers.pause(handle));
        assertTrue(timers.isPaused(handle));
        assertFalse(timers.isActive(handle), "Unreal's IsTimerActive is 'set and not paused'");
        assertTrue(timers.exists(handle));
        ticks(10);
        assertTrue(fired.isEmpty(), "nothing counted while paused");
        assertEquals(0.10f, timers.remaining(handle), EPS);
        assertTrue(timers.unpause(handle));
        ticks(2);
        assertEquals(List.of("go"), fired);
    }

    @Test
    void aCallbackMayClearATimerDueInTheSamePassAndItThenDoesNotRun() {
        ESTimers.Handle[] second = new ESTimers.Handle[1];
        timers.set(owner, 0.05f, () -> {
            fired.add("first");
            timers.clear(second[0]);
        });
        second[0] = timers.set(owner, 0.05f, () -> fired.add("second"));
        ticks(1);
        assertEquals(List.of("first"), fired);
        assertEquals(0, timers.size());
    }

    @Test
    void aCallbackThatThrowsIsClearedAndTheOthersStillRun() {
        timers.set(owner, 0.05f, true, -1f, () -> {
            fired.add("boom");
            throw new IllegalStateException("boom");
        });
        timers.set(owner, 0.05f, true, -1f, () -> fired.add("steady"));
        ticks(2);
        assertEquals(
                List.of("boom", "steady", "steady"),
                fired,
                "the throwing loop ran once and was cleared; the other loop kept going");
        assertEquals(1, timers.size());
    }

    /** ⚠️ The same for one reaching a class that is not there — an optional mod missing is that timer broken, no more. */
    @Test
    void aCallbackMissingAClassIsClearedAndTheOthersStillRun() {
        timers.set(owner, 0.05f, true, -1f, () -> {
            fired.add("missing");
            throw new NoClassDefFoundError("com/example/missing/Class");
        });
        timers.set(owner, 0.05f, true, -1f, () -> fired.add("steady"));
        ticks(2);
        assertEquals(
                List.of("missing", "steady", "steady"),
                fired,
                "the breaking loop ran once and was cleared; the other loop kept going");
        assertEquals(1, timers.size());
    }

    @Test
    void handlesAreNeverReusedSoAStaleOneNamesNothing() {
        ESTimers.Handle first = timers.set(owner, 0.05f, () -> fired.add("first"));
        ticks(1);
        ESTimers.Handle second = timers.set(owner, 0.05f, () -> fired.add("second"));
        assertFalse(first.equals(second));
        assertFalse(timers.exists(first));
        assertTrue(timers.exists(second));
        assertFalse(timers.pause(first), "a stale handle pauses nothing");
        ticks(1);
        assertEquals(List.of("first", "second"), fired);
    }

    @Test
    void clearForgetsEverythingOfEveryOwner() {
        timers.set(owner, 0.05f, () -> fired.add("a"));
        timers.set(new Object(), 0.05f, () -> fired.add("b"));
        timers.clear();
        ticks(2);
        assertTrue(fired.isEmpty());
        assertEquals(0, timers.size());
    }

    /**
     * ⭐ A loop shorter than a tick fires every time it came due in that tick, as Unreal's {@code CallCount} does — and
     * once with {@code maxOncePerTick} ({@code bMaxOncePerFrame}), its next firing set from all of them either way, so
     * the capped one does not fall behind and fire on every tick after.
     */
    @Test
    void aLoopShorterThanATickFiresEveryTimeItCameDueUnlessCappedToOnce() {
        timers.set(owner, null, 0.01f, true, false, -1f, () -> fired.add("all"));
        ticks(1); // due at 0.01 … 0.05
        assertEquals(5, fired.size(), "fired " + fired);
        fired.clear();
        timers.clear();
        ESTimers.Handle capped = timers.set(owner, null, 0.01f, true, true, -1f, () -> fired.add("once"));
        ticks(1);
        assertEquals(List.of("once"), fired, "once in the tick, however often it came due");
        assertEquals(0.01f, timers.remaining(capped), EPS, "and set from all five, not behind by four");
        ticks(3);
        assertEquals(4, fired.size(), "once a tick after that too");
    }

    /** A callback that clears its own loop mid-catch-up is not called again in that tick — Unreal stops calling it too. */
    @Test
    void aLoopThatClearsItselfStopsCatchingUp() {
        ESTimers.Handle[] self = new ESTimers.Handle[1];
        self[0] = timers.set(owner, null, 0.01f, true, false, -1f, () -> {
            fired.add("x");
            timers.clear(self[0]);
        });
        ticks(1);
        assertEquals(List.of("x"), fired);
    }

    /**
     * ⭐ Setting a timer for a key the owner already set one for replaces it — Unreal's Set Timer by Event resetting
     * the timer already set for the same delegate — and a rate that is not above zero clears it; another owner's, and
     * the same owner's other keys, are left alone.
     */
    @Test
    void aTimerForTheSameKeyReplacesTheOldOne() {
        Object other = new Object();
        ESTimers.Handle first = timers.set(owner, "pulse", 0.05f, true, false, -1f, () -> fired.add("first"));
        timers.set(owner, "other", 0.05f, true, false, -1f, () -> fired.add("other"));
        timers.set(other, "pulse", 0.05f, true, false, -1f, () -> fired.add("elsewhere"));
        ESTimers.Handle second = timers.set(owner, "pulse", 0.10f, true, false, -1f, () -> fired.add("second"));
        assertFalse(timers.exists(first), "the old one is gone");
        assertTrue(timers.exists(second));
        ticks(2);
        assertEquals(List.of("other", "elsewhere", "other", "elsewhere", "second"), fired);
        fired.clear();
        assertEquals(
                ESTimers.Handle.NONE,
                timers.set(owner, "pulse", 0f, true, false, -1f, () -> fired.add("never")),
                "a rate of nothing sets nothing");
        assertFalse(timers.exists(second), "and clears the old one");
    }
}
