package com.lowdragmc.entitystudio.runtime.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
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

    /** A 400 by 300 screen, 16 in from the sides and top and 56 from the bottom: the middle is (200, 150). */
    private static Vector3f edge(float dx, float dy, boolean behind) {
        Vector3f at = new Vector3f();
        LockOnRules.edge(dx, dy, behind, 400f, 300f, 16f, 16f, 56f, at);
        return at;
    }

    /** Along the line from the middle to the first edge it meets, pointing the way the line runs. */
    @Test
    void anEdgeMarkerSitsOnTheEdgeTheLineMeetsFirst() {
        Vector3f right = edge(10f, 0f, false);
        assertEquals(384f, right.x, 1e-3f);
        assertEquals(150f, right.y, 1e-3f);
        assertEquals(90f, right.z, 1e-3f);

        // up and left alike: the top is nearer the middle than the left side
        Vector3f upLeft = edge(-1f, -1f, false);
        assertEquals(66f, upLeft.x, 1e-3f);
        assertEquals(16f, upLeft.y, 1e-3f);
        assertEquals(-45f, upLeft.z, 1e-3f);

        // the bottom keeps clear of the hotbar
        Vector3f down = edge(0f, 3f, false);
        assertEquals(200f, down.x, 1e-3f);
        assertEquals(244f, down.y, 1e-3f);
        assertEquals(180f, Math.abs(down.z), 1e-3f);
    }

    /** Behind the view is pointed at from the bottom half — straight behind from the bottom — never from the top. */
    @Test
    void anEdgeMarkerForABodyBehindNeverPointsUp() {
        Vector3f behindAbove = edge(0f, -5f, true);
        assertEquals(200f, behindAbove.x, 1e-3f);
        assertEquals(244f, behindAbove.y, 1e-3f);

        Vector3f straightBehind = edge(0f, 0f, true);
        assertEquals(200f, straightBehind.x, 1e-3f);
        assertEquals(244f, straightBehind.y, 1e-3f);

        Vector3f behindRight = edge(4f, -1f, true);
        assertEquals(384f, behindRight.x, 1e-3f);
        assertTrue(behindRight.y > 150f, "below the middle, got " + behindRight.y);
    }

    /** Turned in steps, so a slowly moving body does not shimmer the picture; and a screen too small keeps the middle. */
    @Test
    void anEdgeMarkerTurnsInStepsAndFitsAnyScreen() {
        assertEquals(0f, edge((float) Math.tan(Math.toRadians(10)), -1f, false).z, 1e-3f);
        assertEquals(22.5f, edge((float) Math.tan(Math.toRadians(12)), -1f, false).z, 1e-3f);

        Vector3f tiny = new Vector3f();
        LockOnRules.edge(5f, 0f, false, 20f, 20f, 16f, 16f, 56f, tiny);
        assertEquals(10f, tiny.x, 1e-3f);
        assertEquals(10f, tiny.y, 1e-3f);
    }

    @Test
    void eachPerspectiveChoiceDrawsWhatItSays() {
        assertTrue(LockOnMarkers.BOTH.marker() && LockOnMarkers.BOTH.edgeMarker());
        assertTrue(LockOnMarkers.MARKER.marker() && !LockOnMarkers.MARKER.edgeMarker());
        assertTrue(!LockOnMarkers.EDGE_MARKER.marker() && LockOnMarkers.EDGE_MARKER.edgeMarker());
        assertTrue(!LockOnMarkers.NONE.marker() && !LockOnMarkers.NONE.edgeMarker());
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
