package com.lowdragmc.entitystudio.core.warp;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Everything a modifier is handed for one tick — Unreal's {@code FMotionWarpingUpdateContext}
 * ({@code RootMotionModifier.h:24-46}) plus what its adapter answers
 * ({@code UMotionWarpingBaseAdapter}: the body's transform, {@code MotionWarpingAdapter.h:16-54}),
 * in one mutable object the move owns and refills.
 *
 * <p>Mutable and reused for the reason {@code MoveEnv} is: one per move per tick would be garbage
 * on every moving body. The move sets the tick half ({@link #from} to {@link #targets}) before
 * calling {@link MotionWarping#process}; that sets the window half ({@link #window}) before each
 * modifier; the modifiers write the output ({@link #yawDeltaDeg}).
 */
public final class WarpContext {

    // ---- the tick: the animation ----

    /** Track seconds this tick starts at — Unreal's {@code PreviousPosition}. */
    public float from;
    /** Track seconds this tick ends at — {@code CurrentPosition}. Past {@link #from} when playing forward. */
    public float to;
    /** Seconds of simulation this tick covers. */
    public float dt;
    /** The montage's play rate; the window's remaining time is measured against it. */
    public float playRate = 1f;
    /** The asset's length, for {@code bSubtractRemainingRootMotion}. */
    public float montageLength;
    /** The travel between two track positions — see {@link RootMotionExtractor}. */
    public RootMotionExtractor extractor;
    /** The root and bones inside the animation, for a warp point; {@link WarpPointResolver#NONE} when unknown. */
    public WarpPointResolver warpPoints = WarpPointResolver.NONE;
    /** A script to rewrite root motion, for {@link ScriptRootMotionModifier}; null where no script runs. */
    @Nullable
    public RootMotionProcessor scriptProcessor;

    // ---- the tick: the body ----

    /** Where the body's feet are at the start of the tick, world blocks — a double, see {@link WarpTarget}. */
    public final Vector3d body = new Vector3d();
    /** Which way the body faces, body yaw degrees. */
    public float bodyYaw;
    /** Model units to blocks — {@code PrefabInstance.hostScale()}. */
    public float modelScale = 1f;
    /** The body's warp targets, resolved to world transforms. */
    public WarpTargetSet targets = new WarpTargetSet();

    // ---- the window: set by MotionWarping before each modifier ----

    /** The window the modifier being run belongs to. */
    public WarpWindow window;

    // ---- the output ----

    /**
     * The turn this tick, body yaw degrees. Arrives as the animation's own (the extracted
     * {@code dyaw} converted by {@link WarpMath#modelYawToBodyDeg}); a rotation warp rewrites it.
     */
    public float yawDeltaDeg;

    // ---- scratch ----

    final float[] scratch = new float[4];
    final float[] scratch2 = new float[4];
    final float[] scratch3 = new float[4];
    final Vector3f v1 = new Vector3f();
    final Vector3f v2 = new Vector3f();
    final Vector3f v3 = new Vector3f();

    /** Zeroes {@code out} and fills it with the travel over {@code (from, to]}. */
    public void extract(float from, float to, float[] out) {
        out[0] = out[1] = out[2] = out[3] = 0f;
        if (extractor != null) {
            extractor.accumulate(from, to, out);
        }
    }

    /** Time left in the window at this tick's start, in track seconds. */
    public float windowRemaining() {
        return window == null ? 0f : Math.max(0f, window.end() - from);
    }

    /** {@code (x, y, z) − body}, as the float it is once the doubles have been subtracted. */
    public Vector3f fromBody(double x, double y, double z, Vector3f dest) {
        return dest.set((float) (x - body.x), (float) (y - body.y), (float) (z - body.z));
    }
}
