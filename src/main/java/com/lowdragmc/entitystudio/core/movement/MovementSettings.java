package com.lowdragmc.entitystudio.core.movement;

/**
 * <b>One bundle of authored numbers that movement reads</b> — Unreal's
 * {@code IMovementSettingsInterface}, which is one method wide there and is barely wider here.
 *
 * <p>A mover carries a <i>collection</i> of these, not a struct — see {@link SharedSettings}. Which
 * ones it carries is decided by the modes and transitions it was built from, each declaring the
 * types it reads ({@link MovementMode#sharedSettingsClasses()}). So a flying sword that has no
 * ground mode carries no ground numbers: not in memory, not in the Inspector, not on disk.
 *
 * <p>That is the whole of the change this interface exists for. What was here before was a single
 * {@code MoveSettings} struct holding everything anybody shared, admitted to by a rule I invented
 * ("at least two modes have to read it"). Unreal has no such rule — {@code UCommonLegacyMovementSettings}
 * cheerfully holds the swimming immersion depths that only the swimming mode reads — because it does
 * not need one: a third party adds a settings <i>class</i> rather than a field to ours.
 *
 * <h2>Authored data, never written by the simulation</h2>
 *
 * <p>These are an input to {@link MoveSolver#step}, alongside the state and the input, and a solver
 * that wrote to one would be a solver with hidden state. A speed potion that reached in and changed
 * a walk speed would break replay in a way no rollback can fix: replaying past ticks against the
 * current number is wrong, and snapshotting the number so the rollback restores it forgets the
 * potion. Varying numbers belong in a {@link MoveStateBlock} or in {@link MoveInput}.
 *
 * <p>⚠️ What a <b>modifier</b> changes is a per-tick <i>copy</i> of the whole collection, rebuilt
 * from the authored one every tick — see {@code MovementModifier}. That is why a modifier needs no
 * cleanup and why a rollback cannot leave one half-applied, and it is why {@link #copyFrom} exists.
 */
public interface MovementSettings {

    /** The registered type this is an instance of. */
    MovementSettingsType<?> type();

    /**
     * What an author sees above this group in the Inspector — Unreal's {@code GetDisplayName()},
     * the only method its settings interface has.
     */
    String displayName();

    /**
     * Takes every value from {@code other}, which is always of this same type.
     *
     * <p>⚠️ Copied <b>into</b>, never assigned: this is how a tick's settings are derived, and two
     * collections sharing one object would have the first modifier that ran write into the
     * <b>author's</b> numbers — permanently, and invisibly, because everything would still read the
     * value it expected until the modifier expired and the change stayed.
     */
    void copyFrom(MovementSettings other);
}
