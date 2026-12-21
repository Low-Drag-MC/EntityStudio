package com.lowdragmc.entitystudio.runtime.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** How a damage number is written, and how it moves. */
class DamageNumbersTest {

    @Test
    void aWholeNumberIsWrittenWithoutPlaces() {
        assertEquals("12", DamageNumbers.format(12f, 1, false));
        assertEquals("12", DamageNumbers.format(12.01f, 1, false));
        assertEquals("4.5", DamageNumbers.format(4.5f, 1, false));
        assertEquals("4.5", DamageNumbers.format(4.5f, 2, false));
        assertEquals("4.25", DamageNumbers.format(4.25f, 2, false));
        assertEquals("4.3", DamageNumbers.format(4.25f, 1, false));
        assertEquals("5", DamageNumbers.format(4.5f, 0, false));
        assertEquals("0.3", DamageNumbers.format(0.3f, 1, false));
    }

    @Test
    void aHealIsWrittenWithAPlus() {
        assertEquals("+3", DamageNumbers.format(3f, 1, true));
        assertEquals("+0.5", DamageNumbers.format(0.5f, 1, true));
    }

    @Test
    void placesAreKeptInRangeAndNothingIsNoNumber() {
        assertEquals("4.25", DamageNumbers.format(4.25f, 7, false));
        assertEquals("4", DamageNumbers.format(4.25f, -3, false));
        assertEquals("", DamageNumbers.format(Float.NaN, 1, false));
        assertEquals("", DamageNumbers.format(Float.POSITIVE_INFINITY, 1, false));
        assertEquals("-2", DamageNumbers.format(-2f, 1, false));
        assertEquals("1000000", DamageNumbers.format(1_000_000f, 1, false));
    }

    @Test
    void aRiseGoesStraightUpAndFades() {
        float[] at = new float[4];
        DamageNumberMotion.RISE.sample(0f, 20f, 1f, at);
        assertEquals(0f, at[1], 1e-5);
        assertEquals(1f, at[3], 1e-5);
        DamageNumberMotion.RISE.sample(0.5f, 20f, 1f, at);
        assertEquals(0f, at[0], 1e-5);
        assertEquals(-10f, at[1], 1e-5);
        assertEquals(1f, at[2], 1e-5);
        DamageNumberMotion.RISE.sample(1f, 20f, 1f, at);
        assertEquals(-20f, at[1], 1e-5);
        assertEquals(0f, at[3], 1e-5);
        DamageNumberMotion.RISE.sample(0.8f, 20f, 1f, at);
        assertEquals(0.5f, at[3], 1e-4);
    }

    @Test
    void aPopStartsLargeAndOnlyRisesOnceBackToSize() {
        float[] at = new float[4];
        DamageNumberMotion.POP.sample(0f, 20f, 1f, at);
        assertEquals(DamageNumberMotion.POP_SCALE, at[2], 1e-5);
        assertEquals(0f, at[1], 1e-5);
        DamageNumberMotion.POP.sample(DamageNumberMotion.POP_PART, 20f, 1f, at);
        assertEquals(1f, at[2], 1e-5);
        assertEquals(0f, at[1], 1e-5);
        DamageNumberMotion.POP.sample(1f, 20f, 1f, at);
        assertEquals(-20f, at[1], 1e-5);
        assertEquals(DamageNumberMotion.POP_PART, DamageNumberMotion.POP.resumeAt(), 0f);
        assertEquals(0f, DamageNumberMotion.RISE.resumeAt(), 0f);
    }

    @Test
    void anArcGoesToItsSideRisesAndComesDown() {
        float[] at = new float[4];
        DamageNumberMotion.ARC.sample(0.4f, 20f, -1f, at);
        assertTrue(at[0] < 0f, "thrown to the left");
        assertTrue(at[1] < 0f, "still above where it started");
        float risen = at[1];
        DamageNumberMotion.ARC.sample(1f, 20f, -1f, at);
        assertTrue(at[1] > risen, "come down again");
        DamageNumberMotion.ARC.sample(0.4f, 20f, 1f, at);
        assertTrue(at[0] > 0f, "thrown to the right");
    }

    @Test
    void lifeOutsideItsSpanIsHeldAtTheEnds() {
        float[] at = new float[4];
        DamageNumberMotion.RISE.sample(-1f, 20f, 1f, at);
        assertEquals(0f, at[1], 1e-5);
        DamageNumberMotion.RISE.sample(3f, 20f, 1f, at);
        assertEquals(-20f, at[1], 1e-5);
        assertFalse(at[3] > 0f);
    }

    @Test
    void aPopKnowsItsClasses() {
        DamageNumbers.Pop pop = new DamageNumbers.Pop(1, 0, 0, 0, 3f, "", "fire crit dealt");
        assertTrue(pop.has("crit"));
        assertTrue(pop.has("fire"));
        assertFalse(pop.has("fir"));
        assertTrue(pop.isNumber());
        assertFalse(new DamageNumbers.Pop(1, 0, 0, 0, Float.NaN, "es.damage_numbers.blocked", "blocked").isNumber());
    }
}
