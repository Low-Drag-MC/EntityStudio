package com.lowdragmc.entitystudio.client.bars;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.runtime.combat.HUDPlace;
import org.junit.jupiter.api.Test;

/** The numbers the looks write, the notches the segmented one cuts, and where the columns over the hotbar are. */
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

    /** On a 640 × 360 screen, with vanilla's count of a side at its first 39: where the hearts and the food are. */
    @Test
    void theColumnsAreWhereVanillasHeartsAndFoodAre() {
        var left = new BarPainters.Spot(HUDPlace.LEFT, 640, 360, 39);
        assertEquals(320 - 91, left.columnX(), "the hearts start where the hotbar does");
        assertEquals(81, left.columnWidth(), "ten hearts wide");
        assertEquals(360 - 39 + 9, left.columnBottom(), "a row of hearts drawn 39 up ends 9 below");
        var right = new BarPainters.Spot(HUDPlace.RIGHT, 640, 360, 39);
        assertEquals(320 + 91, right.columnX() + right.columnWidth(), "the food ends where the hotbar does");
        var wide = new BarPainters.Spot(HUDPlace.WIDE, 640, 360, 49);
        assertEquals(320 - 91, wide.columnX());
        assertEquals(182, wide.columnWidth(), "the whole hotbar");
        assertEquals(360 - 49 + 9, wide.columnBottom(), "a row higher, ten up");
    }
}
