package com.lowdragmc.entitystudio.gui.editor.curve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The curve asset editor's grids and snapping (doc 52 research {@code ue-curve-editor.md} §1.6, §5.1): Unreal's
 * {@code FFrameRate::ComputeGridSpacing} for the time lines, the automatic and fixed value lines, the time and value snaps and
 * {@code FText::AsNumber}. Expected values worked out by hand from Unreal's code.
 */
class CurveEditorGridTest {

    private static final double EPS = 1e-9;

    @Test
    void timeSnapsToTheNearestFrameAHalfFrameUp() {
        assertEquals(0.3f, CurveEditorGrid.snapTime(0.26, 10), 1e-7f, "2.6 frames: 3");
        assertEquals(0.2f, CurveEditorGrid.snapTime(0.24, 10), 1e-7f, "2.4 frames: 2");
        assertEquals(
                0.0f, CurveEditorGrid.snapTime(-0.04, 10), 1e-7f, "-0.4 frames: the frame below, -1, and 0.6 of it: 0");
        assertEquals(-0.1f, CurveEditorGrid.snapTime(-0.06, 10), 1e-7f, "-0.6 frames: -1 and 0.4 of it: -1");
        assertEquals(1.0f / 24, CurveEditorGrid.snapTime(0.05, 24), 1e-7f, "1.2 frames at 24: 1");
    }

    @Test
    void valueSnapsToTheNearestLineTheFirstFoundOfTwoAsNear() {
        CurveEditorGrid.Lines lines =
                new CurveEditorGrid.Lines(List.of(0.0, 1.0), Arrays.asList("0", "1"), List.of(0.25, 0.5, 0.75));
        assertEquals(0.5f, CurveEditorGrid.snapValue(0.6, lines));
        assertEquals(0.0f, CurveEditorGrid.snapValue(0.125, lines), "as near 0 as 0.25: the major line, found first");
        assertEquals(0.0f, CurveEditorGrid.snapValue(-5, lines), "beyond the lines: the nearest");
        CurveEditorGrid.Lines none = new CurveEditorGrid.Lines(List.of(), List.of(), List.of());
        assertEquals(0.6f, CurveEditorGrid.snapValue(0.6, none), "no lines: the value itself");
    }

    @Test
    void theAutomaticValueGridIsOneTwoOrFiveTimesAPowerOfTenNearAFifthOfTheHeight() {
        // 100 pixels for 0 … 10: a fifth is 20 px = 2 units, order 1, scale 2 → base 2, 2^1 → a line every 2,
        // four divisions
        CurveEditorGrid.Lines lines = CurveEditorGrid.valueLines(0, 10, 100, 10);
        assertEquals(
                List.of(0.0, 2.0, 4.0, 6.0, 8.0, 10.0),
                lines.major(),
                "from the line at or below to the one at or above");
        assertEquals(List.of("0", "2", "4", "6", "8", "10"), lines.labels());
        assertEquals(18, lines.minor().size(), "three between each major line, past the last one too");
        assertEquals(0.5, lines.minor().get(0), EPS);
        assertEquals(1.0, lines.minor().get(1), EPS);
        assertEquals(1.5, lines.minor().get(2), EPS);
        // a fifth of 100 px at 50 px a unit is 0.4: order 0.1, scale 4 → base 5, 5^0 → a line every 0.1
        CurveEditorGrid.Lines fine = CurveEditorGrid.valueLines(0, 2, 100, 50);
        assertEquals(0.1, fine.major().get(1) - fine.major().get(0), 1e-12);
    }

    @Test
    void aFixedSpacingIsTheMinorStepWithEveryFourthLineMajorAndLabelledWhereLabelsFit() {
        // 0.5 apart, 50 px a unit, 6-pixel labels: they need (6 + 3) / 50 = 0.18 → every 2 (one major step)
        CurveEditorGrid.Lines lines = CurveEditorGrid.fixedValueLines(0, 3, 50, 0.5, 6);
        assertEquals(List.of(0.0, 2.0), lines.major());
        assertEquals(List.of("0", "2"), lines.labels());
        assertEquals(List.of(0.5, 1.0, 1.5, 2.5, 3.0), lines.minor());
        // 2 px a unit: (6 + 3) / 2 = 4.5 → every 6, so 2 and 4 go unlabelled
        CurveEditorGrid.Lines sparse = CurveEditorGrid.fixedValueLines(0, 6, 2, 0.5, 6);
        assertEquals(List.of(0.0, 2.0, 4.0, 6.0), sparse.major());
        assertEquals(Arrays.asList("0", null, null, "6"), sparse.labels());
        CurveEditorGrid.Lines refused = CurveEditorGrid.fixedValueLines(0, 3, 50, 0, 6);
        assertTrue(
                refused.major().isEmpty() && refused.minor().isEmpty(),
                "a spacing of 0 draws nothing (Unreal never stops)");
    }

    @Test
    void theTimeGridIsWholeFramesWhenTheyAreFarEnoughApartElseSeconds() {
        // 80 px a second at 10 fps: 30/80 is under a sixtieth to the -0.169 → frames; 120/80·10 = 15 frames → base 10,
        // 20 frames = 2 s; minor: 2 s in 20 is 8 px (too close), in 4 is 40 px
        CurveEditorGrid.Lines frames = CurveEditorGrid.timeLines(0, 3, 80, 10);
        assertEquals(List.of(0.0, 2.0), frames.major(), "up to, not including, the line at or after the end");
        assertEquals(List.of("0", "2"), frames.labels());
        assertEquals(List.of(0.5, 1.0, 1.5, 2.5, 3.0, 3.5), frames.minor());
        // 10 px a second: seconds; 120/10 = 12 → base 30 → 30 s; minor: 30 in 6 is 50 px
        CurveEditorGrid.Lines seconds = CurveEditorGrid.timeLines(0, 100, 10, 10);
        assertEquals(List.of(0.0, 30.0, 60.0, 90.0), seconds.major());
        assertEquals(20, seconds.minor().size());
        assertEquals(5.0, seconds.minor().getFirst(), 1e-6);
    }

    @Test
    void numbersAreGroupedRoundedHalfToEvenAndCutAtTheirDigits() {
        assertEquals("1,234.568", CurveEditorGrid.asNumber(1234.5678, 3));
        assertEquals("0.5", CurveEditorGrid.asNumber(0.5, 3), "no trailing zeros");
        assertEquals("0", CurveEditorGrid.asNumber(-0.0, 3));
        assertEquals("0", CurveEditorGrid.asNumber(-0.0001, 3), "rounded to nothing: no minus sign");
        assertEquals("0.002", CurveEditorGrid.asNumber(0.0015, 3), "half to even: 2");
        assertEquals("0.002", CurveEditorGrid.asNumber(0.0025, 3), "half to even: 2");
        assertEquals("-12", CurveEditorGrid.asNumber(-12, 6));
    }
}
