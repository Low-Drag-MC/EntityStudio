package com.lowdragmc.entitystudio.runtime.sequence.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** When a binding with a lifetime track is there, and where it came in. */
class LifetimeTrackTest {

    private final LifetimeTrack track = LifetimeTrack.of(
            new LifetimeTrack.Section(1f, 1f),
            // runs on from the first without a gap
            new LifetimeTrack.Section(2f, 0.5f),
            new LifetimeTrack.Section(4f, 1f));

    @Test
    void thereInsideItsSectionsTheStartIncludedTheEndNot() {
        assertFalse(track.isThereAt(0.5f));
        assertTrue(track.isThereAt(1f), "from the start");
        assertTrue(track.isThereAt(2.25f));
        assertFalse(track.isThereAt(2.5f), "not at the end");
        assertFalse(track.isThereAt(3f), "between stretches");
        assertTrue(track.isThereAt(4.5f));
    }

    @Test
    void itCameInAtTheStartOfTheStretchItIsIn() {
        assertEquals(1f, track.cameAt(1.5f));
        assertEquals(1f, track.cameAt(2.25f), "two sections end to end are one stretch");
        assertEquals(4f, track.cameAt(4.5f));
        assertEquals(4f, track.cameAt(4f), "at its very start");
    }

    @Test
    void noSectionsIsNeverThere() {
        assertFalse(new LifetimeTrack(List.of()).isThereAt(0f));
    }
}
