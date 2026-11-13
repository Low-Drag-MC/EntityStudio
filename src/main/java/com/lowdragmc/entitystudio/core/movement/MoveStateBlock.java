package com.lowdragmc.entitystudio.core.movement;

/**
 * One feature's own slice of a mover's predicted state.
 *
 * <p>The extension point for {@link MoveState}: a mode that needs memory of its own (how long a glide has lasted,
 * how much wall-run charge is left) declares a block instead of finding somewhere to put a float. Unreal's
 * {@code FMoverSyncState} shape — a few universal facts plus typed blocks that features bring. It replaced a fixed
 * {@code float[8]} scratch for the reason Epic replaced {@code FSavedMove_Character}'s hand-mirrored fields: a
 * shared, hand-indexed buffer cannot stop two features claiming the same slots, and then a value quietly resets with
 * nothing logged.
 *
 * <p>The contract: everything a block holds must be reproducible from a rollback. {@link #copyFrom} copies all of it
 * and {@link #matches} compares all of it, or a replay silently diverges.
 */
public interface MoveStateBlock {

    /** Deep copy. Every field, or rollback restores an incomplete state. */
    void copyFrom(MoveStateBlock other);

    /** Exact comparison — no tolerance, so the first diverging tick is the one that reports. */
    boolean matches(MoveStateBlock other);

    /** Back to the value a fresh mover starts with. */
    void reset();

    /**
     * Once a tick, before the first slice: for what counts ticks, which {@link #observeInput} cannot do, since it may
     * run twice in one tick.
     */
    default void beginTick(MoveState state, MoveInput input, MoveEnv env) {}

    /**
     * Folds this tick's request into whatever of this block is a stance rather than a memory. Called by
     * {@link MoveSolver#step} for every block before the mode runs, where and why the solver fills in a default
     * {@code angularYaw}. A stance follows directly from what was asked ("is it crouching") and has three customers:
     * the mode that scales speed by it, the watcher that animates it, the replay that reproduces it. Left to each mode,
     * the fourth mode somebody writes silently does not, and a character stops crouching the moment it steps into
     * water.
     *
     * <p>Default empty: most blocks hold memory, which is the mode's own business.
     *
     * <p>Once per slice, so more than once in a tick whose mode changes: what it works out must come out the same the
     * second time — an edge against a remembered level does, a count does not.
     */
    default void observeInput(MoveState state, MoveInput input, MoveEnv env) {}

    /**
     * Folds what the slice's move did into whatever of this block the move decides — called by {@link MoveSolver#step}
     * after the mode has simulated, in the body's frame, as {@link #observeInput} is before.
     *
     * @param moved the mode's sweep: it asked for {@code input.intent}, and this is where the world let it go
     */
    default void observeMove(MoveState state, MoveInput input, MoveExecutor.SweepResult moved) {}
}
