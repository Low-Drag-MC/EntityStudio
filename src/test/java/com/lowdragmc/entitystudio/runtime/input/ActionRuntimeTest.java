package com.lowdragmc.entitystudio.runtime.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.input.modifiers.NegateModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.ScalarModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.SwizzleModifier;
import com.lowdragmc.entitystudio.runtime.input.triggers.ChordTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.DownTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>Several keys becoming one action's worth, tick by tick.</b>
 *
 * <p>This is the layer where the mapping's chains and the action's chains meet, and the two rules
 * that govern that meeting are the ones worth testing: how values accumulate, and the fact that an
 * action's own triggers may qualify what a mapping decided but may never overrule it.
 */
class ActionRuntimeTest {

    private static final float TICK = 0.05f;

    /** Feeds one tick's worth of mappings and returns the instance. */
    private static ActionInstance tick(ActionRuntime runtime, TestContext context, Mapping... mappings) {
        runtime.beginEvaluation();
        for (Mapping mapping : mappings) {
            runtime.feed(context, mapping.triggers, mapping.modifiers, mapping.raw, TICK);
        }
        return runtime.endEvaluation(context, TICK);
    }

    private record Mapping(List<InputTrigger> triggers, List<InputModifier> modifiers, InputValue raw) {
        static Mapping key(float value) {
            return new Mapping(List.of(), List.of(), InputValue.of(value));
        }
    }

    /**
     * <b>WASD as one 2D action, which is the thing this whole layer exists to make possible.</b>
     *
     * <p>Four keys, four mappings, one action. W is plain, S is negated, A is swizzled onto Y, D is
     * swizzled and negated. The action itself knows none of that — it declares a type and an
     * accumulation rule, and gets a stick.
     */
    @Test
    void fourKeysComposeIntoOneStick() {
        InputActionDef move =
                new InputActionDef().valueType(InputValueType.AXIS2).accumulation(ActionAccumulation.CUMULATIVE);
        ActionRuntime runtime = new ActionRuntime(move);
        TestContext context = new TestContext();

        Mapping w = Mapping.key(1f);
        Mapping s = new Mapping(List.of(), List.of(negate()), InputValue.of(1f));
        Mapping a = new Mapping(List.of(), List.of(swizzle()), InputValue.of(1f));
        // ⚠️ negate THEN swizzle. The other order negates X — which the swizzle has not written to
        // yet — and then moves the untouched value onto Y, so D comes out identical to A and the
        // two never cancel. The chain is applied in the author's order and the author has to mean it.
        Mapping d = new Mapping(List.of(), List.of(negate(), swizzle()), InputValue.of(1f));

        ActionInstance forward = tick(runtime, context, w);
        assertEquals(1f, forward.value().x(), 1e-5f);
        assertEquals(0f, forward.value().y(), 1e-5f);

        ActionInstance forwardLeft = tick(runtime, context, w, a);
        assertEquals(1f, forwardLeft.value().x(), 1e-5f);
        assertEquals(1f, forwardLeft.value().y(), 1e-5f, "a lands on the other axis");

        // ⚠️ the reason accumulation is Cumulative and not HighestAbsolute: opposite keys must
        // cancel, not fight over which arrived last
        ActionInstance both = tick(runtime, context, w, s);
        assertEquals(0f, both.value().x(), 1e-5f, "W and S cancel");
        // ⚠️ And the action must go quiet, not merely go to zero. Unreal reports Triggered here —
        // it re-derives "what a bare value means" only when the ACTION's modifiers changed
        // something, so the per-mapping answer of "one of these was non-zero" survives the
        // cancellation. Anything bound to "on Move triggered" would then run every tick while the
        // character stands still holding two opposite keys.
        assertEquals(TriggerState.NONE, both.state(), "and the action stops rather than firing zero");
        assertEquals(
                TriggerEvent.COMPLETED,
                both.event(),
                "Completed, because the previous tick was triggering — it stopped, it did not " + "merely never start");
        assertEquals(TriggerEvent.NONE, tick(runtime, context, w, s).event(), "and the tick after that is silent");

        ActionInstance allFour = tick(runtime, context, w, s, a, d);
        assertEquals(0f, allFour.value().x(), 1e-5f);
        assertEquals(0f, allFour.value().y(), 1e-5f);
    }

    /** The other rule: two keys for one button is one press, not two. */
    @Test
    void highestAbsoluteKeepsTwoKeysFromDoubling() {
        InputActionDef jump =
                new InputActionDef().valueType(InputValueType.AXIS1).accumulation(ActionAccumulation.HIGHEST_ABSOLUTE);
        ActionRuntime runtime = new ActionRuntime(jump);

        ActionInstance both = tick(runtime, new TestContext(), Mapping.key(1f), Mapping.key(1f));
        assertEquals(1f, both.value().x(), 1e-5f);
    }

    /**
     * ⚠️⚠️ <b>An action's own trigger may qualify a mapping's, never overrule it.</b>
     *
     * <p>Space is bound with a {@code Hold}; the action carries a plain {@code Down}. Without the
     * rule, the {@code Down} on the action would fire on the first tick and the hold on the key
     * would be decorative — and an author who set up a hold and got an instant fire would have no
     * way to tell why. Unreal expresses it as {@code Min(actionState, mappingState)}.
     */
    @Test
    void anActionsTriggerCannotOverruleAMappings() {
        InputActionDef def = new InputActionDef().valueType(InputValueType.BOOL);
        def.trigger(new DownTrigger());
        ActionRuntime runtime = new ActionRuntime(def);
        TestContext context = new TestContext();

        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = 0.15f;
        Mapping key = new Mapping(List.of(hold), List.of(), InputValue.of(true));

        assertEquals(
                TriggerState.ONGOING,
                tick(runtime, context, key).state(),
                "the key's hold has not finished, so neither has the action");
        context.advance(TICK);
        assertEquals(TriggerState.ONGOING, tick(runtime, context, key).state());
        context.advance(TICK);
        assertEquals(
                TriggerState.TRIGGERED, tick(runtime, context, key).state(), "and now that it has, the action fires");
    }

    /** With no mapping triggers, the action's own are the whole answer. */
    @Test
    void anActionsTriggerAppliesWhenTheMappingBroughtNone() {
        InputActionDef def = new InputActionDef().valueType(InputValueType.BOOL);
        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = 0.1f;
        def.trigger(hold);
        ActionRuntime runtime = new ActionRuntime(def);
        TestContext context = new TestContext();

        Mapping key = Mapping.key(1f);
        assertEquals(TriggerState.ONGOING, tick(runtime, context, key).state());
        context.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, tick(runtime, context, key).state());
    }

    /** Two keys are alternatives: an idle one must not hold back an active one. */
    @Test
    void anIdleMappingDoesNotHoldBackAnActiveOne() {
        InputActionDef def = new InputActionDef().valueType(InputValueType.BOOL);
        ActionRuntime runtime = new ActionRuntime(def);

        ActionInstance instance = tick(runtime, new TestContext(), Mapping.key(0f), Mapping.key(1f));
        assertEquals(TriggerState.TRIGGERED, instance.state());
    }

    /** With nothing bound, an action is not triggering and reports nothing. */
    @Test
    void anActionNothingFedIsSilent() {
        ActionRuntime runtime = new ActionRuntime(new InputActionDef().valueType(InputValueType.BOOL));
        ActionInstance instance = tick(runtime, new TestContext());
        assertEquals(TriggerState.NONE, instance.state());
        assertEquals(TriggerEvent.NONE, instance.event());
        assertFalse(instance.value().isNonZero());
    }

    /** The event sequence a plain button produces over a press and a release. */
    @Test
    void aPlainButtonReportsStartedThenTriggeredThenCompleted() {
        ActionRuntime runtime = new ActionRuntime(new InputActionDef().valueType(InputValueType.BOOL));
        TestContext context = new TestContext();

        ActionInstance down = tick(runtime, context, Mapping.key(1f));
        assertEquals(TriggerEvent.TRIGGERED, down.event());
        assertTrue(down.fires(TriggerEvent.STARTED), "the same tick is also the start");

        ActionInstance held = tick(runtime, context, Mapping.key(1f));
        assertEquals(TriggerEvent.TRIGGERED, held.event());
        assertFalse(held.fires(TriggerEvent.STARTED), "but only the first tick is");

        ActionInstance up = tick(runtime, context, Mapping.key(0f));
        assertEquals(TriggerEvent.COMPLETED, up.event());
    }

    /**
     * ⭐ <b>While a screen has the input nothing triggers</b> — Unreal's paused rule, for what pauses a
     * game here. A tap let go of as a menu opens (the key read as up the moment the screen took it) is
     * cancelled, not fired: it used to attack. A button that was triggering ends. And the triggers keep
     * their own state meanwhile, so the same action answers normally once the input is back.
     */
    @Test
    void anActionWithheldFromTheInputNeverTriggersAndEndsWhatWasGoingOn() {
        TestContext context = new TestContext();
        com.lowdragmc.entitystudio.runtime.input.triggers.TapTrigger tap =
                new com.lowdragmc.entitystudio.runtime.input.triggers.TapTrigger();
        tap.releaseSeconds = 0.3f;
        ActionRuntime attack = new ActionRuntime(new InputActionDef().valueType(InputValueType.BOOL));
        Mapping pressed = new Mapping(List.of(tap), List.of(), InputValue.of(1f));
        Mapping up = new Mapping(List.of(tap), List.of(), InputValue.of(0f));

        assertEquals(TriggerEvent.STARTED, tick(attack, context, pressed).event(), "a tap on its way");
        attack.beginEvaluation();
        attack.feed(context, up.triggers, up.modifiers, up.raw, TICK);
        ActionInstance cut = attack.endEvaluation(context, TICK, true);
        assertEquals(TriggerEvent.CANCELED, cut.event(), "let go under a menu: cancelled, not fired");
        assertFalse(cut.fires(TriggerEvent.TRIGGERED));

        tick(attack, context, pressed);
        assertEquals(TriggerEvent.TRIGGERED, tick(attack, context, up).event(), "and taps again after");

        ActionRuntime block = new ActionRuntime(new InputActionDef().valueType(InputValueType.BOOL));
        assertEquals(
                TriggerEvent.TRIGGERED, tick(block, context, Mapping.key(1f)).event());
        block.beginEvaluation();
        block.feed(context, List.of(), List.of(), InputValue.of(1f), TICK);
        assertEquals(
                TriggerEvent.COMPLETED,
                block.endEvaluation(context, TICK, true).event(),
                "held as a screen came up: it ends, as vanilla releases every key");
    }

    /**
     * The elapsed clocks, and the reason they reset.
     *
     * <p>They answer "how long has this been held", which is what a charged attack reads. Leaving
     * them running after the action stops would answer with a number from the previous attempt —
     * worse than zero, because it is plausible.
     */
    @Test
    void theElapsedClocksRunWhileTriggeringAndResetWhenItStops() {
        ActionRuntime runtime = new ActionRuntime(new InputActionDef().valueType(InputValueType.BOOL));
        TestContext context = new TestContext();

        tick(runtime, context, Mapping.key(1f));
        ActionInstance after = tick(runtime, context, Mapping.key(1f));
        assertEquals(2 * TICK, after.triggeredSeconds(), 1e-5f);
        assertEquals(2 * TICK, after.elapsedSeconds(), 1e-5f);

        ActionInstance released = tick(runtime, context, Mapping.key(0f));
        assertEquals(0f, released.triggeredSeconds(), 0f);
        assertEquals(0f, released.elapsedSeconds(), 0f);
    }

    /** The action's modifiers run after the mapping's, on the accumulated value. */
    @Test
    void theActionsModifiersRunLast() {
        InputActionDef def = new InputActionDef().valueType(InputValueType.AXIS1);
        ScalarModifier half = new ScalarModifier();
        half.x = 0.5f;
        def.modifier(half);
        ActionRuntime runtime = new ActionRuntime(def);

        // two mappings each contributing 1, accumulated to 1 by HIGHEST_ABSOLUTE, then halved once
        ActionInstance instance = tick(runtime, new TestContext(), Mapping.key(1f), Mapping.key(1f));
        assertEquals(0.5f, instance.value().x(), 1e-5f);
    }

    /**
     * ⚠️ <b>The value is narrowed to the action's type after <i>every</i> modifier, not once at the
     * end.</b>
     *
     * <p>Unreal's wording is "it will be reset to the value type of the associated action <i>before
     * any further processing</i>" — per step, not once at the end. Two swizzles on a
     * one-dimensional action is the case that tells the two apart: each one moves the value onto an
     * axis the action does not have, so the first narrowing destroys it and the second has nothing
     * to move back. Converting only at the end would round-trip it and the modifiers would look like
     * they had not applied at all.
     *
     * <p>⚠️ The first version of this test used a swizzle and a scale, which comes out zero either
     * way — it passed against the mutation it was written to catch.
     */
    @Test
    void theValueIsNarrowedAfterEveryModifierNotOnlyAtTheEnd() {
        InputActionDef def = new InputActionDef().valueType(InputValueType.AXIS1);
        def.modifier(swizzle());
        def.modifier(swizzle());
        ActionRuntime runtime = new ActionRuntime(def);

        ActionInstance instance = tick(runtime, new TestContext(), Mapping.key(1f));
        assertEquals(
                0f,
                instance.value().x(),
                1e-5f,
                "the first swizzle moved it to an axis this action does not have, so it is gone — "
                        + "the second cannot bring it back");
        assertEquals(TriggerState.NONE, instance.state());
    }

    /**
     * A mapping whose only trigger is a chord fires whenever the chord is held — the key it is
     * bound to does not enter into it. Unreal never meets this because it evaluates a mapping only
     * on a frame its key produced an event; this runtime evaluates every mapping every frame, so an
     * author who wants "shift while moving" and writes only the chord gets "moving".
     */
    @Test
    void aChordAloneIsSatisfiedByTheChordAlone() {
        ChordTrigger whileMoving = new ChordTrigger();
        whileMoving.chordAction = "es_move";
        ActionRuntime runtime = new ActionRuntime(new InputActionDef().valueType(InputValueType.BOOL));
        TestContext moving = new TestContext().state("es_move", TriggerState.TRIGGERED);
        Mapping shiftUp = new Mapping(List.of(whileMoving), List.of(), InputValue.of(0f));
        assertEquals(
                TriggerState.TRIGGERED,
                tick(runtime, moving, shiftUp).state(),
                "the key is up and the action fires anyway — the chord is the only trigger there is");
    }

    /** Pressed next to the chord is the tap: once, on the frame the key goes down, while moving. */
    @Test
    void pressedWithAChordFiresOnceOnThePressWhileTheChordHolds() {
        ChordTrigger whileMoving = new ChordTrigger();
        whileMoving.chordAction = "es_move";
        PressedTrigger pressed = new PressedTrigger();
        List<InputTrigger> tap = List.of(pressed, whileMoving);
        ActionRuntime runtime = new ActionRuntime(new InputActionDef().valueType(InputValueType.BOOL));
        TestContext still = new TestContext();
        TestContext moving = new TestContext().state("es_move", TriggerState.TRIGGERED);

        assertEquals(
                TriggerState.NONE,
                tick(runtime, still, new Mapping(tap, List.of(), InputValue.of(0f)))
                        .state());
        assertEquals(
                TriggerState.NONE,
                tick(runtime, still, new Mapping(tap, List.of(), InputValue.of(1f)))
                        .state(),
                "a press while standing still: the chord blocks it");
        tick(runtime, still, new Mapping(tap, List.of(), InputValue.of(0f)));
        ActionInstance onPress = tick(runtime, moving, new Mapping(tap, List.of(), InputValue.of(1f)));
        assertEquals(TriggerState.TRIGGERED, onPress.state(), "the press, while moving");
        // held down: the chord is still satisfied, so the action is watched — Ongoing — but the
        // press is over, so it does not fire again. Ongoing raises neither Started nor Triggered.
        assertEquals(
                TriggerState.ONGOING,
                tick(runtime, moving, new Mapping(tap, List.of(), InputValue.of(1f)))
                        .state(),
                "and holding it down does not fire again");
    }

    private static NegateModifier negate() {
        NegateModifier negate = new NegateModifier();
        negate.y = false;
        negate.z = false;
        return negate;
    }

    private static SwizzleModifier swizzle() {
        SwizzleModifier swizzle = new SwizzleModifier();
        swizzle.order = SwizzleModifier.Order.YXZ;
        return swizzle;
    }
}
