package com.lowdragmc.entitystudio.runtime.player;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * The rate the built-in player's moving blend space plays at (doc 71 §26): one walk at every walking speed, its clips
 * paced so a planted foot covers {@link PlayerBlendSpaces#WALK_CLIP_SPEED} at rate 1.
 */
class LocomotionRateTest {

    @Test
    void underTheWalksOwnSpeedTheWalkSlowsSoItsFeetKeepToTheGround() {
        // eating or drawing a bow while walking: vanilla's walk times 0.2
        float slowed = PlayerBlendSpaces.WALK * 0.2f;
        assertEquals(slowed / PlayerBlendSpaces.WALK_CLIP_SPEED, VanillaPlayerAnimUpdate.locomotionRate(slowed), 1e-6f);
        assertEquals(0f, VanillaPlayerAnimUpdate.locomotionRate(0f), 1e-6f);
        assertEquals(1f, VanillaPlayerAnimUpdate.locomotionRate(PlayerBlendSpaces.WALK_CLIP_SPEED), 1e-6f);
    }

    @Test
    void overItTheStrideKeepsItsPaceUpToASprintAndASprintSpeedsUpPastIt() {
        assertEquals(1f, VanillaPlayerAnimUpdate.locomotionRate(PlayerBlendSpaces.WALK), 1e-6f);
        assertEquals(1f, VanillaPlayerAnimUpdate.locomotionRate(PlayerBlendSpaces.SPRINT), 1e-6f);
        assertEquals(1.5f, VanillaPlayerAnimUpdate.locomotionRate(PlayerBlendSpaces.SPRINT * 1.5f), 1e-5f);
        assertEquals(2f, VanillaPlayerAnimUpdate.locomotionRate(PlayerBlendSpaces.SPRINT * 3f), 1e-6f);
    }
}
