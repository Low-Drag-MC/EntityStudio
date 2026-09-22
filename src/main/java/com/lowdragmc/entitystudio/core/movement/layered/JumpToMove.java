package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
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
 * <p>The arc's <i>shape</i> is {@link #heightProfile} and the <i>pace along it</i> is
 * {@link #timeMapping}. A curve that rises, flattens, then rises again spends the middle of the
 * duration at the same point of the arc — the body hangs at the top and drops. Nothing suspends
 * gravity to do it: for the whole duration this move is the answer, so there is no gravity to
 * suspend. That is Unreal's answer to the same question and the reason it ships the two curves
 * separately.
 *
 * <h2>⚠️ One deviation from Unreal, and it is a bug there</h2>
 *
 * <p>{@code FLayeredMove_JumpTo::GenerateMove} advances the fraction by
 * {@code CurrentTimeFraction + DeltaSeconds} — <b>seconds added to a fraction</b>. The two agree
 * only when the duration happens to be exactly one second; a half-second jump advances at half
 * speed and never reaches its target, a two-second one overshoots. Ours advances by
 * {@code dt / duration}, which is what the surrounding arithmetic means. Everything else here is
 * term for term.
 */
public final class JumpToMove extends LayeredMove {

    public static final LayeredMoveType<JumpToMove> TYPE =
            LayeredMoves.register("es:jump_to", JumpToMove::new);

    /** How far along the facing the arc travels, in blocks. Zero is straight up and down. */
    public float jumpDistance;

    /**
     * How high the arc goes at its peak, in blocks.
     *
     * <p>⚠️ <b>Negative means "the height profile is already in blocks"</b> — Unreal's rule, and it
     * is the only way to author an arc that dips or that has two humps, because a profile scaled by
     * a height is a profile whose own numbers are a shape rather than a distance.
     */
    public float jumpHeight;

    /** Whether the arc runs along the body's own facing; otherwise {@link #jumpYaw}. */
    public boolean useBodyYaw = true;

    /** Degrees, in {@link Orientation}'s convention. Read only when {@link #useBodyYaw} is off. */
    public float jumpYaw;

    /**
     * The arc's shape over the jump, sampled across the curve's own key range.
     *
     * <p>Null is Unreal's default and the one everybody wants: {@code 1 − (2f − 1)²}, a parabola
     * that is 0 at both ends and 1 in the middle.
     */
    @Nullable
    public BlendCurve heightProfile;

    /**
     * How fast the body moves along the arc — <b>the hang-time knob</b>, see the class note.
     *
     * <p>Null is linear. Sampled the way {@code AlphaBlend} samples a custom curve, which is what
     * {@link BlendCurve#apply} is.
     */
    @Nullable
    public BlendCurve timeMapping;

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

    /**
     * <b>The hang, as a fraction of the duration</b> — a {@link #timeMapping} that holds the middle
     * of the arc still for that long.
     *
     * <p>Two keys at the same value across the middle: the pace along the arc stops there while the
     * clock does not, so the body sits at whatever point of the arc the flat section names — the
     * peak, because the flat is centred.
     *
     * <p>Here rather than on the node that exposes it, because "how much of the arc is spent at the
     * top" is a property of the move: a command, a node and a recipe that each derived their own
     * curve from the same number would be three chances to derive it differently.
     *
     * @return null below a twentieth, where the two middle keys would collide and a curve that is
     *         linear anyway would cost a serialised curve on every correction
     */
    @Nullable
    public static BlendCurve hangCurve(float hang) {
        float held = Math.max(0f, Math.min(0.95f, hang));
        if (held < 0.05f) {
            return null;
        }
        float opens = (1f - held) * 0.5f;
        return new BlendCurve(Interpolation.LINEAR,
                new float[]{0f, opens, 1f - opens, 1f},
                new float[]{0f, 0.5f, 0.5f, 1f});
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

        Orientation.forward(useBodyYaw ? state.yaw : jumpYaw, 0f, forward);
        float travel = (to - from) * jumpDistance;
        float climb = heightAt(to) - heightAt(from);
        out.velocity.set(forward.x * travel / input.dt,
                climb / input.dt,
                forward.z * travel / input.dt);
        out.requestMode(airMode, 0f);
        return true;
    }

    private float mapped(float fraction) {
        return timeMapping == null ? fraction : timeMapping.apply(fraction);
    }

    /** The arc's height at a fraction of the way along it, in blocks. */
    private float heightAt(float fraction) {
        float profile;
        if (heightProfile != null) {
            profile = heightProfile.apply(fraction);
        } else {
            float phi = 2f * fraction - 1f;
            profile = 1f - phi * phi;
        }
        return jumpHeight >= 0f ? profile * jumpHeight : profile;
    }

    /**
     * Where the facing is, per instance so a tick allocates nothing.
     *
     * <p>Not copied and not serialised: it holds no state between ticks, it is filled in before it
     * is read. {@link #copy} makes a new one along with the move, so a snapshot and a live move
     * cannot write into each other's.
     */
    private final Vector3f forward = new Vector3f();

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.f32(jumpDistance);
        out.f32(jumpHeight);
        out.bool(useBodyYaw);
        out.f32(jumpYaw);
        out.utf(airMode);
        writeCurve(out, heightProfile);
        writeCurve(out, timeMapping);
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        jumpDistance = in.f32();
        jumpHeight = in.f32();
        useBodyYaw = in.bool();
        jumpYaw = in.f32();
        airMode = in.utf();
        heightProfile = readCurve(in);
        timeMapping = readCurve(in);
    }

    /**
     * A curve behind a presence bit, as {@code BlendCurve}'s own packed text.
     *
     * <p>The bit rather than an empty string for the reason {@link #writeBase} gives about
     * {@link FinishVelocity}: this goes out on a channel that resends whenever any byte changes, and
     * the common launch has neither curve.
     */
    private static void writeCurve(ESStateOut out, @Nullable BlendCurve curve) {
        out.bool(curve != null);
        if (curve != null) {
            out.utf(curve.encode());
        }
    }

    @Nullable
    private static BlendCurve readCurve(ESStateIn in) {
        return in.bool() ? BlendCurve.parse(in.utf(), BlendCurve.LINEAR) : null;
    }

    @Override
    public LayeredMove copy() {
        JumpToMove copy = copyBase(new JumpToMove());
        copy.jumpDistance = jumpDistance;
        copy.jumpHeight = jumpHeight;
        copy.useBodyYaw = useBodyYaw;
        copy.jumpYaw = jumpYaw;
        copy.airMode = airMode;
        // immutable, so the copy may share them — see BlendCurve's class note
        copy.heightProfile = heightProfile;
        copy.timeMapping = timeMapping;
        return copy;
    }
}
