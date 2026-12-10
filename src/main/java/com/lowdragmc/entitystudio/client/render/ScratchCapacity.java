package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.render.deform.DeformAllocator;

/**
 * How large to keep a buffer that is filled afresh every frame (instance data, a dispatch's tables): grown at once to
 * the power of two over what a frame asks, cut back to what the frames since have asked once the larger size has gone
 * unneeded for {@link #KEEP_FRAMES}, and let go once nothing has been asked for that long.
 *
 * <p>Unreal's rule for its per-frame buffers ({@code FRDGBufferPool}): sizes rounded up to a power of two
 * ({@code GetAlignedBufferDesc}), and a size not asked for in 30 frames released ({@code TickPoolElements}). Unreal pools
 * buffers by size and lets a size go; each of these is one buffer, so letting its size go is making it smaller.
 *
 * <p>Only the arithmetic. The owner reallocates when it is told to, and when it has no buffer yet.
 */
public final class ScratchCapacity {

    /** Unreal's {@code kFramesUntilRelease}. */
    public static final int KEEP_FRAMES = 30;

    private final int minimum;
    private int capacity;
    /** The largest size asked for since the whole capacity was last needed. */
    private int askedSince;

    private int framesUnneeded;

    /** @param minimum the least it is sized to while anything is asked for, a power of two */
    public ScratchCapacity(int minimum) {
        this.minimum = minimum;
    }

    /**
     * Makes {@link #capacity()} hold {@code count}.
     *
     * @return true when it grew: the owner reallocates before writing, keeping what it already wrote this frame
     */
    public boolean request(int count) {
        if (count <= 0) {
            return false;
        }
        int size = Math.max(minimum, DeformAllocator.ceilPowerOfTwo(count));
        if (size < capacity) {
            askedSince = Math.max(askedSince, size);
            return false;
        }
        boolean grew = size > capacity;
        capacity = size;
        askedSince = 0;
        framesUnneeded = 0;
        return grew;
    }

    /**
     * Once a frame, after its requests.
     *
     * @return true when the capacity was cut back (to 0 when nothing was asked for): the owner lets its buffer go, to
     *         make it again at the new {@link #capacity()} when next asked
     */
    public boolean endFrame() {
        if (capacity == 0 || ++framesUnneeded <= KEEP_FRAMES) {
            return false;
        }
        capacity = askedSince;
        askedSince = 0;
        framesUnneeded = 0;
        return true;
    }

    /** What the buffer should hold, in the owner's units. */
    public int capacity() {
        return capacity;
    }

    /** Forgets everything, as the owner's buffer is let go with it. */
    public void reset() {
        capacity = 0;
        askedSince = 0;
        framesUnneeded = 0;
    }
}
