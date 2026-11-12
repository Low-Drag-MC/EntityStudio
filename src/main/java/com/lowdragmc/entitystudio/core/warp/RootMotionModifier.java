package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;

/**
 * <b>What a warp window does to the root motion while the playhead is inside it</b> — Unreal's
 * {@code URootMotionModifier} ({@code RootMotionModifier.h:70-175}), split in two along the line
 * Unreal blurs: the <b>definition</b> (this object: the notify's settings, immutable, shared by every
 * body playing the asset) and the <b>state</b> of one activation ({@link State}: when it became
 * active, where the body was, what target it last saw), which lives on the move so that it is
 * snapshotted, rolled back and replayed with the rest of the mover.
 *
 * <h2>The phases</h2>
 *
 * <p>Unreal's {@code ERootMotionModifierState} minus {@code MarkedForRemoval}, which is a removal
 * here rather than a phase ({@code RootMotionModifier.cpp:282-344}):
 * <ul>
 *   <li>{@link Phase#WAITING} — made but not yet inside the window; only ever seen between
 *       {@link MotionWarping}'s relevance pass and activation, in the same tick.</li>
 *   <li>{@link Phase#ACTIVE} — inside the window and affecting the root motion.</li>
 *   <li>{@link Phase#DISABLED} — inside the window but with nothing to warp to: the target the
 *       window names is not on the body. <b>Stays disabled</b> until the window passes, as
 *       Unreal's does: a target added mid-window does not revive it.</li>
 * </ul>
 */
public abstract class RootMotionModifier {

    public enum Phase {
        WAITING,
        ACTIVE,
        DISABLED;

        private static final Phase[] VALUES = values();

        static Phase byOrdinal(int ordinal) {
            return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : WAITING;
        }
    }

    /**
     * One activation's memory — the {@code Transient} half of {@code URootMotionModifier} and
     * {@code URootMotionModifier_Warp} ({@code RootMotionModifier.h:105-115, 447-460}).
     *
     * <p>What is written to the wire is what cannot be recomputed from the asset and the tick:
     * the phase, when the window actually started ({@code ActualStartTime}), where the body was
     * then ({@code StartTransform}), the target last seen ({@code CachedTargetTransform}, what a
     * change is detected against), the warp point offset ({@code CachedOffsetFromWarpPoint}) and
     * the two pause bits. The window's total root motion and the root motion after it
     * ({@code TotalRootMotionWithinWindow}, {@code RootMotionRemainingAfterNotify}) are derived
     * from the asset and are rebuilt after a read rather than sent.
     */
    public static final class State {
        public Phase phase = Phase.WAITING;
        /** Track seconds at which the window became active — {@code ActualStartTime}. */
        public float actualStartTime;
        /** Where the body's feet were then, world — {@code StartTransform}'s location. A double, see {@link WarpTarget}. */
        public final org.joml.Vector3d start = new org.joml.Vector3d();
        /** Which way it faced then, body yaw degrees — {@code StartTransform}'s rotation. */
        public float startYaw;

        public boolean hasCachedTarget;
        /** The target transform last applied, world — {@code CachedTargetTransform}. */
        public final org.joml.Vector3d cachedTarget = new org.joml.Vector3d();

        public float cachedTargetYaw;
        /** Whether the warp point lookup was attempted, so a failed one is not retried every tick. */
        public boolean warpPointResolved;

        public boolean hasWarpPointOffset;
        /** The root relative to the warp point, model space — {@code CachedOffsetFromWarpPoint}. */
        public final Vector3f warpPointOffset = new Vector3f();
        /** Radians about {@code +Y}, model space. */
        public float warpPointOffsetYaw;

        public boolean warpingPaused;
        public boolean rootMotionPaused;

        // derived from the asset: rebuilt by prepare() whenever this is false
        boolean derivedReady;
        /** {@code TotalRootMotionWithinWindow}: {@code [dx, dy, dz, dyaw]}, model space. */
        final float[] totalWithinWindow = new float[4];
        /** {@code RootMotionRemainingAfterNotify}; zero unless the modifier subtracts it. */
        final float[] remainingAfterNotify = new float[4];

        public State copy() {
            State copy = new State();
            copy.phase = phase;
            copy.actualStartTime = actualStartTime;
            copy.start.set(start);
            copy.startYaw = startYaw;
            copy.hasCachedTarget = hasCachedTarget;
            copy.cachedTarget.set(cachedTarget);
            copy.cachedTargetYaw = cachedTargetYaw;
            copy.warpPointResolved = warpPointResolved;
            copy.hasWarpPointOffset = hasWarpPointOffset;
            copy.warpPointOffset.set(warpPointOffset);
            copy.warpPointOffsetYaw = warpPointOffsetYaw;
            copy.warpingPaused = warpingPaused;
            copy.rootMotionPaused = rootMotionPaused;
            copy.derivedReady = derivedReady;
            System.arraycopy(totalWithinWindow, 0, copy.totalWithinWindow, 0, 4);
            System.arraycopy(remainingAfterNotify, 0, copy.remainingAfterNotify, 0, 4);
            return copy;
        }

        public void write(ESStateOut out) {
            out.i8(phase.ordinal());
            out.f32(actualStartTime);
            out.f64(start.x);
            out.f64(start.y);
            out.f64(start.z);
            out.f32(startYaw);
            out.bool(hasCachedTarget);
            if (hasCachedTarget) {
                out.f64(cachedTarget.x);
                out.f64(cachedTarget.y);
                out.f64(cachedTarget.z);
                out.f32(cachedTargetYaw);
            }
            out.bool(warpPointResolved);
            out.bool(hasWarpPointOffset);
            if (hasWarpPointOffset) {
                out.f32(warpPointOffset.x);
                out.f32(warpPointOffset.y);
                out.f32(warpPointOffset.z);
                out.f32(warpPointOffsetYaw);
            }
            out.bool(warpingPaused);
            out.bool(rootMotionPaused);
        }

        public static State read(ESStateIn in) {
            State state = new State();
            state.phase = Phase.byOrdinal(in.i8());
            state.actualStartTime = in.f32();
            state.start.set(in.f64(), in.f64(), in.f64());
            state.startYaw = in.f32();
            state.hasCachedTarget = in.bool();
            if (state.hasCachedTarget) {
                state.cachedTarget.set(in.f64(), in.f64(), in.f64());
                state.cachedTargetYaw = in.f32();
            }
            state.warpPointResolved = in.bool();
            state.hasWarpPointOffset = in.bool();
            if (state.hasWarpPointOffset) {
                state.warpPointOffset.set(in.f32(), in.f32(), in.f32());
                state.warpPointOffsetYaw = in.f32();
            }
            state.warpingPaused = in.bool();
            state.rootMotionPaused = in.bool();
            state.derivedReady = false;
            return state;
        }

        @Override
        public String toString() {
            // ROOT: compared between a server and a client by the debugger, which need not share a locale
            return phase
                    + (phase == Phase.ACTIVE
                            ? String.format(java.util.Locale.ROOT, " since %.3f", actualStartTime)
                            : "")
                    + (hasCachedTarget
                            ? String.format(
                                    java.util.Locale.ROOT,
                                    " -> (%.2f, %.2f, %.2f) yaw %.1f",
                                    cachedTarget.x,
                                    cachedTarget.y,
                                    cachedTarget.z,
                                    cachedTargetYaw)
                            : "")
                    + (warpingPaused ? " [warping paused]" : "")
                    + (rootMotionPaused ? " [root motion paused]" : "");
        }
    }

    /** A short name for a log line and the {@code /es warp} listing. */
    public abstract String kind();

    /**
     * The window became active — Unreal's {@code OnStateChanged(Waiting → Active)}
     * ({@code RootMotionModifier.cpp:358-378}): remember when and where.
     */
    public void onActivate(WarpContext ctx, State state) {
        state.phase = Phase.ACTIVE;
        state.actualStartTime = ctx.from;
        state.start.set(ctx.body);
        state.startYaw = ctx.bodyYaw;
    }

    /**
     * Rebuilds what the state derives from the asset — on activation and after a read. The base
     * needs nothing; a warp needs the window's total and what follows it.
     */
    public void prepare(WarpContext ctx, State state) {
        state.derivedReady = true;
    }

    /**
     * Once per tick while the window is relevant and not disabled, before {@link #process} —
     * Unreal's {@code Update}. Where a warp finds its target and notices it moved.
     */
    public void update(WarpContext ctx, State state) {}

    /**
     * Rewrites this tick's root motion in place — Unreal's {@code ProcessRootMotion}. Called only
     * while {@link Phase#ACTIVE} — {@link MotionWarping#process} is the one caller and the one
     * gate; a modifier does not check the phase again (a second gate is a check no test can
     * reach, and it hid the first one from the mutation sweep).
     *
     * @param delta {@code [dx, dy, dz]} in model space, the whole tick's travel (inside the window
     *              and past its end); the rotation is {@link WarpContext#yawDeltaDeg}
     */
    public abstract void process(WarpContext ctx, State state, float[] delta);
}
