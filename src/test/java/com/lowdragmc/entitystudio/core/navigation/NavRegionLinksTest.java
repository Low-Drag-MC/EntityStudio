package com.lowdragmc.entitystudio.core.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** An edge packed into one long over a table of labels (doc 50 §5.16.3): what goes in comes out, at the limits too. */
class NavRegionLinksTest {

    @Test
    void anEdgeComesOutAsItWentInAtEveryLimit() {
        NavRegionLinks.Builder builder = new NavRegionLinks.Builder();
        long need = NavRegionLinks.need(255, 255, 255, 255, 255, true);
        builder.add(0, NavRegionLinks.MAX_UNITS - 1, need, -1L, Long.MIN_VALUE, NavRegionLinks.portal(255, 255, 4095));
        builder.add(1, 0, 0L, 0L, 0L, NavRegionLinks.portal(0, 0, 0));
        NavRegionLinks links = builder.build(2, true);
        int far = links.start(0);
        assertEquals(NavRegionLinks.MAX_UNITS - 1, links.other(far));
        assertEquals(need, links.need(far));
        assertEquals(-1L, links.all(far));
        assertEquals(Long.MIN_VALUE, links.any(far));
        int portal = links.portal(far);
        assertEquals(255, NavRegionLinks.portalX(portal));
        assertEquals(255, NavRegionLinks.portalZ(portal));
        assertEquals(4095, NavRegionLinks.portalFloor(portal));
        int near = links.start(1);
        assertEquals(0, links.other(near));
        assertEquals(0L, links.need(near));
        assertEquals(0, links.portal(near));
        NavRegionLinks.Builder over = new NavRegionLinks.Builder();
        over.add(0, NavRegionLinks.MAX_UNITS, 0L, 0L, 0L, 0);
        assertThrows(IllegalStateException.class, () -> over.build(1, true));
    }

    @Test
    void aFullTableLoosensItsLastLabelSoWhoPassedAnyStillPasses() {
        // more labels than the table holds, every one different: the first ones kept as they are, the rest merged into
        // the last — which then says no more than any of the labels it stands for
        int labels = 70_000;
        NavRegionLinks.Builder builder = new NavRegionLinks.Builder();
        for (int i = 0; i < labels; i++) {
            builder.add(0, i, need(i), all(i), any(i), 0);
        }
        NavRegionLinks links = builder.build(1, true);
        assertEquals(labels, links.edges());
        int exact = 0;
        for (int e = links.start(0); e < links.end(0); e++) {
            int i = links.other(e);
            assertTrue(
                    NavRegionLinks.covers(links.need(e), links.all(e), links.any(e), need(i), all(i), any(i)),
                    "label " + i + " says no more than it did");
            if (links.need(e) == need(i) && links.all(e) == all(i) && links.any(e) == any(i)) {
                exact++;
            }
        }
        assertTrue(exact >= (1 << 16) - 1, "the table's worth kept as it was: " + exact);
    }

    private static long need(int i) {
        return NavRegionLinks.need(i % 17, i % 23, i % 29, i % 5, 32 + i % 200, i % 2 == 0);
    }

    private static long all(int i) {
        return 1L << (i % 7);
    }

    private static long any(int i) {
        return i % 3 == 0 ? 0L : 1L << (8 + i % 11);
    }
}
