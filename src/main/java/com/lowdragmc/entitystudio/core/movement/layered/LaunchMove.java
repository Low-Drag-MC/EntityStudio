package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;

/**
 * <b>A velocity, after putting the body in a mode first</b> — Unreal's {@code FLayeredMove_Launch}
 * ({@code LaunchMove.h}, {@code LaunchMove.cpp}): "provides an impulse velocity to the actor after
 * (optionally) forcing them into a particular movement mode".
 *
 * <p>One tick, overriding, by default — a launch pad. The mode is the move's preferred mode, taken up
 * before the mode is asked, so a body launched from the ground is launched from the air mode rather
 * than braked by the ground's friction on the same tick.
 */
public final class LaunchMove extends LayeredMove {

    public static final LayeredMoveType<LaunchMove> TYPE =
            LayeredMoves.register("es:launch", LaunchMove::new);

    /** Blocks per second, world space — Unreal's {@code LaunchVelocity}. */
    public final Vector3f launchVelocity = new Vector3f();

    /** A mode to put the body in first, or blank for none — Unreal's {@code ForceMovementMode}. */
    public String forceMovementMode = "";

    public LaunchMove() {
        duration = 0f;
        mixMode = MoveMixMode.OVERRIDE_VELOCITY;
    }

    /** {@code velocity} blocks a second, after putting the body in {@code mode} — blank for none. */
    public static LaunchMove of(float x, float y, float z, String mode) {
        LaunchMove move = new LaunchMove();
        move.launchVelocity.set(x, y, z);
        move.forceMovementMode = mode == null ? "" : mode;
        return move;
    }

    @Override
    public LayeredMoveType<?> type() {
        return TYPE;
    }

    @Override
    public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                SharedSettings settings, ProposedMove out) {
        out.velocity.set(launchVelocity);
        // proposed in the body's frame, as a move is asked inside the solver (doc 43)
        MovementUtils.worldToLocal(env.up, out.velocity);
        if (!forceMovementMode.isEmpty()) {
            out.requestMode(forceMovementMode, 0f);
        }
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.f32(launchVelocity.x);
        out.f32(launchVelocity.y);
        out.f32(launchVelocity.z);
        // behind a bit, as Unreal's is: nearly every launch forces no mode
        out.bool(!forceMovementMode.isEmpty());
        if (!forceMovementMode.isEmpty()) {
            out.utf(forceMovementMode);
        }
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        launchVelocity.set(in.f32(), in.f32(), in.f32());
        forceMovementMode = in.bool() ? in.utf() : "";
    }

    @Override
    public LayeredMove copy() {
        LaunchMove copy = copyBase(new LaunchMove());
        copy.launchVelocity.set(launchVelocity);
        copy.forceMovementMode = forceMovementMode;
        return copy;
    }
}
