package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;

/**
 * What a {@link LayeredMove} leaves behind when it ends — Unreal's {@code FLayeredMoveFinishVelocitySettings}. A
 * setting rather than an implicit rule because the three sensible answers are genuinely different games:
 *
 * <ul>
 *   <li>{@link Mode#MAINTAIN} — keep the velocity the move was producing and let the mode take it from there: a dash
 *       handing a fast body back to walking, which decelerates it. The default, and Unreal's.
 *   <li>{@link Mode#SET} — the body's velocity becomes this. {@code stop()} is what root motion normally wants: a
 *       montage that threw the body across the room should not also leave it sprinting.
 *   <li>{@link Mode#CLAMP} — keep the direction, cap the speed, for a move whose speed suits only while it runs.
 * </ul>
 *
 * <p>Applied on the tick the move ends, after the mode has proposed and before anything is executed
 * ({@link LayeredMoveGroup#applyFinishVelocity}): the one part of a layered move with an effect after it is gone, and
 * the one part that can overrule a mode that never knew a move was running.
 *
 * <p>Written only when set, behind a presence bit ({@link LayeredMove#writeBase}).
 */
public final class FinishVelocity {

    /** Unreal's {@code ELayeredMoveFinishVelocityMode}, same three, same order. */
    public enum Mode {
        /** Leave the velocity alone. Unreal calls this {@code MaintainLastRootMotionVelocity}. */
        MAINTAIN,
        /** Replace the velocity with {@link #velocity}. */
        SET,
        /** Keep the direction, cap the speed at {@link #clamp}. */
        CLAMP
    }

    public Mode mode = Mode.MAINTAIN;

    /** Blocks per second, meaningful only under {@link Mode#SET}. */
    public final Vector3f velocity = new Vector3f();

    /** Blocks per second, meaningful only under {@link Mode#CLAMP}. */
    public float clamp;

    /** Leave whatever the move was producing. The default. */
    public FinishVelocity maintain() {
        mode = Mode.MAINTAIN;
        velocity.zero();
        clamp = 0f;
        return this;
    }

    /** End at rest — what a montage's root motion almost always wants. */
    public FinishVelocity stop() {
        return settleAt(0f, 0f, 0f);
    }

    /** End at this velocity, in blocks per second. */
    public FinishVelocity settleAt(float x, float y, float z) {
        mode = Mode.SET;
        velocity.set(x, y, z);
        clamp = 0f;
        return this;
    }

    /** End going the same way, no faster than this many blocks per second. */
    public FinishVelocity clampTo(float maxSpeed) {
        mode = Mode.CLAMP;
        velocity.zero();
        clamp = maxSpeed;
        return this;
    }

    /** Whether this says nothing — the test that decides if it is worth sending. */
    public boolean isDefault() {
        return mode == Mode.MAINTAIN;
    }

    public void copyFrom(FinishVelocity other) {
        mode = other.mode;
        velocity.set(other.velocity);
        clamp = other.clamp;
    }

    public void write(ESStateOut out) {
        out.varInt(mode.ordinal());
        out.f32(velocity.x);
        out.f32(velocity.y);
        out.f32(velocity.z);
        out.f32(clamp);
    }

    public void read(ESStateIn in) {
        int ordinal = in.varInt();
        Mode[] values = Mode.values();
        // clamped, not trusted, as in LayeredMove.readBase: an unknown ordinal degrades to MAINTAIN rather than throw
        mode = ordinal >= 0 && ordinal < values.length ? values[ordinal] : Mode.MAINTAIN;
        velocity.set(in.f32(), in.f32(), in.f32());
        clamp = in.f32();
    }

    @Override
    public String toString() {
        return switch (mode) {
            case MAINTAIN -> "maintain";
            case SET -> "set " + velocity;
            case CLAMP -> "clamp " + clamp;
        };
    }
}
