package com.lowdragmc.entitystudio.core.warp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link WarpMath}: the two spaces and the two yaws, pinned to the conventions the mover already uses. */
class WarpMathTest {

    private static final float EPS = 1e-4f;

    @Test
    void modelToWorldIsTheMovesOwnTwoSteps() {
        // MontageRootMotionMoveTest: yaw 0 faces +z, and the model's +x, after its half turn, is world −x
        Vector3f world = WarpMath.modelToWorld(new Vector3f(4f, 0f, 0f), 0f, 1f, new Vector3f());
        assertEquals(-4f, world.x, EPS);
        assertEquals(0f, world.z, EPS);
        // a body facing −x (yaw 90) carries the same travel along −z
        WarpMath.modelToWorld(new Vector3f(4f, 0f, 0f), 90f, 1f, world);
        assertEquals(0f, world.x, EPS);
        assertEquals(-4f, world.z, EPS);
        // the scale is the prefab's
        WarpMath.modelToWorld(new Vector3f(4f, 0f, 0f), 180f, 0.25f, world);
        assertEquals(1f, world.x, EPS);
    }

    @Test
    void worldToModelUndoesIt() {
        Vector3f model = new Vector3f(1.5f, -2f, 3f);
        for (float yaw : new float[] {0f, 37f, 90f, 180f, -120f}) {
            Vector3f world = WarpMath.modelToWorld(model, yaw, 0.4f, new Vector3f());
            Vector3f back = WarpMath.worldToModel(world, yaw, 0.4f, new Vector3f());
            assertEquals(model.x, back.x, EPS, "yaw " + yaw);
            assertEquals(model.y, back.y, EPS);
            assertEquals(model.z, back.z, EPS);
        }
        assertEquals(
                0f,
                WarpMath.worldToModel(new Vector3f(1f, 1f, 1f), 0f, 0f, new Vector3f())
                        .length(),
                "a zero scale answers zero rather than infinity");
    }

    @Test
    void facingYawIsMinecraftsYaw() {
        assertEquals(0f, WarpMath.facingYaw(0f, 0f, 0f, 5f), EPS, "+z is yaw 0");
        assertEquals(90f, WarpMath.facingYaw(0f, 0f, -5f, 0f), EPS, "−x is yaw 90");
        assertEquals(-90f, WarpMath.facingYaw(0f, 0f, 5f, 0f), EPS, "+x is yaw −90");
        assertEquals(180f, Math.abs(WarpMath.facingYaw(1f, 1f, 1f, -4f)), EPS, "−z is yaw ±180");
        assertEquals(0f, WarpMath.facingYaw(2f, 2f, 2f, 2f), EPS, "a coincident point faces +z rather than NaN");
    }

    @Test
    void forwardAndRightAgreeWithFacingYaw() {
        for (float yaw : new float[] {0f, 45f, 90f, 180f, -90f}) {
            Vector3f forward = WarpMath.forward(yaw, new Vector3f());
            assertEquals(
                    0f,
                    WarpMath.deltaAngleDeg(yaw, WarpMath.facingYaw(0f, 0f, forward.x, forward.z)),
                    EPS,
                    "yaw " + yaw);
            Vector3f right = WarpMath.right(yaw, new Vector3f());
            assertEquals(0f, forward.dot(right), EPS, "right is perpendicular");
            assertEquals(1f, right.length(), EPS);
        }
        // facing south (+z), the right hand points west (−x)
        assertEquals(-1f, WarpMath.right(0f, new Vector3f()).x, EPS);
    }

    @Test
    void aClipsTurnIsTheOppositeBodyTurn() {
        // a root that turns +90° about +y in the clip: its forward (−z) goes to −x, which is body
        // yaw 90 for a body that faced +z... under the half turn the body's yaw goes DOWN by 90
        assertEquals(-90f, WarpMath.modelYawToBodyDeg((float) Math.toRadians(90)), EPS);
        // and the two-step mapping agrees: the turned model forward, mapped to the world
        Vector3f turnedForward = new Vector3f(0f, 0f, -1f).rotateY((float) Math.toRadians(90));
        Vector3f world = WarpMath.modelToWorld(turnedForward, 0f, 1f, new Vector3f());
        assertEquals(-90f, WarpMath.facingYaw(0f, 0f, world.x, world.z), EPS);
    }

    @Test
    void deltaAngleIsTheShortestSignedTurn() {
        assertEquals(20f, WarpMath.deltaAngleDeg(170f, -170f), EPS);
        assertEquals(-20f, WarpMath.deltaAngleDeg(-170f, 170f), EPS);
        assertEquals(-180f, WarpMath.deltaAngleDeg(0f, 180f), EPS, "a half turn is the wrap's lower edge");
        assertTrue(WarpMath.nearlyZero(1e-5f, -1e-5f, 0f, 1e-4f));
        assertFalse(WarpMath.nearlyZero(1e-3f, 0f, 0f, 1e-4f));
    }
}
