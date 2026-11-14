package com.lowdragmc.entitystudio.runtime.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The measurement update rates are chosen from — Unreal's {@code ComputeBoundsScreenRadiusSquared},
 * in blocks instead of centimetres.
 */
class ESScreenProjectionTest {

    /** Minecraft's default 70° vertical field of view: {@code 0.5 / tan(35°)}. */
    private static final float DEFAULT_VIEW = 0.5f / (float) Math.tan(Math.toRadians(35));

    /** Half the height of an ordinary player-sized entity. */
    private static final float PLAYER = 0.9f;

    @Test
    void theProjectionScaleIsTheLargerAxis() {
        // a wide window: the vertical term is the bigger one, so it decides
        assertEquals(0.7f, ESScreenProjection.screenMultiple(0.8f, 1.4f), 1e-6f);
        assertEquals(0.6f, ESScreenProjection.screenMultiple(1.2f, 0.9f), 1e-6f);
    }

    @Test
    void itFallsOffWithTheSquareOfDistance() {
        float near = ESScreenProjection.radiusSquared(0, 0, 10, PLAYER, DEFAULT_VIEW);
        float far = ESScreenProjection.radiusSquared(0, 0, 20, PLAYER, DEFAULT_VIEW);
        assertEquals(near / 4f, far, near * 1e-5f);
    }

    @Test
    void itGrowsWithTheSquareOfSize() {
        float small = ESScreenProjection.radiusSquared(0, 0, 10, 1f, DEFAULT_VIEW);
        float big = ESScreenProjection.radiusSquared(0, 0, 10, 2f, DEFAULT_VIEW);
        assertEquals(small * 4f, big, small * 1e-5f);
    }

    /** Distance is the length of the offset, not one axis of it. */
    @Test
    void everyAxisCounts() {
        float along = ESScreenProjection.radiusSquared(0, 0, 5, PLAYER, DEFAULT_VIEW);
        float diagonal = ESScreenProjection.radiusSquared(3, 0, 4, PLAYER, DEFAULT_VIEW);
        assertEquals(along, diagonal, along * 1e-5f);
    }

    /**
     * The unit trap, and why this class exists rather than a transcribed formula. Unreal guards its divide with
     * {@code max(1.0f, DistSqr)}, one square centimetre. Copied literally into blocks it becomes one square metre,
     * flattening everything within a block of the camera onto one value, so a small prefab held up to the face would
     * animate at a third rate while filling the screen: a bug whose only symptom is "slightly wrong up close".
     */
    @Test
    void somethingSmallRightInFrontOfTheCameraStillFillsTheScreen() {
        float smallMob = 0.45f;
        float value = ESScreenProjection.radiusSquared(0, 0, 0.3, smallMob, DEFAULT_VIEW);

        assertTrue(
                value > ESUpdateRate.DEFAULT_THRESHOLDS[0],
                "a mob 0.3 blocks from the camera measured " + value + ", which is tier "
                        + (value > ESUpdateRate.DEFAULT_THRESHOLDS[1] ? 1 : 2)
                        + " — the centimetre guard was copied instead of converted");
    }

    /** And it never divides by zero, however far inside the camera something is. */
    @Test
    void theCameraInsideSomethingIsFiniteAndLarge() {
        float value = ESScreenProjection.radiusSquared(0, 0, 0, PLAYER, DEFAULT_VIEW);
        assertTrue(Float.isFinite(value) && value > 1f, "got " + value);
    }

    /**
     * Nothing measured yet returns zero, which reads as "too small to matter"; telling the two apart is the caller's
     * job (see {@code radiusSquared}).
     */
    @Test
    void anUnmeasuredViewMeasuresNothing() {
        assertEquals(0f, ESScreenProjection.radiusSquared(0, 0, 5, PLAYER, 0f));
        assertEquals(0f, ESScreenProjection.radiusSquared(0, 0, 5, 0f, DEFAULT_VIEW));
    }

    /**
     * Where Unreal's default tiers fall, in blocks; pinned because the thresholds are unitless. A player-sized entity
     * at Minecraft's default field of view keeps full rate only inside about 1.3 blocks, is one-in-two out to about
     * 1.9, and one-in-three past that: almost everything a player looks at runs at a third rate, interpolated. That is
     * Unreal's shipped default at its own scale too (0.24 is a character spanning the viewport), and why the
     * interpolation half is not optional. {@code ESUpdateRate.setThresholds} is the knob; this shows what moving it
     * costs.
     */
    @Test
    void theDefaultTiersAreWhereUnrealPutsThem() {
        assertEquals(
                0.98f,
                ESScreenProjection.asScreenDiameter(ESUpdateRate.DEFAULT_THRESHOLDS[0]),
                0.01f,
                "tier 0 is a subject spanning the viewport");
        assertEquals(0.69f, ESScreenProjection.asScreenDiameter(ESUpdateRate.DEFAULT_THRESHOLDS[1]), 0.01f);
        assertTrue(tierAt(1.2) == 1, "1.2 blocks away is full rate, got " + tierAt(1.2));
        assertTrue(tierAt(1.4) == 2, "1.4 blocks away is one in two, got " + tierAt(1.4));
        assertTrue(tierAt(2.0) == 3, "2 blocks away is one in three, got " + tierAt(2.0));
        assertTrue(tierAt(40.0) == 3, "and it never gets slower than that while visible");
    }

    /** The evaluation rate a player-sized entity {@code distance} blocks away would be given. */
    private static int tierAt(double distance) {
        float value = ESScreenProjection.radiusSquared(0, 0, distance, PLAYER, DEFAULT_VIEW);
        if (value > ESUpdateRate.DEFAULT_THRESHOLDS[0]) {
            return 1;
        }
        return value > ESUpdateRate.DEFAULT_THRESHOLDS[1] ? 2 : 3;
    }
}
