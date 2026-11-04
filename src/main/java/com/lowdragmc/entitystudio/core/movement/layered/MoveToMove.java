package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.VectorCurve;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;

/**
 * <b>From here to there, over a while</b> — Unreal's {@code FLayeredMove_MoveTo}
 * ({@code BasicLayeredMoves.h:251-299}, {@code .cpp:398-515}).
 *
 * <p>A path, as {@link JumpToMove} is: every tick it proposes the velocity that takes the body from
 * where it is to where the line from {@link #start} to {@link #target} says it should be by the end of
 * the tick. A body knocked off the line is brought back to it, and one held up by a wall catches up
 * once freed — unless {@link #restrictSpeedToExpected} caps it at the line's own pace.
 *
 * <h2>⚠️ Two deviations from Unreal, both bugs there</h2>
 *
 * <ul>
 *   <li><b>It aims at the end of the tick, not its start.</b> Unreal's fraction is
 *       {@code (BaseSimTimeMs − StartSimTimeMs) / DurationMs}, where the body should be when the step
 *       <i>begins</i>: its first step proposes nothing, every step after reaches the previous step's
 *       point, and the move ends a step short. At twenty ticks a second a one-second move stops a
 *       twentieth of the way from where it was sent. Ours aims at {@code (elapsed + dt) / duration},
 *       clamped to the end, and arrives.</li>
 *   <li><b>The capped pace runs through {@link #timeMapping} as well.</b> Unreal maps the current
 *       fraction but not the previous one it measures the expected speed from, so with a curve the cap
 *       compares two different clocks.</li>
 * </ul>
 */
public class MoveToMove extends LayeredMove {

    public static final LayeredMoveType<MoveToMove> TYPE =
            LayeredMoves.register("es:move_to", MoveToMove::new);

    /** Unreal's {@code ErrorAllowance} — half a centimetre a second, in blocks. */
    static final double ERROR_ALLOWANCE = 0.005;

    /** Unreal's {@code UE_KINDA_SMALL_NUMBER}, per component — below it a velocity counts as none. */
    private static final double KINDA_SMALL = 1.0E-4;

    /** Where the line starts, world space. */
    public final Vector3d start = new Vector3d();

    /** Where it ends, world space. */
    public final Vector3d target = new Vector3d();

    /**
     * Whether the speed is capped at the pace the line itself keeps — Unreal's
     * {@code bRestrictSpeedToExpected}: a body that was held back does not rush to catch up.
     */
    public boolean restrictSpeedToExpected;

    /**
     * An offset from the line over the move — Unreal's {@code PathOffsetCurve} — in the line's own
     * level frame and this project's basis: +Z along the line, +Y up, +X to its left ({@link Orientation}'s
     * class note). None is the straight line.
     *
     * <p>⚠️ This and {@link #timeMapping} are shared with the move's copies, as Unreal's curve asset pointers are: set a new
     * curve rather than editing one already queued.
     */
    @Nullable
    public VectorCurve pathOffset;

    /** How the body's progress along the line runs over the move — Unreal's {@code TimeMappingCurve}. None is even. */
    @Nullable
    public RichCurve timeMapping;

    public MoveToMove() {
        duration = 1f;
        mixMode = MoveMixMode.OVERRIDE_VELOCITY;
    }

    /** From {@code from} to {@code to} over {@code seconds}. */
    public static MoveToMove between(Vector3dc from, Vector3dc to, float seconds) {
        MoveToMove move = new MoveToMove();
        move.start.set(from);
        move.target.set(to);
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
            WarnOnce.warn("move-to-duration",
                    "a Move To layered move was queued with a duration of {} and did nothing: it is a "
                            + "path travelled over time, so there is no such thing as an instant one",
                    duration);
            return false;
        }
        pointAt(Math.min(1f, (elapsed + input.dt) / duration), aim);
        double vx = (aim.x - state.locationX()) / input.dt;
        double vy = (aim.y - state.locationY()) / input.dt;
        double vz = (aim.z - state.locationZ()) / input.dt;
        if (restrictSpeedToExpected
                && (Math.abs(vx) > KINDA_SMALL || Math.abs(vy) > KINDA_SMALL || Math.abs(vz) > KINDA_SMALL)) {
            // where the body would be now had nothing got in its way, and the line's pace from there
            pointAt(Math.min(1f, elapsed / duration), expected);
            double expectedSpeed = aim.distance(expected) / input.dt;
            double speed = Math.sqrt(vx * vx + vy * vy + vz * vz);
            if (speed > expectedSpeed + ERROR_ALLOWANCE) {
                double scale = expectedSpeed / speed;
                vx *= scale;
                vy *= scale;
                vz *= scale;
            }
        }
        out.velocity.set((float) vx, (float) vy, (float) vz);
        // proposed in the body's frame, as a move is asked inside the solver (doc 43)
        MovementUtils.worldToLocal(env.up, out.velocity);
        return true;
    }

    /** Where the line puts the body a {@code timeFraction} of the way through the move, world space. */
    final void pointAt(float timeFraction, Vector3d dest) {
        float along = MoveCurves.has(timeMapping) ? MoveCurves.across(timeMapping, timeFraction) : timeFraction;
        dest.set(target).sub(start).mul(along).add(start);
        if (MoveCurves.has(pathOffset)) {
            MoveCurves.across(pathOffset, along, offset);
            // the line's own frame, level — Unreal zeroes the pitch of (Target − Start).Rotation()
            LinearVelocityMove.rotateToWorld(offset,
                    Orientation.yawOf((float) (target.x - start.x), (float) (target.z - start.z)));
            dest.add(offset.x, offset.y, offset.z);
        }
    }

    /** Filled before they are read, so neither copied nor written — per instance so a tick allocates nothing. */
    private final Vector3d aim = new Vector3d();
    private final Vector3d expected = new Vector3d();
    private final Vector3f offset = new Vector3f();

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.f64(start.x);
        out.f64(start.y);
        out.f64(start.z);
        out.f64(target.x);
        out.f64(target.y);
        out.f64(target.z);
        out.bool(restrictSpeedToExpected);
        MoveCurves.write(out, pathOffset);
        MoveCurves.write(out, timeMapping);
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        start.set(in.f64(), in.f64(), in.f64());
        target.set(in.f64(), in.f64(), in.f64());
        restrictSpeedToExpected = in.bool();
        pathOffset = MoveCurves.readVector(in);
        timeMapping = MoveCurves.readCurve(in);
    }

    @Override
    public LayeredMove copy() {
        return copyMoveTo(new MoveToMove());
    }

    /** Copies everything this class declares — for a subclass's {@link #copy} to start from. */
    protected final <T extends MoveToMove> T copyMoveTo(T into) {
        copyBase(into);
        into.start.set(start);
        into.target.set(target);
        into.restrictSpeedToExpected = restrictSpeedToExpected;
        // shared, as Unreal's curve assets are — see MoveCurves
        into.pathOffset = pathOffset;
        into.timeMapping = timeMapping;
        return into;
    }
}
