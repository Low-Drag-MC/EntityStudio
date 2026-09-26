package com.lowdragmc.entitystudio.core.clip;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The root displacement the importer lifted out of a clip (design doc 05 §4): the root joint's
 * absolute position curve, plus its yaw curve when the clip turns. The clip's own root track keeps
 * the rest — vertical translation (a jump's height is pose, not travel) and pitch/roll — so
 * playing the clip without applying root motion leaves the character walking on the spot.
 *
 * <p>⚠️ The height is travel too when the source lifted it ({@code ImportSettings
 * .extractVerticalRootMotion}) — then the curve rises and falls and {@link #carriesVertical} says
 * so, and whoever applies it decides what a body does with the height: a movement mode, as in
 * Unreal.
 *
 * <p>Consumers pull per-frame deltas ({@link #deltaBetween} / {@link #deltaYawBetween}) rather than
 * absolute values, so playback speed and loop wraps are handled once, here. A wrapping frame
 * contributes whole-lap displacement instead of a teleport back to the start.
 *
 * <p><b>The yaw curve is null for a clip that never turns</b>, and only for that. Splitting the
 * heading out is a swing-twist decomposition about the MODEL's up axis, which is not the joint's
 * local Y — a Mixamo rig hangs its Hips under a Z-up Armature, so a naive local-Y split removes
 * whatever rest offset the rig carries and visibly breaks the pose. {@code GltfImporter.extractHeading}
 * is that decomposition; it puts the rest twist back into the pose, and answers null when the clip's
 * root holds one heading the whole way through.
 */
public final class RootMotionTrack {
    /**
     * How far the height has to move, in the model's units, before the curve counts as carrying it
     * — the same threshold the importer asks of a joint before calling it travelling.
     */
    private static final float VERTICAL_EPSILON = 1e-4f;

    private final Track position;   // TrackPath.TRANSLATION
    @Nullable
    private final Track rotation;   // TrackPath.ROTATION, yaw-only quaternions; null when the clip never turns
    private final float duration;
    private final boolean carriesVertical;
    private final float startHeight;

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
        this.carriesVertical = rises(xyz);
        this.startHeight = xyz.length >= 3 ? xyz[1] : 0f;
    }

    /** Whether the height anywhere on the curve differs from its first key's. */
    private static boolean rises(float[] xyz) {
        if (xyz.length < 6) {
            return false;
        }
        float first = xyz[1];
        for (int i = 4; i < xyz.length; i += 3) {
            if (Math.abs(xyz[i] - first) > VERTICAL_EPSILON) {
                return true;
            }
        }
        return false;
    }

    /**
     * <b>Whether this travel rises or falls</b> — true only when the source lifted the height
     * ({@code ImportSettings.extractVerticalRootMotion}) and the clip actually moves in it.
     *
     * <p>Derived from the curve, not stored: a source that lifts only the horizontal pins every key
     * at the first one's height, so the answer is exact rather than a threshold's guess, and a file
     * written before the setting existed needs nothing new to answer it.
     */
    public boolean carriesVertical() {
        return carriesVertical;
    }

    /**
     * The curve's height at its first key — where the importer pinned the pose when it lifted the
     * height, and the constant height of every key when it did not.
     */
    public float startHeight() {
        return startHeight;
    }

    public Track position() {
        return position;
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
