package com.lowdragmc.entitystudio.runtime.input;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.runtime.input.triggers.ChordTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.DownTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PulseTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.ReleasedTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.RepeatedTapTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.TapTrigger;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>What a trigger says of itself to the debugger</b> — Unreal's {@code UInputTrigger::GetDebugState}, which
 * {@code showdebug EnhancedInput} prints after each mapping. The strings are Unreal's ({@code InputTriggers.h}),
 * so somebody who has read that screen reads this one.
 *
 * <p>Driven the way the runtime drives them, through a {@link TriggerGroup}: it is the group that remembers the
 * value a trigger was last given, and "Pressed:Held" is a statement about that value.
 */
class TriggerDebugStateTest {

    private static final float TICK = 0.05f;

    private static void run(InputTrigger trigger, TestContext context, boolean... held) {
        TriggerGroup group = new TriggerGroup();
        for (boolean down : held) {
            group.reset();
            group.evaluate(context, List.of(trigger), InputValue.of(down), TICK);
            context.advance(TICK);
        }
    }

    @Test
    void aTriggerWithNothingToSaySaysNothing() {
        assertEquals("", new DownTrigger().debugState(), "Unreal's Down has no debug state");
        assertEquals("", new ChordTrigger().debugState(), "nor its chord");
        assertEquals("", new HoldTrigger().debugState(), "a hold nobody is holding");
        assertEquals("", new PressedTrigger().debugState(), "a key that is up");
    }

    @Test
    void aHoldSaysHowFarToItsThresholdAndForgetsWhenLetGo() {
        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = 0.4f;
        TestContext context = new TestContext();
        run(hold, context, true, true);
        assertEquals("Hold:0.10/0.40", hold.debugState());
        run(hold, context, false);
        assertEquals("", hold.debugState(), "released, it holds nothing");
    }

    /** A tap has nothing of its own to say, so it says what every timed trigger says — Unreal's too. */
    @Test
    void aTapSaysHowLongItHasBeenHeld() {
        TapTrigger tap = new TapTrigger();
        run(tap, new TestContext(), true);
        assertEquals("Held:0.05", tap.debugState());
    }

    @Test
    void pressedAndReleasedSayTheKeyIsDown() {
        PressedTrigger pressed = new PressedTrigger();
        ReleasedTrigger released = new ReleasedTrigger();
        TestContext context = new TestContext();
        run(pressed, context, true);
        run(released, context, true);
        assertEquals("Pressed:Held", pressed.debugState(), "the reason a held press does not fire again");
        assertEquals("Released:Held", released.debugState());
        run(pressed, context, false);
        assertEquals("", pressed.debugState());
    }

    /** Unreal's numbers as Unreal writes them: the held time over the time the next pulse is due at. */
    @Test
    void aPulseCountsItsPulses() {
        PulseTrigger pulse = new PulseTrigger();
        pulse.intervalSeconds = 0.12f;
        pulse.limit = 3;
        run(pulse, new TestContext(), true, true, true);
        // fired on the first tick (trigger on start) and again past 0.12s: 0.15 held, the third due at 0.36
        assertEquals("Triggers:2/3, Interval:0.42/0.12", pulse.debugState());
    }

    /** Unreal says a repeated tap's count always, idle or not. */
    @Test
    void aRepeatedTapCountsItsTaps() {
        RepeatedTapTrigger taps = new RepeatedTapTrigger();
        assertEquals("Repeated Taps:0/2", taps.debugState());
        run(taps, new TestContext(), true, false);
        assertEquals("Repeated Taps:1/2", taps.debugState());
    }

    @Test
    void aChainSaysWhatItsTriggersSayJoined() {
        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = 0.4f;
        PressedTrigger pressed = new PressedTrigger();
        DownTrigger quiet = new DownTrigger();
        TestContext context = new TestContext();
        run(hold, context, true, true);
        run(pressed, context, true);
        assertEquals(
                "Hold:0.10/0.40, Pressed:Held",
                InputTrigger.debugStates(List.of(hold, quiet, pressed)),
                "the quiet one leaves no empty slot");
        assertEquals("", InputTrigger.debugStates(List.of(quiet)));
    }
}
