package com.lowdragmc.entitystudio.client.render.deform;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.runtime.prefab.DeformCacheUsage;
import org.junit.jupiter.api.Test;

/**
 * Whether a subject's deformed vertices get cached.
 *
 * <p>⚠️ The reason this is worth a test file of its own: <b>both paths draw the same picture</b>.
 * A rule that sends everything down one of them is not visible in a screenshot, does not fail a
 * scenario, and does not throw — it just makes the frame slower or the VRAM fuller, for as long as
 * nobody profiles. That has already happened twice here: once when the world rule was "full update
 * rate" and nothing in a normal scene is ever at full update rate, and once when the rule cached
 * everything that fit and the benchmark turned out to say that was the wrong way round.
 */
class DeformPolicyTest {

    @Test
    void disabledMeansTheVertexShader() {
        assertFalse(DeformPolicy.decide(DeformCacheUsage.DISABLED));
    }

    @Test
    void enabledAsksForTheCache() {
        assertTrue(DeformPolicy.decide(DeformCacheUsage.ENABLED));
    }

    @Test
    void autoDoesNotCache() {
        // ⚠️⚠️⚠️ THE DEFAULT, AND IT IS A MEASUREMENT, NOT A PREFERENCE. In a single-pass frame the
        // vertex shader runs for every vertex either way, so caching adds a pass rather than
        // replacing one: doc 35 §6.5 measured it losing in ten of eleven configurations, including
        // both of the ones this renderer was built for. Same answer as Unreal ships
        // (r.SkinCache.CompileShaders = 0).
        //
        // If this assertion is ever flipped, it should be flipped by a benchmark, not by a hunch —
        // and the thing to measure first is a subject that ISN'T MOVING, which is the one case the
        // bench has never covered and the one case caching wins outright.
        assertFalse(DeformPolicy.decide(DeformCacheUsage.AUTO));
    }

    @Test
    void everyUsageIsDecidedRatherThanFallingThrough() {
        // a fourth constant added without a branch would be a compile error, not a silent default
        for (DeformCacheUsage usage : DeformCacheUsage.values()) {
            assertDoesNotThrow(() -> DeformPolicy.decide(usage), usage.getSerializedName());
        }
        assertEquals(
                3, DeformCacheUsage.values().length, "a new cache usage needs a rule and a test, not just a constant");
    }

    @Test
    void serializedNamesAreTheOnesOnDisk() {
        // ⚠️ Renaming one of these orphans the setting in every saved prefab: LDLib2 persists an
        // enum by getSerializedName(), not by ordinal. Pinning them here makes that a failing test
        // rather than a silent reset to AUTO.
        assertEquals("auto", DeformCacheUsage.AUTO.getSerializedName());
        assertEquals("enabled", DeformCacheUsage.ENABLED.getSerializedName());
        assertEquals("disabled", DeformCacheUsage.DISABLED.getSerializedName());
    }

    @Test
    void theNamesAreUnrealsNames() {
        // ⚠️ Not decoration. This setting is ESkinCacheUsage { Auto, Disabled, Enabled } wearing our
        // package name, and the whole value of matching it is that somebody who knows one knows the
        // other. An earlier version of this enum said ALWAYS/NEVER, which is nobody's vocabulary and
        // also read as though DISABLED turned deformation off rather than the cache.
        assertEquals("AUTO", DeformCacheUsage.AUTO.name());
        assertEquals("ENABLED", DeformCacheUsage.ENABLED.name());
        assertEquals("DISABLED", DeformCacheUsage.DISABLED.name());
    }
}
