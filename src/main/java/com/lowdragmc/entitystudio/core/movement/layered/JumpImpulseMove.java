package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;

/**
 * <b>An upward speed, held for a while</b> — Unreal's {@code FLayeredMove_JumpImpulseOverDuration}
 * ({@code BasicLayeredMoves.cpp}).
 *
 * <p>The vertical is <i>replaced</i> every tick of the duration and the horizontal is kept, so the
 * body rises at a fixed rate for that long however hard gravity is pulling, and then falls. That is
 * what separates it from a one-tick shove: {@code duration = 0} with a
 * {@link LinearVelocityMove} gives an impulse that gravity starts eating immediately, this holds the
 * climb. A launch that should <b>hang</b> at the top wants {@link JumpToMove}, whose time-mapping
 * curve can flatten the middle of the arc.
 *
 * <p>⚠️ <b>{@link MoveMixMode#OVERRIDE_VELOCITY} only.</b> Adding an upward speed to whatever the
 * mode proposed is a different move (that is {@code LinearVelocityMove}), and a body whose vertical
 * is being both integrated by gravity and added to by this would climb at a rate nobody chose.
 * Unreal refuses the same way; it {@code ensureMsgf}s, which is a dev-build crash — this says so
 * once and contributes nothing, because a bad mix mode on a knockback is not worth killing a tick
 * over.
 *
 * <p>And it folds in the velocity of the platform being left, as Unreal's does
 * ({@code BasicLayeredMoves.cpp:199-204}): a body jumping off a moving deck keeps the deck's speed.
 * See {@code MoveEnv.baseVelocity}.
 */
public final class JumpImpulseMove extends LayeredMove {

    public static final LayeredMoveType<JumpImpulseMove> TYPE =
            LayeredMoves.register("es:jump_impulse", JumpImpulseMove::new);

    /** Blocks per second, straight up. Vanilla's own jump leaves the ground at about 8.4. */
    public float upwardsSpeed;

    public JumpImpulseMove() {
        mixMode = MoveMixMode.OVERRIDE_VELOCITY;
    }

    /** Held for {@code seconds}; pass 0 for a single tick, which is a plain launch. */
    public static JumpImpulseMove of(float upwardsSpeed, float seconds) {
        JumpImpulseMove move = new JumpImpulseMove();
        move.upwardsSpeed = upwardsSpeed;
        move.duration = seconds;
        return move;
    }

    @Override
    public LayeredMoveType<?> type() {
        return TYPE;
    }

    @Override
    public boolean generateMove(
            MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
        if (mixMode != MoveMixMode.OVERRIDE_VELOCITY) {
            WarnOnce.warn(
                    "jump-impulse-mix-mode",
                    "a Jump Impulse layered move was queued as {} and did nothing: it replaces the "
                            + "vertical velocity, so it only means anything as OVERRIDE_VELOCITY",
                    mixMode);
            return false;
        }
        // the horizontal survives, which is what makes a jump taken at a run go somewhere — in the
        // body's frame, as a move is asked inside the solver (doc 43)
        out.velocity.set(state.velocity.x, upwardsSpeed, state.velocity.z);
        if (env.baseVelocity.lengthSquared() > 0f) {
            out.velocity.add(com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(
                    env.up, new org.joml.Vector3f(env.baseVelocity)));
        }
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.f32(upwardsSpeed);
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        upwardsSpeed = in.f32();
    }

    @Override
    public LayeredMove copy() {
        JumpImpulseMove copy = copyBase(new JumpImpulseMove());
        copy.upwardsSpeed = upwardsSpeed;
        return copy;
    }
}
