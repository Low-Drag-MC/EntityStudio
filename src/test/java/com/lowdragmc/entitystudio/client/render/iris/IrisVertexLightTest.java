package com.lowdragmc.entitystudio.client.render.iris;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** How big {@link IrisVertexLight}'s buffer is made at a frame's start and when a frame outgrows it. */
class IrisVertexLightTest {

    private static final long KB = 1024;

    /** One frame's writes, growing as {@code write} does; returns the capacity at its end and counts the growths. */
    private static long frame(long capacity, int subjects, long each, int[] growths) {
        long used = 0;
        for (int i = 0; i < subjects; i++) {
            if (used + each > capacity) {
                capacity = IrisVertexLight.grown(capacity, each);
                used = 0;
                growths[0]++;
            }
            used += each;
        }
        return capacity;
    }

    @Test
    void aSteadyLoadSettlesWithoutGrowingInTheFrame() {
        long capacity = 400 * KB;
        int[] growths = new int[1];
        for (int i = 0; i < 3; i++) {
            capacity = frame(capacity, 10, 100 * KB, growths);
            capacity = IrisVertexLight.sized(capacity, 1000 * KB);
        }
        growths[0] = 0;
        long settled = capacity;
        for (int i = 0; i < 4; i++) {
            capacity = frame(capacity, 10, 100 * KB, growths);
            capacity = IrisVertexLight.sized(capacity, 1000 * KB);
        }
        assertEquals(0, growths[0]);
        assertEquals(settled, capacity);
    }

    @Test
    void aFrameThatGrewIsSizedByAllItWroteNotWhatCameAfterTheGrowth() {
        assertEquals(1600 * KB, IrisVertexLight.sized(800 * KB, 1000 * KB));
    }

    @Test
    void aFrameUsingUnderAQuarterShrinksItToTwiceThat() {
        assertEquals(600 * KB, IrisVertexLight.sized(1600 * KB, 300 * KB));
        assertEquals(1600 * KB, IrisVertexLight.sized(1600 * KB, 400 * KB));
    }

    @Test
    void neverBelowTheSmallest() {
        assertEquals(64 * KB, IrisVertexLight.sized(64 * KB, 0));
        assertEquals(64 * KB, IrisVertexLight.grown(0, 4));
    }
}
