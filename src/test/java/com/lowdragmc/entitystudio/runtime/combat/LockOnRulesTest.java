package com.lowdragmc.entitystudio.runtime.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class LockOnRulesTest {

    private static final Vec3 EYE = new Vec3(0.0, 1.6, 0.0);

    /** Minecraft's yaw: 0 south (+z), 90 west (-x), -90 east (+x), 180 north. */
    @Test
    void yawToFollowsMinecraftsCompass() {
        assertEquals(0f, LockOnRules.yawTo(EYE, EYE.add(0, 0, 5)), 1e-3f);
        assertEquals(90f, wrap(LockOnRules.yawTo(EYE, EYE.add(-5, 0, 0))), 1e-3f);
        assertEquals(-90f, wrap(LockOnRules.yawTo(EYE, EYE.add(5, 0, 0))), 1e-3f);
        assertEquals(180f, Math.abs(wrap(LockOnRules.yawTo(EYE, EYE.add(0, 0, -5)))), 1e-3f);
    }

    @Test
    void pitchToIsPositiveLookingDown() {
        assertEquals(45f, LockOnRules.pitchTo(EYE, EYE.add(0, -3, 3)), 1e-3f);
        assertEquals(-45f, LockOnRules.pitchTo(EYE, EYE.add(3, 3, 0)), 1e-3f);
        assertEquals(0f, LockOnRules.pitchTo(EYE, EYE.add(2, 0, 2)), 1e-3f);
    }

    /** The same turn however the time is cut into frames, and all of it at a speed of zero. */
    @Test
    void shareIsTheSameAtAnyFrameRate() {
        float left30 = 1f;
        for (int i = 0; i < 30; i++) {
            left30 *= 1f - LockOnRules.share(12f, 1f / 30f);
        }
        float left144 = 1f;
        for (int i = 0; i < 144; i++) {
            left144 *= 1f - LockOnRules.share(12f, 1f / 144f);
        }
        assertEquals(left30, left144, 1e-4f);
        assertEquals(1f, LockOnRules.share(0f, 0.016f));
        assertEquals(0f, LockOnRules.share(12f, 0f));
    }

    /** Across the wrap at ±180, the short way. */
    @Test
    void turnTowardTakesTheShortWayRound() {
        assertEquals(180f, LockOnRules.turnToward(170f, -170f, 0.5f), 1e-3f);
        assertEquals(-170f, wrap(LockOnRules.turnToward(170f, -170f, 1f)), 1e-3f);
    }

    @Test
    void acrossIsPositiveOnTheRight() {
        // looking south (+z), the right hand is west (-x)
        assertTrue(LockOnRules.across(0f, EYE, EYE.add(-2, 0, 5)) > 0f);
        assertTrue(LockOnRules.across(0f, EYE, EYE.add(2, 0, 5)) < 0f);
        assertEquals(0f, LockOnRules.across(0f, EYE, EYE.add(0, 0, 5)), 1e-3f);
    }

    @Test
    void offViewIsTheAngleFromTheLook() {
        Vec3 south = new Vec3(0, 0, 1);
        assertEquals(0f, LockOnRules.offView(south, EYE, EYE.add(0, 0, 9)), 1e-3f);
        assertEquals(45f, LockOnRules.offView(south, EYE, EYE.add(3, 0, 3)), 1e-3f);
        assertEquals(180f, LockOnRules.offView(south, EYE, EYE.add(0, 0, -1)), 1e-3f);
        assertEquals(0f, LockOnRules.offView(south, EYE, EYE), "a body in the eye is not off the view");
    }

    /** Only the side asked for, the nearest across first, and a body level with the target before one above it. */
    @Test
    void switchCostPrefersTheNextOneOverAndLevel() {
        assertTrue(Float.isNaN(LockOnRules.switchCost(-10f, 0f, true)), "left is not right");
        assertTrue(Float.isNaN(LockOnRules.switchCost(10f, 0f, false)), "right is not left");
        assertTrue(Float.isNaN(LockOnRules.switchCost(0f, 0f, true)), "straight behind the target is neither side");
        assertTrue(LockOnRules.switchCost(10f, 0f, true) < LockOnRules.switchCost(20f, 0f, true));
        assertTrue(LockOnRules.switchCost(12f, 0f, true) < LockOnRules.switchCost(10f, 15f, true));
        assertEquals(10f, LockOnRules.switchCost(-10f, 0f, false), 1e-3f);
    }

    /** A quick flick switches once; the cooldown eats the rest of the swipe; a slow drift never switches. */
    @Test
    void flickSwitchesOnceAndIgnoresDrift() {
        LockOnRules.Flick flick = new LockOnRules.Flick();
        float frame = 1f / 60f;
        int switches = 0;
        int side = 0;
        // 30 degrees right over 0.1 s, then 0.2 s more of the same swipe
        for (int i = 0; i < 18; i++) {
            int fed = flick.feed(5f, frame, 10f);
            if (fed != 0) {
                switches++;
                side = fed;
            }
        }
        assertEquals(1, switches, "one flick, one switch");
        assertEquals(1, side);

        // a drift of 30 degrees a second, for five seconds, after the cooldown has passed
        flick.reset();
        for (int i = 0; i < 300; i++) {
            assertEquals(0, flick.feed(0.5f, frame, 10f), "a slow turn is not a flick, frame " + i);
        }

        // left
        flick.reset();
        int left = 0;
        for (int i = 0; i < 6; i++) {
            left += flick.feed(-4f, frame, 10f);
        }
        assertEquals(-1, left);

        // a threshold of zero switches only by the action
        flick.reset();
        assertEquals(0, flick.feed(90f, frame, 0f));
    }

    /** Back and forth inside the window cancels rather than switching. */
    @Test
    void aShakeIsNotAFlick() {
        LockOnRules.Flick flick = new LockOnRules.Flick();
        for (int i = 0; i < 60; i++) {
            assertEquals(0, flick.feed(i % 2 == 0 ? 6f : -6f, 1f / 60f, 10f), "frame " + i);
        }
    }

    private static float wrap(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped >= 180f) {
            wrapped -= 360f;
        }
        if (wrapped < -180f) {
            wrapped += 360f;
        }
        return wrapped;
    }
}
