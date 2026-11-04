package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.VectorCurve;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>An arc to a place: go this far, this high, in this long</b> — Unreal's
 * {@code FLayeredMove_JumpTo} ({@code BasicLayeredMoves.cpp}).
 *
 * <p>It is a <b>path</b>, not a force. Every tick it asks where along the arc the body should be
 * now and where it should be at the end of the tick, and proposes the velocity that covers the
 * difference — so the landing point is decided when the move is queued and gravity, air friction
 * and the body's own weight cannot move it. That is what a launcher, a pounce and a
 * <b>knock-up</b> all want: the designer draws the arc, not the physics.
 *
 * <h2>⚠️ Hang time is {@link #timeMapping}, not a special case</h2>
 *
 * <p>The arc's <i>shape</i> is {@link #pathOffset} and the <i>pace along it</i> is
 * {@link #timeMapping}. A curve that rises, flattens, then rises again spends the middle of the
 * duration at the same point of the arc — the body hangs at the top and drops. Nothing suspends
 * gravity to do it: for the whole duration this move is the answer, so there is no gravity to
 * suspend. That is Unreal's answer to the same question and the reason it ships the two curves
 * separately.
 *
 * <h2>⚠️ One deviation from Unreal</h2>
 *
 * <p>{@code FLayeredMove_JumpTo::GenerateMove} advances the fraction by
 * {@code CurrentTimeFraction + DeltaSeconds} — <b>seconds added to a fraction</b>, a bug there. The two
 * agree only when the duration happens to be exactly one second; a half-second jump advances at half
 * speed and never reaches its target, a two-second one overshoots. Ours advances by
 * {@code dt / duration}, which is what the surrounding arithmetic means.
 */
public final class JumpToMove extends LayeredMove {

    public static final LayeredMoveType<JumpToMove> TYPE =
            LayeredMoves.register("es:jump_to", JumpToMove::new);

    /** How far along the facing the arc travels, in blocks. Zero is straight up and down. */
    public float jumpDistance;

    /**
     * How high the arc goes at its peak, in blocks.
     *
     * <p>⚠️ <b>Negative means "the path offset's up is already in blocks"</b> — Unreal's rule, and it
     * is the only way to author an arc that dips or that has two humps, because a profile scaled by
     * a height is a profile whose own numbers are a shape rather than a distance.
     */
    public float jumpHeight;

    /** Whether the arc runs along the body's own facing; otherwise {@link #jumpYaw}. */
    public boolean useBodyYaw = true;

    /** Degrees, in {@link Orientation}'s convention. Read only when {@link #useBodyYaw} is off. */
    public float jumpYaw;

    /**
     * The arc as an offset from the straight run along the facing, sampled across the curve's own key range — Unreal's
     * {@code PathOffsetCurve}, in the facing's level frame and this project's basis: +Z along the facing, +Y up, +X to its
     * left ({@link Orientation}'s class note). Only the up is scaled by {@link #jumpHeight}; the other two are blocks.
     *
     * <p>None is Unreal's default and the one everybody wants: straight up by {@code 1 − (2f − 1)²}, a parabola
     * that is 0 at both ends and 1 in the middle.
     *
     * <p>⚠️ This and {@link #timeMapping} are shared with the move's copies, as Unreal's curve asset pointers are: set a new
     * curve rather than editing one already queued.
     */
    @Nullable
    public VectorCurve pathOffset;

    /**
     * How fast the body moves along the arc — <b>the hang-time knob</b>, see the class note.
     *
     * <p>None is linear. Read across its own keys and not clamped, as Unreal's
     * {@code EvaluateFloatCurveAtFraction} reads it — {@link MoveCurves#across}.
     */
    @Nullable
    public RichCurve timeMapping;

    /**
     * The mode to ask for while this runs — Unreal sets {@code PreferredMode} to its air mode.
     *
     * <p>Asked for every tick and free after the first: the solver treats a request naming the mode
     * already running as no request at all. A mover whose table has no such mode ignores it, which
     * is why a flying sword can be launched without anybody special-casing it.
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

    @Override
    public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                SharedSettings settings, ProposedMove out) {
        if (!(duration > 0f) || !(input.dt > 0f)) {
            WarnOnce.warn("jump-to-duration",
                    "a Jump To layered move was queued with a duration of {} and did nothing: it is "
                            + "a path travelled over time, so there is no such thing as an instant one",
                    duration);
            return false;
        }
        float now = elapsed / duration;
        float then = now + input.dt / duration;
        if (then > 1f) {
            // Unreal slides the whole sample window back so that it ENDS at 1 rather than clamping
            // its far end, which would shrink the window and brake the body over its last tick. The
            // arc is then left at the velocity it was travelling at, which is what the fall inherits.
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
        LinearVelocityMove.rotateToWorld(there, useBodyYaw ? state.yaw : jumpYaw);
        out.velocity.set(there);
        out.requestMode(airMode, 0f);
        return true;
    }

    private float mapped(float fraction) {
        return MoveCurves.has(timeMapping) ? MoveCurves.across(timeMapping, fraction) : fraction;
    }

    /** Unreal's {@code GetRelativeLocation}: where the arc puts the body a fraction of the way along, in the facing's frame. */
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
     * Per instance rather than per tick.
     *
     * <p>Not copied and not serialised: they hold no state between ticks, they are filled in before they
     * are read. {@link #copy} makes new ones along with the move, so a snapshot and a live move
     * cannot write into each other's.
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
