package com.lowdragmc.entitystudio.client.fx.surface;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.BitSet;
import org.junit.jupiter.api.Test;

/** What is taken for a face's outline is that of what is painted on it. */
class SeenCornersTest {

    private static final float[] WHOLE = {0, 0, 1, 0, 1, 1, 0, 1};

    private static SeenPixels painted(String... rows) {
        BitSet seen = new BitSet();
        for (int y = 0; y < rows.length; y++) {
            for (int x = 0; x < rows[y].length(); x++) {
                seen.set(y * rows[y].length() + x, rows[y].charAt(x) == '#');
            }
        }
        return new SeenPixels(rows[0].length(), rows.length, seen);
    }

    private static float[] sorted(float[] corners) {
        // each as one number, as what comes first does not matter
        float[] places = new float[corners.length / 2];
        for (int i = 0; i < places.length; i++) {
            places[i] = corners[i * 2] * 100 + corners[i * 2 + 1];
        }
        java.util.Arrays.sort(places);
        return places;
    }

    private static float area(float[] corners) {
        float twice = 0;
        for (int i = 0, last = corners.length - 2; i < corners.length; last = i, i += 2) {
            twice += corners[last] * corners[i + 1] - corners[i] * corners[last + 1];
        }
        return Math.abs(twice) / 2;
    }

    @Test
    void ofAFacePaintedAllOverAreItsOwn() {
        float[] corners =
                SeenCorners.of(painted("####", "####", "####", "...."), new float[] {0, 0, 1, 0, 1, .75f, 0, .75f}, 4);
        assertArrayEquals(new float[] {0, 1, 100, 101}, sorted(corners), 1e-5f);
    }

    @Test
    void ofAFacePaintedInOneCornerGoRoundThatCorner() {
        float[] corners = SeenCorners.of(painted("....", "....", "..##", "..##"), WHOLE, 4);
        assertArrayEquals(new float[] {50.5f, 51, 100.5f, 101}, sorted(corners), 1e-5f);
    }

    @Test
    void leaveOutTheEmptyHalfOfAFacePaintedToItsDiagonal() {
        float[] corners = SeenCorners.of(painted("#...", "##..", "###.", "####"), WHOLE, 4);
        assertEquals(1f - 0.75f * 0.75f / 2f, area(corners), 1e-5f);
    }

    @Test
    void ofAFaceWithNothingOnItAreNone() {
        assertEquals(
                0,
                SeenCorners.of(painted("....", "....", "####", "...."), new float[] {0, 0, 1, 0, 1, .5f, 0, .5f}, 4)
                        .length);
    }

    @Test
    void areTheSameHoweverTheFaceLiesOnTheTexture() {
        SeenPixels pixels = painted("....", "....", "..##", "..##");
        // the first side goes down the texture, and the face is mirrored on it
        float[] corners = SeenCorners.of(pixels, new float[] {1, 0, 1, 1, 0, 1, 0, 0}, 4);
        assertArrayEquals(new float[] {50, 50.5f, 100, 100.5f}, sorted(corners), 1e-5f);
    }

    @Test
    void ofATriangleStayInIt() {
        float[] corners = SeenCorners.of(painted("####", "####", "####", "###."), new float[] {0, 0, 1, 0, 0, 1}, 3);
        for (int i = 0; i < corners.length; i += 2) {
            assertTrue(corners[i] >= 0 && corners[i + 1] >= 0 && corners[i] + corners[i + 1] <= 1 + 1e-5f);
        }
        assertEquals(0.5f, area(corners), 0.05f);
    }

    @Test
    void ofAFaceOnOnePixelOrNowhereOnTheTextureDoNotFail() {
        SeenPixels pixels = painted("#.", "..");
        assertEquals(1f, area(SeenCorners.of(pixels, new float[8], 4)), 1e-5f);
        SeenCorners.of(pixels, new float[] {Float.NaN, 0, 1, 0, 1, Float.POSITIVE_INFINITY, 0, 1}, 4);
    }
}
