package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;

/**
 * <b>A velocity, applied for a while.</b> Unreal's {@code FLayeredMove_LinearVelocity}, and the one
 * concrete layered move this project needs to make knockback, explosions and dashes work.
 *
 * <p>Three shapes come out of one type, decided by {@link #duration} and {@link #mixMode}:
 *
 * <ul>
 *   <li><b>A knockback</b> — {@code duration = 0}, {@link MoveMixMode#OVERRIDE_VELOCITY}. One tick,
 *       and the velocity it names is the answer for that tick. Vanilla's own knockback is this
 *       shape: it computes a new velocity from the old one and assigns it.</li>
 *   <li><b>A dash</b> — a short duration, {@code OVERRIDE_VELOCITY}. The body goes where it is sent
 *       for a quarter of a second regardless of what walking wanted.</li>
 *   <li><b>A push</b> — a duration, {@link MoveMixMode#ADDITIVE_VELOCITY}. A wind volume or a
 *       conveyor, which a walking body should be able to fight.</li>
 * </ul>
 *
 * <p>{@link #velocity} is in blocks per second, like everything in {@code core.movement} and unlike
 * {@code Entity.getDeltaMovement}, which is per tick. Converting at the boundary is
 * {@code MovementComponent.absorbExternalPush}'s job, and it is the only place it happens.
 */
public final class LinearVelocityMove extends LayeredMove {

    public static final LayeredMoveType<LinearVelocityMove> TYPE =
            LayeredMoves.register("es:linear_velocity", LinearVelocityMove::new);

    /** Blocks per second. */
    public final Vector3f velocity = new Vector3f();

    /**
     * Whether the contribution fades to nothing over {@link #duration}.
     *
     * <p>Off by default because the shove cases do not want it: a knockback is one tick, and a dash
     * that eased out would be a dash that ends by drifting. A wind volume does.
     */
    public boolean fadeOut;

    /**
     * <b>Whose axes {@link #velocity} is expressed in</b> — Unreal's
     * {@code ELayeredMove_ConstantVelocitySettingsFlags}.
     *
     * <p>The two relative modes are the reason {@link LayeredMove#onStart} exists. Without them a
     * caller wanting "push me the way I am facing" has to resolve the direction itself, at the
     * moment it queues the move — and a body that turns between queueing and starting is then
     * pushed the way it <i>used</i> to face.
     */
    public enum Space {
        /** {@link #velocity} is already in world axes. The default, and what a knockback uses. */
        WORLD,
        /**
         * Resolved against the body's facing <b>once, on the first tick</b>, then left alone.
         *
         * <p>A dash: it commits to a direction when it starts and turning afterwards does not
         * steer it. Unreal clears its own flag after the first tick for exactly this reason.
         */
        START_RELATIVE,
        /**
         * Resolved against the body's facing <b>every tick</b>.
         *
         * <p>⚠️ This one cannot be emulated by the caller at all, which is what makes it worth
         * having: it means "always push me forwards", so a body turning mid-move curves. A
         * tractor beam, a conveyor that follows the rider, a charge that can be steered.
         */
        ALWAYS_RELATIVE
    }

    /** Which axes {@link #velocity} is in — see {@link Space}. */
    public Space space = Space.WORLD;

    public LinearVelocityMove() {
    }

    public static LinearVelocityMove impulse(float x, float y, float z) {
        LinearVelocityMove move = new LinearVelocityMove();
        move.velocity.set(x, y, z);
        move.duration = 0f;
        move.mixMode = MoveMixMode.OVERRIDE_VELOCITY;
        return move;
    }

    public static LinearVelocityMove push(Vector3f perSecond, float seconds, MoveMixMode mixMode) {
        LinearVelocityMove move = new LinearVelocityMove();
        move.velocity.set(perSecond);
        move.duration = seconds;
        move.mixMode = mixMode;
        return move;
    }

    @Override
    public LayeredMoveType<?> type() {
        return TYPE;
    }

    /**
     * ⭐ Resolves {@link Space#START_RELATIVE} against the facing the body has <b>now</b>, and
     * rewrites {@link #velocity} in world axes so it is never resolved twice.
     *
     * <p>⚠️ Writing the field rather than remembering the facing is deliberate, and it is what
     * makes this survive a rollback: {@code velocity} travels ({@link #write}), so a replay
     * restoring this move from a snapshot gets the already-resolved world vector and does not
     * re-resolve it against whatever the body happens to be facing during the replay. Unreal does
     * the same thing — it clears its own {@code VelocityStartRelative} flag after converting.
     */
    @Override
    public void onStart(Context context) {
        if (space == Space.START_RELATIVE) {
            MoveState state = context.state();
            rotateToWorld(velocity, state.yaw);
            // the yaw is about the body's up (doc 43), so that turned it in the body's frame; the
            // world is one more turn away
            com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(
                    state.up(new Vector3f()), velocity);
            space = Space.WORLD;
        }
    }

    /**
     * ⚠️ Proposed in the body's frame, as a move is asked inside the solver (doc 43): a
     * {@link Space#WORLD} velocity is turned into it, and a relative one already is in it — the
     * body's yaw is measured there.
     */
    @Override
    public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                SharedSettings settings, ProposedMove out) {
        float scale = 1f;
        if (fadeOut && duration > 0f) {
            scale = Math.max(0f, 1f - elapsed / duration);
        }
        out.velocity.set(velocity).mul(scale);
        if (space == Space.ALWAYS_RELATIVE) {
            // every tick, against the facing this tick — that is the whole difference from
            // START_RELATIVE, and it is why the field is left in body axes
            rotateToWorld(out.velocity, state.yaw);
        } else {
            com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(env.up, out.velocity);
        }
        return true;
    }

    /**
     * Turns a body-relative vector into a world one about the vertical axis.
     *
     * <p>⚠️ {@link StrictMath}, not {@link Math}, and the reason is
     * {@code CharacterIntentBlock.worldPush}'s: both ends of a connection compute this, and
     * {@code Math.sin} is only required to be within one ulp — which a JVM may satisfy differently
     * on a different machine. One ulp per tick grows into a correction every time anybody dashes.
     */
    private static void rotateToWorld(Vector3f local, float yawDegrees) {
        float radians = yawDegrees * ((float) StrictMath.PI / 180f);
        float sin = (float) StrictMath.sin(radians);
        float cos = (float) StrictMath.cos(radians);
        float x = local.x;
        float z = local.z;
        local.set(x * cos - z * sin, local.y, z * cos + x * sin);
    }

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.f32(velocity.x);
        out.f32(velocity.y);
        out.f32(velocity.z);
        out.bool(fadeOut);
        out.varInt(space.ordinal());
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        velocity.set(in.f32(), in.f32(), in.f32());
        fadeOut = in.bool();
        int ordinal = in.varInt();
        // ⚠️ Clamped rather than trusted: this comes off a wire and an out-of-range ordinal is an
        // exception inside a decoder, which takes the whole state message with it.
        Space[] spaces = Space.values();
        space = ordinal >= 0 && ordinal < spaces.length ? spaces[ordinal] : Space.WORLD;
    }

    @Override
    public LayeredMove copy() {
        LinearVelocityMove copy = copyBase(new LinearVelocityMove());
        copy.velocity.set(velocity);
        copy.fadeOut = fadeOut;
        copy.space = space;
        return copy;
    }
}
