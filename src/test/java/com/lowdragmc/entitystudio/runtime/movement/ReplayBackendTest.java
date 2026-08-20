package com.lowdragmc.entitystudio.runtime.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The parts of the ring that are answerable without a world.
 *
 * <p>Everything about <i>replaying</i> needs an entity and lives in
 * {@code MovementBackendGameTest}. What is here is the contract a caller reads before it has
 * anything to correct — and specifically the empty case, because a backend that answered 0 for
 * "oldest correctable tick" instead of -1 would make a correction for tick 0 look serviceable on a
 * mover that has never run.
 */
class ReplayBackendTest {

    @Test
    void aFreshRingRemembersNothing() {
        ReplayBackend backend = new ReplayBackend(8);
        assertEquals(0, backend.recorded());
        assertEquals(-1, backend.earliestTick(), "no tick is correctable yet");
        assertEquals(-1, backend.latestTick(), "and none has been simulated");
        assertNull(backend.snapshotAt(0), "including the one a caller would guess at");
    }

    /**
     * A replay against an empty ring is refused rather than silently doing nothing.
     *
     * <p>The distinction matters to the caller: "I could not" and "there was nothing to do" lead to
     * different next steps, and the second one applied to a correction means dropping it.
     */
    @Test
    void anEmptyRingRefusesEveryTick() {
        ReplayBackend backend = new ReplayBackend(4);
        assertFalse(backend.replayFrom(null, null, 0));
        assertFalse(backend.replayFrom(null, null, -1));
    }

    @Test
    void aRingHasToHaveRoomForAtLeastOneTick() {
        assertThrows(IllegalArgumentException.class, () -> new ReplayBackend(0));
        assertThrows(IllegalArgumentException.class, () -> new ReplayBackend(-1));
    }

    /**
     * Forgetting drops the history but not the numbering.
     *
     * <p>Reusing tick numbers after a forget would let a correction naming an old tick land on a
     * new frame that happens to share its number — the mover would be reset to an unrelated moment
     * and replay somebody else's inputs, which is far worse than the correction being dropped.
     */
    @Test
    void forgettingLeavesNothingCorrectable() {
        ReplayBackend backend = new ReplayBackend(4);
        backend.forget();
        assertEquals(0, backend.recorded());
        assertEquals(-1, backend.latestTick());
    }
}
