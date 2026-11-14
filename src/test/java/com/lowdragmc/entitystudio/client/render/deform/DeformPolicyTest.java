package com.lowdragmc.entitystudio.client.render.deform;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.runtime.prefab.DeformCacheUsage;
import org.junit.jupiter.api.Test;

/**
 * Whether a subject's deformed vertices get cached.
 *
 * <p>Worth a file of its own because both paths draw the same picture: a rule that sends everything down one of them
 * shows in no screenshot, fails no scenario and throws nothing — it just makes the frame slower or the VRAM fuller
 * until somebody profiles. It happened twice: a world rule of "full update rate", which nothing in a normal scene
 * is; and a rule caching everything that fit, which the benchmark said was the wrong way round.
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
        // The default, and a measurement rather than a preference. In a single-pass frame the vertex shader runs for
        // every vertex either way, so caching adds a pass rather than replacing one: doc 35 §6.5 measured it losing in
        // ten of eleven configurations, including both this renderer was built for. Same answer as Unreal ships
        // (r.SkinCache.CompileShaders = 0).
        //
        // Flip this only on a benchmark, and measure first a subject that is not moving: the one case the bench has
        // never covered and the one case caching wins outright.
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
        // Renaming one of these orphans the setting in every saved prefab: LDLib2 persists an enum by
        // getSerializedName(), not by ordinal. Pinned here, that is a failing test rather than a silent reset to AUTO.
        assertEquals("auto", DeformCacheUsage.AUTO.getSerializedName());
        assertEquals("enabled", DeformCacheUsage.ENABLED.getSerializedName());
        assertEquals("disabled", DeformCacheUsage.DISABLED.getSerializedName());
    }

    @Test
    void theNamesAreUnrealsNames() {
        // Not decoration: this setting is Unreal's ESkinCacheUsage { Auto, Disabled, Enabled }, so somebody who knows
        // one knows the other. An earlier version was DeformUsage { AUTO, ALWAYS, NEVER }, which is nobody's
        // vocabulary, and NEVER read as turning deformation off rather than the cache.
        assertEquals("AUTO", DeformCacheUsage.AUTO.name());
        assertEquals("ENABLED", DeformCacheUsage.ENABLED.name());
        assertEquals("DISABLED", DeformCacheUsage.DISABLED.name());
    }
}
