package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.VectorCurve;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * An arc to a place: this far, this high, in this long — Unreal's {@code FLayeredMove_JumpTo}.
 *
 * <p>A path, not a force. Every tick it asks where along the arc the body should be now and at the end of the tick,
 * and proposes the velocity that covers the difference, so the landing point is decided when the move is queued and
 * gravity, air friction and the body's weight cannot move it. What a launcher, a pounce and a knock-up want: the
 * designer draws the arc, not the physics.
 *
 * <p>Hang time is {@link #timeMapping}, not a special case. The arc's shape is {@link #pathOffset} and the pace along
 * it is {@link #timeMapping}; a pace that rises, flattens, then rises again spends the middle of the duration at one
 * point of the arc, so the body hangs at the top and drops. Nothing suspends gravity: for the whole duration this move
 * is the answer. That is Unreal's answer too, and why it ships the two curves separately.
 *
 * <p>One deviation from Unreal: {@code FLayeredMove_JumpTo::GenerateMove} advances the fraction by
 * {@code CurrentTimeFraction + DeltaSeconds} — seconds added to a fraction, a bug there that agrees only for a
 * one-second jump (a half-second jump never reaches its target, a two-second one overshoots). Ours advances by
 * {@code dt / duration}.
 */
public final class JumpToMove extends LayeredMove {

    public static final LayeredMoveType<JumpToMove> TYPE = LayeredMoves.register("es:jump_to", JumpToMove::new);

    /** How far along the facing the arc travels, in blocks. Zero is straight up and down. */
    public float jumpDistance;

    /**
     * How high the arc goes at its peak, in blocks. Negative means "the path offset's up is already in blocks" —
     * Unreal's rule, and the only way to author an arc that dips or has two humps, since a profile scaled by a height
     * is a shape rather than a distance.
     */
    public float jumpHeight;

    /**
     * Whether the arc runs along the body's own facing as the move starts; otherwise {@link #jumpYaw}. Read once
     * ({@link #onStart}), as the landing point is decided once: a body turning in the air does not bend its arc.
     *
     * @implNote Unreal's {@code bUseActorRotation} reads the facing every tick, so there a turn mid-air swings the
     * rest of the arc round; that contradicts what the move is for (the class note), and is not followed.
     */
    public boolean useBodyYaw = true;

    /** Degrees, in {@link Orientation}'s convention. Read only when {@link #useBodyYaw} is off. */
    public float jumpYaw;

    /**
     * The arc as an offset from the straight run along the facing, sampled across the curve's own key range — Unreal's
     * {@code PathOffsetCurve}, in the facing's level frame and this project's basis: +Z along the facing, +Y up, +X to its
     * left ({@link Orientation}'s class note). Only the up is scaled by {@link #jumpHeight}; the other two are blocks.
     *
     * <p>None is Unreal's default: straight up by {@code 1 − (2f − 1)²}, a parabola 0 at both ends and 1 in the
     * middle.
     *
     * <p>This and {@link #timeMapping} are shared with the move's copies, as Unreal's curve asset pointers are: set a
     * new curve rather than editing one already queued.
     */
    @Nullable
    public VectorCurve pathOffset;

    /**
     * How fast the body moves along the arc — the hang-time knob (class note). None is linear. Read across its own
     * keys and not clamped, as Unreal's {@code EvaluateFloatCurveAtFraction} reads it ({@link MoveCurves#across}).
     */
    @Nullable
    public RichCurve timeMapping;

    /**
     * The mode to ask for while this runs — Unreal sets {@code PreferredMode} to its air mode. Requested every tick but
     * honoured on the move's first slice only ({@code LayeredMoveGroup.generate}). A mover whose table has no such mode
     * ignores it, which is why a flying sword can be launched without anybody special-casing it.
     */
    public String airMode = MovementModes.FALLING;

    public JumpToMove() {
        mixMode = MoveMixMode.OVERRIDE_VELOCITY;
    }

    /** The ordinary knock-up: straight up {@code height}, {@code distance} away, over {@code seconds}. */
    public static JumpToMove of(float distance, float height, float seconds) {
        JumpToMove move = new JumpToMove();
        move.jumpDistance = distance;
        move.jumpHeight = height;
        move.duration = seconds;
        return move;
    }

    @Override
    public LayeredMoveType<?> type() {
        return TYPE;
    }

    /**
     * Takes the facing the body starts with as {@link #jumpYaw}, as {@code LinearVelocityMove} resolves a
     * start-relative velocity: into fields that travel, so a replay from a snapshot mid-arc keeps it.
     */
    @Override
    public void onStart(Context context) {
        if (useBodyYaw) {
            jumpYaw = context.state().yaw;
            useBodyYaw = false;
        }
    }

    @Override
    public boolean generateMove(
            MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
        if (!(duration > 0f) || !(input.dt > 0f)) {
            WarnOnce.warn(
                    "jump-to-duration",
                    "a Jump To layered move was queued with a duration of {} and did nothing: it is "
                            + "a path travelled over time, so there is no such thing as an instant one",
                    duration);
            return false;
        }
        float now = elapsed / duration;
        float then = now + input.dt / duration;
        if (then > 1f) {
            // Unreal slides the whole window back so it ends at 1, rather than clamping its far end, which would
            // shrink the window and brake the body over its last tick. The arc is left at the velocity it was
            // travelling at, which is what the fall inherits.
            float past = then - 1f;
            then -= past;
            now -= past;
        }
        if (now < 0f) {
            // a jump shorter than one tick: the window is wider than the whole arc, so take all of it
            now = 0f;
            then = 1f;
        }
        float from = mapped(now);
        float to = mapped(then);

        relativeAt(to, there);
        relativeAt(from, here);
        there.sub(here).div(input.dt);
        // the body's own yaw only for a move that was never started (a caller generating it by hand)
        LinearVelocityMove.rotateToWorld(there, useBodyYaw ? state.yaw : jumpYaw);
        out.velocity.set(there);
        out.requestMode(airMode, 0f);
        return true;
    }

    private float mapped(float fraction) {
        return MoveCurves.has(timeMapping) ? MoveCurves.across(timeMapping, fraction) : fraction;
    }

    /** Unreal's {@code GetRelativeLocation}: where the arc puts the body a fraction of the way along, facing frame. */
    private void relativeAt(float fraction, Vector3f dest) {
        if (MoveCurves.has(pathOffset)) {
            MoveCurves.across(pathOffset, fraction, dest);
        } else {
            float phi = 2f * fraction - 1f;
            dest.set(0f, 1f - phi * phi, 0f);
        }
        if (jumpHeight >= 0f) {
            dest.y *= jumpHeight;
        }
        dest.z += fraction * jumpDistance;
    }

    /**
     * Scratch, per instance rather than per tick. Neither copied nor serialised: they hold nothing between ticks.
     * {@link #copy} makes new ones with the move, so a snapshot and a live move cannot write into each other's.
     */
    private final Vector3f here = new Vector3f();

    private final Vector3f there = new Vector3f();

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.f32(jumpDistance);
        out.f32(jumpHeight);
        out.bool(useBodyYaw);
        out.f32(jumpYaw);
        out.utf(airMode);
        MoveCurves.write(out, pathOffset);
        MoveCurves.write(out, timeMapping);
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        jumpDistance = in.f32();
        jumpHeight = in.f32();
        useBodyYaw = in.bool();
        jumpYaw = in.f32();
        airMode = in.utf();
        pathOffset = MoveCurves.readVector(in);
        timeMapping = MoveCurves.readCurve(in);
    }

    @Override
    public LayeredMove copy() {
        JumpToMove copy = copyBase(new JumpToMove());
        copy.jumpDistance = jumpDistance;
        copy.jumpHeight = jumpHeight;
        copy.useBodyYaw = useBodyYaw;
        copy.jumpYaw = jumpYaw;
        copy.airMode = airMode;
        // shared, as Unreal's curve assets are — see MoveCurves
        copy.pathOffset = pathOffset;
        copy.timeMapping = timeMapping;
        return copy;
    }
}
