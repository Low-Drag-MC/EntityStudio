package com.lowdragmc.entitystudio.core.movement;

/**
 * One feature's own slice of a request: the extension point for {@link MoveIntent} and, unlike
 * {@link MoveStateBlock}, the only thing a request is made of — {@link MoveIntent} has no fields beyond the sequence
 * number that names it. That is Unreal's shape: {@code FMoverInputCmdContext} declares one member, a collection of
 * typed structs "customized per project", and {@code FCharacterDefaultInputs} (move input, orientation intent,
 * control rotation, the jump bits) is {@linkplain CharacterIntentBlock a block in it like any other}, beside
 * {@code FMoverExampleAbilityInputs} with no privilege, while {@code FMoverSyncState} keeps fixed members. The
 * asymmetry is deliberate there and here.
 *
 * <p>What it buys: a prefab that wants a button nobody anticipated (prone, a parry, an aim point) declares a block,
 * and the request carries it end to end with no edit to this package or to the wire format.
 *
 * <p>The contract. Everything a block holds must survive a round trip through the wire and a replay:
 * {@link #copyFrom} copies all of it, {@link #matches} compares all of it, and the
 * {@link MoveIntentBlockType#schema() schema} describes all of it — a field left out of any one diverges silently, on
 * one end only, under load. And a block is what was asked for, not what happened: memory belongs in a
 * {@link MoveStateBlock}, since a request is produced once, recorded and replayed unchanged: a counter kept here
 * would be frozen at its recorded value, and every replay would reach a different answer from the original run.
 */
public interface MoveIntentBlock {

    /** Deep copy. Every field, or a recorded move is not the move that was made. */
    void copyFrom(MoveIntentBlock other);

    /** Exact comparison — what {@link MoveIntent#matches} compares two requests' blocks by. */
    boolean matches(MoveIntentBlock other);

    /** Back to the value a fresh request carries. */
    void reset();

    /**
     * Forces every field into a range the simulation can survive. Called on anything that came off a wire, before
     * anything reads it. A client can send anything: a large number is a teleport with extra steps, and a NaN is worse,
     * propagating into the velocity and staying there, since every comparison against it is false and nothing
     * downstream decides to clamp it back.
     *
     * <p>In place: the only caller holds a request it has just decoded that nothing else has seen. Default empty, for
     * a block of pure booleans.
     */
    default void sanitise() {}

    /**
     * Whether it asks for something once: a change on the tick it is sent, rather than what is held while it is sent.
     * A server running a physics character's frame on the last request because none came runs it without these
     * ({@link MoveIntent#heldOnly}), and one dropping a frame to catch up hands them on to the next
     * ({@link MoveIntent#takeOnceFrom}), as Unreal merges a late input into the next. Default: held, as buttons are
     * (the simulation takes their edges against its own state).
     */
    default boolean once() {
        return false;
    }
}
