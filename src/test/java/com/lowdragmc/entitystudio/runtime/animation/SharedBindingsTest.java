package com.lowdragmc.entitystudio.runtime.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
        SharedBindings.get("abp", "fox", saved, () -> {
            builds[0]++;
            return null; // the builder result does not matter; the call count does
        });
        SharedBindings.invalidateIfChanged("abp", "fox", saved);
        SharedBindings.get("abp", "fox", saved, () -> {
            builds[0]++;
            return null;
        });
        assertEquals(1, builds[0]);

        Object savedAgain = new Object();
        SharedBindings.invalidateIfChanged("abp", "fox", savedAgain);
        SharedBindings.get("abp", "fox", savedAgain, () -> {
            builds[0]++;
            return null;
        });
        assertEquals(2, builds[0]);
    }

    /**
     * A binding is of the save it was built from, and is not handed to whoever comes with the next one.
     *
     * <p>Nobody has noticed the save here, which is the case: an entity already playing the blueprint notices in its
     * own time, and an entity made after the save (or a preload done before it) has nothing to compare with. It was
     * handed the old binding and recorded the new save as what it resolved, so that it never noticed either: a
     * blueprint written again while a world was open went on being played as it had been until the world was left.
     */
    @Test
    void aBindingBuiltFromOneSaveIsNotHandedToWhoeverHoldsTheNext() {
        int[] builds = {0};
        Object saved = new Object();
        Object savedAgain = new Object();
        SharedBindings.get("abp", "fox", saved, () -> {
            builds[0]++;
            return null;
        });
        assertEquals(1, builds[0]);

        SharedBindings.get("abp", "fox", savedAgain, () -> {
            builds[0]++;
            return null;
        });
        assertEquals(2, builds[0], "the binding of the earlier save was not good for the later one");
        // and from there the later save's is shared as any is
        SharedBindings.get("abp", "fox", savedAgain, () -> {
            builds[0]++;
            return null;
        });
        assertEquals(2, builds[0]);
        // another skeleton's is its own: nothing of it was built yet, and the first pair's is left alone by it
        SharedBindings.get("abp", "amy", savedAgain, () -> {
            builds[0]++;
            return null;
        });
        SharedBindings.get("abp", "fox", savedAgain, () -> {
            builds[0]++;
            return null;
        });
        assertEquals(3, builds[0]);
    }
}
