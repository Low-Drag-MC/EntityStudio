package com.lowdragmc.entitystudio.runtime.entity;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The order an entity's trees are evaluated in when some are attached to others (doc 76 §10.3). */
class AttachWavesTest {

    private static boolean[][] attached(int count, int... pairs) {
        boolean[][] to = new boolean[count][count];
        for (int p = 0; p < pairs.length; p += 2) {
            to[pairs[p]][pairs[p + 1]] = true;
        }
        return to;
    }

    @Test
    void nothingAttachedIsOneWave() {
        assertArrayEquals(new int[] {0, 0, 0}, ESEntityRuntime.wavesOf(attached(3)));
    }

    /** body 0, weapon 1 on the body, scope 2 on the weapon: in that order whatever order they were mounted in. */
    @Test
    void aChainGoesLinkByLink() {
        assertArrayEquals(new int[] {0, 1, 2}, ESEntityRuntime.wavesOf(attached(3, 1, 0, 2, 1)));
        assertArrayEquals(new int[] {2, 1, 0}, ESEntityRuntime.wavesOf(attached(3, 0, 1, 1, 2)));
    }

    /** The longest chain decides: on the body and on the weapon both, after the weapon. */
    @Test
    void aTreeOnTwoGoesAfterTheLater() {
        assertArrayEquals(new int[] {0, 1, 2}, ESEntityRuntime.wavesOf(attached(3, 1, 0, 2, 0, 2, 1)));
    }

    /**
     * The weapon on the body's hand, the body's other hand target on the weapon's foregrip: the two share a wave, and a
     * scope on the weapon still goes after both, however they were mounted.
     */
    @Test
    void twoAttachedBothWaysShareAWaveAndWhatHangsOnThemComesAfter() {
        // scope 0 on weapon 1; weapon 1 on body 2; body 2 on weapon 1
        int[] waves = ESEntityRuntime.wavesOf(attached(3, 0, 1, 1, 2, 2, 1));
        assertTrue(waves[1] == waves[2], "weapon and body together: " + waves[1] + " / " + waves[2]);
        assertTrue(waves[0] > waves[1], "the scope after them: " + waves[0] + " / " + waves[1]);
    }

    /** A loop through three trees, and one more hanging on it. */
    @Test
    void aLongerLoopSharesAWaveToo() {
        int[] waves = ESEntityRuntime.wavesOf(attached(4, 0, 1, 1, 2, 2, 0, 3, 2));
        assertTrue(waves[0] == waves[1] && waves[1] == waves[2], "the loop together");
        assertTrue(waves[3] > waves[0], "what hangs on it after");
    }
}
