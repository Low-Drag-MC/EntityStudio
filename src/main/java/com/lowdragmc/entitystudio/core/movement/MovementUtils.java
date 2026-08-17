package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;

/** The arithmetic walking and falling both need, in one place so it cannot drift apart. */
public final class MovementUtils {

    private MovementUtils() {
    }

    /**
     * The intent as a direction with magnitude in 0..1.
     *
     * <p>Clamped rather than normalised: an analogue stick at half deflection means half speed, and
     * normalising would turn every input into a sprint. Only lengths above 1 are scaled down, which
     * is what makes "several systems each pushed a bit" add up sensibly.
     */
    public static void clampIntent(Vector3f intent, Vector3f out) {
        float lengthSq = intent.lengthSquared();
        if (lengthSq > 1f) {
            float inverse = 1f / (float) Math.sqrt(lengthSq);
            out.set(intent).mul(inverse);
        } else {
            out.set(intent);
        }
    }

    /**
     * Moves {@code velocity}'s horizontal part toward {@code target}, then applies braking.
     *
     * <p>Acceleration toward a target rather than "add force and cap": it is what makes turning feel
     * responsive at speed, because the correction toward a new direction is proportional to how
     * wrong the current one is, and it is how Unreal's {@code CalcVelocity} behaves. Turning on the
     * spot therefore keeps its speed instead of decelerating through the turn.
     *
     * @param accel   blocks/s² toward the target
     * @param braking blocks/s² applied when there is no target
     */
    public static void accelerateHorizontal(Vector3f velocity, Vector3f target, float accel,
                                            float braking, float stopThreshold, float dt) {
        float dx = target.x - velocity.x;
        float dz = target.z - velocity.z;
        boolean wanted = target.x != 0f || target.z != 0f;
        float rate = (wanted ? accel : braking) * dt;
        float distance = (float) Math.sqrt(dx * dx + dz * dz);
        if (distance <= rate || distance < 1e-6f) {
            velocity.x = target.x;
            velocity.z = target.z;
        } else {
            float scale = rate / distance;
            velocity.x += dx * scale;
            velocity.z += dz * scale;
        }
        // exponential approach never arrives, so a "stopped" mover keeps a millimetre of drift
        // forever — which a locomotion blend reads as walking
        if (!wanted && Math.abs(velocity.x) < stopThreshold && Math.abs(velocity.z) < stopThreshold) {
            velocity.x = 0f;
            velocity.z = 0f;
        }
    }

    /** True when a contact normal is shallow enough to stand on. */
    public static boolean isWalkable(Vector3f normal, float walkableFloorCos) {
        return normal.y >= walkableFloorCos;
    }
}
