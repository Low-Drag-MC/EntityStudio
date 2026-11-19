package com.lowdragmc.entitystudio.runtime.sequence;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** What is begun once as a sequence plays through its moment, and is not begun again by anything but a seek. */
class BegunTest {

    @Test
    void aMomentPlayedThroughIsReachedOnce() {
        Begun begun = new Begun();
        assertTrue(begun.reaches(0f, 0.05f), "what is keyed at the very start is still to come");
        begun.playedTo(0.05f);
        assertFalse(begun.reaches(0f, 0.1f));
        assertTrue(begun.reaches(0.1f, 0.1f));
    }

    /**
     * A client put back in step with its server is evaluated somewhere else without having played there, which moves
     * nothing: stepped back, what it had played is not played again; stepped forward, what it skipped is still to be.
     */
    @Test
    void beingPutBackInStepNeitherRepeatsNorLoses() {
        Begun begun = new Begun();
        begun.playedTo(1f);

        assertFalse(begun.arrivedAt(0.7f), "it was somewhere already: this is no beginning");
        assertFalse(begun.reaches(0.9f, 0.95f), "stepped back over 0.9, which was played");

        assertFalse(begun.arrivedAt(1.4f));
        assertTrue(begun.reaches(1.2f, 1.45f), "stepped forward over 1.2, which was not");
    }

    @Test
    void aSeekMovesTheMarkEitherWay() {
        Begun begun = new Begun();
        begun.playedTo(2f);

        begun.sought(0.5f);
        assertTrue(begun.reaches(1f, 1.05f), "sent back before it: played again");
        assertTrue(begun.isPast(0.5f), "where it was sent to is not played: it is arrived at");

        begun.sought(3f);
        assertFalse(begun.reaches(2.5f, 3.05f), "sent on past it: never played");

        begun.sought(0f);
        assertTrue(begun.reaches(0f, 0.05f), "sent to the top: its first moment is to come again");
    }

    @Test
    void whereAPlaybackJoinedPartWayBeginsIsNotPlayed() {
        Begun begun = new Begun();
        assertTrue(begun.arrivedAt(2f));
        assertFalse(begun.reaches(1f, 2.05f));
        assertTrue(begun.reaches(2.05f, 2.05f));
    }
}
