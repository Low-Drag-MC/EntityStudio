package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;

/**
 * Everything about a mover that survives from one tick to the next.
 *
 * <p><b>All of it, with nothing left outside.</b> That is not tidiness — it is the requirement that
 * makes rollback possible: a correction restores one of these and replays the inputs since, so any
 * state living somewhere else (a field on a mode, a counter on the component) would survive the
 * rollback and desynchronise silently. It is why {@link MovementMode} implementations are stateless
 * singletons and keep their private state in {@link #modeData} here instead.
 *
 * <p>Position is <b>not</b> here. The world owns that: the entity's own position is the truth, and
 * duplicating it would create a second one that can disagree. What is here is the part of the
 * simulation the world does not already hold.
 */
public final class MoveState {

    /** Blocks per second, world space. */
    public final Vector3f velocity = new Vector3f();

    /** The mode currently simulating this mover, by registry id. */
    public String modeId = MovementModes.FALLING;

    /** Contact normal of the floor found last tick; zero when not on one. */
    public final Vector3f groundNormal = new Vector3f();

    /** True while standing on something walkable. Written by the mode, read by everyone. */
    public boolean grounded;

    /** Jumps used since last touching the ground — what a double jump counts. */
    public int jumpCount;

    /** Ticks since the mover left the ground. Coyote time and fall damage both want it. */
    public int airTicks;

    /**
     * Whether the jump flag was set last tick, so a jump can be edge-triggered.
     *
     * <p>Without it "jump" means "held", and a mover with a double jump spends both the instant it
     * leaves the ground — the second one fires on the very next tick because the key is still down.
     * Unreal has the same edge in {@code bPressedJump}/{@code StopJumping} for the same reason. It
     * lives here rather than on the component because a replay has to reproduce it.
     */
    public boolean jumpWasHeld;

    /**
     * Per-mode scratch, indexed by whatever the mode decides.
     *
     * <p>Fixed width because the whole state has to be copyable and comparable cheaply, and because
     * a mode needing more than eight floats of memory is a mode that should own a component. It is
     * not a hard budget in the way Unreal's four flag bits are — a mode that needs more can key into
     * {@link #modeData} and keep the rest in its own component, since only predicted state has to
     * live here.
     */
    public final float[] modeData = new float[8];

    /** The tick this state is the result of. Unused in v1; the anchor a correction refers to. */
    public int tick;

    public void copyFrom(MoveState other) {
        velocity.set(other.velocity);
        modeId = other.modeId;
        groundNormal.set(other.groundNormal);
        grounded = other.grounded;
        jumpCount = other.jumpCount;
        airTicks = other.airTicks;
        jumpWasHeld = other.jumpWasHeld;
        System.arraycopy(other.modeData, 0, modeData, 0, modeData.length);
        tick = other.tick;
    }

    public MoveState copy() {
        MoveState copy = new MoveState();
        copy.copyFrom(this);
        return copy;
    }

    /** Horizontal speed — the value locomotion blends on, and the reason it is not derived twice. */
    public float horizontalSpeed() {
        return (float) Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
    }

    public void stop() {
        velocity.zero();
    }

    /**
     * Exact equality, for asserting that a replay reproduced a state.
     *
     * <p>Exact and not approximate on purpose: replay divergence starts small and compounds, so a
     * tolerance here would hide the first tick where it went wrong, which is the only tick that
     * explains anything.
     */
    public boolean matches(MoveState other) {
        if (grounded != other.grounded || jumpCount != other.jumpCount
                || airTicks != other.airTicks || tick != other.tick
                || jumpWasHeld != other.jumpWasHeld
                || !modeId.equals(other.modeId)) {
            return false;
        }
        if (!velocity.equals(other.velocity, 0f) || !groundNormal.equals(other.groundNormal, 0f)) {
            return false;
        }
        for (int i = 0; i < modeData.length; i++) {
            if (Float.compare(modeData[i], other.modeData[i]) != 0) {
                return false;
            }
        }
        return true;
    }
}
