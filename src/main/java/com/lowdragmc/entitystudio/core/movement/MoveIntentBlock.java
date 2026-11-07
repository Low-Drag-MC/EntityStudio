package com.lowdragmc.entitystudio.core.movement;

/**
 * One feature's own slice of a request.
 *
 * <p>The extension point for {@link MoveIntent}, and — unlike {@link MoveStateBlock} — it is the
 * <b>only</b> thing a request is made of. {@link MoveIntent} has no fields of its own beyond the
 * sequence number that names it, which is a stronger statement than {@link MoveState} makes and is
 * copied from the stronger statement Unreal makes:
 *
 * <blockquote>{@code FMoverInputCmdContext} ({@code MoverSimulationTypes.h:187}) declares exactly one
 * member, {@code FMoverDataCollection InputCollection}, above the comment <i>"This can be direct
 * mapping of controls, or more abstract data. It is composed of a collection of typed structs that
 * can be customized per project."</i> {@code FCharacterDefaultInputs} — the struct holding move
 * input, orientation intent, control rotation and the jump bits — is
 * {@linkplain CharacterIntentBlock a block in that collection like any other}
 * ({@code MoverDataModelTypes.h:34}), sitting beside {@code FMoverExampleAbilityInputs} with no
 * privilege whatsoever. {@code FMoverSyncState} by contrast <i>does</i> keep fixed members. The
 * asymmetry is deliberate there and it is deliberate here.</blockquote>
 *
 * <p>What that buys is the thing this project did not have: a prefab that wants a button nobody
 * anticipated — prone, a parry, an aim point — declares a block, and the request carries it end to
 * end without a single edit to this package or to the wire format.
 *
 * <h2>The contract</h2>
 *
 * <p><b>Everything a block holds must survive a round trip through the wire and a replay.</b>
 * {@link #copyFrom} has to copy all of it, {@link #matches} has to compare all of it, and the
 * {@link MoveIntentBlockType#schema() schema} has to describe all of it — a field left out of any
 * one of the three diverges silently, on one end only, under load.
 *
 * <p><b>A block is what was asked for, not what happened.</b> Memory belongs in a
 * {@link MoveStateBlock}: a request is produced once, recorded, and replayed unchanged, so a counter
 * kept here would be frozen at the value it had when it was recorded and every replay would reach a
 * different answer than the original run.
 */
public interface MoveIntentBlock {

    /** Deep copy. Every field, or a recorded move is not the move that was made. */
    void copyFrom(MoveIntentBlock other);

    /** Exact comparison — what {@link MoveInput#sameAs} folds redundant resends together on. */
    boolean matches(MoveIntentBlock other);

    /** Back to the value a fresh request carries. */
    void reset();

    /**
     * Forces every field into a range the simulation can survive. <b>Called on anything that came
     * off a wire, before anything reads it.</b>
     *
     * <p>A client can send anything, and the two failures are different: a large number is a teleport
     * with extra steps, while a NaN is worse than large — it propagates into the velocity and stays
     * there, because every comparison against it is false, so nothing downstream ever decides to
     * clamp it back.
     *
     * <p>In place rather than returning a copy: the only caller holds a request it has just decoded
     * and nothing else has seen it yet.
     *
     * <p>Default empty, so a block of pure booleans need not say so.
     */
    default void sanitise() {
    }

    /**
     * <b>Whether it asks for something once</b> — a change on the tick it is sent, rather than what is held while it is
     * sent. A server running a physics character's frame on the last request because none came runs it without these
     * ({@link MoveIntent#heldOnly}), and one dropping a frame to catch up hands them on to the next
     * ({@link MoveIntent#takeOnceFrom}) — Unreal merging a late input into the next. Default: held, as buttons are (the
     * simulation takes their edges against its own state).
     */
    default boolean once() {
        return false;
    }
}
