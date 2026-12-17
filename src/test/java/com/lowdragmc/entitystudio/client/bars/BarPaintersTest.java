package com.lowdragmc.entitystudio.client.bars;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The numbers the looks write and the notches the segmented one cuts. */
class BarPaintersTest {

    @Test
    void notchesCutAtMostTenPiecesAtARoundStep() {
        assertEquals(1f, BarPainters.notchStep(7f));
        assertEquals(1f, BarPainters.notchStep(10f));
        assertEquals(2f, BarPainters.notchStep(20f));
        assertEquals(5f, BarPainters.notchStep(40f));
        assertEquals(10f, BarPainters.notchStep(100f));
        assertEquals(50f, BarPainters.notchStep(300f));
        assertEquals(100f, BarPainters.notchStep(1000f));
        assertEquals(1f, BarPainters.notchStep(0.5f));
    }

    @Test
    void wholeNumbersAsSuchOthersToOnePlace() {
        assertEquals("18", BarText.number(18f));
        assertEquals("17.3", BarText.number(17.333f));
        assertEquals("20", BarText.number(19.96f));
        assertEquals("0", BarText.number(0.04f));
        assertEquals("-2.5", BarText.number(-2.5f));
    }

    @Test
    void colourHelpers() {
        assertEquals(0x80FF0000, BarPainters.argb(0.5f, 0xFF0000) & 0xFFFFFFFF, "alpha 0.5 rounds to 0x80");
        assertEquals(0x00FF0000, BarPainters.argb(-1f, 0xFF0000));
        assertEquals(0x808080, BarPainters.mix(0x000000, 0xFFFFFF, 0.5f) & 0xFEFEFE);
    }
}
