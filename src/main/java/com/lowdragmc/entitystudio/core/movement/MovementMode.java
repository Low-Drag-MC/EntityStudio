package com.lowdragmc.entitystudio.core.movement;

/**
 * One way of moving — walking, falling, swimming, a dragon's glide.
 *
 * <p><b>Stateless singletons.</b> A mode is a function, not an object with memory: its per-mover
 * state goes in a {@link MoveStateBlock} it declares and reaches through
 * {@link MoveState#block(MoveStateBlockType)}, which is part of what a rollback restores. A mode
 * holding a field would survive the rollback and desynchronise, and it would do so silently.
 *
 * <p><b>Objects in a registry, not an enum with a switch.</b> This is the single biggest lesson from
 * Unreal's {@code UCharacterMovementComponent}: adding a movement mode there means
 * {@code MOVE_Custom}, a four-bit id, an empty {@code PhysCustom} hook and edits in seven places,
 * which is why almost nobody does it and why Epic's own answer (Mover 2.0) replaced it with exactly
 * this shape. Here a dragon adds a glide by writing one class and putting it in its own
 * {@link ModeTable}; nothing in this package is touched.
 */
public interface MovementMode {

    /** Namespaced registry id — {@code "es:walking"}, {@code "mymod:glide"}. Stable across sides. */
    String id();

    /**
     * Turn intent into a desired velocity and displacement. <b>Reads only its arguments.</b>
     *
     * <p>Nothing here may touch the world: that is the half of the tick that has to be replayable,
     * and the executor is deliberately not a parameter.
     */
    void generateMove(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                      ProposedMove out);

    /**
     * Apply the proposed move through the world and update the state from what actually happened.
     *
     * <p>The only place a mode may call {@code executor}. Also where a mode decides it is no longer
     * the right mode — by calling {@link ProposedMove#requestMode} on {@code proposed} — because
     * whether you have walked off a ledge is only knowable after trying to walk.
     */
    void simulate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                  ProposedMove proposed, MoveExecutor executor, MoveExecutor.SweepResult scratch);

    // ---- what other systems ask about a mode, so nobody has to compare id strings ----

    default boolean isGrounded() {
        return false;
    }

    default boolean isFalling() {
        return false;
    }

    default boolean isSwimming() {
        return false;
    }

    default boolean isFlying() {
        return false;
    }

    /** Ceiling for this mode, so a normalised play rate has something to divide by. */
    default float maxSpeed(MoveState state, MoveSettings settings) {
        return settings.maxWalkSpeed;
    }

    default void onEnter(MoveState state, String from) {
    }

    default void onExit(MoveState state, String to) {
    }
}
