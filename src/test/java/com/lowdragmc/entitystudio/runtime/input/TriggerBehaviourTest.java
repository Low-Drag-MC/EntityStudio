package com.lowdragmc.entitystudio.runtime.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.input.triggers.ChordBlockerTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.ChordTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.DownTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldAndReleaseTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PulseTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.ReleasedTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.RepeatedPressTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.RepeatedTapTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.TapTrigger;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * What each built-in trigger actually does, at one tick per 50 ms.
 *
 * <p>The tick length is the real one, because half of these are about time and a test at some other
 * rate would certify a rounding behaviour the game never sees. The clock is driven by hand
 * ({@link TestContext}), so no test here sleeps.
 */
class TriggerBehaviourTest {

    private static final float TICK = 0.05f;

    /** Runs a trigger over a script of held/released ticks and returns the states in order. */
    private static TriggerState[] run(InputTrigger trigger, TestContext context, boolean... held) {
        TriggerGroup group = new TriggerGroup();
        TriggerState[] out = new TriggerState[held.length];
        for (int i = 0; i < held.length; i++) {
            group.reset();
            out[i] = group.evaluate(context, List.of(trigger), InputValue.of(held[i]), TICK);
            context.advance(TICK);
        }
        return out;
    }

    @Test
    void downFiresEveryTickItIsHeld() {
        TriggerState[] states = run(new DownTrigger(), new TestContext(), false, true, true, false);
        assertEquals(TriggerState.NONE, states[0]);
        assertEquals(TriggerState.TRIGGERED, states[1]);
        assertEquals(TriggerState.TRIGGERED, states[2], "and keeps firing");
        assertEquals(TriggerState.NONE, states[3]);
    }

    @Test
    void pressedFiresOnlyOnTheEdge() {
        TriggerState[] states = run(new PressedTrigger(), new TestContext(), false, true, true, false, true);
        assertEquals(TriggerState.NONE, states[0]);
        assertEquals(TriggerState.TRIGGERED, states[1]);
        assertEquals(TriggerState.NONE, states[2], "holding is not pressing again");
        assertEquals(TriggerState.NONE, states[3]);
        assertEquals(TriggerState.TRIGGERED, states[4], "and a second press is a second edge");
    }

    /**
     * ⚠️ <b>The sub-tick tap, which has no level change to see.</b>
     *
     * <p>This runtime samples once per simulation tick. A key pressed and released inside 50 ms is
     * therefore down at neither end of the tick, and a level comparison sees nothing at all — while
     * a person sees a key they definitely pressed do nothing. The press count from the frame-level
     * callback is the whole fix, and this is the only test that would notice it being dropped.
     */
    @Test
    void pressedCatchesATapThatFitsInsideOneTick() {
        TestContext context = new TestContext().edges(1, 1);
        TriggerGroup group = new TriggerGroup();
        group.reset();
        TriggerState state = group.evaluate(context, List.of(new PressedTrigger()), InputValue.of(false), TICK);
        assertEquals(TriggerState.TRIGGERED, state);
    }

    @Test
    void releasedIsOngoingWhileHeldAndFiresOnLetGo() {
        TriggerState[] states = run(new ReleasedTrigger(), new TestContext(), true, true, false, false);
        assertEquals(TriggerState.ONGOING, states[0]);
        assertEquals(TriggerState.ONGOING, states[1]);
        assertEquals(TriggerState.TRIGGERED, states[2]);
        assertEquals(TriggerState.NONE, states[3], "and only once");
    }

    @Test
    void holdWaitsOutItsThresholdThenFiresEveryTick() {
        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = 0.15f; // three ticks
        TriggerState[] states = run(hold, new TestContext(), true, true, true, true, false);

        assertEquals(TriggerState.ONGOING, states[0]);
        assertEquals(TriggerState.ONGOING, states[1]);
        assertEquals(TriggerState.TRIGGERED, states[2], "0.15s reached on the third tick");
        assertEquals(TriggerState.TRIGGERED, states[3], "and keeps firing, because oneShot is off");
        assertEquals(TriggerState.NONE, states[4]);
    }

    @Test
    void aOneShotHoldFiresExactlyOnce() {
        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = 0.1f;
        hold.oneShot = true;
        TriggerState[] states = run(hold, new TestContext(), true, true, true, true);

        assertEquals(TriggerState.TRIGGERED, states[1]);
        assertEquals(TriggerState.NONE, states[2], "and then nothing while it stays held");
        assertEquals(TriggerState.NONE, states[3]);
    }

    /**
     * ⚠️ The deviation from Unreal, asserted rather than left as a comment.
     *
     * <p>{@code UInputTriggerHold} compares {@code HeldDuration >= HoldTimeThreshold}, which at a
     * threshold of zero is true for ever — so the action fires permanently after the first press.
     * Zero is a number an author can type into the field.
     */
    @Test
    void aHoldOfZeroSecondsStillStopsWhenReleased() {
        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = 0f;
        TriggerState[] states = run(hold, new TestContext(), true, false, false);

        assertEquals(TriggerState.TRIGGERED, states[0]);
        assertEquals(TriggerState.NONE, states[1], "released means released");
        assertEquals(TriggerState.NONE, states[2]);
    }

    @Test
    void holdAndReleaseNeedsBoth() {
        HoldAndReleaseTrigger charged = new HoldAndReleaseTrigger();
        charged.holdSeconds = 0.1f;

        TriggerState[] long_ = run(charged, new TestContext(), true, true, true, false);
        assertEquals(TriggerState.TRIGGERED, long_[3], "held long enough, then released");

        charged.reset();
        TriggerState[] short_ = run(charged, new TestContext(), true, false, false);
        assertEquals(TriggerState.NONE, short_[1], "released too early fires nothing");
    }

    @Test
    void tapIsAQuickPressAndRelease() {
        TapTrigger tap = new TapTrigger();
        tap.releaseSeconds = 0.15f;

        TriggerState[] quick = run(tap, new TestContext(), true, false);
        assertEquals(TriggerState.TRIGGERED, quick[1]);

        tap.reset();
        TriggerState[] slow = run(tap, new TestContext(), true, true, true, true, false);
        assertEquals(TriggerState.NONE, slow[4], "held past the window, so releasing is not a tap");
    }

    @Test
    void aDoubleTapNeedsTwoTapsInsideTheWindow() {
        RepeatedTapTrigger doubleTap = new RepeatedTapTrigger();
        doubleTap.taps = 2;
        doubleTap.repeatSeconds = 0.3f;
        doubleTap.releaseSeconds = 0.15f;

        TriggerState[] states = run(doubleTap, new TestContext(), true, false, false, true, false);
        assertEquals(TriggerState.ONGOING, states[1], "one tap is a sequence in progress");
        assertEquals(TriggerState.ONGOING, states[2], "…and it stays ongoing while it waits");
        assertEquals(TriggerState.TRIGGERED, states[4], "the second tap completes it");
    }

    /** ⚠️ Too slow is not a double tap, and the window has to actually expire. */
    @Test
    void twoTapsTooFarApartAreTwoSingleTaps() {
        RepeatedTapTrigger doubleTap = new RepeatedTapTrigger();
        doubleTap.taps = 2;
        doubleTap.repeatSeconds = 0.1f; // two ticks
        doubleTap.releaseSeconds = 0.15f;

        TriggerState[] states = run(doubleTap, new TestContext(), true, false, false, false, false, true, false);
        assertEquals(TriggerState.NONE, states[4], "the window closes with nothing in it");
        // ⚠️ Ongoing, not None: the late tap is not a failure, it is the first tap of a NEW
        // sequence. Asserting None here — which the first version of this test did — would have been
        // asserting that a double tap can never be started twice
        assertEquals(
                TriggerState.ONGOING,
                states[6],
                "the second tap starts a fresh sequence rather than completing the stale one");
        assertNotEquals(TriggerState.TRIGGERED, states[6], "and it certainly does not fire");
    }

    /**
     * ⭐ <b>Minecraft's double tap: the second press fires it, the moment it goes down</b>, and
     * holding it on afterwards neither fires it again nor takes it back.
     */
    @Test
    void aRepeatedPressFiresOnTheSecondPressWhileItIsHeld() {
        TriggerState[] states = run(new RepeatedPressTrigger(), new TestContext(), true, false, true, true, true);
        assertEquals(TriggerState.ONGOING, states[0], "one press is a sequence in progress");
        assertEquals(TriggerState.ONGOING, states[1], "…and it stays ongoing while it waits");
        assertEquals(TriggerState.TRIGGERED, states[2], "the second press completes it, still held");
        assertEquals(TriggerState.NONE, states[3], "holding on is not pressing again");
        assertEquals(TriggerState.NONE, states[4]);

        RepeatedPressTrigger original = new RepeatedPressTrigger();
        original.presses = 3;
        original.repeatSeconds = 0.4f;
        RepeatedPressTrigger copy = (RepeatedPressTrigger) original.copy();
        assertEquals(3, copy.presses);
        assertEquals(0.4f, copy.repeatSeconds, 0f);
    }

    /** ⚠️ No hold limit — vanilla has none: a first press held past a tap's 0.2 s still counts. */
    @Test
    void aRepeatedPressDoesNotCareHowLongAPressIsHeld() {
        TriggerState[] states = run(new RepeatedPressTrigger(), new TestContext(), true, true, true, true, false, true);
        assertEquals(TriggerState.TRIGGERED, states[5], "a quarter of a second after the first press");
    }

    /** Too slow is the first press of a new sequence, as {@link #twoTapsTooFarApartAreTwoSingleTaps}. */
    @Test
    void twoPressesTooFarApartStartOver() {
        RepeatedPressTrigger doublePress = new RepeatedPressTrigger();
        doublePress.repeatSeconds = 0.12f; // between the second and the third tick
        TriggerState[] states = run(doublePress, new TestContext(), true, false, false, false, false, true);
        assertEquals(TriggerState.NONE, states[4], "the window closes with nothing in it");
        assertEquals(TriggerState.ONGOING, states[5], "and the late press starts a fresh sequence");
    }

    /** Two presses the key callback counted inside one evaluation are two presses. */
    @Test
    void aRepeatedPressCountsThePressesInsideOneEvaluation() {
        TriggerGroup group = new TriggerGroup();
        TestContext context = new TestContext().edges(2, 2);
        assertEquals(
                TriggerState.TRIGGERED,
                group.evaluate(context, List.of(new RepeatedPressTrigger()), InputValue.of(false), TICK));
    }

    /**
     * ⚠️ The interval is deliberately <b>not</b> a whole number of ticks.
     *
     * <p>0.10 with a 0.05 tick puts every comparison exactly on the boundary, where accumulated
     * float error decides the answer — so the test would be asserting the rounding behaviour of one
     * machine's adds. 0.12 lands the pulses unambiguously between ticks.
     */
    @Test
    void pulseFiresOnAnInterval() {
        PulseTrigger pulse = new PulseTrigger();
        pulse.intervalSeconds = 0.12f;
        pulse.triggerOnStart = true;

        TriggerState[] states = run(pulse, new TestContext(), true, true, true, true, true);
        assertEquals(TriggerState.TRIGGERED, states[0], "the first one is free");
        assertEquals(TriggerState.ONGOING, states[1]);
        assertEquals(TriggerState.TRIGGERED, states[2], "0.15s is past the first interval");
        assertEquals(TriggerState.ONGOING, states[3]);
        assertEquals(TriggerState.TRIGGERED, states[4], "0.25s is past the second");
    }

    /** Without {@code triggerOnStart} the first interval has to elapse before anything fires. */
    @Test
    void aPulseCanWaitOutItsFirstInterval() {
        PulseTrigger pulse = new PulseTrigger();
        pulse.intervalSeconds = 0.12f;
        pulse.triggerOnStart = false;

        TriggerState[] states = run(pulse, new TestContext(), true, true, true);
        assertEquals(TriggerState.ONGOING, states[0]);
        assertEquals(TriggerState.ONGOING, states[1]);
        assertEquals(TriggerState.TRIGGERED, states[2]);
    }

    @Test
    void aPulseLimitStopsIt() {
        PulseTrigger pulse = new PulseTrigger();
        pulse.intervalSeconds = 0.05f;
        pulse.limit = 2;

        TriggerState[] states = run(pulse, new TestContext(), true, true, true, true);
        assertEquals(TriggerState.TRIGGERED, states[0]);
        assertEquals(TriggerState.TRIGGERED, states[1]);
        assertEquals(TriggerState.NONE, states[2], "the limit is reached");
    }

    /** A chord needs the other action, and blocks when it is absent. */
    @Test
    void aChordRequiresTheOtherAction() {
        ChordTrigger chord = new ChordTrigger();
        chord.chordAction = "es:sneak";

        TestContext without = new TestContext();
        assertEquals(TriggerState.NONE, run(chord, without, true)[0], "no chord, no action");

        TestContext with = new TestContext().state("es:sneak", TriggerState.TRIGGERED);
        assertEquals(TriggerState.TRIGGERED, run(chord, with, true)[0]);
    }

    /**
     * ⚠️ <b>The blocker is the half people forget.</b>
     *
     * <p>With "Space = jump" and "Shift+Space = dodge", jump must go quiet while Shift is down or
     * the two fire together. This asserts the blocker refuses the action even though a perfectly
     * good explicit trigger is met.
     */
    @Test
    void aChordBlockerSilencesTheUnchordedAction() {
        ChordBlockerTrigger blocker = new ChordBlockerTrigger();
        blocker.chordAction = "es:sneak";

        TriggerGroup group = new TriggerGroup();
        group.reset();
        TriggerState state = group.evaluate(
                new TestContext().state("es:sneak", TriggerState.TRIGGERED),
                List.of(new DownTrigger(), blocker),
                InputValue.of(true),
                TICK);
        assertEquals(TriggerState.NONE, state);

        group.reset();
        TriggerState unblocked =
                group.evaluate(new TestContext(), List.of(new DownTrigger(), blocker), InputValue.of(true), TICK);
        assertEquals(TriggerState.TRIGGERED, unblocked, "and lets it through otherwise");
    }

    /**
     * ⚠️ <b>A copy must not share a timer.</b>
     *
     * <p>One action bound to two keys is two instances of its triggers. Sharing them means pressing
     * either key advances both holds, so the second key completes instantly — which reads as a hold
     * that sometimes does not need holding and is impossible to reproduce on purpose.
     */
    @Test
    void copiesCarrySettingsButNotState() {
        HoldTrigger original = new HoldTrigger();
        original.holdSeconds = 0.2f;
        original.actuationThreshold = 0.25f;
        run(original, new TestContext(), true, true, true);

        HoldTrigger copy = (HoldTrigger) original.copy();
        assertEquals(0.2f, copy.holdSeconds, 0f);
        assertEquals(0.25f, copy.actuationThreshold, 0f);
        assertEquals(
                TriggerState.ONGOING,
                run(copy, new TestContext(), true)[0],
                "a fresh instance has not been held for anything");
    }

    /** Everything with an id is reachable by it, or an asset cannot be loaded back. */
    @Test
    void everyBuiltInTriggerIsRegistered() {
        for (String id : List.of(
                DownTrigger.ID,
                PressedTrigger.ID,
                ReleasedTrigger.ID,
                HoldTrigger.ID,
                HoldAndReleaseTrigger.ID,
                TapTrigger.ID,
                RepeatedTapTrigger.ID,
                RepeatedPressTrigger.ID,
                PulseTrigger.ID,
                ChordTrigger.ID,
                ChordBlockerTrigger.BLOCKER_ID)) {
            InputTrigger created = InputTriggers.create(id);
            assertNotNull(created, id + " is not in the registry");
            assertEquals(id, created.id(), "and answers with the id it was created from");
        }
        assertTrue(InputTriggers.ids().size() >= 11);
    }
}
