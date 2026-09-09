package com.lowdragmc.entitystudio.gui.editor.view;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the Display Info corner <b>says</b> — the readout as text, which is the half of it that can
 * be wrong in a way a screenshot cannot show.
 *
 * <p>{@link PreviewStats#lines} takes the frame rate rather than asking the client for it, which is
 * what lets this read the very lines the viewport draws with no game under it — the element that
 * draws them ({@link PreviewStatsOverlay}) is a {@code UIElement} and cannot even be loaded here.
 */
class PreviewStatsReadoutTest {

    private static PreviewStats.Source source(float millis, PreviewStats.Counts counts, int particles) {
        return new PreviewStats.Source() {
            @Override
            public float animationMillis() {
                return millis;
            }

            @Override
            public PreviewStats.Counts counts() {
                return counts;
            }

            @Override
            public int particles() {
                return particles;
            }
        };
    }

    @Test
    void itSaysTheFrameRateTheCostAndTheCounts() {
        List<String> lines = PreviewStats.lines(60,
                source(1.25f, new PreviewStats.Counts(120, 300, 2, 41), 7));
        assertEquals(4, lines.size());
        assertEquals("60 fps  anim 1.25 ms", lines.get(0));
        assertEquals("120 tris  300 verts", lines.get(1));
        assertEquals("2 mesh  41 bones", lines.get(2));
        assertEquals("7 particles", lines.get(3));
    }

    /**
     * ⚠️ A viewport that has not been drawn yet has measured nothing, and "0.00 ms" is a different
     * claim from "no reading": one of them says this preview is free.
     */
    @Test
    void anUnmeasuredPreviewSaysSoRatherThanClaimingZero() {
        List<String> lines = PreviewStats.lines(30, source(-1f, PreviewStats.Counts.NONE, -1));
        assertEquals("30 fps  anim -", lines.get(0));
        assertFalse(lines.get(0).contains("0.00"), "not a measurement of zero");
    }

    /**
     * ⚠️ Below a millisecond it is printed to three decimals — that is where these readings live
     * (a clip preview evaluating one animation measures thousandths), and rounded to two of them a
     * real measurement prints as "0.00 ms", which is what nothing-measured looks like.
     */
    @Test
    void aSubMillisecondCostIsStillAReading() {
        List<String> lines = PreviewStats.lines(120, source(0.004f, PreviewStats.Counts.NONE, -1));
        assertEquals("120 fps  anim 0.004 ms", lines.get(0));
        assertEquals("12.50 ms", PreviewStats.cost(12.5f), "and milliseconds are two decimals");
    }

    /** A viewport with no particle scene of its own leaves the line out rather than saying "0". */
    @Test
    void noParticleSceneIsNoParticleLine() {
        List<String> lines = PreviewStats.lines(30, source(0.5f, PreviewStats.Counts.NONE, -1));
        assertEquals(3, lines.size());
        for (String line : lines) {
            assertFalse(line.contains("particle"), line);
        }
    }

    @Test
    void anEmptyParticleSceneStillSaysZero() {
        List<String> lines = PreviewStats.lines(30, source(0.5f, PreviewStats.Counts.NONE, 0));
        assertEquals(4, lines.size());
        assertEquals("0 particles", lines.get(3));
    }

    /** Counts of a real character have to fit the corner they are drawn in. */
    @Test
    void bigCountsAreShortened() {
        assertEquals("0", PreviewStats.compact(0));
        assertEquals("9999", PreviewStats.compact(9999));
        assertEquals("10.0k", PreviewStats.compact(10_000));
        assertEquals("12.3k", PreviewStats.compact(12_345));
        assertEquals("1.20M", PreviewStats.compact(1_200_000));
    }

    @Test
    void theShortenedFormIsNeverLongerThanTheNumber() {
        for (int value : new int[]{0, 1, 999, 9999, 10_000, 123_456, 1_000_000, 12_345_678}) {
            String shortened = PreviewStats.compact(value);
            assertTrue(shortened.length() <= Math.max(4, Integer.toString(value).length()),
                    value + " -> " + shortened);
        }
    }

    /**
     * The smoothing is an average, not a latch: the first reading is taken whole (so the corner says
     * something on the very first frame) and later ones move it.
     */
    @Test
    void theFirstReadingIsTakenWholeAndLaterOnesMoveIt() {
        PreviewStats.Smoothed smoothed = new PreviewStats.Smoothed();
        assertTrue(smoothed.millis() < 0f, "nothing measured yet");
        smoothed.sample(2_000_000L);
        assertEquals(2f, smoothed.millis(), 1e-4f);
        smoothed.sample(12_000_000L);
        assertEquals(3f, smoothed.millis(), 1e-4f, "a tenth of the way to 12");
        for (int i = 0; i < 400; i++) {
            smoothed.sample(12_000_000L);
        }
        assertEquals(12f, smoothed.millis(), 1e-2f, "it gets there");
    }
}
