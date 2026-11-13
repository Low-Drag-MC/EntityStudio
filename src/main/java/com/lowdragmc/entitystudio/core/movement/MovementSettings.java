package com.lowdragmc.entitystudio.core.movement;

/**
 * One bundle of authored numbers that movement reads — Unreal's {@code IMovementSettingsInterface}, one method wide
 * there and barely wider here.
 *
 * <p>A mover carries a collection of these, not one struct ({@link SharedSettings} says why). Which ones is decided
 * by the modes and transitions it was built from, each declaring the types it reads
 * ({@link MovementMode#sharedSettingsClasses()}), so a flying sword with no ground mode carries no ground numbers: not
 * in memory, the Inspector or on disk. A third party adds a settings class rather than a field to ours.
 *
 * <p>Authored data, never written by the simulation. These are an input to {@link MoveSolver#step} beside the state
 * and the input, and a solver that wrote to one would have hidden state. A speed potion that changed a walk speed
 * would break replay beyond any rollback: replaying past ticks against the current number is wrong, and snapshotting
 * it so the rollback restores it forgets the potion. Varying numbers belong in a {@link MoveStateBlock} or in
 * {@link MoveInput}.
 *
 * <p>A modifier changes a per-tick copy of the whole collection, rebuilt from the authored one every tick (see
 * {@code MovementModifier}): why a modifier needs no cleanup, why a rollback cannot leave one half-applied, and why
 * {@link #copyFrom} exists.
 *
 * <p>A script may Set a field, and the write is authored data too: not sent, not rolled back. Set on one end alone (a
 * client's input handler raising Max Speed), the ends simulate different speeds from the same keys and the body is
 * corrected back. Set it where both ends run (a montage's events, Begin Play, Tick), as Unreal's
 * {@code UCommonLegacyMovementSettings} fields are Blueprint-writable with the same hazard; a change that has to be
 * predicted is a modifier.
 */
public interface MovementSettings {

    /**
     * The registered type this is an instance of — its own, so a subclass overrides this to return the type it
     * registered rather than inheriting its parent's.
     */
    MovementSettingsType<?> type();

    /**
     * What an author sees above this group in the Inspector — Unreal's {@code GetDisplayName()},
     * the only method its settings interface has.
     */
    String displayName();

    /**
     * Takes every value from {@code other}.
     *
     * <p>Copied into, never assigned: this is how a tick's settings are derived, and two collections sharing one object
     * would have the first modifier that ran write into the author's numbers — permanently and invisibly, since
     * everything would read the value it expected until the modifier expired and the change stayed.
     *
     * <p>{@code other} is this class or an ancestor of it. Every tick it is the same class, but a subclass installed
     * over a bundle of its base (a mode declaring the subclass after another declared the base) is filled from that
     * base, so a subclass copies its parent's part and then its own only when there is one:
     *
     * <pre>{@code
     * @Override public void copyFrom(MovementSettings other) {
     *     super.copyFrom(other);
     *     if (other instanceof MySettings mine) {
     *         grappleRange = mine.grappleRange;
     *     }
     * }
     * }</pre>
     *
     * <p>A subclass that cast {@code other} unconditionally would throw on exactly that path.
     */
    void copyFrom(MovementSettings other);
}
