package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;

/**
 * <b>What a {@link LayeredMove} leaves behind when it ends.</b>
 *
 * <p>Unreal's {@code FLayeredMoveFinishVelocitySettings}, and the reason it is a setting rather than
 * an implicit rule is that the three sensible answers are genuinely different games:
 *
 * <ul>
 *   <li><b>{@link Mode#MAINTAIN}</b> — keep whatever velocity the move was producing and let the
 *       mode take it from there. A dash that ends by handing a fast body back to walking, which
 *       decelerates it. The default, and Unreal's.</li>
 *   <li><b>{@link Mode#SET}</b> — the body's velocity becomes this. {@code stop()} is the common
 *       case and it is what animation root motion normally wants: a montage that threw the body
 *       across the room should not also leave it sprinting when it lands.</li>
 *   <li><b>{@link Mode#CLAMP}</b> — keep the direction, cap the speed. For a move whose own speed is
 *       only appropriate while it is running.</li>
 * </ul>
 *
 * <p><b>It is consumed on the tick the move ends</b>, after the mode has proposed its own move and
 * before anything is executed — {@link LayeredMoveGroup#applyFinishVelocity}. Which means it is the
 * one part of a layered move that has an effect <i>after</i> the move is gone, and the one part that
 * can overrule a mode that had no idea a move was ever running.
 *
 * <p>⚠️ <b>Not replicated unless it is set.</b> {@link LayeredMove#writeBase} writes one bit for
 * "this move has finish settings" and the rest only when it does, because the overwhelmingly common
 * move — a knockback — has none, and seventeen bytes per move on a change-driven channel is a real
 * cost for a field almost nothing uses.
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

    /** Whether this says anything at all — the test that decides if it is worth sending. */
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
        // clamped rather than trusted, for the reason LayeredMove.readBase gives about its own
        // enum: this comes off a wire, and an ordinal from a build with more modes has to degrade
        // to "leave the velocity alone" rather than throw inside a packet decode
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
