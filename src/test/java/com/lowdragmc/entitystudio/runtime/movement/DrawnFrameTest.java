package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>A change of up is drawn as a turn, not a cut</b> (doc 43, R9.6): the frame a body is drawn in
 * eases from where the drawing was to where the simulation is — the whole blend for a flip, one tick
 * for the sliver a planet's curve turns it by.
 */
class DrawnFrameTest {

    private static final Vector3f WORLD_UP = new Vector3f(0f, 1f, 0f);
    private static final Vector3f WALL = new Vector3f(1f, 0f, 0f);

    private static Vector3f upOf(Quaternionf frame) {
        return frame.transform(new Vector3f(0f, 1f, 0f));
    }

    private static void assertSame(Quaternionf expected, Quaternionf actual, String message) {
        float dot =
                Math.abs(expected.x * actual.x + expected.y * actual.y + expected.z * actual.z + expected.w * actual.w);
        assertEquals(1f, dot, 1e-5f, message + ": " + expected + " against " + actual);
    }

    /** ⭐ The first up is where the body is: a body saved on the ceiling loads on the ceiling. */
    @Test
    void theFirstUpIsTakenAsItIs() {
        DrawnFrame frame = new DrawnFrame();
        assertFalse(frame.follow(new Vector3f(0f, -1f, 0f), 1, 0f, 10f), "no blend began");
        Vector3f up = upOf(frame.evaluate(0f, new Quaternionf()));
        assertEquals(-1f, up.y, 1e-5f, "drawn on the ceiling from the first frame: " + up);
    }

    /** ⭐⭐ A flip takes the whole blend, eased at both ends, and lands on the simulation's frame. */
    @Test
    void aFlipIsDrawnOverTheWholeBlend() {
        DrawnFrame frame = new DrawnFrame();
        frame.follow(WORLD_UP, 1, 0f, 10f);
        assertTrue(frame.follow(WALL, 5, 0f, 10f), "a blend began");

        // it starts where the step the tick drew starts — a tick back
        assertSame(new Quaternionf(), frame.evaluate(4f, new Quaternionf()), "from the world's frame");
        assertSame(
                MovementUtils.worldToGravity(WALL, new Quaternionf()),
                frame.evaluate(14f, new Quaternionf()),
                "on the wall's ten ticks later");
        assertFalse(frame.isSettled(13.9f));
        assertTrue(frame.isSettled(14f));

        // eased: a quarter of the way through the time is well short of a quarter of the turn —
        // smoothstep puts it at 0.156 of it; ⚠️ "short of 0.25" was the first version of this, and a
        // linear blend landed on 22.49999° and passed it
        float quarter = angleFromUp(upOf(frame.evaluate(6.5f, new Quaternionf())));
        assertEquals(0.15625f * 90f, quarter, 0.05f, "eased in");
        float half = angleFromUp(upOf(frame.evaluate(9f, new Quaternionf())));
        assertEquals(45f, half, 1e-3f, "halfway in time is halfway round");
    }

    /** The sliver a planet turns a body by takes one tick: the ordinary interpolation, not a lag. */
    @Test
    void aSmallTurnTakesOneTick() {
        DrawnFrame frame = new DrawnFrame();
        frame.follow(WORLD_UP, 1, 0f, 10f);
        Vector3f tilted =
                new Vector3f((float) Math.sin(Math.toRadians(2.0)), (float) Math.cos(Math.toRadians(2.0)), 0f);
        frame.follow(tilted, 5, 0f, 10f);

        assertTrue(frame.isSettled(5f), "done by the end of the tick");
        assertEquals(
                0.5f,
                angleFromUp(upOf(frame.evaluate(4.25f, new Quaternionf()))),
                1e-2f,
                "and linear through it — no easing to stall at every tick");
    }

    /** A flip that lands during a flip starts from wherever the drawing had got to. */
    @Test
    void aFlipDuringAFlipStartsFromTheDrawing() {
        DrawnFrame frame = new DrawnFrame();
        frame.follow(WORLD_UP, 1, 0f, 10f);
        frame.follow(WALL, 5, 0f, 10f);
        Quaternionf midway = frame.evaluate(8f, new Quaternionf());

        frame.follow(new Vector3f(0f, -1f, 0f), 9, 0f, 10f); // the next tick's step starts at 8

        assertSame(midway, frame.evaluate(8f, new Quaternionf()), "no jump");
    }

    /**
     * ⭐ The twist the drawn angles took is taken back out of where the frame starts, so the body
     * the world sees does not move on the frame the change lands — the frame times the angles is
     * what it was.
     */
    @Test
    void theTwistIsTakenBackOutOfTheStart() {
        DrawnFrame frame = new DrawnFrame();
        frame.follow(WALL, 1, 0f, 10f);
        Quaternionf before =
                frame.evaluate(1f, new Quaternionf()).mul(Orientation.toQuaternion(30f, 10f, 0f, new Quaternionf()));

        Vector3f next = new Vector3f(0f, 0f, 1f);
        float twist = MovementUtils.twistDegrees(WALL, next, 30f);
        assertTrue(Math.abs(twist) > 1f, "a real twist: " + twist);
        frame.follow(next, 5, twist, 10f);

        Quaternionf after = frame.evaluate(4f, new Quaternionf())
                .mul(Orientation.toQuaternion(30f + twist, 10f, 0f, new Quaternionf()));
        assertSame(before, after, "the body where it was");
        // and it arrives turned by the shortest arc between the two walls
        Quaternionf arrived = frame.evaluate(14f, new Quaternionf())
                .mul(Orientation.toQuaternion(30f + twist, 10f, 0f, new Quaternionf()));
        Quaternionf carried = MovementUtils.shortestArc(WALL, next, new Vector3f(), new Quaternionf())
                .mul(before, new Quaternionf());
        assertSame(carried, arrived, "carried by the arc");
    }

    /** Upright means upright and settled: a body flipping back is still drawn turned on the way. */
    @Test
    void theWorldFrameIsOnlyTheWorldsOnceTheDrawingIsBack() {
        DrawnFrame frame = new DrawnFrame();
        frame.follow(WALL, 1, 0f, 10f);
        assertFalse(frame.isWorldFrame(1f));
        frame.follow(WORLD_UP, 5, 0f, 10f);
        assertFalse(frame.isWorldFrame(8f), "still turning back");
        assertTrue(frame.isWorldFrame(14f));
    }

    private static float angleFromUp(Vector3f up) {
        return (float) Math.toDegrees(Math.acos(Math.max(-1f, Math.min(1f, up.y))));
    }
}
