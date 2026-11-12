package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>How much of a base's turn a body standing on it takes</b> — {@link MovementUtils#twistYawDegrees} — and the
 * rotation an entity facing a yaw is turned by ({@link MovementUtils#yawRotation}).
 */
class BaseRotationTest {

    private static final Vector3f UP = new Vector3f(0f, 1f, 0f);

    private static float twist(Quaterniond q, Vector3f up) {
        return MovementUtils.twistYawDegrees(q.x, q.y, q.z, q.w, up);
    }

    /** ⚠️ Not {@code Quaterniond.rotationX}: in Minecraft's JOML (1.10.5) it sets {@code (sin, 0, cos, 0)}. */
    static Quaterniond aboutX(double radians) {
        return new Quaterniond().rotationAxis(radians, 1, 0, 0);
    }

    /** The entity kind's pose turns an offset exactly as the yaw-only base did: {@link MovementUtils#rotateYaw}. */
    @Test
    void aYawRotationTurnsAsMinecraftsYawDoes() {
        for (float yaw : new float[] {0f, 37f, 90f, -135f, 180f, 271.5f}) {
            Vector3d turned =
                    MovementUtils.yawRotation(yaw, new Quaterniond()).transform(new Vector3d(1.5, 0.25, -2.0));
            Vector3f expected = new Vector3f(1.5f, 0.25f, -2.0f);
            MovementUtils.rotateYaw(expected, yaw);
            assertEquals(expected.x, turned.x, 1e-5, "x at " + yaw);
            assertEquals(0.25, turned.y, 1e-12, "y at " + yaw);
            assertEquals(expected.z, turned.z, 1e-5, "z at " + yaw);
        }
    }

    @Test
    void aYawRotationsTwistIsItsYaw() {
        for (float yaw : new float[] {0f, 37f, 90f, -135f, 179f, -179f}) {
            assertEquals(yaw, twist(MovementUtils.yawRotation(yaw, new Quaterniond()), UP), 1e-4f, "at " + yaw);
        }
    }

    /**
     * ⭐ <b>A see-saw does not spin what stands on it</b>, whichever way that faces: the turn's twist about up, not
     * Unreal's "turn the facing by the whole rotation, then level it", which for a body facing across the tilt axis
     * answers a turn the deck never made.
     */
    @Test
    void aTipWithoutATurnTurnsNothing() {
        assertEquals(0f, twist(aboutX(0.6), UP), 1e-6f);
        assertEquals(0f, twist(new Quaterniond().rotationAxis(0.6, 1, 0, 1), UP), 1e-6f);
        assertEquals(0f, twist(new Quaterniond().rotationZ(-1.2), UP), 1e-6f);
    }

    /** A turn and a tip together take the turn, in either order. */
    @Test
    void aTurnWithATipTakesTheTurn() {
        Quaterniond turn = MovementUtils.yawRotation(50f, new Quaterniond());
        Quaterniond tip = new Quaterniond().rotationAxis(0.4, 1, 0, 2);
        assertEquals(50f, twist(new Quaterniond(tip).mul(turn), UP), 1e-4f, "tipped after turning");
        assertEquals(50f, twist(new Quaterniond(turn).mul(tip), UP), 1e-4f, "turned after tipping");
    }

    /**
     * ⚠️ About the <b>body's</b> up: on a wall whose up is +X, a turn about +X is the body's yaw and a turn about the
     * world's up is a tip. A yaw is a left-handed turn ({@link Orientation}), so a right-handed turn of θ about the
     * body's up is a yaw of −θ.
     */
    @Test
    void onAWallTheTurnIsAboutTheWallsUp() {
        Vector3f wallUp = new Vector3f(1f, 0f, 0f);
        assertEquals(-30f, twist(aboutX(Math.toRadians(30)), wallUp), 1e-4f);
        assertEquals(0f, twist(new Quaterniond().rotationY(Math.toRadians(30)), wallUp), 1e-4f);
        Vector3f ceiling = new Vector3f(0f, -1f, 0f);
        assertEquals(
                30f,
                twist(new Quaterniond().rotationY(Math.toRadians(30)), ceiling),
                1e-4f,
                "upside down, the world's left-hand turn is the body's right");
    }

    /** A half turn about a level axis has no twist to speak of: zero, not NaN. */
    @Test
    void aHalfTurnAcrossUpTurnsNothing() {
        assertEquals(0f, twist(aboutX(Math.PI), UP), 1e-5f);
        assertEquals(0f, twist(new Quaterniond(0, 0, 0, 0), UP), 0f);
    }

    /** −q is the same rotation as q, and has to read as the same turn. */
    @Test
    void theOtherSignOfARotationIsTheSameTurn() {
        Quaterniond q = new Quaterniond().rotationXYZ(0.2, 1.1, -0.3);
        Quaterniond negated = new Quaterniond(-q.x, -q.y, -q.z, -q.w);
        assertEquals(twist(q, UP), twist(negated, UP), 1e-4f);
    }
}
