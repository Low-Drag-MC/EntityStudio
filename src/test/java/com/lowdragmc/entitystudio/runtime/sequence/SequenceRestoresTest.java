package com.lowdragmc.entitystudio.runtime.sequence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Playbacks overlapping on one thing put back what it was before the first of them. */
class SequenceRestoresTest {

    /** Equal to every other of its kind, as an entity is to its copy on the other side. */
    private static final class Body {

        @Override
        public boolean equals(Object other) {
            return other instanceof Body;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }

    @Test
    void theLastOfTwoToFinishPutsBackWhatItWasBeforeTheFirst() {
        Object body = new Object();
        SequenceRestores.capture(body, "speed", () -> 1.0);
        // the second would capture what the first wrote (5.0), but finds the first's capture and is not asked
        SequenceRestores.capture(body, "speed", () -> 5.0);

        assertNull(SequenceRestores.<Double>release(body, "speed"), "the first to finish: the other still has it");
        assertEquals(1.0, SequenceRestores.<Double>release(body, "speed"));
    }

    @Test
    void whicheverOrderTheyFinishIn() {
        Object body = new Object();
        SequenceRestores.capture(body, "speed", () -> 1.0);
        SequenceRestores.capture(body, "speed", () -> 5.0);
        SequenceRestores.capture(body, "speed", () -> 9.0);

        assertNull(SequenceRestores.<Double>release(body, "speed"));
        assertNull(SequenceRestores.<Double>release(body, "speed"));
        assertEquals(1.0, SequenceRestores.<Double>release(body, "speed"));
    }

    @Test
    void onceGivenBackItIsCapturedAfresh() {
        Object body = new Object();
        SequenceRestores.capture(body, "speed", () -> 1.0);
        assertEquals(1.0, SequenceRestores.<Double>release(body, "speed"));

        SequenceRestores.capture(body, "speed", () -> 2.0);
        assertEquals(2.0, SequenceRestores.<Double>release(body, "speed"));
        assertNull(SequenceRestores.<Double>release(body, "speed"), "released more often than captured");
    }

    @Test
    void eachThingOfABodyIsItsOwn() {
        Object body = new Object();
        SequenceRestores.capture(body, "speed", () -> 1.0);
        SequenceRestores.capture(body, "size", () -> 3.0);

        assertEquals(3.0, SequenceRestores.<Double>release(body, "size"));
        assertEquals(1.0, SequenceRestores.<Double>release(body, "speed"));
    }

    @Test
    void twoBodiesThatAreEqualAreStillTwo() {
        Body here = new Body();
        Body there = new Body();
        AtomicInteger asked = new AtomicInteger();
        SequenceRestores.capture(here, "place", () -> "here " + asked.incrementAndGet());
        SequenceRestores.capture(there, "place", () -> "there " + asked.incrementAndGet());

        assertEquals(2, asked.get(), "each is asked what it is: neither is the other's second capture");
        assertEquals("here 1", SequenceRestores.<String>release(here, "place"));
        assertEquals("there 2", SequenceRestores.<String>release(there, "place"));
    }
}
