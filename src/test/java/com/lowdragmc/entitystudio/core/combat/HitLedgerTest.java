package com.lowdragmc.entitystudio.core.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import org.junit.jupiter.api.Test;

/**
 * {@link HitLedger}: the three counting rules of an attack window, on their own — design doc 32
 * §3.2's {@code reHitSeconds} / {@code maxHits} rows, and the one that is not a row.
 */
class HitLedgerTest {

    private final Object a = new Object();
    private final Object b = new Object();

    @Test
    void aTargetIsHitOncePerWindowByDefault() {
        HitLedger ledger = new HitLedger();
        assertFalse(ledger.hasHit(a));
        assertTrue(ledger.admit(a, 0f, 0), "the first contact is a hit");
        assertTrue(ledger.hasHit(a));
        assertFalse(ledger.admit(a, 0f, 0), "the same tick again: the body's second volume");
        ledger.advance(1f);
        assertFalse(ledger.admit(a, 0f, 0), "and a second later: the blade still in the body");
        assertTrue(ledger.admit(b, 0f, 0), "another target is its own count");
        assertEquals(2, ledger.hits());
    }

    @Test
    void aReHitIntervalLetsTheSameTargetBeHitAgainAfterThatLong() {
        HitLedger ledger = new HitLedger();
        assertTrue(ledger.admit(a, 0.5f, 0));
        ledger.advance(0.3f);
        assertFalse(ledger.admit(a, 0.5f, 0), "too soon");
        ledger.advance(0.2f);
        assertTrue(ledger.admit(a, 0.5f, 0), "exactly the interval: again");
        assertFalse(ledger.admit(a, 0.5f, 0), "and the clock restarts from that hit");
        assertEquals(2, ledger.hits());
    }

    /** ⚠️ The rule that is not a row: however many volumes of one body a sweep meets, one hit. */
    @Test
    void twoContactsOnOneTargetInOneTickAreOneHitEvenUnderATinyInterval() {
        HitLedger ledger = new HitLedger();
        assertTrue(ledger.admit(a, 0.01f, 0), "the chest");
        assertFalse(ledger.admit(a, 0.01f, 0), "the head, same tick: no time has passed");
        ledger.advance(0.05f);
        assertTrue(ledger.admit(a, 0.01f, 0), "next tick: a re-hit");
    }

    /**
     * ⚠️ The window's clock is a sum of tick steps, and in floats the sum of four 0.05s need not reach 0.2:
     * an interval of whole ticks has to come due on the tick it is due, however the steps add up.
     */
    @Test
    void anIntervalOfWholeTicksComesDueOnItsTick() {
        for (int ticks = 1; ticks <= 10; ticks++) {
            HitLedger ledger = new HitLedger();
            float interval = ticks * 0.05f;
            int hits = 0;
            for (int tick = 0; tick < 50; tick++) {
                if (ledger.admit(a, interval, 0)) {
                    hits++;
                }
                ledger.advance(0.05f);
            }
            assertEquals(49 / ticks + 1, hits, "every " + ticks + " ticks over fifty, from the first");
        }
    }

    @Test
    void maxHitsCapsTheWindowAcrossTargets() {
        HitLedger ledger = new HitLedger();
        assertTrue(ledger.admit(a, 0f, 2));
        assertTrue(ledger.admit(b, 0f, 2));
        assertFalse(ledger.admit(new Object(), 0f, 2), "the third target is over the cap");
        assertFalse(ledger.hasHit(new Object()));
        assertEquals(2, ledger.hits());
        assertTrue(ledger.admit(new Object(), 0f, 0), "0 is no cap");
    }

    @Test
    void resetForgetsEverything() {
        HitLedger ledger = new HitLedger();
        ledger.admit(a, 0f, 0);
        ledger.advance(2f);
        ledger.reset();
        assertEquals(0, ledger.hits());
        assertEquals(0f, ledger.now());
        assertFalse(ledger.hasHit(a));
        assertTrue(ledger.admit(a, 0f, 0), "a new window hits it again");
    }

    @Test
    void timeDoesNotRunBackwards() {
        HitLedger ledger = new HitLedger();
        ledger.advance(1f);
        ledger.advance(-5f);
        assertEquals(1f, ledger.now(), "a negative step is ignored, not applied");
    }

    /**
     * ⚠️ A window that runs for a hundred ticks and keeps grazing the same body must not cost a map
     * entry per tick — the ledger is the one thing in the sweep loop that could allocate per
     * contact.
     */
    @Test
    void aSeenTargetCostsNothingToRefuse() {
        var threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        HitLedger ledger = new HitLedger();
        ledger.admit(a, 0.05f, 0);
        ledger.admit(b, 0.05f, 0);
        for (int i = 0; i < 1000; i++) { // warm up
            ledger.advance(0.05f);
            ledger.admit(a, 0.05f, 0);
            ledger.admit(b, 0f, 0);
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 10_000; i++) {
            ledger.advance(0.05f);
            ledger.admit(a, 0.05f, 0); // a re-hit every tick: an existing key rewritten
            ledger.admit(b, 0f, 0); // refused every tick
            ledger.hasHit(b);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;
        assertTrue(allocated < 16_000, "ten thousand ticks allocated " + allocated + " bytes");
    }
}
