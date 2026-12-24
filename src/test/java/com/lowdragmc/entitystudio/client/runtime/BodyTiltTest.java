package com.lowdragmc.entitystudio.client.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class BodyTiltTest {

    private static final float DEGREES = (float) Math.PI / 180f;

    @Test
    void aBlowLeansItThatFarAndItSpringsBack() {
        BodyTilt tilt = new BodyTilt();
        assertTrue(tilt.isUpright());
        tilt.push(-1f, 0f, 14f * DEGREES);
        float most = 0f;
        for (int i = 0; i < 200; i++) {
            tilt.step(0.005f);
            most = Math.min(most, tilt.leanAhead());
        }
        assertEquals(-14f, most / DEGREES, 0.1f);
        assertEquals(0f, tilt.leanRight());
        assertTrue(tilt.isUpright(), "a second later it is over");
    }

    @Test
    void itMovesTheSameWhateverTheFrameRate() {
        BodyTilt smooth = new BodyTilt();
        BodyTilt once = new BodyTilt();
        for (BodyTilt tilt : new BodyTilt[] {smooth, once}) {
            tilt.push(0.6f, 0.8f, 10f * DEGREES);
            tilt.rest(-0.2f, 0.1f, 1.5f);
        }
        for (int i = 0; i < 60; i++) {
            smooth.step(1f / 240f);
        }
        once.step(0.25f);
        assertEquals(once.leanAhead(), smooth.leanAhead(), 1e-4f);
        assertEquals(once.leanRight(), smooth.leanRight(), 1e-4f);
        assertEquals(once.roll(), smooth.roll(), 1e-4f);
    }

    @Test
    void whileHeldItIsNotUpright() {
        BodyTilt tilt = new BodyTilt();
        tilt.rest(-16f * DEGREES, 0f, 0f);
        assertFalse(tilt.isUpright(), "about to lean");
        tilt.step(10f);
        assertEquals(-16f, tilt.leanAhead() / DEGREES, 1e-3f);
        assertFalse(tilt.isUpright());
        tilt.rest(0f, 0f, 0f);
        tilt.step(10f);
        assertTrue(tilt.isUpright(), "however long it was not looked at");
    }

    /** Facing south, yaw 0, ahead is +Z and the right is −X; facing west, 90, ahead is −X and the right −Z. */
    @Test
    void itLeansTheWayItIsPushedWhicheverWayItFaces() {
        assertTop(0f, 1f, 0f, 0f, 1f);
        assertTop(0f, 0f, 1f, -1f, 0f);
        assertTop(90f, 1f, 0f, -1f, 0f);
        assertTop(90f, 0f, 1f, 0f, -1f);
    }

    private static void assertTop(float yaw, float ahead, float right, float x, float z) {
        BodyTilt tilt = new BodyTilt();
        float angle = 10f * DEGREES;
        tilt.rest(ahead * angle, right * angle, 0f);
        tilt.step(10f);
        Vector3f top = tilt.turn(yaw, 1f, new Quaternionf()).transform(new Vector3f(0f, 1f, 0f));
        assertEquals(x * Math.sin(angle), top.x, 1e-4);
        assertEquals(z * Math.sin(angle), top.z, 1e-4);
        assertEquals(Math.cos(angle), top.y, 1e-4);
    }

    /** {@code LivingEntityRenderer.setupRotations}: the turn to where it faces, then a roll about the model's own Z. */
    @Test
    void itFallsOverToTheSideMinecraftsDeadDo() {
        for (float yaw : new float[] {0f, 37f, 90f, 200f}) {
            BodyTilt tilt = new BodyTilt();
            tilt.rest(0f, 0f, 90f * DEGREES);
            tilt.step(10f);
            Quaternionf facing = new Quaternionf().rotateY((180f - yaw) * DEGREES);
            Quaternionf ours = tilt.turn(yaw, 1f, new Quaternionf()).mul(facing);
            Quaternionf dead = new Quaternionf(facing).rotateZ(90f * DEGREES);
            Vector3f point = new Vector3f(0.3f, 1.2f, -0.4f);
            Vector3f at = ours.transform(new Vector3f(point));
            assertEquals(0f, at.distance(dead.transform(new Vector3f(point))), 1e-3f, "facing " + yaw);
        }
    }

    @Test
    void lyingItRestsOnTheGround() {
        BodyTilt tilt = new BodyTilt();
        tilt.rest(0f, 0f, 90f * DEGREES);
        tilt.step(10f);
        assertEquals(0.3f, tilt.lift(0.6f, 1.95f, 1f), 1e-3f, "half its width above, on its side");
        assertEquals(0f, tilt.lift(0.6f, 1.95f, 0f), 1e-3f);
        assertEquals(0.4f, tilt.lift(1.4f, 1.6f, 1f), 1e-3f, "a horse's box is as wide as the horse is long");
        tilt.rest(0f, 0f, 180f * DEGREES);
        tilt.step(10f);
        assertEquals(0.9f, tilt.lift(1.4f, 0.9f, 1f), 1e-3f, "its height above, on its back");
    }

    @Test
    void aBlowDoesNotDriveOneThatLiesIntoTheGround() {
        BodyTilt tilt = new BodyTilt();
        tilt.rest(0f, 0f, 90f * DEGREES);
        tilt.step(10f);
        Quaternionf lying = tilt.turn(0f, 1f, new Quaternionf());
        tilt.push(0f, 1f, 20f * DEGREES);
        tilt.step(0.08f);
        assertTrue(Math.abs(tilt.leanRight()) > 10f * DEGREES);
        Vector3f head = new Vector3f(0f, 1f, 0f);
        assertEquals(
                0f,
                tilt.turn(0f, 1f, new Quaternionf())
                        .transform(new Vector3f(head))
                        .distance(lying.transform(head)),
                1e-3f);
    }
}
