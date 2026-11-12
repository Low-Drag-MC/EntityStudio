package com.lowdragmc.entitystudio.runtime.input;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>The five rules for combining triggers, one assertion each.</b>
 *
 * <p>They are stated in a comment on {@code FTriggerStateTracker} ({@code InputAction.h:159}) and
 * implemented in {@code GetState()}. Each is a different sentence about what an action means, and
 * they are the reason "hold half a second while crouching, unless the menu is open" is three
 * objects: the rules compose them, nobody writes the conjunction out.
 */
class TriggerGroupTest {

    /** A trigger that answers whatever it was told to, of whatever kind. */
    private static final class Fixed extends InputTrigger {
        private final TriggerKind kind;
        private final TriggerState answer;

        Fixed(TriggerKind kind, TriggerState answer) {
            this.kind = kind;
            this.answer = answer;
        }

        @Override
        public String id() {
            return "estest:fixed";
        }

        @Override
        public TriggerKind kind() {
            return kind;
        }

        @Override
        public TriggerState update(TriggerContext context, InputValue value, float deltaSeconds) {
            return answer;
        }

        @Override
        public boolean blocks(TriggerState state) {
            return kind == TriggerKind.BLOCKER && state == TriggerState.TRIGGERED;
        }

        @Override
        public InputTrigger copy() {
            return new Fixed(kind, answer);
        }
    }

    private static TriggerState fold(InputTrigger... triggers) {
        TriggerGroup group = new TriggerGroup();
        group.reset();
        return group.evaluate(new TestContext(), List.of(triggers), InputValue.of(true), 0.05f);
    }

    /** No triggers at all: whatever the caller says a bare value means. */
    @Test
    void withNoTriggersTheValueDecides() {
        TriggerGroup group = new TriggerGroup();
        group.reset();
        group.setStateForNoTriggers(TriggerState.TRIGGERED);
        assertEquals(TriggerState.TRIGGERED, group.state());

        group.reset();
        group.setStateForNoTriggers(TriggerState.NONE);
        assertEquals(TriggerState.NONE, group.state());
    }

    /** Explicits are alternatives: one is enough, and none is not. */
    @Test
    void anyExplicitIsEnough() {
        assertEquals(
                TriggerState.TRIGGERED,
                fold(
                        new Fixed(TriggerKind.EXPLICIT, TriggerState.NONE),
                        new Fixed(TriggerKind.EXPLICIT, TriggerState.TRIGGERED)));

        assertEquals(
                TriggerState.ONGOING,
                fold(
                        new Fixed(TriggerKind.EXPLICIT, TriggerState.NONE),
                        new Fixed(TriggerKind.EXPLICIT, TriggerState.ONGOING)),
                "something is alive, so the action is ongoing rather than absent");

        assertEquals(
                TriggerState.NONE,
                fold(
                        new Fixed(TriggerKind.EXPLICIT, TriggerState.NONE),
                        new Fixed(TriggerKind.EXPLICIT, TriggerState.NONE)));
    }

    /** Implicits are conjunctions: all of them, or nothing fires. */
    @Test
    void everyImplicitIsRequired() {
        assertEquals(
                TriggerState.TRIGGERED,
                fold(
                        new Fixed(TriggerKind.IMPLICIT, TriggerState.TRIGGERED),
                        new Fixed(TriggerKind.IMPLICIT, TriggerState.TRIGGERED)));

        assertEquals(
                TriggerState.ONGOING,
                fold(
                        new Fixed(TriggerKind.IMPLICIT, TriggerState.TRIGGERED),
                        new Fixed(TriggerKind.IMPLICIT, TriggerState.ONGOING)),
                "one unmet implicit holds the whole thing at ongoing");
    }

    /** Both kinds present: every implicit AND at least one explicit. */
    @Test
    void bothKindsMeansBothRules() {
        assertEquals(
                TriggerState.TRIGGERED,
                fold(
                        new Fixed(TriggerKind.IMPLICIT, TriggerState.TRIGGERED),
                        new Fixed(TriggerKind.EXPLICIT, TriggerState.NONE),
                        new Fixed(TriggerKind.EXPLICIT, TriggerState.TRIGGERED)));

        assertEquals(
                TriggerState.ONGOING,
                fold(
                        new Fixed(TriggerKind.IMPLICIT, TriggerState.ONGOING),
                        new Fixed(TriggerKind.EXPLICIT, TriggerState.TRIGGERED)),
                "the qualifier is not met yet, so neither is the action");
    }

    /** ⚠️ A blocker overrides everything, including a met explicit. */
    @Test
    void oneBlockerVetoesTheLot() {
        assertEquals(
                TriggerState.NONE,
                fold(
                        new Fixed(TriggerKind.EXPLICIT, TriggerState.TRIGGERED),
                        new Fixed(TriggerKind.IMPLICIT, TriggerState.TRIGGERED),
                        new Fixed(TriggerKind.BLOCKER, TriggerState.TRIGGERED)));
    }

    /**
     * ⚠️ <b>A list of nothing but blockers falls back to what the value means.</b>
     *
     * <p>Unreal's {@code GetState()} would answer {@code Triggered} here — {@code bFoundExplicit}
     * is false and {@code bAllImplicitsTriggered} is vacuously true — and it gets away with it
     * because it never evaluates a mapping whose key did nothing this frame. This runtime does
     * evaluate every active mapping every tick, so without the correction in {@link TriggerGroup}
     * an action whose only trigger is a chord blocker would fire for ever with nothing pressed.
     */
    @Test
    void aListOfOnlyBlockersFallsBackToTheValue() {
        TriggerGroup group = new TriggerGroup();
        group.reset();
        group.evaluate(
                new TestContext(),
                List.of(new Fixed(TriggerKind.BLOCKER, TriggerState.NONE)),
                InputValue.of(false),
                0.05f);
        group.setStateForNoTriggers(TriggerState.NONE);
        assertEquals(TriggerState.NONE, group.state(), "nothing is pressed, so nothing fires");

        group.reset();
        group.evaluate(
                new TestContext(),
                List.of(new Fixed(TriggerKind.BLOCKER, TriggerState.NONE)),
                InputValue.of(true),
                0.05f);
        group.setStateForNoTriggers(TriggerState.TRIGGERED);
        assertEquals(
                TriggerState.TRIGGERED, group.state(), "and \"fire unless X\" still works when the key IS pressed");
    }

    /** The retained-fold comparison: further along wins, and having run beats not having run. */
    @Test
    void theMoreInterestingFoldIsKept() {
        TriggerGroup triggered = new TriggerGroup();
        triggered.reset();
        triggered.evaluate(
                new TestContext(),
                List.of(new Fixed(TriggerKind.EXPLICIT, TriggerState.TRIGGERED)),
                InputValue.of(true),
                0.05f);

        TriggerGroup ongoing = new TriggerGroup();
        ongoing.reset();
        ongoing.evaluate(
                new TestContext(),
                List.of(new Fixed(TriggerKind.EXPLICIT, TriggerState.ONGOING)),
                InputValue.of(true),
                0.05f);

        org.junit.jupiter.api.Assertions.assertTrue(triggered.atLeastAsFarAs(ongoing));
        org.junit.jupiter.api.Assertions.assertFalse(ongoing.atLeastAsFarAs(triggered));
    }
}
