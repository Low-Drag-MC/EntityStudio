package com.lowdragmc.entitystudio.core.movement;

/**
 * One feature's own slice of a mover's predicted state.
 *
 * <p>The extension point for {@link MoveState}. A mode that needs memory of its own — how long a
 * glide has lasted, how much wall-run charge is left — declares a block instead of finding
 * somewhere to put a float.
 *
 * <p>This is Unreal's {@code FMoverSyncState} shape: a small set of universal facts plus a
 * collection of typed blocks that features bring with them. It replaced a fixed
 * {@code float[8]} scratch here for the reason Epic replaced {@code FSavedMove_Character}'s
 * hand-mirrored fields — a shared, hand-indexed buffer has no way to stop two independent features
 * claiming the same slots, and when they do the symptom is a value quietly resetting with nothing
 * logged.
 *
 * <p><b>Everything a block holds must be reproducible from a rollback.</b> That is the whole
 * contract: {@link #copyFrom} has to copy all of it and {@link #matches} has to compare all of it,
 * or a replay silently diverges.
 */
public interface MoveStateBlock {

    /** Deep copy. Every field, or rollback restores an incomplete state. */
    void copyFrom(MoveStateBlock other);

    /** Exact comparison — no tolerance, so the first diverging tick is the one that reports. */
    boolean matches(MoveStateBlock other);

    /** Back to the value a fresh mover starts with. */
    void reset();

    /**
     * <b>Once a tick</b>, before the first slice — for what counts ticks, which
     * {@link #observeInput} cannot: it may run twice in one.
     */
    default void beginTick(MoveState state, MoveInput input, MoveEnv env) {
    }

    /**
     * Folds this tick's request into whatever of this block is a <b>stance</b> rather than a memory.
     *
     * <p>Called by {@link MoveSolver#step} for every block, before the mode runs — the same place
     * and for the same reason the solver fills in a default {@code angularYaw}. A stance is a fact
     * about the body that follows directly from what was asked ("is it crouching"), and it has three
     * customers: the mode that scales speed by it, the watcher across the map that has to animate
     * it, and the replay that has to reproduce it. Leaving each mode to work it out means the fourth
     * mode somebody writes silently does not, and the symptom is a character that stops crouching
     * the moment it steps into water.
     *
     * <p>Default empty: most blocks hold memory rather than stance, and memory is the mode's own
     * business.
     *
     * <p>⚠️ Once per <b>slice</b>, so more than once in a tick whose mode changes: what it works out
     * has to come out the same the second time — an edge against a remembered level does, a count
     * does not.
     */
    default void observeInput(MoveState state, MoveInput input, MoveEnv env) {
    }

    /**
     * Folds what the slice's move did into whatever of this block the move decides — called by
     * {@link MoveSolver#step} after the mode has simulated, in the body's frame, as
     * {@link #observeInput} is before.
     *
     * @param moved the mode's sweep: what it asked for was {@code input.intent}, and this is where
     *              the world let it go
     */
    default void observeMove(MoveState state, MoveInput input, MoveExecutor.SweepResult moved) {
    }
}
