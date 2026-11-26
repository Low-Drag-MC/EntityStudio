package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;

/**
 * The worlds a solver test needs, and the table a vanilla-shaped character carries.
 *
 * <p>Shared because every mode test wants the same ones, and because a wall is easy to write subtly wrong: a
 * climbing test against a wrong wall passes for the wrong reason.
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
     * <p>"Pressing into a ladder" to the solver. It refuses the horizontal movement as well as reporting the flag: a
     * wall that lets the body through would let a climbing test pass while measuring a body flying sideways.
     */
    static final MoveExecutor WALL = (delta, out) -> {
        out.reset();
        out.moved.set(0f, delta.y, 0f);
        out.horizontalCollision = delta.x != 0f || delta.z != 0f;
    };

    /**
     * The foot of a ladder: a floor underneath and a wall in front.
     *
     * <p>Every climb starts here, and {@link #WALL} cannot express it: standing on something is a vertical collision
     * (the body tried to sink and was refused). A mode that treats a vertical collision as "something above me, do
     * not haul" can never leave the ground, and looks perfectly correct in a world that only reports walls.
     */
    static final MoveExecutor LADDER_FOOT = (delta, out) -> {
        out.reset();
        out.moved.set(0f, Math.max(delta.y, 0f), 0f);
        out.horizontalCollision = delta.x != 0f || delta.z != 0f;
        out.verticalCollision = delta.y < 0f;
        out.onGround = true;
    };

    /**
     * Everything a vanilla player can do — the same table {@code CharacterMovementComponent} builds, not a copy: a
     * second list would drift, and the suite would go on passing against one the game no longer uses.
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
     * <p>Allocating the block matters. {@code MoveState.observeInput} visits only blocks that already exist (so a
     * flying sword never carries a jump budget), so a state fresh out of {@code new} has no stance on its first
     * solved tick: the block is created part-way through, by the first mode that asks, with {@code crouching} still
     * false. Every real mover is past that by the time it reaches a ladder (it starts falling, and falling allocates
     * the block on tick one), so a test starting from a virgin state measures a tick no character experiences.
     *
     * <p>And a walker is standing: walking hands the body to the air mode the tick it finds nothing underfoot, so no
     * walker starts a tick ungrounded — one that does is put in the air before it moves
     * ({@code LeaveGroundTransition}).
     *
     * <p>A glider's wing is open, which is what put it there ({@code CharacterMoveBlock.gliding}); it stays open while
     * the env lets it ({@code MoveEnv.mayGlide}).
     */
    static MoveState in(String mode) {
        MoveState state = new MoveState();
        state.modeId = mode;
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        if (MovementModes.WALKING.equals(mode)) {
            legs.land(1f);
        }
        if (MovementModes.GLIDING.equals(mode)) {
            legs.gliding = true;
        }
        return state;
    }
}
