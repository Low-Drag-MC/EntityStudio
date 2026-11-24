package com.lowdragmc.entitystudio.core.clip;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The root displacement the importer lifted out of a clip (design doc 05 §4): the root joint's
 * absolute position curve, plus its yaw curve when the clip turns — the root bone Unreal's rigs
 * have and ours do not, made at import. The clip's own root track keeps the rest — pitch/roll, and
 * the height when the source leaves it in the pose ({@code ImportSettings.extractVerticalRootMotion}
 * off) — so playing the clip without applying root motion leaves the character walking on the spot.
 *
 * <p>With the height lifted (the default) the curve rises and falls, and whoever applies it decides
 * what a body does with the height: a movement mode, as in Unreal.
 *
 * <p>Consumers pull per-frame deltas rather than absolute values, so playback speed and loop wraps
 * are handled once, here. A wrapping frame contributes whole-lap displacement instead of a teleport
 * back to the start. Whatever moves a body pulls {@link #localDeltaBetween} with
 * {@link #deltaYawBetween} — the displacement in the root's own heading, as Unreal extracts it;
 * {@link #deltaBetween} is the same in the clip's space, for whoever draws or measures the path.
 *
 * <p>The yaw curve is null for a clip that never turns, or whose source keeps the turn in the pose
 * ({@code ImportSettings.extractRootMotionTurn} off: a hips root twisting under a fixed facing, which
 * is pose and not a turn). Splitting the heading out is a swing-twist decomposition about the model's
 * up axis, which is not the joint's local Y — a Mixamo rig hangs its Hips under a Z-up Armature, so a
 * naive local-Y split removes whatever rest offset the rig carries and visibly breaks the pose.
 * {@code GltfImporter.extractHeading} is that decomposition; it puts the rest twist back into the
 * pose, and answers null when the clip's root holds one heading the whole way through.
 */
public final class RootMotionTrack {
    private final Track position; // TrackPath.TRANSLATION

    @Nullable
    private final Track rotation; // TrackPath.ROTATION, yaw-only quaternions; null when the clip never turns

    private final float duration;
    private final float startHeight;
    private final float startYaw;

    public RootMotionTrack(Track position, float duration) {
        this(position, null, duration);
    }

    public RootMotionTrack(Track position, @Nullable Track rotation, float duration) {
        if (position.path() != TrackPath.TRANSLATION) {
            throw new IllegalArgumentException("root motion position track must be a TRANSLATION track");
        }
        if (rotation != null && rotation.path() != TrackPath.ROTATION) {
            throw new IllegalArgumentException("root motion rotation track must be a ROTATION track");
        }
        this.position = position;
        this.rotation = rotation;
        this.duration = duration;
        float[] xyz = position.copyValues();
        this.startHeight = xyz.length >= 3 ? xyz[1] : 0f;
        float[] q = rotation == null ? new float[0] : rotation.copyValues();
        this.startYaw = q.length >= 4 ? yawOf(q[0], q[1], q[2], q[3]) : 0f;
    }

    /**
     * The curve's height at its first key — where the importer pinned the pose when it lifted the
     * height, and the constant height of every key when it did not.
     */
    public float startHeight() {
        return startHeight;
    }

    /**
     * How far the curve has risen since its first key at clip time {@code t} — the height a pose that
     * shows the root as authored has to have put back ({@link ClipBinding#addRootRise}); zero all the
     * way for a source that leaves the height in the pose.
     */
    public float riseAt(float t) {
        float[] out = new float[4];
        position.sample(t, -1, out);
        return out[1] - startHeight;
    }

    /**
     * How far the heading has turned since its first key at clip time {@code t}, in radians — the
     * turn a pose that shows the root as authored has to have put back
     * ({@link ClipBinding#addRootTurn}): the importer leaves the first key's heading in the pose and
     * lifts the rest. Zero for a clip that never turns.
     */
    public float turnAt(float t) {
        return rotation == null ? 0f : wrapAngle(sampleYaw(t) - startYaw);
    }

    public Track position() {
        return position;
    }

    /** The length of the clip it was lifted from: where a looping clip's motion wraps. */
    public float duration() {
        return duration;
    }

    @Nullable
    public Track rotation() {
        return rotation;
    }

    /** The joint this motion was lifted from — resolved against the target skeleton at bind time. */
    public String jointName() {
        return position.jointName();
    }

    /** Absolute root position at normalized clip time {@code t} (caller normalizes). */
    public Vector3f samplePosition(float t, Vector3f dest) {
        float[] out = new float[4];
        position.sample(t, -1, out);
        return dest.set(out[0], out[1], out[2]);
    }

    /** Absolute root yaw (radians) at normalized clip time {@code t}; 0 when the clip never turns. */
    public float sampleYaw(float t) {
        if (rotation == null) {
            return 0f;
        }
        float[] out = new float[4];
        rotation.sample(t, -1, out);
        return yawOf(out[0], out[1], out[2], out[3]);
    }

    /**
     * Root displacement over {@code (prevTime, curTime]} of raw playback time.
     * Loop wraps contribute whole-lap displacement (end minus start), so a wrapping frame
     * produces a continuous delta with no teleport spike.
     */
    public Vector3f deltaBetween(float prevTime, float curTime, boolean looping, Vector3f dest) {
        Vector3f prev = new Vector3f();
        Vector3f cur = new Vector3f();
        if (!looping) {
            samplePosition(clamp(prevTime), prev);
            samplePosition(clamp(curTime), cur);
            return dest.set(cur).sub(prev);
        }
        samplePosition(Clip.wrap(prevTime, duration), prev);
        samplePosition(Clip.wrap(curTime, duration), cur);
        long laps = laps(prevTime, curTime);
        dest.set(cur).sub(prev);
        if (laps != 0) {
            Vector3f start = samplePosition(0, new Vector3f());
            Vector3f end = samplePosition(duration, new Vector3f());
            dest.add((end.x - start.x) * laps, (end.y - start.y) * laps, (end.z - start.z) * laps);
        }
        return dest;
    }

    /**
     * Root displacement over {@code (prevTime, curTime]}, in the root's own heading at
     * {@code prevTime} — Unreal's {@code UAnimSequence::ExtractRootMotionFromRange}, which answers the
     * end relative to the start ({@code EndTransform.GetRelativeTransform(StartTransform)}). What a
     * body that turns with the clip has to move by: applied in its facing and followed by
     * {@link #deltaYawBetween}, step after step, it retraces the root's own path.
     *
     * <p>{@link #deltaBetween} is the same displacement in the clip's space, and applied in a facing
     * the clip has been turning it is turned a second time by every degree turned so far — a lunge
     * through a spin comes out an arc, and one through a whole turn goes nowhere. Identical to it for
     * a clip that never turns. The heading is measured from the first key, which the importer left in
     * the pose ({@link #turnAt}).
     */
    public Vector3f localDeltaBetween(float prevTime, float curTime, boolean looping, Vector3f dest) {
        if (rotation == null) {
            return deltaBetween(prevTime, curTime, looping, dest);
        }
        if (!looping) {
            return leg(clamp(prevTime), clamp(curTime), dest);
        }
        float from = Clip.wrap(prevTime, duration);
        float to = Clip.wrap(curTime, duration);
        long laps = laps(prevTime, curTime);
        if (laps == 0) {
            return leg(from, to, dest);
        }
        // across the seam leg by leg, each in the heading it starts at, turned into the one this step
        // started at by what the legs before it turned — Unreal's Accumulate over extraction steps
        float lapEnd = laps > 0 ? duration : 0f;
        float lapStart = laps > 0 ? 0f : duration;
        Vector3f total = leg(from, lapEnd, new Vector3f());
        float turned = wrapAngle(sampleYaw(lapEnd) - sampleYaw(from));
        Vector3f piece = new Vector3f();
        for (long lap = 1; lap < Math.abs(laps); lap++) {
            total.add(leg(lapStart, lapEnd, piece).rotateY(turned));
            turned += wrapAngle(sampleYaw(lapEnd) - sampleYaw(lapStart));
        }
        total.add(leg(lapStart, to, piece).rotateY(turned));
        return dest.set(total);
    }

    /** One stretch of the curve within a lap, in the heading the root has at its start. */
    private Vector3f leg(float from, float to, Vector3f dest) {
        Vector3f start = samplePosition(from, new Vector3f());
        return samplePosition(to, dest).sub(start).rotateY(-turnAt(from));
    }

    /**
     * Yaw turned over {@code (prevTime, curTime]} in radians, with the same loop-wrap handling.
     *
     * <p>Sampled yaw comes out of {@code atan2} in {@code (-π, π]}, so a turn crossing the seam
     * would read as a ~2π jump. Every difference here is taken as the shortest arc instead, which
     * is exact for any turn under half a revolution — well beyond what one frame (or one lap of a
     * loopable clip) can sanely contain.
     */
    public float deltaYawBetween(float prevTime, float curTime, boolean looping) {
        if (rotation == null) {
            return 0f;
        }
        if (!looping) {
            return wrapAngle(sampleYaw(clamp(curTime)) - sampleYaw(clamp(prevTime)));
        }
        float delta = wrapAngle(sampleYaw(Clip.wrap(curTime, duration)) - sampleYaw(Clip.wrap(prevTime, duration)));
        long laps = laps(prevTime, curTime);
        if (laps != 0) {
            delta += wrapAngle(sampleYaw(duration) - sampleYaw(0)) * laps;
        }
        return delta;
    }

    /** Folds an angle difference into (-π, π]. */
    public static float wrapAngle(float radians) {
        float twoPi = (float) (Math.PI * 2);
        float a = radians % twoPi;
        if (a > Math.PI) a -= twoPi;
        if (a <= -Math.PI) a += twoPi;
        return a;
    }

    /** Whole laps crossed between two raw times (0 when they land in the same lap). */
    private long laps(float prevTime, float curTime) {
        return (long) Math.floor(curTime / (double) duration) - (long) Math.floor(prevTime / (double) duration);
    }

    private float clamp(float t) {
        return Math.min(Math.max(t, 0f), duration);
    }

    /** Yaw (rotation about +Y) of a quaternion, in radians. */
    public static float yawOf(float x, float y, float z, float w) {
        // standard Y-axis extraction: atan2 of the rotated +Z axis onto the XZ plane
        return (float) Math.atan2(2f * (w * y + x * z), 1f - 2f * (y * y + x * x));
    }
}
