package com.lowdragmc.entitystudio.core.movement.graph;

import com.lowdragmc.entitystudio.core.movement.ProposedMove;

/**
 * What a movement graph answers with: the layout of the block {@code ExprProgram.runInto} copies out. A transition
 * rule answers one number and a value pin one or three ({@code ExprProgram.run} hands back a single register); a
 * movement graph answers a whole {@link ProposedMove} plus what the source keeps between ticks, as one block: the
 * proposal in the first {@link #SIZE} floats, the source's new state in as many after it as the graph declared.
 *
 * <p>State is an output, not a write. Unreal's {@code ULayeredMoveLogic} mutates an {@code FLayeredMoveInstancedData}
 * in place; ours cannot, because the program runs inside {@code MoveSolver.step}, which is replayed from a snapshot on
 * every correction, and a program writing its own state would answer the same question differently the second time.
 * So the graph is a pure function {@code (params, state, frame) → (proposal, newState)} and the runtime stores the
 * result (a multi-jump's remaining jumps, a dash's charge). A replay then costs one more evaluation, and a snapshot of
 * a running graph is its parameter and state blocks, with nothing to clone.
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
     * Whether this source had anything to say this tick — {@code LayeredMove.generateMove}'s return. Not the same as
     * zero velocity, which is the whole of Unreal's {@code RadialImpulse}: a body outside the blast radius contributes
     * nothing and the mixer skips it, where a stop would fight whatever else is moving the body.
     */
    public static final int CONTRIBUTED = 6;

    /**
     * Which mode to ask for, as an index into the graph's declared list; below zero asks for none. An index because
     * the program is all floats; the names are a table on the compiled graph. Unreal's {@code PreferredMode}, which is
     * an {@code FName}.
     */
    public static final int MODE = 7;

    /** How many floats the proposal is. The source's own state follows from here. */
    public static final int SIZE = 8;

    private MoveGraphResult() {}

    /**
     * Folds the proposal into the solver's own object.
     *
     * <p>No {@code delta}: a layered move's contribution is mixed as a velocity ({@code MovementMixer.mixLayeredMove})
     * and the displacement is derived once, after mixing, in {@code MovementMixer.mixProposedMoves}. One written here
     * would be read by nothing, and once read would be this source's alone rather than the mix's.
     *
     * @param modes  the graph's declared mode ids, indexed by {@link #MODE}
     * @return whether this source contributed at all
     */
    public static boolean applyTo(float[] block, int offset, ProposedMove out, String[] modes) {
        if (!(block[offset + CONTRIBUTED] > 0.5f)) {
            return false;
        }
        out.velocity.set(block[offset + VELOCITY_X], block[offset + VELOCITY_Y], block[offset + VELOCITY_Z]);
        out.angularYaw = block[offset + ANGULAR_YAW];
        out.angularPitch = block[offset + ANGULAR_PITCH];
        out.angularRoll = block[offset + ANGULAR_ROLL];
        // An authored graph always has an opinion about turning, even zero: the Proposed Move node's pins default
        // to 0, so "do not turn" is something the author said. Without the flag the mixer would drop an authored
        // turn — see ProposedMove.hasAngularVelocity.
        out.hasAngularVelocity = true;

        int mode = (int) block[offset + MODE];
        if (mode >= 0 && mode < modes.length) {
            // Unreal's PreferredMode: taken up before the mode is asked, on the move's first slice only
            // (LayeredMoveGroup clears it after), so a graph may answer it every tick without pinning the body in it
            out.requestMode(modes[mode], 0f);
        }
        return true;
    }
}
