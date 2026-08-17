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
}
