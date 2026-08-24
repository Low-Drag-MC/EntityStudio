package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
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

    @Override
    public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                MoveSettings settings, ProposedMove out) {
        float scale = 1f;
        if (fadeOut && duration > 0f) {
            scale = Math.max(0f, 1f - elapsed / duration);
        }
        out.velocity.set(velocity).mul(scale);
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.f32(velocity.x);
        out.f32(velocity.y);
        out.f32(velocity.z);
        out.bool(fadeOut);
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        velocity.set(in.f32(), in.f32(), in.f32());
        fadeOut = in.bool();
    }

    @Override
    public LayeredMove copy() {
        LinearVelocityMove copy = copyBase(new LinearVelocityMove());
        copy.velocity.set(velocity);
        copy.fadeOut = fadeOut;
        return copy;
    }
}
