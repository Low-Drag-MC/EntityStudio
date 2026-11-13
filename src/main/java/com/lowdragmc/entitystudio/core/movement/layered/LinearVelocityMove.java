package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;

/**
 * A velocity, applied for a while — Unreal's {@code FLayeredMove_LinearVelocity}. Three shapes from one type, by
 * {@link #duration} and {@link #mixMode}:
 *
 * <ul>
 *   <li>A knockback: {@code duration = 0}, {@link MoveMixMode#OVERRIDE_VELOCITY}. One tick, and the velocity it names
 *       is the answer for that tick, as vanilla's knockback computes a new velocity and assigns it.
 *   <li>A dash: a short duration, {@code OVERRIDE_VELOCITY}. The body goes where it is sent whatever walking wanted.
 *   <li>A push: a duration, {@link MoveMixMode#ADDITIVE_VELOCITY}. A wind volume or a conveyor, which a walking body
 *       should be able to fight.
 * </ul>
 *
 * <p>{@link #velocity} is in blocks per second, like everything in {@code core.movement} and unlike
 * {@code Entity.getDeltaMovement}, which is per tick. Converting at that boundary is {@code MovementComponent}'s job
 * ({@code absorbExternalPush}, {@code absorbWorldPush}).
 */
public final class LinearVelocityMove extends LayeredMove {

    public static final LayeredMoveType<LinearVelocityMove> TYPE =
            LayeredMoves.register("es:linear_velocity", LinearVelocityMove::new);

    /** Blocks per second. */
    public final Vector3f velocity = new Vector3f();

    /**
     * Whether the contribution fades to nothing over {@link #duration}. Off by default: a knockback is one tick, and a
     * dash that eased out would end by drifting. A wind volume wants it.
     */
    public boolean fadeOut;

    /**
     * Whose axes {@link #velocity} is in — Unreal's {@code ELayeredMove_ConstantVelocitySettingsFlags}. The relative
     * spaces are why {@link LayeredMove#onStart} exists: without them a caller wanting "push me the way I am facing"
     * resolves the direction when it queues the move, and a body that turns before the move starts is pushed the way
     * it used to face.
     */
    public enum Space {
        /** {@link #velocity} is already in world axes. The default, and what a knockback uses. */
        WORLD,
        /**
         * Resolved against the body's facing once, on the first tick, then left alone. A dash: it commits to a
         * direction when it starts, and turning afterwards does not steer it, which is why Unreal clears its flag
         * after the first tick.
         */
        START_RELATIVE,
        /**
         * Resolved against the body's facing every tick: "always push me forwards", so a body turning mid-move curves.
         * The one a caller cannot emulate at all. A tractor beam, a conveyor that follows the rider, a steerable
         * charge.
         */
        ALWAYS_RELATIVE
    }

    /** Which axes {@link #velocity} is in — see {@link Space}. */
    public Space space = Space.WORLD;

    public LinearVelocityMove() {}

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
     * Resolves {@link Space#START_RELATIVE} against the facing the body has now, and rewrites {@link #velocity} in
     * world axes so it is never resolved twice. Writing the field rather than remembering the facing is what survives
     * a rollback: {@code velocity} travels ({@link #write}), so a replay from a snapshot gets the resolved vector and
     * does not re-resolve it against the replay's facing. Unreal likewise clears {@code VelocityStartRelative} after
     * converting.
     */
    @Override
    public void onStart(Context context) {
        if (space == Space.START_RELATIVE) {
            MoveState state = context.state();
            rotateToWorld(velocity, state.yaw);
            // the yaw is about the body's up (doc 43), so that turned it in the body's frame; the world is one more
            // turn away
            MovementUtils.localToWorld(state.up(new Vector3f()), velocity);
            space = Space.WORLD;
        }
    }

    /**
     * Proposed in the body's frame, as a move is asked inside the solver (doc 43): a {@link Space#WORLD} velocity is
     * turned into it, and a relative one already is in it, since the body's yaw is measured there.
     */
    @Override
    public boolean generateMove(
            MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
        float scale = 1f;
        if (fadeOut && duration > 0f) {
            scale = Math.max(0f, 1f - elapsed / duration);
        }
        out.velocity.set(velocity).mul(scale);
        if (space == Space.ALWAYS_RELATIVE) {
            // every tick, against this tick's facing: the difference from START_RELATIVE, and why the field stays in
            // body axes
            rotateToWorld(out.velocity, state.yaw);
        } else {
            MovementUtils.worldToLocal(env.up, out.velocity);
        }
        return true;
    }

    /**
     * Turns a body-relative vector into a world one about the vertical axis.
     *
     * <p>{@link StrictMath}, not {@link Math}, for {@code CharacterIntentBlock.worldPush}'s reason: both ends compute
     * this, and {@code Math.sin} need only be within one ulp, which a JVM may satisfy differently on another machine.
     * One ulp per tick grows into a correction every time anybody dashes.
     */
    static void rotateToWorld(Vector3f local, float yawDegrees) {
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
        // clamped, not trusted: off a wire, an out-of-range ordinal would throw inside the decoder and take the
        // whole state message with it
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
