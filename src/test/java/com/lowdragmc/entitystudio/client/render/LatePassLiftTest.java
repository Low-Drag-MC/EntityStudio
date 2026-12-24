package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.render.LatePass.Lift;
import org.junit.jupiter.api.Test;

/** How far what is drawn over a shader pack's passes is pulled towards the camera, each just over the one under it. */
class LatePassLiftTest {

    @Test
    void passesAreHiddenAndSeenInTheirOrder() {
        for (int last = 0; last < 6; last++) {
            for (int order = 1; order < 8; order++) {
                int under = Lift.over(last, order - 1).units();
                int hiding = Lift.hiding(last, order).units();
                int over = Lift.over(last, order).units();
                String which = "pass " + order + " over " + last + " of the pack's";
                assertTrue(under < hiding, which + ": what covers the one under it is nearer than that one");
                assertTrue(hiding < over, which + ": and farther than the one over it");
            }
        }
    }

    /** The pack's own passes over the first are pulled a pixel and a step each. */
    @Test
    void itIsPastEveryPassThePackDrew() {
        for (int last = 0; last < 6; last++) {
            assertTrue(Lift.over(last, 0).units() > LatePass.STEP * last, last + " passes under it");
        }
        assertEquals(1, Lift.over(0, 0).pixels());
        assertEquals(2, Lift.over(1, 0).pixels(), "past the pixel the second is pulled itself");
    }

    @Test
    void oneOverNoneOfThemStaysWhereItIs() {
        assertTrue(!Lift.NONE.any());
        assertTrue(Lift.over(0, 0).any());
    }
}
