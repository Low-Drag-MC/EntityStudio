package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate;
import com.lowdragmc.entitystudio.runtime.prefab.DeformUsage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Which of the two deformation paths a subject takes.
 *
 * <p>⚠️ The reason this is worth a test file of its own: <b>both paths draw the same picture</b>.
 * A rule that sends everything down one of them is not visible in a screenshot, does not fail a
 * scenario, and does not throw — it just makes the frame slower or the VRAM fuller, for as long as
 * nobody profiles. That has already happened once here, when the world rule was "full update rate"
 * and it turned out nothing in a normal scene is ever at full update rate.
 */
class DeformPolicyTest {

    @Test
    void neverRefusesEverywhere() {
        assertFalse(DeformPolicy.decide(DeformUsage.NEVER, true, 1));
        assertFalse(DeformPolicy.decide(DeformUsage.NEVER, true, ESUpdateRate.UNSEEN_RATE));
        // including the editor, where AUTO would have said yes — an author who turned it off is
        // turning it off to look at the other path, and a preview that ignored them would be lying
        assertFalse(DeformPolicy.decide(DeformUsage.NEVER, false, 1));
    }

    @Test
    void alwaysAsksEverywhere() {
        assertTrue(DeformPolicy.decide(DeformUsage.ALWAYS, true, 1));
        // ⚠️ Including past the tier where AUTO gives up. That is the point of the setting: a
        // distant subject drawn into a shadow pass and a G-buffer pass is still worth deforming
        // once, and the automatic rule cannot see how many passes there will be.
        assertTrue(DeformPolicy.decide(DeformUsage.ALWAYS, true, ESUpdateRate.UNSEEN_RATE));
        assertTrue(DeformPolicy.decide(DeformUsage.ALWAYS, false, 1));
    }

    @Test
    void autoDefersToTheUpdateRateInTheWorld() {
        assertTrue(DeformPolicy.decide(DeformUsage.AUTO, true, 1));
        assertTrue(DeformPolicy.decide(DeformUsage.AUTO, true, ESUpdateRate.UNSEEN_RATE - 1));
        assertFalse(DeformPolicy.decide(DeformUsage.AUTO, true, ESUpdateRate.UNSEEN_RATE));
        assertFalse(DeformPolicy.decide(DeformUsage.AUTO, true, ESUpdateRate.UNSEEN_RATE + 1));
    }

    @Test
    void autoIsNotTheFullRateTier() {
        // ⚠️ The regression this exists for. A humanoid is only at tier 1 within about 1.3 blocks
        // and is already at tier 3 past 1.9, so a rule of "tier 1" deforms nothing in any real
        // scene — which is what the counters said the first time, while the picture said nothing.
        assertTrue(DeformPolicy.decide(DeformUsage.AUTO, true, 2),
                "a subject throttled to every second frame is still worth deforming");
        assertTrue(DeformPolicy.decide(DeformUsage.AUTO, true, 3));
    }

    @Test
    void autoAlwaysDeformsTheEditorPreview() {
        // one subject, looked at closely, and a pool of one costs nothing — so the tier, whatever
        // an entity-less preview reports for it, must not be able to refuse
        assertTrue(DeformPolicy.decide(DeformUsage.AUTO, false, 1));
        assertTrue(DeformPolicy.decide(DeformUsage.AUTO, false, ESUpdateRate.UNSEEN_RATE));
    }

    @Test
    void everyUsageIsDecidedRatherThanFallingThrough() {
        // a fourth constant added without a branch here would be a compile error, not a silent
        // default — this is the assertion that the switch stays exhaustive in intent
        for (DeformUsage usage : DeformUsage.values()) {
            assertDoesNotThrow(() -> DeformPolicy.decide(usage, true, 1), usage.getSerializedName());
        }
        assertEquals(3, DeformUsage.values().length,
                "a new deformation usage needs a rule and a test, not just a constant");
    }

    @Test
    void serializedNamesAreTheOnesOnDisk() {
        // ⚠️ Renaming one of these orphans the setting in every saved prefab: LDLib2 persists an
        // enum by getSerializedName(), not by ordinal. Pinning them here makes that a failing test
        // rather than a silent reset to AUTO.
        assertEquals("auto", DeformUsage.AUTO.getSerializedName());
        assertEquals("always", DeformUsage.ALWAYS.getSerializedName());
        assertEquals("never", DeformUsage.NEVER.getSerializedName());
    }
}
