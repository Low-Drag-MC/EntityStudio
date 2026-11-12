package com.lowdragmc.entitystudio.core.clip;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Blend space weight solving (design doc 06 §5.7): 1D bracketing, 2D barycentric, projection
 * outside the hull, and the degenerate layouts that have to fall back to a line instead of failing.
 */
class BlendSpaceTriangulationTest {

    private static final float EPS = 1e-4f;

    private static BlendSpace oneD(float... positions) {
        List<BlendSpace.Sample> samples = new ArrayList<>();
        for (int i = 0; i < positions.length; i++) {
            samples.add(new BlendSpace.Sample("clip" + i, positions[i], 0f));
        }
        return new BlendSpace("bs", new BlendSpace.Axis("Speed", 0f, 600f), null, samples);
    }

    private static float[] solve(BlendSpace space, float x, float y) {
        float[] out = new float[space.sampleCount()];
        BlendSpaceTriangulation.of(space).solve(x, y, out);
        return out;
    }

    private static void assertSumsToOne(float[] weights) {
        float sum = 0f;
        for (float weight : weights) {
            sum += weight;
            assertTrue(weight >= -EPS, "negative weight: " + weight);
        }
        assertEquals(1f, sum, EPS, "weights must sum to 1");
    }

    // ---- 1D

    @Test
    void oneDimensionalBlendsTheBracketingPair() {
        BlendSpace space = oneD(0f, 200f, 600f); // idle, walk, run
        float[] w = solve(space, 100f, 0f);
        assertSumsToOne(w);
        assertEquals(0.5f, w[0], EPS);
        assertEquals(0.5f, w[1], EPS);
        assertEquals(0f, w[2], EPS);

        w = solve(space, 400f, 0f);
        assertEquals(0f, w[0], EPS);
        assertEquals(0.5f, w[1], EPS);
        assertEquals(0.5f, w[2], EPS);
    }

    @Test
    void oneDimensionalClampsOutsideTheRange() {
        BlendSpace space = oneD(0f, 200f, 600f);
        assertArrayEquals(new float[] {1f, 0f, 0f}, solve(space, -50f, 0f), EPS);
        assertArrayEquals(new float[] {0f, 0f, 1f}, solve(space, 9999f, 0f), EPS);
    }

    @Test
    void oneDimensionalHitsSamplesExactly() {
        BlendSpace space = oneD(0f, 200f, 600f);
        assertArrayEquals(new float[] {0f, 1f, 0f}, solve(space, 200f, 0f), EPS);
    }

    /** Samples entered out of order must still blend by position, not by index. */
    @Test
    void oneDimensionalIgnoresSampleOrder() {
        BlendSpace space = oneD(600f, 0f, 200f);
        float[] w = solve(space, 100f, 0f);
        assertEquals(0.5f, w[1], EPS, "the 0-speed sample");
        assertEquals(0.5f, w[2], EPS, "the 200-speed sample");
        assertEquals(0f, w[0], EPS);
    }

    @Test
    void duplicatePositionsDoNotDivideByZero() {
        BlendSpace space = oneD(0f, 200f, 200f, 600f);
        float[] w = solve(space, 200f, 0f);
        assertSumsToOne(w);
        assertTrue(w[1] + w[2] > 0.99f, "all weight on the duplicated position");
    }

    // ---- 2D

    private static BlendSpace square() {
        // a unit-ish square: four corners of (Speed 0..600) x (Direction -180..180)
        return new BlendSpace(
                "bs",
                new BlendSpace.Axis("Speed", 0f, 600f),
                new BlendSpace.Axis("Direction", -180f, 180f),
                List.of(
                        new BlendSpace.Sample("a", 0f, -180f),
                        new BlendSpace.Sample("b", 600f, -180f),
                        new BlendSpace.Sample("c", 0f, 180f),
                        new BlendSpace.Sample("d", 600f, 180f)));
    }

    @Test
    void twoDimensionalTriangulates() {
        BlendSpaceTriangulation triangulation = BlendSpaceTriangulation.of(square());
        assertFalse(triangulation.isOneDimensional());
        assertEquals(2, triangulation.triangleCount(), "a square is two triangles");
    }

    @Test
    void twoDimensionalHitsCornersExactly() {
        BlendSpace space = square();
        assertArrayEquals(new float[] {1f, 0f, 0f, 0f}, solve(space, 0f, -180f), EPS);
        assertArrayEquals(new float[] {0f, 0f, 0f, 1f}, solve(space, 600f, 180f), EPS);
    }

    @Test
    void twoDimensionalCentreSpreadsAcrossTheTriangle() {
        float[] w = solve(square(), 300f, 0f);
        assertSumsToOne(w);
        // dead centre of a square split into two triangles: the diagonal pair takes half each
        int nonZero = 0;
        for (float weight : w) {
            if (weight > EPS) {
                nonZero++;
            }
        }
        assertTrue(nonZero >= 2 && nonZero <= 3, "barycentric uses at most 3 samples, got " + nonZero);
    }

    @Test
    void outsideTheHullProjectsOntoTheNearestEdge() {
        BlendSpace space = square();
        // far beyond +Speed at mid direction: should land on the b–d edge, halfway
        float[] w = solve(space, 9999f, 0f);
        assertSumsToOne(w);
        assertEquals(0f, w[0], EPS, "the far corners contribute nothing");
        assertEquals(0f, w[2], EPS);
        assertEquals(0.5f, w[1], 0.05f);
        assertEquals(0.5f, w[3], 0.05f);
    }

    /** Axes with wildly different ranges must not skew the blend — everything solves in unit space. */
    @Test
    void axisRangesAreNormalized() {
        BlendSpace space = new BlendSpace(
                "bs",
                new BlendSpace.Axis("Speed", 0f, 600f),
                new BlendSpace.Axis("Lean", -1f, 1f),
                List.of(
                        new BlendSpace.Sample("a", 0f, -1f),
                        new BlendSpace.Sample("b", 600f, -1f),
                        new BlendSpace.Sample("c", 0f, 1f),
                        new BlendSpace.Sample("d", 600f, 1f)));
        // the same relative position as the square test → the same weights
        float[] w = solve(space, 300f, 0f);
        assertSumsToOne(w);
        float[] reference = solve(square(), 300f, 0f);
        assertArrayEquals(reference, w, EPS);
    }

    // ---- degenerate layouts

    @Test
    void collinearSamplesInA2DSpaceFallBackToALine() {
        BlendSpace space = new BlendSpace(
                "bs",
                new BlendSpace.Axis("X", 0f, 100f),
                new BlendSpace.Axis("Y", 0f, 100f),
                List.of(
                        new BlendSpace.Sample("a", 0f, 50f),
                        new BlendSpace.Sample("b", 50f, 50f),
                        new BlendSpace.Sample("c", 100f, 50f)));
        BlendSpaceTriangulation triangulation = BlendSpaceTriangulation.of(space);
        assertTrue(triangulation.isOneDimensional(), "a line of samples cannot be triangulated");

        float[] w = solve(space, 25f, 50f);
        assertSumsToOne(w);
        assertEquals(0.5f, w[0], EPS);
        assertEquals(0.5f, w[1], EPS);
    }

    @Test
    void twoSamplesInA2DSpaceBlendAlongTheirLine() {
        BlendSpace space = new BlendSpace(
                "bs",
                new BlendSpace.Axis("X", 0f, 100f),
                new BlendSpace.Axis("Y", 0f, 100f),
                List.of(new BlendSpace.Sample("a", 0f, 0f), new BlendSpace.Sample("b", 100f, 100f)));
        float[] w = solve(space, 50f, 50f);
        assertSumsToOne(w);
        assertEquals(0.5f, w[0], EPS);
        assertEquals(0.5f, w[1], EPS);
    }

    @Test
    void singleSampleTakesEverything() {
        BlendSpace space = oneD(300f);
        assertArrayEquals(new float[] {1f}, solve(space, 0f, 0f), EPS);
        assertArrayEquals(new float[] {1f}, solve(space, 9999f, 0f), EPS);
    }

    // ---- Wrap Input

    /** Straight back at both ends, straight ahead in the middle — a Direction axis. */
    private static BlendSpace direction(boolean wrap) {
        return new BlendSpace(
                "bs",
                new BlendSpace.Axis("Direction", -180f, 180f).withWrapInput(wrap),
                null,
                List.of(
                        new BlendSpace.Sample("back", -180f, 0f),
                        new BlendSpace.Sample("forward", 0f, 0f),
                        new BlendSpace.Sample("back", 180f, 0f)));
    }

    /**
     * A query past the end of a wrapping axis comes back in at the other end — 190 is −170, between
     * the back sample at −180 and the forward one — where an axis that does not wrap pins it to the
     * end it passed. Unreal's {@code GetClampedAndWrappedBlendInput}, ahead of the grid lookup.
     */
    @Test
    void aWrappingAxisFoldsAQueryPastItsEndOntoTheOtherEdge() {
        float[] folded = solve(direction(true), 190f, 0f);
        assertSumsToOne(folded);
        assertEquals(170f / 180f, folded[0], EPS);
        assertEquals(10f / 180f, folded[1], EPS);
        assertEquals(0f, folded[2], EPS);

        assertArrayEquals(new float[] {0f, 0f, 1f}, solve(direction(false), 190f, 0f), EPS);
    }

    /** Unreal's {@code FMath::Wrap}: inclusive at both ends, whole turns out land on the end they came from. */
    @Test
    void wrappingKeepsBothEndsAndFoldsWholeTurns() {
        BlendSpace.Axis axis = new BlendSpace.Axis("Direction", -180f, 180f).withWrapInput(true);
        assertEquals(180f, axis.wrap(180f), 0f, "+180 is in range and stays");
        assertEquals(-180f, axis.wrap(-180f), 0f, "and so is −180");
        assertEquals(-170f, axis.wrap(190f), EPS);
        assertEquals(170f, axis.wrap(-190f), EPS);
        assertEquals(180f, axis.wrap(540f), EPS, "a whole turn past +180 is +180");
        assertEquals(-180f, axis.wrap(-540f), EPS);
        assertEquals(10f, axis.wrap(730f), EPS, "two turns and ten degrees");
        assertEquals(
                180f, axis.withWrapInput(false).clampOrWrap(190f), 0f, "and an axis that does not wrap clamps instead");
    }

    @Test
    void emptySpaceProducesNoWeights() {
        BlendSpace space = BlendSpace.empty("bs");
        float[] out = new float[0];
        BlendSpaceTriangulation.of(space).solve(0f, 0f, out); // must not throw
        assertEquals(0, out.length);
    }

    /** Every query, anywhere, must produce a usable weight set — no NaN, no gaps, no negatives. */
    @Test
    void everyQueryInAndAroundTheSpaceIsWellFormed() {
        BlendSpace space = square();
        BlendSpaceTriangulation triangulation = BlendSpaceTriangulation.of(space);
        float[] out = new float[space.sampleCount()];
        for (float x = -200f; x <= 800f; x += 37f) {
            for (float y = -300f; y <= 300f; y += 23f) {
                triangulation.solve(x, y, out);
                for (float weight : out) {
                    assertFalse(Float.isNaN(weight), "NaN at " + x + "," + y);
                }
                assertSumsToOne(out);
            }
        }
    }
}
