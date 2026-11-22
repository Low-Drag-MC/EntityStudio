package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class JumpHeightsTest {

    /** Minecraft's own jump: 0.42 a tick, gravity 0.08, drag 0.98 — the 1.2522 blocks every player jumps. */
    @Test
    void minecraftsJumpRisesWhatMinecraftsDoes() {
        assertEquals(1.2522f, JumpHeights.apex(0.42f, 0.08f, 0.98f), 1e-3f);
    }

    @Test
    void theSpeedFoundRisesThatMultipleAsHigh() {
        for (float scale : new float[] {0.25f, 0.5f, 2f, 3f}) {
            float vanilla = JumpHeights.speedScaleFor(scale, 0.42f, 0.08f, 0.98f);
            assertEquals(
                    scale * 1.2522f, JumpHeights.apex(0.42f * vanilla, 0.08f, 0.98f), 2e-3f, "Minecraft at " + scale);
            // the mover's: 8.4 blocks a second, no drag
            float mover = JumpHeights.speedScaleFor(scale, 0.42f, 0.08f, 1f);
            float plain = JumpHeights.apex(0.42f, 0.08f, 1f);
            assertEquals(scale * plain, JumpHeights.apex(0.42f * mover, 0.08f, 1f), 2e-3f, "the mover at " + scale);
        }
    }

    /** In ticks it is not the square root: a double height wants more than √2 on the speed. */
    @Test
    void notTheSmoothSquareRoot() {
        float twice = JumpHeights.speedScaleFor(2f, 0.42f, 0.08f, 0.98f);
        assertEquals(true, twice > (float) Math.sqrt(2f) + 0.01f, "got " + twice);
    }

    @Test
    void theEnds() {
        assertEquals(1f, JumpHeights.speedScaleFor(1f, 0.42f, 0.08f, 0.98f));
        assertEquals(0f, JumpHeights.speedScaleFor(0f, 0.42f, 0.08f, 0.98f));
        assertEquals((float) Math.sqrt(4f), JumpHeights.speedScaleFor(4f, 0.42f, 0f, 1f), 1e-6f, "no gravity");
    }
}
