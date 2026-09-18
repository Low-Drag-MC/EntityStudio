package com.lowdragmc.entitystudio.core.movement.graph;

import com.lowdragmc.entitystudio.core.movement.ProposedMove;

/**
 * <b>What a movement graph answers with</b> — the layout of the block
 * {@code ExprProgram.runInto} copies out.
 *
 * <p>A transition rule's answer is one number and a value pin's is one or three, which is why
 * {@code ExprProgram.run} hands back a single register. A movement graph's answer is a whole
 * {@link ProposedMove} plus whatever the source keeps between ticks, so it travels as one
 * contiguous block: the proposal in the first {@link #SIZE} floats, and the source's <b>new
 * state</b> in as many after it as the graph declared.
 *
 * <h2>⚠️⚠️⚠️ State is an output, not a write</h2>
 *
 * <p>Unreal's {@code ULayeredMoveLogic} mutates an {@code FLayeredMoveInstancedData} in place. Ours
 * cannot: the program runs inside {@code MoveSolver.step}, which is replayed from a snapshot on
 * every correction, and a program that wrote to its own state would give a different answer the
 * second time it was asked the same question. So the graph is a pure function
 * {@code (params, state, frame) → (proposal, newState)} and the runtime is what stores the result.
 * A multi-jump's remaining jumps, a dash's charge, a stagger's stacking count all live there.
 *
 * <p>The saving is not only correctness: a replay costs exactly one more evaluation, and a snapshot
 * of a running graph is its parameter block plus its state block — bytes, with nothing to clone.
 */
public final class MoveGraphResult {

    /** Blocks per second, world space. What {@code ProposedMove.velocity} becomes. */
    public static final int VELOCITY_X = 0;
    public static final int VELOCITY_Y = 1;
    public static final int VELOCITY_Z = 2;

    /** Degrees per second — a rate, so that two sources that both want to turn can be added. */
    public static final int ANGULAR_YAW = 3;
    public static final int ANGULAR_PITCH = 4;
    public static final int ANGULAR_ROLL = 5;

    /**
     * Whether this source had anything to say this tick — {@code LayeredMove.generateMove}'s return.
     *
     * <p>⚠️ Not the same as "zero velocity", and the difference is the whole of Unreal's
     * {@code RadialImpulse}: a body outside the blast radius contributes <b>nothing</b>, which is
     * different from contributing a stop. One is skipped by the mixer and the other would fight
     * whatever else is moving the body.
     */
    public static final int CONTRIBUTED = 6;

    /**
     * Which mode to ask for, as an index into the graph's declared list; below zero asks for none.
     *
     * <p>An index rather than a name because the program is floats all the way down, and the names
     * are a small table on the compiled graph. Unreal's {@code PreferredMode} is the same idea with
     * an {@code FName}.
     */
    public static final int MODE = 7;

    /** How many floats the proposal is. The source's own state follows from here. */
    public static final int SIZE = 8;

    private MoveGraphResult() {
    }

    /**
     * Folds the proposal into the solver's own object.
     *
     * <p>{@code delta} is written alongside the velocity for the reason {@code MoveSolver.merge}
     * gives: the executor sweeps the delta and the state takes the velocity, so a body that moved by
     * one number and reported the other is a body whose animation and displacement disagree.
     *
     * @param modes  the graph's declared mode ids, indexed by {@link #MODE}
     * @return whether this source contributed at all
     */
    public static boolean applyTo(float[] block, int offset, ProposedMove out, float dt,
                                  String[] modes) {
        if (!(block[offset + CONTRIBUTED] > 0.5f)) {
            return false;
        }
        out.velocity.set(block[offset + VELOCITY_X],
                block[offset + VELOCITY_Y],
                block[offset + VELOCITY_Z]);
        out.delta.set(out.velocity).mul(dt);
        out.angularYaw = block[offset + ANGULAR_YAW];
        out.angularPitch = block[offset + ANGULAR_PITCH];
        out.angularRoll = block[offset + ANGULAR_ROLL];

        int mode = (int) block[offset + MODE];
        if (mode >= 0 && mode < modes.length) {
            // 0 remaining: the mode is a preference taken up at the end of the tick, not a hand-off
            // of the rest of it — see MoveSolver's transition loop, where a request naming the mode
            // already running costs nothing at all.
            out.requestMode(modes[mode], 0f);
        }
        return true;
    }
}
