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

    // ---- facing ----

    /**
     * Which way the body is trying to face, given the settings — or its current facing when the
     * answer is "no opinion".
     *
     * <p>Returning the current yaw rather than a sentinel is deliberate: it makes "nothing to turn
     * toward" and "already facing it" the same case, so every caller has one code path and none of
     * them can forget to check.
     *
     * <p>The direction the intent points is {@link Orientation#yawOf}, which is the inverse of the
     * relation {@code MoveIntent.worldPush} applies at the other end and is written in
     * {@link StrictMath} for the reason recorded there.
     */
    public static float desiredYaw(MoveState state, MoveInput input, MoveSettings settings) {
        if (!settings.turnBody) {
            return state.yaw;   // something else owns the facing
        }
        // What the producer asked for beats what the mover would work out for itself, and this
        // ordering is the whole of Mover's model: OrientationIntent is an INPUT, so a producer that
        // wants to hold the last affirmative direction through a key release
        // (bMaintainLastInputOrientation) can, and the memory that makes that possible stays outside
        // the solver where a replay cannot see it. The fallback below is the answer for every mover
        // nobody is producing input for — an AI walker, an editor preview, a test pushing a vector
        // in by hand.
        float target;
        if (input.hasOrientation()) {
            target = input.orientationYaw;
        } else if (input.intent.x != 0f || input.intent.z != 0f) {
            target = Orientation.yawOf(input.intent.x, input.intent.z);
        } else {
            target = state.yaw;   // standing still: keep facing wherever it ended up
        }
        // and never further from the look direction than the leash allows, so the body turns toward
        // something it is allowed to reach rather than toward something it will be yanked back from
        return leashToLook(target, input, settings);
    }

    /**
     * Pulls {@code yaw} back to within {@link MoveSettings#bodyLookLeash} of where the controller is
     * looking.
     *
     * <p><b>This is {@code LivingEntity.tickHeadTurn}'s second half, term for term:</b>
     *
     * <pre>{@code
     * float f1 = Mth.wrapDegrees(this.getYRot() - this.yBodyRot);
     * float f2 = this.getMaxHeadRotationRelativeToBody();
     * if (Math.abs(f1) > f2) {
     *     this.yBodyRot = this.yBodyRot + (f1 - (float)Mth.sign((double)f1) * f2);
     * }
     * }</pre>
     *
     * <p>Vanilla is neither "face where you are going" nor "face where you are looking" — it is the
     * first, leashed to the second. Making the leash angle the authored knob is what collapses three
     * behaviours into one number: see {@link MoveSettings#bodyLookLeash}.
     *
     * <p><b>A constraint, not a rate.</b> It is applied to the result of the turn rather than only to
     * the target, because a rate-limited approach to a legal target can still be sitting outside the
     * window right now — which is exactly what a player spinning the camera does. Vanilla clamps
     * after its own easing for the same reason.
     *
     * <p>Inert with {@link MoveFlags#LOOK} clear: nothing is looking, so there is nothing to be
     * leashed to. That is how one set of settings works for a prefab worn by a player and the same
     * prefab spawned as a mob.
     */
    public static float leashToLook(float yaw, MoveInput input, MoveSettings settings) {
        if (!settings.turnBody || !input.hasLook()) {
            return yaw;
        }
        float max = Math.max(0f, settings.bodyLookLeash);
        float off = wrapDegrees(input.controlYaw - yaw);
        if (Math.abs(off) <= max) {
            return yaw;
        }
        return wrapDegrees(yaw + off - Math.signum(off) * max);
    }

    /**
     * The angular velocity that turns {@code from} toward {@code to} without overshooting, deg/s.
     *
     * <p>Expressed as a rate rather than a new angle so it can go in a {@link ProposedMove} and be
     * scaled by however much of the tick a mode ends up simulating — a mode change halfway through
     * a tick should cost half a tick of turning, not a whole one and not none.
     *
     * <p>A negative {@code rate} snaps, which is Unreal's convention and the limiting case rather
     * than a special one. The final approach is clamped to land exactly on the target: without it a
     * body oscillates around the direction it is trying to face by up to a tick of turn, which reads
     * as a shiver and is invisible in any test that only asks whether it turned.
     */
    public static float turnToward(float from, float to, float rate, float dt) {
        float delta = wrapDegrees(to - from);
        if (dt <= 0f) {
            return 0f;
        }
        if (rate < 0f || Math.abs(delta) <= rate * dt) {
            return delta / dt;   // arrive exactly, this slice
        }
        return delta < 0f ? -rate : rate;
    }

    /** Into [−180, 180), the same range and the same arithmetic as {@code Mth.wrapDegrees}. */
    public static float wrapDegrees(float degrees) {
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
