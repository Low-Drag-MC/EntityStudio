package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;

/**
 * <b>Where a body is going to be</b>, as a handful of samples along the path it is about to take.
 *
 * <p>Unreal's Mover answers the same question with {@code GetPredictedTrajectory}, and for the same
 * consumers: an animation system that wants to start a turn or a stop <i>before</i> it happens
 * (motion matching, distance matching), an AI deciding whether it is about to walk off a cliff, a
 * camera leading the body, a debug line.
 *
 * <h2>⚠️ Offsets, not positions</h2>
 *
 * <p>Every sample is <b>relative to where the body is now</b>, because {@code core} has no idea
 * where that is: {@link MoveState} carries a velocity and a facing and no position at all, which is
 * the same reason a plane constraint needed half of itself in the runtime layer. It is also the
 * form a consumer wants — a trajectory is drawn and reasoned about in the body's own frame — and it
 * is the form that keeps the numbers small enough for a float to hold anywhere in the world.
 *
 * <h2>Reused, never allocated per call</h2>
 *
 * <p>A trajectory is asked for every frame by anything that draws one, so this is a fixed set of
 * buffers a caller keeps and refills, in the same way {@code MoveSolver.Scratch} is.
 */
public final class MoveTrajectory {

    /** More than this is somebody asking for a simulation, not a prediction. */
    public static final int MAX_SAMPLES = 64;

    private final Vector3f[] offsets;
    private final Vector3f[] velocities;
    private final float[] times;
    private final float[] yaws;
    private final String[] modes;
    private int count;

    public MoveTrajectory(int capacity) {
        int size = Math.max(1, Math.min(capacity, MAX_SAMPLES));
        offsets = new Vector3f[size];
        velocities = new Vector3f[size];
        times = new float[size];
        yaws = new float[size];
        modes = new String[size];
        for (int i = 0; i < size; i++) {
            offsets[i] = new Vector3f();
            velocities[i] = new Vector3f();
            modes[i] = MovementModes.NONE;
        }
    }

    public int capacity() {
        return offsets.length;
    }

    /** How many samples the last prediction filled. */
    public int count() {
        return count;
    }

    void reset() {
        count = 0;
    }

    /** @return whether there was room; a full trajectory simply stops taking samples */
    boolean add(float time, Vector3f offset, Vector3f velocity, float yaw, String modeId) {
        if (count >= offsets.length) {
            return false;
        }
        times[count] = time;
        offsets[count].set(offset);
        velocities[count].set(velocity);
        yaws[count] = yaw;
        modes[count] = modeId;
        count++;
        return true;
    }

    /** Seconds from now that sample {@code i} describes. */
    public float timeAt(int i) {
        return times[i];
    }

    /** Where the body will be, <b>relative to where it is now</b>. Do not keep the vector. */
    public Vector3f offsetAt(int i) {
        return offsets[i];
    }

    public Vector3f velocityAt(int i) {
        return velocities[i];
    }

    public float yawAt(int i) {
        return yaws[i];
    }

    /** The movement mode the body will be in — "it will be falling by then" is the useful half. */
    public String modeAt(int i) {
        return modes[i];
    }

    /**
     * The offset {@code seconds} from now, interpolated between the two samples either side, into
     * {@code out}.
     *
     * <p>⚠️ Clamped at both ends rather than extrapolated. Past the last sample the honest answer is
     * "I did not predict that far", and a caller that asked for a tenth of a second and read a
     * second would get a confidently wrong number instead of the nearest one it paid for.
     */
    public Vector3f offsetAt(float seconds, Vector3f out) {
        if (count == 0) {
            return out.set(0f);
        }
        if (seconds <= times[0]) {
            return out.set(offsets[0]);
        }
        for (int i = 1; i < count; i++) {
            if (seconds <= times[i]) {
                float span = times[i] - times[i - 1];
                float t = span <= 1e-6f ? 1f : (seconds - times[i - 1]) / span;
                return offsets[i - 1].lerp(offsets[i], t, out);
            }
        }
        return out.set(offsets[count - 1]);
    }
}
