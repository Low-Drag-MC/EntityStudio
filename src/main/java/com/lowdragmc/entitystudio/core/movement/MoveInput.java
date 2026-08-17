package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;

/**
 * What a controller asked for in one tick — <b>the only thing that crosses from intent to
 * simulation</b>.
 *
 * <p>Unreal's {@code ControlInputVector} plus its compressed flags, in one mutable value. Everything
 * the solver is allowed to react to is in here; it never reads the entity, the world or the clock.
 * That is what makes {@link MoveSolver#step} replayable, and replay is the whole of client
 * prediction — so this shape is fixed now even though nothing predicts yet.
 *
 * <p><b>{@link #tick} is unused today and present anyway.</b> A saved move has to be indexed by
 * something for a correction to say "you were wrong from here", and adding the field later means
 * changing a packet format that will by then have shipped. It costs four bytes to not have that
 * problem.
 *
 * <p>Mutable and reused: this is consumed once per entity per tick, and allocating one per entity
 * per tick is the kind of garbage that only shows up at a thousand entities.
 */
public final class MoveInput {

    /** Sequence number. Unused in v1; the index a prediction correction would refer to. */
    public int tick;

    /**
     * Seconds this input covers. Always the tick length — a fixed 1/20 — never a frame time.
     *
     * <p>Kept as a field rather than assumed so sub-stepping and replay can both state what they
     * integrated, and so a test can prove displacement scales with it.
     */
    public float dt = 1f / 20f;

    /**
     * Desired direction and magnitude, world space, <b>not normalised</b>.
     *
     * <p>Accumulated rather than assigned, so several systems can push in one tick (a controller, a
     * wind volume, a knockback) without any of them needing to know about the others — the same
     * reason Unreal's is an accumulator. Magnitudes over 1 are clamped by the solver, so an analogue
     * stick at half deflection genuinely means half speed.
     */
    public final Vector3f intent = new Vector3f();

    /** Where the controller is looking. Deliberately separate from the body's facing. */
    public float controlYaw;
    public float controlPitch;

    /** {@link MoveFlags}. */
    public int flags;

    public boolean has(int flag) {
        return MoveFlags.has(flags, flag);
    }

    public MoveInput set(int flag, boolean on) {
        flags = MoveFlags.with(flags, flag, on);
        return this;
    }

    public void clear() {
        tick = 0;
        dt = 1f / 20f;
        intent.zero();
        controlYaw = 0;
        controlPitch = 0;
        flags = 0;
    }

    public void copyFrom(MoveInput other) {
        tick = other.tick;
        dt = other.dt;
        intent.set(other.intent);
        controlYaw = other.controlYaw;
        controlPitch = other.controlPitch;
        flags = other.flags;
    }

    /**
     * Whether two inputs are interchangeable — Unreal's {@code FSavedMove_Character::CanCombineWith}.
     *
     * <p>Ignores {@link #tick} on purpose: two ticks of "hold W" differ only in their sequence
     * number, and combining them into one upstream message is the point.
     */
    public boolean sameAs(MoveInput other) {
        return flags == other.flags
                && Float.compare(dt, other.dt) == 0
                && Float.compare(controlYaw, other.controlYaw) == 0
                && Float.compare(controlPitch, other.controlPitch) == 0
                && intent.equals(other.intent, 1e-5f);
    }
}
