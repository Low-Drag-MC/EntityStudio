package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The arithmetic an animation graph keeps needing — Unreal's {@code UKismetAnimationLibrary}, where its
 * {@code Calculate Direction} lives.
 */
@ScriptClass(category = "es_anim", threadSafe = true)
public final class AnimationLibrary {

    private AnimationLibrary() {}

    /**
     * Which way a body moves relative to the way it faces, degrees — what feeds a directional blend space: 0 straight
     * ahead, -90 strafing left, +90 strafing right, ±180 straight back. Zero while the body is still.
     *
     * @param velocity world-space velocity, or any world direction the body travels — what it was asked to do, say.
     *                 The part along Up is ignored.
     * @param facing   the body's yaw, degrees — an entity's (0 south, 90 west), what Get Actor Yaw answers
     * @param deadZone the speed below which the body counts as still, blocks per second: a velocity of a few
     *                 millimetres is a direction to the arithmetic and nothing to the eye, and would flick a standing
     *                 body between strafes as the last of its momentum drains
     * @param up       the up the facing is measured about — a body's yaw is an angle about its own up, so one running
     *                 along a wall runs along the wall's ground. Unwired, the world's.
     * @implNote Unreal's {@code Calculate Direction}, which takes the whole rotation
     * ({@code CalculateDirection(Velocity, BaseRotation)}); a yaw and the up
     * it is about are the same thing in two pieces. Minecraft's forward is {@code (-sin yaw, 0, cos yaw)} — the minus
     * is Minecraft's, and hand-building this from four trig nodes got it mirrored twice (west and east swapped), which
     * is why it is one call.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"direction", "strafe angle", "locomotion angle"})
    public static float calculateDirection(
            Vector3fc velocity, float facing, @ScriptPin(defaultValue = "0.01") float deadZone, Vector3fc up) {
        return directionAbout(velocity == null ? ZERO : velocity, up == null ? ZERO : up, facing, deadZone);
    }

    private static final Vector3fc ZERO = new Vector3f();

    /**
     * {@link #directionOf} for a body whose facing is measured about {@code up}: the velocity is turned into the
     * body's frame (doc 43) and the rest is the same. A zero {@code up} is the world's. Allocates only for a body
     * something has turned.
     */
    public static float directionAbout(Vector3fc velocity, Vector3fc up, float facing, float deadZone) {
        float x = velocity.x();
        float z = velocity.z();
        if (up.lengthSquared() > 1e-12f && !(up.x() == 0f && up.z() == 0f && up.y() > 0f)) {
            Vector3f local = new Vector3f(velocity);
            MovementUtils.worldToLocal(new Vector3f(up).normalize(), local);
            x = local.x;
            z = local.z;
        }
        return directionOf(x, z, facing, deadZone);
    }

    /**
     * The arithmetic, on its own so it can be tested without a graph around it.
     *
     * @param facing   the body's yaw, degrees
     * @param deadZone speed below which the answer is 0 rather than the direction of noise
     * @return degrees in {@code [-180, 180]}: 0 ahead, −90 left, +90 right, ±180 behind
     */
    public static float directionOf(float velocityX, float velocityZ, float facing, float deadZone) {
        float dead = Math.max(0f, deadZone);
        if (velocityX * velocityX + velocityZ * velocityZ <= dead * dead) {
            return 0f;
        }
        double yaw = Math.toRadians(facing);
        // Minecraft's forward is (-sin, cos); the minus is the whole point
        double forwardX = -Math.sin(yaw);
        double forwardZ = Math.cos(yaw);
        // the signed angle from forward to the travel direction, about the up axis
        double cross = forwardX * velocityZ - forwardZ * velocityX;
        double dot = forwardX * velocityX + forwardZ * velocityZ;
        return (float) Math.toDegrees(Math.atan2(cross, dot));
    }
}
