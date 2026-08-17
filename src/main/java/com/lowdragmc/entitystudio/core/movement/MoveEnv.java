package com.lowdragmc.entitystudio.core.movement;

/**
 * What the world looked like at the start of a tick — the <b>only</b> way world state reaches the
 * solver.
 *
 * <p>Sampled once, up front, by the layer that has a {@code Level} to ask. The solver never queries
 * anything: given the same snapshot and the same input it produces the same result, which is what
 * makes a replay a replay rather than a re-simulation against a world that has moved on.
 *
 * <p>Mutable and reused for the same reason {@link MoveInput} is — one of these per entity per tick
 * is a lot of garbage at a thousand entities.
 */
public final class MoveEnv {

    /** Downward acceleration, blocks/s². Positive. Comes from the entity's own gravity attribute. */
    public float gravity = 0.08f * 20f * 20f;

    /**
     * Horizontal drag of whatever the mover is standing on, as vanilla's 0..1 slipperiness.
     *
     * <p>0.6 is ordinary ground, 0.98 is ice. It is sampled rather than derived because only the
     * world knows which block is under the feet.
     */
    public float groundFriction = 0.6f;

    /** How high the mover may step without jumping. Zero for things that cannot climb a slab. */
    public float stepHeight;

    /** Depth of the fluid the mover is in, in blocks; 0 when dry. */
    public float fluidHeight;

    /** True when the fluid is lava rather than water — they have different drag in vanilla. */
    public boolean inLava;

    /** True when the mover is against something climbable (ladder, vine, scaffolding). */
    public boolean climbable;

    /** Speed the mover is allowed to reach on the ground, from its attributes. Blocks/s. */
    public float maxSpeed = 4.3f;

    /** Multiplier the world applies to horizontal speed (soul sand, honey). 1 is neutral. */
    public float blockSpeedFactor = 1f;

    public void reset() {
        gravity = 0.08f * 20f * 20f;
        groundFriction = 0.6f;
        stepHeight = 0f;
        fluidHeight = 0f;
        inLava = false;
        climbable = false;
        maxSpeed = 4.3f;
        blockSpeedFactor = 1f;
    }

    public boolean inFluid() {
        return fluidHeight > 0f;
    }

    public void copyFrom(MoveEnv other) {
        gravity = other.gravity;
        groundFriction = other.groundFriction;
        stepHeight = other.stepHeight;
        fluidHeight = other.fluidHeight;
        inLava = other.inLava;
        climbable = other.climbable;
        maxSpeed = other.maxSpeed;
        blockSpeedFactor = other.blockSpeedFactor;
    }
}
