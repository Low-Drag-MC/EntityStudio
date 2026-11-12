package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>What a body's gravity and up are overridden to</b> — Unreal's {@code SetGravityOverride} and
 * {@code SetUpDirectionOverride} ({@code MoverComponent.h:429-449}), and the rules its getters
 * resolve them by.
 *
 * <p>⚠️ <b>Kept in the state, where Unreal does not keep it</b> ({@code FMoverDefaultSyncState} has
 * no gravity). Ours is predicted by replaying state and input, and a value that is in neither is a
 * value a replay gets wrong: a correction that rewound past a gravity flip would replay the frames
 * after it under the old gravity. In the state, it is rolled back and replayed with everything else,
 * saved with the body, and sent to everyone watching — who need it to draw a body standing on a wall.
 *
 * <p>Changed through an instant effect ({@code SetGravityEffect} / {@code SetUpDirectionEffect}),
 * so it can be scheduled onto the same frame on the server and the predicting client.
 */
public final class GravityOverrides {

    /** Whether {@link #gravity} replaces the world's — Unreal's {@code bHasGravityOverride}. */
    private boolean hasGravity;
    /** Blocks per second squared, world space. Zero is a legal override: Unreal's "no gravity". */
    private final Vector3f gravity = new Vector3f();
    /** Whether {@link #up} replaces the one gravity implies — Unreal's {@code bHasUpDirectionOverride}. */
    private boolean hasUp;
    /** Unit length when {@link #hasUp}. */
    private final Vector3f up = new Vector3f(0f, 1f, 0f);

    public boolean hasGravity() {
        return hasGravity;
    }

    public Vector3fc gravity() {
        return gravity;
    }

    public boolean hasUp() {
        return hasUp;
    }

    public Vector3fc up() {
        return up;
    }

    /**
     * Unreal's {@code SetGravityOverride}: {@code override} false goes back to the world's gravity.
     * A zero vector is kept — it is how a body is told it has no gravity at all.
     *
     * @return whether anything changed
     */
    public boolean setGravity(boolean override, Vector3fc accel) {
        if (!accel.isFinite()) {
            return false; // off a packet, possibly: a NaN here is a NaN in every position after it
        }
        if (!override) {
            boolean changed = hasGravity;
            hasGravity = false;
            gravity.zero();
            return changed;
        }
        boolean changed = !hasGravity || !gravity.equals(accel);
        hasGravity = true;
        gravity.set(accel);
        return changed;
    }

    /**
     * Unreal's {@code SetUpDirectionOverride}: normalised on the way in, and a zero vector — which has
     * no direction — turns the override off, as Unreal's does ({@code MoverComponent.cpp:2276-2289}).
     *
     * @return whether anything changed
     */
    public boolean setUp(boolean override, Vector3fc direction) {
        if (!direction.isFinite()) {
            return false;
        }
        if (!override || direction.lengthSquared() < 1e-12f) {
            boolean changed = hasUp;
            hasUp = false;
            up.set(0f, 1f, 0f);
            return changed;
        }
        // ⚠️ a vector that is already unit is taken as it is: normalising it again can move the last
        // bit, and a state read back off the wire would then not match the one that was written
        float lengthSq = direction.lengthSquared();
        float length = Math.abs(lengthSq - 1f) < 1e-6f ? 1f : (float) Math.sqrt(lengthSq);
        float x = direction.x() / length;
        float y = direction.y() / length;
        float z = direction.z() / length;
        boolean changed = !hasUp || up.x != x || up.y != y || up.z != z;
        hasUp = true;
        up.set(x, y, z);
        return changed;
    }

    /**
     * The gravity this body falls under — Unreal's {@code GetGravityAcceleration}: the override when
     * there is one, zero included, otherwise the world's, along world down — up, for a world that
     * pulls with a negative magnitude (see {@link #upDirection}).
     *
     * @param worldMagnitude how strongly the world pulls, blocks/s² — {@code MoveEnv.gravity}
     */
    public Vector3f gravityAcceleration(float worldMagnitude, Vector3f dest) {
        return hasGravity ? dest.set(gravity) : dest.set(0f, -worldMagnitude, 0f);
    }

    /**
     * The body's up — Unreal's {@code GetUpDirection}: the override when there is one, otherwise away
     * from an overriding gravity, otherwise the world's up. Never zero.
     *
     * <p>⚠️ The world's up <b>whatever the world pulls with</b>. Its pull is a magnitude, and
     * vanilla's {@code GRAVITY} attribute may be set anywhere in −1..1: a negative one pulls a body
     * upward, and does not turn it over. Worked out from the signed magnitude, a body under one was
     * stood on its head — and fell, since the pull along its new down was the same sign — while
     * {@code MoveState.up}, which asked with a magnitude of 1, said it was the right way up.
     */
    public Vector3f upDirection(Vector3f dest) {
        if (hasUp) {
            return dest.set(up);
        }
        return hasGravity ? MovementUtils.upFromGravity(gravity, dest) : dest.set(0f, 1f, 0f);
    }

    public void copyFrom(GravityOverrides other) {
        hasGravity = other.hasGravity;
        gravity.set(other.gravity);
        hasUp = other.hasUp;
        up.set(other.up);
    }

    public boolean matches(GravityOverrides other) {
        return hasGravity == other.hasGravity
                && gravity.equals(other.gravity)
                && hasUp == other.hasUp
                && up.equals(other.up);
    }

    public void reset() {
        hasGravity = false;
        gravity.zero();
        hasUp = false;
        up.set(0f, 1f, 0f);
    }

    public void write(ESStateOut out) {
        out.bool(hasGravity);
        if (hasGravity) {
            out.f32(gravity.x);
            out.f32(gravity.y);
            out.f32(gravity.z);
        }
        out.bool(hasUp);
        if (hasUp) {
            out.f32(up.x);
            out.f32(up.y);
            out.f32(up.z);
        }
    }

    public void read(ESStateIn in) {
        reset();
        if (in.bool()) {
            setGravity(true, new Vector3f(in.f32(), in.f32(), in.f32()));
        }
        if (in.bool()) {
            // through the setter, so a hostile or damaged unit vector is normalised or refused
            setUp(true, new Vector3f(in.f32(), in.f32(), in.f32()));
        }
    }
}
