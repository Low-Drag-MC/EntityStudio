package com.lowdragmc.entitystudio.runtime.animation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The crowd-safe half of the shared cache (design doc 16 §3.1). */
class SharedBindingsTest {

    @BeforeEach
    @AfterEach
    void reset() {
        SharedBindings.invalidateAll();
    }

    /**
     * One edit costs one compile, not N: every entity in a crowd notices a re-saved blueprint on
     * the same frame, and only the first of them may drop the binding the others are about to use.
     */
    @Test
    void onlyTheFirstNoticeOfAnEditInvalidates() {
        Object saved = new Object();
        assertTrue(SharedBindings.invalidateIfChanged("abp", "fox", saved));
        assertFalse(SharedBindings.invalidateIfChanged("abp", "fox", saved));
        assertFalse(SharedBindings.invalidateIfChanged("abp", "fox", saved));

        assertTrue(SharedBindings.invalidateIfChanged("abp", "fox", new Object()));
    }

    /** The record is per pair: another skeleton's binding must not be dropped by this one's edit. */
    @Test
    void theRecordIsPerPair() {
        Object saved = new Object();
        assertTrue(SharedBindings.invalidateIfChanged("abp", "fox", saved));
        assertTrue(SharedBindings.invalidateIfChanged("abp", "amy", saved));
        assertFalse(SharedBindings.invalidateIfChanged("abp", "fox", saved));
    }

    /** And the repeated notices really do leave the cached binding alone. */
    @Test
    void aRepeatedNoticeDoesNotForceARebuild() {
        int[] builds = {0};
        Object saved = new Object();
        SharedBindings.invalidateIfChanged("abp", "fox", saved);
        SharedBindings.get("abp", "fox", () -> {
            builds[0]++;
            return null;   // the builder result does not matter; the call count does
        });
        SharedBindings.invalidateIfChanged("abp", "fox", saved);
        SharedBindings.get("abp", "fox", () -> {
            builds[0]++;
            return null;
        });
        assertEquals(1, builds[0]);

        SharedBindings.invalidateIfChanged("abp", "fox", new Object());
        SharedBindings.get("abp", "fox", () -> {
            builds[0]++;
            return null;
        });
        assertEquals(2, builds[0]);
    }
}
