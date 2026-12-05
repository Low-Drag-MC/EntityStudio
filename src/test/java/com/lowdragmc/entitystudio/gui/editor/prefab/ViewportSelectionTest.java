package com.lowdragmc.entitystudio.gui.editor.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Which object a click means, given what was drawn round it; the drawing itself is {@code es_viewport_selection}'s. */
class ViewportSelectionTest {

    private static final int SIZE = 2 * ViewportSelection.REACH + 1;

    private static int[] region() {
        return new int[SIZE * SIZE];
    }

    private static void set(int[] found, int x, int y, int id) {
        found[y * SIZE + x] = id;
    }

    @Test
    @DisplayName("what is under the cursor wins, whatever is nearer round it")
    void underTheCursor() {
        int[] found = region();
        int c = ViewportSelection.REACH;
        set(found, c, c, 3);
        set(found, c + 1, c, 7);
        assertEquals(3, ViewportSelection.nearest(found, SIZE, SIZE, c, c));
    }

    @Test
    @DisplayName("nothing under the cursor: the nearest drawn within reach, not the first in the rows")
    void nearestWithinReach() {
        int[] found = region();
        int c = ViewportSelection.REACH;
        set(found, 0, 0, 5);
        set(found, c + 2, c, 9);
        assertEquals(9, ViewportSelection.nearest(found, SIZE, SIZE, c, c));
    }

    @Test
    @DisplayName("nothing drawn round it: nothing")
    void nothing() {
        int c = ViewportSelection.REACH;
        assertEquals(0, ViewportSelection.nearest(region(), SIZE, SIZE, c, c));
    }

    @Test
    @DisplayName("a region cut short by the viewport's edge, the cursor off its middle")
    void clippedRegion() {
        // the cursor two pixels from the left edge: the region starts at the edge, three columns short
        int width = SIZE - 3;
        int[] found = new int[width * SIZE];
        found[ViewportSelection.REACH * width + width - 1] = 4;
        found[ViewportSelection.REACH * width] = 6;
        assertEquals(6, ViewportSelection.nearest(found, width, SIZE, 2, ViewportSelection.REACH));
    }
}
