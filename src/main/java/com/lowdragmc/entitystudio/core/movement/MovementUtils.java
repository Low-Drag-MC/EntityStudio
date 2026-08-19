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

    /**
     * Moves one scalar toward a target by at most {@code rate}, landing exactly on it.
     *
     * <p>The one-axis form of {@link #accelerateHorizontal}. Exact arrival rather than an
     * exponential approach for the same reason that method has a stop threshold: something that
     * never quite reaches its target leaves a residue every consumer downstream has to know to
     * ignore.
     */
    public static float approach(float value, float target, float rate) {
        float delta = target - value;
        if (Math.abs(delta) <= rate) {
            return target;
        }
        return value + Math.copySign(rate, delta);
    }

    /**
     * Replaces the horizontal velocity with what the sweep actually achieved.
     *
     * <p>Called only when something was in the way. It is not "zero it", because <b>sliding</b>:
     * vanilla's {@code Entity.move} clips each axis on its own, so a mover walking into a wall at an
     * angle really does keep travelling along it. Zeroing both axes threw that away — the position
     * still slid, because the collider did the work, but the velocity restarted from zero every tick,
     * so brushing a wall dropped the mover to a fraction of its speed and the locomotion blend
     * stuttered with it. Unreal does the same thing after {@code SlideAlongSurface}.
     *
     * <p><b>Never faster than what was asked for.</b> {@code move} also shoves a mover out of a block
     * it was standing inside, and reading that displacement as a velocity would launch it across the
     * world — from a collision, which is precisely when the mover is least able to recover.
     */
    public static void adoptSweptVelocity(Vector3f velocity, Vector3f moved, float dt) {
        if (dt <= 1e-5f) {
            velocity.x = 0f;
            velocity.z = 0f;
            return;
        }
        velocity.x = slower(velocity.x, moved.x / dt);
        velocity.z = slower(velocity.z, moved.z / dt);
    }

    private static float slower(float asked, float achieved) {
        return Math.abs(achieved) < Math.abs(asked) ? achieved : asked;
    }

    /**
     * Drops upward velocity that ran into a ceiling.
     *
     * <p>Here rather than copied into each mode because every mode that can send a mover upward
     * needs it and only one of them had it: walking's jump branch left a full 8.4 blocks/s of climb
     * on a mover pinned under a slab, which the animation graph reads as a jump and the next tick
     * integrates into displacement that goes nowhere.
     */
    public static void stopAtCeiling(Vector3f velocity, boolean verticalCollision) {
        if (verticalCollision && velocity.y > 0f) {
            velocity.y = 0f;
        }
    }

    /**
     * A jump fires on a fresh press, not on a held key.
     *
     * <p>Here rather than on walking, which is where it started: falling needs the same answer for
     * air jumps, and reaching across to a sibling mode for it stopped being reasonable once modes
     * became subclassable — a {@code GlideMode} that wants the rule should not have to name
     * {@code WalkingMode} to get it.
     *
     * <p>Not in the solver either: whether jumping exists at all is a property of having legs, and a
     * solver that knew about it would be a solver a flying sword pays for.
     */
    public static boolean jumpPressed(MoveInput input, CharacterMoveBlock legs) {
        return input.has(MoveFlags.JUMP) && !legs.jumpWasHeld;
    }
}
