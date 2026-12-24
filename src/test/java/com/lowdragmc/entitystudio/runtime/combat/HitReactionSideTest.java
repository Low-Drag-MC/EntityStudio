package com.lowdragmc.entitystudio.runtime.combat;

import static com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent.Side.BACK;
import static com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent.Side.FRONT;
import static com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent.Side.LEFT;
import static com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent.Side.RIGHT;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent.Side;
import org.junit.jupiter.api.Test;

class HitReactionSideTest {

    @Test
    void theSideIsTheNearestToTheAngle() {
        assertEquals(FRONT, Side.of(0f));
        assertEquals(FRONT, Side.of(-44f));
        assertEquals(RIGHT, Side.of(46f));
        assertEquals(RIGHT, Side.of(134f));
        assertEquals(LEFT, Side.of(-90f));
        assertEquals(BACK, Side.of(136f));
        assertEquals(BACK, Side.of(-180f));
        assertEquals(FRONT, Side.of(Float.NaN), "from nowhere");
    }
}
