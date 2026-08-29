package com.lowdragmc.entitystudio.runtime.input;

import org.junit.jupiter.api.Test;

import static com.lowdragmc.entitystudio.runtime.input.TriggerState.NONE;
import static com.lowdragmc.entitystudio.runtime.input.TriggerState.ONGOING;
import static com.lowdragmc.entitystudio.runtime.input.TriggerState.TRIGGERED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The whole state machine, transition by transition.</b>
 *
 * <p>Transcribed from {@code UEnhancedPlayerInput::GetTriggerStateChangeEvent}
 * ({@code EnhancedPlayerInput.cpp:120}) rather than derived, and asserted one row at a time, because
 * every one of the nine is a decision somebody could plausibly have made differently and getting one
 * wrong is invisible until an author binds that particular event.
 */
class TriggerEventTest {

    private static void row(TriggerState from, TriggerState to, TriggerEvent.Internal expected) {
        assertEquals(expected, TriggerEvent.transition(from, to), from + " → " + to);
    }

    @Test
    void everyTransitionMatchesUnreals() {
        row(NONE, NONE, TriggerEvent.Internal.NONE);
        row(NONE, ONGOING, TriggerEvent.Internal.STARTED);
        row(NONE, TRIGGERED, TriggerEvent.Internal.STARTED_AND_TRIGGERED);

        row(ONGOING, NONE, TriggerEvent.Internal.CANCELED);
        row(ONGOING, ONGOING, TriggerEvent.Internal.ONGOING);
        row(ONGOING, TRIGGERED, TriggerEvent.Internal.TRIGGERED);

        row(TRIGGERED, NONE, TriggerEvent.Internal.COMPLETED);
        row(TRIGGERED, ONGOING, TriggerEvent.Internal.ONGOING);
        // and NOT Started again — a held button must not re-announce itself every tick
        row(TRIGGERED, TRIGGERED, TriggerEvent.Internal.TRIGGERED);
    }

    /**
     * ⚠️ <b>Nothing → triggered fires both Started and Triggered.</b>
     *
     * <p>The one case a single enum value cannot express, and the one that would break the most
     * common binding there is: a {@code Down} trigger never passes through {@code Ongoing}, so
     * without this an action bound to {@code Started} — "press to jump" — would never fire at all.
     */
    @Test
    void aSameTickStartAndTriggerFiresBoth() {
        TriggerEvent.Internal event = TriggerEvent.transition(NONE, TRIGGERED);

        assertEquals(TriggerEvent.TRIGGERED, event.reported(), "and reports as Triggered");
        assertTrue(event.fires(TriggerEvent.TRIGGERED));
        assertTrue(event.fires(TriggerEvent.STARTED), "the whole point");
        assertFalse(event.fires(TriggerEvent.ONGOING));
        assertFalse(event.fires(TriggerEvent.COMPLETED));
    }

    /** Every other event fires exactly its own binding and no other. */
    @Test
    void everyOtherEventFiresOnlyItself() {
        for (TriggerEvent.Internal event : TriggerEvent.Internal.values()) {
            if (event == TriggerEvent.Internal.STARTED_AND_TRIGGERED) {
                continue;
            }
            for (TriggerEvent bound : TriggerEvent.values()) {
                assertEquals(bound == event.reported(), event.fires(bound), event + " vs " + bound);
            }
        }
    }
}
