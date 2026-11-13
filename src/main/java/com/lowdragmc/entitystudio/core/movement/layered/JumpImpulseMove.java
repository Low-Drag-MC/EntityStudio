package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import org.joml.Vector3f;

/**
 * An upward speed, held for a while — Unreal's {@code FLayeredMove_JumpImpulseOverDuration}.
 *
 * <p>The vertical is replaced every tick of the duration and the horizontal kept, so the body rises at a fixed rate
 * however hard gravity pulls, then falls. A zero-duration {@link LinearVelocityMove} is an impulse gravity starts
 * eating at once; this holds the climb. A launch that should hang at the top wants {@link JumpToMove}, whose
 * time-mapping curve can flatten the middle of the arc.
 *
 * <p>{@link MoveMixMode#OVERRIDE_VELOCITY} only: adding an upward speed to the mode's proposal is a different move
 * ({@code LinearVelocityMove}), and a vertical both integrated by gravity and added to by this climbs at a rate nobody
 * chose. Unreal refuses too, with an {@code ensureMsgf} (a dev-build crash); this warns once and contributes nothing,
 * because a bad mix mode on a knockback is not worth killing a tick over.
 *
 * <p>Folds in the velocity of the platform being left, as Unreal's does: a body jumping off a moving deck keeps the
 * deck's speed ({@code MoveEnv.baseVelocity}).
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
        // the horizontal survives, so a jump taken at a run goes somewhere; in the body's frame, as a move is asked
        // inside the solver (doc 43)
        out.velocity.set(state.velocity.x, upwardsSpeed, state.velocity.z);
        if (env.baseVelocity.lengthSquared() > 0f) {
            out.velocity.add(MovementUtils.worldToLocal(env.up, new Vector3f(env.baseVelocity)));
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
