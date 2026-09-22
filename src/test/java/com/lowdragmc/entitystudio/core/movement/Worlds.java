package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.modes.ClimbingMode;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.FlyingMode;
import com.lowdragmc.entitystudio.core.movement.modes.GlidingMode;
import com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterClimbableTransition;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterFlightTransition;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterGlideTransition;
import com.lowdragmc.entitystudio.core.movement.transitions.LevitationTransition;
import org.joml.Vector3f;

/**
 * The three worlds a solver test needs, and the table a vanilla-shaped character carries.
 *
 * <p>Shared because every mode test wants the same ones and because the interesting one — a wall
 * that reports a horizontal collision without stopping the body — is easy to write subtly wrong, and
 * a climbing test against a wrong wall passes for the wrong reason.
 */
final class Worlds {

    private Worlds() {
    }

    /** Empty space: nothing collides, nothing supports. */
    static final MoveExecutor NOWHERE = (delta, out) -> {
        out.reset();
        out.moved.set(delta);
    };

    /** Floor everywhere, so a walker stays walking. */
    static final MoveExecutor FLOOR = (delta, out) -> {
        out.reset();
        out.moved.set(delta.x, Math.max(delta.y, 0f), delta.z);
        out.onGround = true;
        out.verticalCollision = delta.y < 0f;
    };

    /**
     * A wall the body is pressed against: horizontal travel is refused, vertical is free.
     *
     * <p>This is what "pressing into a ladder" looks like to the solver, and it has to refuse the
     * horizontal movement as well as report the flag — a wall that reports a collision and then lets
     * the body through would let a climbing test pass while measuring a body flying sideways.
     */
    static final MoveExecutor WALL = (delta, out) -> {
        out.reset();
        out.moved.set(0f, delta.y, 0f);
        out.horizontalCollision = delta.x != 0f || delta.z != 0f;
    };

    /**
     * The foot of a ladder: a floor underneath <b>and</b> a wall in front.
     *
     * <p>Every climb starts here, and it is the one arrangement {@link #WALL} cannot express —
     * standing on something is a <i>vertical</i> collision, because the body tried to sink and was
     * refused. A mode that treats a vertical collision as "something above me, do not haul" is
     * therefore a mode that can never leave the ground, and it looks perfectly correct in a world
     * that only reports walls.
     */
    static final MoveExecutor LADDER_FOOT = (delta, out) -> {
        out.reset();
        out.moved.set(0f, Math.max(delta.y, 0f), 0f);
        out.horizontalCollision = delta.x != 0f || delta.z != 0f;
        out.verticalCollision = delta.y < 0f;
        out.onGround = true;
    };

    /** Everything a vanilla player can do, in the order {@code CharacterMovementComponent} says. */
    static ModeTable characterTable() {
        return new ModeTable()
                .put(new WalkingMode())
                .put(new FallingMode())
                .put(new SwimmingMode())
                .put(new ClimbingMode())
                .put(new FlyingMode())
                .put(new GlidingMode())
                .transition(new EnterFlightTransition())
                .transition(new EnterFluidTransition())
                .transition(new EnterGlideTransition())
                .transition(new LevitationTransition())
                .transition(new EnterClimbableTransition())
                .starting(MovementModes.FALLING);
    }

    static MoveEnv onALadder() {
        MoveEnv env = new MoveEnv();
        env.climbable = true;
        return env;
    }

    static MoveEnv onAScaffold() {
        MoveEnv env = onALadder();
        env.scaffolding = true;
        return env;
    }

    static MoveEnv deepWater() {
        MoveEnv env = new MoveEnv();
        env.fluidHeight = 1.5f;
        return env;
    }

    /** Runs {@code ticks} of the solver and hands back the distance travelled. */
    static Vector3f run(MoveState state, MoveInput input, MoveEnv env, ModeTable modes,
                        MoveExecutor world, int ticks) {
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        Vector3f travelled = new Vector3f();
        MoveExecutor recording = (delta, out) -> {
            world.sweep(delta, out);
            travelled.add(out.moved);
        };
        for (int i = 0; i < ticks; i++) {
            MoveSolver.step(state, input, env, SharedSettings.defaults(), modes, recording, scratch);
        }
        return travelled;
    }

    /**
     * A mover already in {@code mode}, with the legged block it would have by then.
     *
     * <p>⚠️ Allocating the block matters. {@code MoveState.observeInput} deliberately visits only
     * blocks that <b>already exist</b> — so that a flying sword never carries a jump budget — which
     * means a state fresh out of {@code new} has no stance on its very first solved tick: the block
     * is created part-way through, by the first mode that asks for it, with {@code crouching} still
     * false. Every real mover is past that by the time it reaches a ladder (its starting mode is
     * falling, and falling allocates the block on tick one), so a test that starts from a virgin
     * state is measuring a tick no character ever experiences.
     */
    static MoveState in(String mode) {
        MoveState state = new MoveState();
        state.modeId = mode;
        state.block(CharacterMoveBlock.TYPE);
        return state;
    }
}
