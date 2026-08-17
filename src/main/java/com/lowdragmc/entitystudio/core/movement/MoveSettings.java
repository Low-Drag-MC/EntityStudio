package com.lowdragmc.entitystudio.core.movement;

/**
 * The tunables of one kind of mover — a humanoid, a dragon, a rolling boulder.
 *
 * <p>Authored data, shared between every mover of that kind, and <b>never mutated by the
 * simulation</b>: it is an input to {@link MoveSolver#step}, alongside the state and the input, and
 * a solver that wrote to it would be a solver with hidden state.
 *
 * <p>Plain public fields rather than a record, because the layer above annotates them
 * ({@code @Configurable}, {@code @ConfigNumber}) to get an inspector and NBT for free — which was
 * the entire argument for doing the annotation refactor before this. Unreal's equivalent is ~80
 * {@code UPROPERTY}s on {@code UCharacterMovementComponent}; this starts at the dozen that walking
 * and falling actually read and grows as modes are added.
 *
 * <p>Defaults are vanilla's own numbers, converted from per-tick to per-second, so an entity using
 * this out of the box moves like a Minecraft entity rather than like a placeholder.
 */
public final class MoveSettings {

    // ---- ground

    /** Blocks per second. Vanilla's walk is 4.317. */
    public float maxWalkSpeed = 4.317f;
    /** Multiplier applied while sprinting. Vanilla is 1.3. */
    public float sprintMultiplier = 1.3f;
    /** Multiplier applied while sneaking. Vanilla is ~0.3. */
    public float sneakMultiplier = 0.3f;
    /** How hard the mover accelerates toward the intended velocity, blocks/s². */
    public float acceleration = 55f;
    /** Deceleration applied when there is no intent, blocks/s². */
    public float braking = 40f;

    // ---- air

    /** Fraction of {@link #acceleration} usable while airborne. 0 is no air control. */
    public float airControl = 0.2f;
    /** Terminal downward speed, blocks/s. Vanilla's is about 78. */
    public float terminalVelocity = 78.4f;

    // ---- jump

    /** Upward velocity a jump imparts, blocks/s. Vanilla's 0.42/tick is 8.4. */
    public float jumpVelocity = 8.4f;
    /** How many jumps before touching the ground again. 1 is vanilla; 2 is a double jump. */
    public int maxJumps = 1;

    // ---- floor

    /** Steepest floor still counted as standable, as the cosine of the angle from vertical. */
    public float walkableFloorCos = 0.7f;   // ~45 degrees

    /**
     * Speed below which the mover is snapped to a stop, blocks/s.
     *
     * <p>Without it exponential braking approaches zero and never arrives, so a "stopped" character
     * keeps a millimetre of drift forever — which locomotion blends read as walking.
     */
    public float stopThreshold = 0.05f;

    public static MoveSettings defaults() {
        return new MoveSettings();
    }

    public void copyFrom(MoveSettings other) {
        maxWalkSpeed = other.maxWalkSpeed;
        sprintMultiplier = other.sprintMultiplier;
        sneakMultiplier = other.sneakMultiplier;
        acceleration = other.acceleration;
        braking = other.braking;
        airControl = other.airControl;
        terminalVelocity = other.terminalVelocity;
        jumpVelocity = other.jumpVelocity;
        maxJumps = other.maxJumps;
        walkableFloorCos = other.walkableFloorCos;
        stopThreshold = other.stopThreshold;
    }
}
