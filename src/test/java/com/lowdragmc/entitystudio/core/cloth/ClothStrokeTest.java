package com.lowdragmc.entitystudio.core.cloth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Where a held brush dabs as the cursor moves over the cloth (doc 72 §5): evenly along the way between two frames on the
 * cloth, and never across a gap it did not pass over — off the cloth and back, or a jump further than the brush.
 */
class ClothStrokeTest {

    private static final float SPACING = 0.25f;
    private static final float MAX_GAP = 2;

    private final List<float[]> dabs = new ArrayList<>();
    private final ClothStroke.Dab record = (x, y, z) -> dabs.add(new float[] {x, y, z});

    @Test
    void aDragDabsEvenlyAlongTheWay() {
        ClothStroke stroke = new ClothStroke();
        stroke.begin(0, 0, 0, record);
        stroke.moveTo(0.1f, 0, 0, SPACING, MAX_GAP, record);
        assertEquals(1, dabs.size(), "not yet a spacing away: only the first dab");
        stroke.moveTo(1, 0, 0, SPACING, MAX_GAP, record);
        assertEquals(5, dabs.size());
        for (int k = 1; k < 5; k++) {
            assertEquals(0.25f * k, dabs.get(k)[0], 1e-6f);
        }
    }

    @Test
    void offTheClothAndBackStartsAgainWhereItCameBack() {
        ClothStroke stroke = new ClothStroke();
        stroke.begin(0, 0, 0, record);
        stroke.off();
        stroke.moveTo(1, 0, 0, SPACING, MAX_GAP, record);
        assertEquals(2, dabs.size(), "nothing painted over the way it was off the cloth");
        assertEquals(1, dabs.get(1)[0], 1e-6f, "a dab where it came back");
        // and on from there as before
        stroke.moveTo(1.5f, 0, 0, SPACING, MAX_GAP, record);
        assertEquals(4, dabs.size());
        assertEquals(1.25f, dabs.get(2)[0], 1e-6f);
    }

    @Test
    void letGoTheStrokeEndsWhereTheCursorIs() {
        ClothStroke stroke = new ClothStroke();
        stroke.begin(0, 0, 0, record);
        stroke.moveTo(0.3f, 0, 0, SPACING, MAX_GAP, record);
        assertEquals(0.25f, dabs.getLast()[0], 1e-6f, "dabs a spacing apart: the last short of the cursor");
        stroke.end(0.3f, 0, 0, MAX_GAP, record);
        assertEquals(3, dabs.size());
        assertEquals(0.3f, dabs.getLast()[0], 1e-6f, "the end painted, not a spacing short of it");
        // let go where the last dab already is: nothing more
        stroke.end(0.3f, 0, 0, MAX_GAP, record);
        assertEquals(3, dabs.size());
    }

    @Test
    void letGoOffTheClothPaintsNothingMore() {
        ClothStroke stroke = new ClothStroke();
        stroke.begin(0, 0, 0, record);
        stroke.moveTo(0.3f, 0, 0, SPACING, MAX_GAP, record);
        stroke.off();
        stroke.end(5, 0, 0, MAX_GAP, record);
        assertEquals(2, dabs.size());
    }

    @Test
    void aJumpFurtherThanTheGapIsNotFilled() {
        ClothStroke stroke = new ClothStroke();
        stroke.begin(0, 0, 0, record);
        // from one side of a skirt to the other in one frame
        stroke.moveTo(5, 0, 0, SPACING, MAX_GAP, record);
        assertEquals(2, dabs.size());
        assertEquals(5, dabs.get(1)[0], 1e-6f);
    }
}
