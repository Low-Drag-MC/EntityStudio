package com.lowdragmc.entitystudio.client.bars;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.ESClientConfig.WorldBarsMode;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** When bars over a body show, and where on the screen a point lands. */
class WorldBarsTest {

    private static final double NEVER = Double.NEGATIVE_INFINITY;

    private static float alpha(WorldBarsMode mode, double now, double hurtAt, double aimedAt) {
        return WorldBars.alpha(mode, now, hurtAt, aimedAt, 4f);
    }

    @Test
    void offNeverAndAlwaysAlways() {
        assertEquals(0f, alpha(WorldBarsMode.OFF, 10, 10, 10));
        assertEquals(1f, alpha(WorldBarsMode.ALWAYS, 10, NEVER, NEVER));
    }

    @Test
    void hurtShowsForTheLingerThenFades() {
        assertEquals(0f, alpha(WorldBarsMode.HURT, 10, NEVER, NEVER), "never hurt");
        assertEquals(1f, alpha(WorldBarsMode.HURT, 10, 10, NEVER), "just hurt");
        assertEquals(1f, alpha(WorldBarsMode.HURT, 13.4, 10, NEVER), "still well inside");
        assertEquals(0.5f, alpha(WorldBarsMode.HURT, 13.75, 10, NEVER), 1e-4f, "half way through the last half second");
        assertEquals(0f, alpha(WorldBarsMode.HURT, 14.01, 10, NEVER), "the linger over");
    }

    @Test
    void beingAimedAtCountsOnlyWhereTheModeSaysSo() {
        assertEquals(0f, alpha(WorldBarsMode.HURT, 10, NEVER, 10));
        assertEquals(1f, alpha(WorldBarsMode.HURT_OR_AIMED, 10, NEVER, 10));
        assertEquals(1f, alpha(WorldBarsMode.HURT_OR_AIMED, 10, 9, 2), "the later of the two");
    }

    @Test
    void aPointAheadLandsWhereTheProjectionPutsIt() {
        Matrix4f view = new Matrix4f();
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(70), 2f, 0.05f, 100f);
        Vector3f at = new Vector3f();
        assertTrue(WorldBars.project(view, projection, 0, 0, -5, 400, 200, at));
        assertEquals(200f, at.x, 1e-3f, "straight ahead is the middle");
        assertEquals(100f, at.y, 1e-3f);
        assertEquals(5f, at.z, 1e-3f, "the depth");
        assertTrue(WorldBars.project(view, projection, 1, 1, -5, 400, 200, at));
        assertTrue(at.x > 200f && at.y < 100f, "up and to the right is up and to the right on the screen: " + at);
    }

    @Test
    void fullSizeUpCloseSmallerFurtherDownToHalf() {
        assertEquals(1f, WorldBars.scale(0.0));
        assertEquals(1f, WorldBars.scale(8.0));
        assertEquals(0.5f, WorldBars.scale(16.0), 1e-6f);
        assertEquals(0.5f, WorldBars.scale(64.0), "never smaller than half");
    }

    /** The wider of the old fixed width, shrinking with the distance, and the body's own with a margin. */
    @Test
    void aBarIsNeverNarrowerThanItsBody() {
        assertEquals(40f, WorldBars.width(1f, 0.3f, 20f), 1e-4f, "a chicken far enough off: the fixed width");
        assertEquals(20f, WorldBars.width(0.5f, 0.3f, 10f), 1e-4f, "and smaller further off");
        assertEquals(75f, WorldBars.width(1f, 0.6f, 100f), 1e-4f, "a zombie up close: its 0.6 counted as 0.75");
        assertEquals(100f, WorldBars.width(1f, 4f, 20f), 1e-4f, "a large body: 4 blocks and a quarter more");
        assertEquals(120f, WorldBars.width(1f, 4f, 200f), 1e-4f, "never wider than 120");
        assertEquals(40f, WorldBars.width(1f, 1f, Float.NaN), 1e-4f, "a broken projection is the fixed width");
        assertEquals(40f, WorldBars.width(1f, 1f, Float.POSITIVE_INFINITY), 1e-4f, "and so is an endless one");
    }

    @Test
    void aPointBehindTheCameraIsNotOnTheScreen() {
        Matrix4f view = new Matrix4f();
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(70), 2f, 0.05f, 100f);
        assertFalse(WorldBars.project(view, projection, 0, 0, 5, 400, 200, new Vector3f()));
    }

    @Test
    void theCameraTurnedIsTakenIntoAccount() {
        // turned to face +x: a point five blocks along +x is straight ahead
        Matrix4f view = new Matrix4f().rotateY((float) Math.toRadians(90));
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(70), 2f, 0.05f, 100f);
        Vector3f at = new Vector3f();
        assertTrue(WorldBars.project(view, projection, 5, 0, 0, 400, 200, at));
        assertEquals(200f, at.x, 1e-3f);
    }
}
