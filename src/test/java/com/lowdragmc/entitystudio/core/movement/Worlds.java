package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;

/**
 * The three worlds a solver test needs, and the table a vanilla-shaped character carries.
 *
 * <p>Shared because every mode test wants the same ones and because the interesting one — a wall
 * that reports a horizontal collision without stopping the body — is easy to write subtly wrong, and
 * a climbing test against a wrong wall passes for the wrong reason.
 */
final class Worlds {

    private Worlds() {}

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

    /**
     * Everything a vanilla player can do — <b>the same table</b> {@code CharacterMovementComponent}
     * builds, not a copy of it. This used to spell the list out again, which is two lists to keep in
     * step and a test suite that goes on passing against the one the game no longer uses.
     */
    static ModeTable characterTable() {
        return MovementModes.character(new ModeTable());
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

    /**
     * Runs {@code ticks} of the solver and hands back the distance travelled. Each tick's settings are derived from the
     * modifiers the state carries, as the mover derives them; with none, they are the defaults.
     */
    static Vector3f run(MoveState state, MoveInput input, MoveEnv env, ModeTable modes, MoveExecutor world, int ticks) {
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        SharedSettings authored = SharedSettings.defaults();
        Vector3f travelled = new Vector3f();
        MoveExecutor recording = new MoveExecutor() {
            @Override
            public void sweep(Vector3f delta, SweepResult out) {
                world.sweep(delta, out);
                travelled.add(out.moved);
            }

            @Override
            public float floorBelow(float maxDistance) {
                return world.floorBelow(maxDistance);
            }
        };
        for (int i = 0; i < ticks; i++) {
            SharedSettings settings = MoveSolver.deriveSettings(state, input.dt, authored, scratch, () -> state);
            MoveSolver.step(state, input, env, settings, modes, recording, scratch);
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
     *
     * <p>⚠️ And a walker is <b>standing</b>: walking hands the body to the air mode the tick it finds
     * nothing underfoot, so no walker ever starts a tick ungrounded — and one that does is put in the
     * air before it moves ({@code LeaveGroundTransition}).
     */
    static MoveState in(String mode) {
        MoveState state = new MoveState();
        state.modeId = mode;
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        if (MovementModes.WALKING.equals(mode)) {
            legs.land(1f);
        }
        return state;
    }
}
