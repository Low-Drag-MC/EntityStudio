package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link WarpTargetSet}: by name, bounded, and the wire. */
class WarpTargetSetTest {

    @Test
    void addOrUpdateIsByName() {
        WarpTargetSet set = new WarpTargetSet();
        assertTrue(set.addOrUpdate(WarpTarget.at("t", 1f, 0f, 0f)));
        assertTrue(set.addOrUpdate(WarpTarget.at("t", 2f, 0f, 0f)), "replaced, not added");
        assertEquals(1, set.size());
        assertEquals(2f, set.find("t").x());
        assertNull(set.find("nope"));
        assertNull(set.find(""));
        assertNull(set.find(null));
        assertTrue(set.remove("t"));
        assertFalse(set.remove("t"));
        assertTrue(set.isEmpty());
    }

    @Test
    void itIsBounded() {
        WarpTargetSet set = new WarpTargetSet();
        for (int i = 0; i < WarpTargetSet.MAX; i++) {
            assertTrue(set.addOrUpdate(WarpTarget.at("t" + i, i, 0f, 0f)));
        }
        assertFalse(set.addOrUpdate(WarpTarget.at("one more", 0f, 0f, 0f)));
        assertTrue(set.addOrUpdate(WarpTarget.at("t3", 9f, 0f, 0f)), "an update of one already there still fits");
        assertEquals(WarpTargetSet.MAX, set.removeAll());
        assertTrue(set.isEmpty());
    }

    @Test
    void replaceAllRewritesAndDrops() {
        WarpTargetSet set = new WarpTargetSet();
        set.addOrUpdate(WarpTarget.at("keep", 1f, 0f, 0f));
        set.addOrUpdate(WarpTarget.at("drop", 2f, 0f, 0f));
        set.replaceAll(t -> t.name().equals("drop") ? null : t.withPaused(true, false));
        assertEquals(1, set.size());
        assertTrue(set.get(0).warpingPaused());
        assertEquals(1, set.all().size());
    }

    @Test
    void copyAndWireRoundTrip() {
        WarpTargetSet set = new WarpTargetSet();
        set.addOrUpdate(WarpTarget.at("a", 1f, 2f, 3f, 4f));
        set.addOrUpdate(WarpTarget.following("b", 5, "hand", true, OffsetDirection.WORLD, null, 0f));
        WarpTargetSet copy = new WarpTargetSet();
        copy.copyFrom(set);
        assertEquals(set, copy);
        copy.remove("a");
        assertEquals(2, set.size(), "a copy, not a view");
        ESStateBytes bytes = new ESStateBytes();
        set.write(bytes);
        WarpTargetSet read = new WarpTargetSet();
        read.addOrUpdate(WarpTarget.at("stale", 0f, 0f, 0f));
        read.read(ESStateBytes.reading(bytes.toByteArray()));
        assertEquals(set, read, "cleared first, then filled");
        assertEquals(set.hashCode(), read.hashCode());
        assertSame(set, set.all().isEmpty() ? null : set, "sanity");
    }
}
