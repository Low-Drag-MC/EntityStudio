package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.material.MaterialParam;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;

/**
 * A renderer's custom primitive data as it runs (design doc 77 §9): up to {@link MaterialParam#CUSTOM_PRIMITIVE_DATA_FLOATS}
 * floats a shader graph's parameters may read as the object's own, so objects drawn with one material differ in them
 * and still go out in one batch. Unreal's {@code UPrimitiveComponent::CustomPrimitiveDataInternal}; the defaults it is
 * reset to are the renderer's, saved with it.
 *
 * <p>A float set in one client tick and the tick before it too is drawn moving between the two, as a material parameter
 * set on the renderer is ({@code MeshRendererBase#withParameterValues}), by the same rule and under the same switch.
 * Unreal has no such step: its tick is the frame.
 *
 * <p>Neither saved nor sent: Unreal's is {@code Transient} and set where it is drawn.
 */
final class CustomPrimitiveData {

    private static final int MAX = MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS;

    private static final float[] NONE = new float[0];

    /** As many as were ever set or reset to, never more than {@link #MAX}; 0 past them. */
    private float[] values = NONE;

    /** Per float: what the tick before its last set left it at, what the frames after that set move it from. */
    private float[] from = NONE;

    /** Per float: the client tick it was last set in, or {@link FrameTime#NO_TICK}. */
    private long[] setIn = new long[0];

    /** The floats set in the tick before their last set too, one bit each: what lets them move. */
    private long continued;

    /** The floats whose last set moves them, one bit each. */
    private long moving;

    /** The last client tick a float started moving in; nothing moves in the frames of any other. */
    private long movingTick = FrameTime.NO_TICK;

    /** {@link #values} with the moving ones drawn where the frame is, for {@link #drawnTick} and {@link #drawnAlong}. */
    private float[] drawn = NONE;

    private long drawnTick = FrameTime.NO_TICK;
    private int drawnAlong;

    /**
     * Sets floats from {@code index} on; those past the last are dropped, as Unreal drops them.
     *
     * @param smooth whether one set in consecutive ticks moves between them ({@code MeshRendererBase#smoothsParameters})
     * @return whether any changed
     */
    boolean set(int index, float[] given, boolean smooth) {
        if (index < 0 || index >= MAX || given.length == 0) {
            return false;
        }
        int count = Math.min(given.length, MAX - index);
        grow(index + count);
        long tick = smooth ? FrameTime.tickInProgress() : FrameTime.NO_TICK;
        boolean changed = false;
        for (int i = 0; i < count; i++) {
            changed |= put(index + i, given[i], tick);
        }
        drawnTick = FrameTime.NO_TICK;
        return changed;
    }

    /** One float, as {@link #set(int, float[], boolean)} sets each: for a caller setting them every frame. */
    boolean set(int index, float value, boolean smooth) {
        if (index < 0 || index >= MAX) {
            return false;
        }
        grow(index + 1);
        boolean changed = put(index, value, smooth ? FrameTime.tickInProgress() : FrameTime.NO_TICK);
        drawnTick = FrameTime.NO_TICK;
        return changed;
    }

    private boolean put(int at, float value, long tick) {
        if (tick == FrameTime.NO_TICK) {
            continued &= ~bit(at);
        } else if (setIn[at] == tick - 1) {
            continued |= bit(at);
            from[at] = values[at];
        } else if (setIn[at] != tick) {
            continued &= ~bit(at);
        }
        // set again in the same tick, it still moves from where the tick before left it
        boolean changed = values[at] != value;
        values[at] = value;
        setIn[at] = tick;
        if ((continued & bit(at)) != 0 && from[at] != values[at]) {
            moving |= bit(at);
            movingTick = tick;
        } else {
            moving &= ~bit(at);
        }
        return changed;
    }

    /** Every float back to {@code defaults}, drawn there from the next frame on: Unreal's {@code ResetCustomPrimitiveData}. */
    void reset(float[] defaults) {
        values = defaults.length == 0 ? NONE : Arrays.copyOf(defaults, Math.min(defaults.length, MAX));
        from = values.clone();
        setIn = new long[values.length];
        Arrays.fill(setIn, FrameTime.NO_TICK);
        continued = 0L;
        moving = 0L;
        movingTick = FrameTime.NO_TICK;
        drawnTick = FrameTime.NO_TICK;
    }

    /** A copy of the floats as last set. */
    float[] values() {
        return values.clone();
    }

    /**
     * What a draw this frame reads: the floats as set, a moving one where the frame is between its two ticks. Null when
     * there are none, which every program reads as 0. Not to be kept past the frame, nor written.
     */
    @Nullable
    float[] forDraw(boolean smooth) {
        if (values.length == 0) {
            return null;
        }
        long tick = FrameTime.ticks();
        if (moving == 0L || !smooth || movingTick != tick) {
            return values;
        }
        float along = FrameTime.partialTicks();
        if (!(along < 1f)) {
            return values;
        }
        int alongBits = Float.floatToIntBits(along);
        if (drawnTick == tick && drawnAlong == alongBits && drawn.length == values.length) {
            return drawn;
        }
        if (drawn.length != values.length) {
            drawn = new float[values.length];
        }
        for (int i = 0; i < values.length; i++) {
            drawn[i] = (moving & bit(i)) != 0 && setIn[i] == tick ? from[i] + (values[i] - from[i]) * along : values[i];
        }
        drawnTick = tick;
        drawnAlong = alongBits;
        return drawn;
    }

    private void grow(int floats) {
        if (values.length >= floats) {
            return;
        }
        int was = values.length;
        values = Arrays.copyOf(values, floats);
        from = Arrays.copyOf(from, floats);
        setIn = Arrays.copyOf(setIn, floats);
        Arrays.fill(setIn, was, floats, FrameTime.NO_TICK);
    }

    private static long bit(int index) {
        return 1L << index;
    }

    /**
     * {@code defaults} with floats set from {@code index} on, grown to hold them and no further than {@link #MAX}:
     * what setting a default does to the renderer's saved list. The same array when nothing changed.
     */
    static float[] withDefaults(float[] defaults, int index, float[] given) {
        if (index < 0 || index >= MAX || given.length == 0) {
            return defaults;
        }
        int count = Math.min(given.length, MAX - index);
        float[] next = Arrays.copyOf(defaults, Math.max(defaults.length, index + count));
        System.arraycopy(given, 0, next, index, count);
        return Arrays.equals(next, defaults) ? defaults : next;
    }
}
