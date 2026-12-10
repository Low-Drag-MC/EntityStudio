package com.lowdragmc.entitystudio.client.render.deform;

import java.util.ArrayList;
import java.util.List;

/**
 * Who owns which stretch of the deformation pool: pure arithmetic over one list of ranges, tested as such.
 *
 * <p>A pool rather than a buffer per subject. Unreal gives every skinned component its own allocation and never moves
 * it, but this project cares more about a crowd of a thousand identical mobs: drawing them in one call needs their
 * deformed vertices reachable from one buffer, because a vertex shader can only fetch from what is bound. A private
 * buffer per subject would be a private draw call per subject, losing crowd instancing. In one suballocated pool every
 * instance of a group deforms into the same buffer at its own offset, and the draw reads
 * {@code pool[offset + gl_VertexID]}.
 *
 * <p>Slots persist rather than being handed out afresh each frame, because the best thing the compute path does is not
 * run. A character standing still has the same bone matrices as last frame, so its deformed vertices are already in
 * the pool and the dispatch can be skipped; that is where Unreal's skin cache gets most of its win
 * ({@code GPUSkinCache.cpp} checks the bone buffer's revision number and does nothing when it matches). It only works
 * if a subject's stretch is still its stretch next frame, hence a real allocator rather than a bump pointer.
 *
 * <p>Counted in vertices, not bytes: every consumer indexes the pool by vertex, the stride is a property of the layout,
 * and offsets in vertices are what the shaders take.
 */
public final class DeformAllocator {

    /** A free stretch: {@code [start, start + size)} in vertices. */
    private record Range(int start, int size) {
        int end() {
            return start + size;
        }
    }

    private int capacity;
    private int used;
    /** Free ranges, kept sorted by start and never adjacent — {@link #free} coalesces. */
    private final List<Range> free = new ArrayList<>();

    public DeformAllocator(int capacity) {
        reset(capacity);
    }

    /** Empties the pool and sets its size. Every outstanding offset is invalid afterwards. */
    public void reset(int capacity) {
        this.capacity = Math.max(0, capacity);
        this.used = 0;
        free.clear();
        if (this.capacity > 0) {
            free.add(new Range(0, this.capacity));
        }
    }

    /**
     * Makes the pool hold {@code capacity} vertices, every outstanding stretch kept where it is: the new room is free, at
     * the end, joined to a free stretch ending there. Never shrinks.
     */
    public void extend(int capacity) {
        if (capacity <= this.capacity) {
            return;
        }
        int start = this.capacity;
        if (!free.isEmpty() && free.getLast().end() == start) {
            start = free.removeLast().start();
        }
        free.add(new Range(start, capacity - start));
        this.capacity = capacity;
    }

    /**
     * Where the last reserved stretch ends: the least the pool can hold and keep every stretch where it is. 0 when
     * nothing is reserved.
     */
    public int highWater() {
        if (!free.isEmpty() && free.getLast().end() == capacity) {
            return free.getLast().start();
        }
        return capacity;
    }

    /**
     * Makes the pool hold {@code capacity} vertices by cutting free room off its end, every outstanding stretch kept
     * where it is. Never below {@link #highWater()}, and never grows.
     */
    public void shrink(int capacity) {
        int to = Math.max(capacity, highWater());
        if (to >= this.capacity) {
            return;
        }
        Range tail = free.removeLast(); // highWater() < capacity: the pool ends in free room
        if (tail.start() < to) {
            free.add(new Range(tail.start(), to - tail.start()));
        }
        this.capacity = to;
    }

    /**
     * What the pool should be cut back to now, or -1 to leave it: the power of two at or over {@link #highWater()}
     * (at least {@code minimum}) once that is half the pool or less, and 0 once nothing is reserved.
     *
     * <p>Unreal's rule for its GPU scene, the closest thing it has to these pools: sized every frame to the power of
     * two over the allocator's high-water mark ({@code GPUScene.cpp}, {@code RoundUpToPowerOfTwo(GetMaxSize())}),
     * growing and shrinking alike, the contents copied, nothing moved. For a pool whose size is a power of two that
     * power only drops once it is half the pool or less; "half or less" says the same of a pool the budget left at
     * another size. A stretch only goes once unasked for a while, which is what keeps a subject coming and going from
     * resizing every frame.
     */
    public int shrinkTarget(int minimum) {
        if (capacity == 0) {
            return -1;
        }
        int high = highWater();
        if (high == 0) {
            return 0;
        }
        int target = Math.max(minimum, ceilPowerOfTwo(high));
        return target <= capacity / 2 ? target : -1;
    }

    /**
     * What to grow the pool to so that {@code vertices} more fit, at least {@code minimum} and at most {@code limit}; -1
     * when they fit already, or when no growth within the limit would fit them.
     *
     * <p>Sized from {@link #highWater()}, not from what is in use: room is only added at the end, so with a hole below
     * a reserved stretch a pool sized from use stayed too short, and the frame's {@link #shrinkTarget} cut it back —
     * grown and cut every frame, the subject never let in.
     */
    public int growTarget(int vertices, int minimum, int limit) {
        if (largestFree() >= vertices) {
            return -1;
        }
        int high = highWater();
        long wanted = Math.max((long) capacity * 2, (long) high + vertices);
        int target = (int) Math.min(limit, Math.max(wanted, minimum));
        return target > capacity && target - high >= vertices ? target : -1;
    }

    /** The power of two at or over {@code n}, for a positive {@code n} that has one in an int. */
    public static int ceilPowerOfTwo(int n) {
        return n <= 1 ? 1 : Integer.highestOneBit(n - 1) << 1;
    }

    /**
     * Reserves {@code vertices} contiguous vertices.
     *
     * <p>First fit rather than best fit, and the difference is small: allocations are whole meshes, so sizes repeat
     * (a second subject of a mesh asks for exactly what the first did), and first fit reuses a freed stretch at once
     * where best fit would pick over it. The free list is in order of start, so first fit is also lowest first, which
     * is what lets the pool shrink: what is reserved stays packed towards the start, and the end empties
     * ({@link #shrinkTarget}).
     *
     * @return the offset, or -1 when no single stretch is big enough. -1 is an ordinary answer, not an error: the
     *         caller draws that subject the other way
     */
    public int allocate(int vertices) {
        if (vertices <= 0) {
            return -1;
        }
        for (int i = 0; i < free.size(); i++) {
            Range range = free.get(i);
            if (range.size() < vertices) {
                continue;
            }
            if (range.size() == vertices) {
                free.remove(i);
            } else {
                free.set(i, new Range(range.start() + vertices, range.size() - vertices));
            }
            used += vertices;
            return range.start();
        }
        return -1;
    }

    /**
     * Gives a stretch back, merging it with any neighbour.
     *
     * <p>Coalescing is not an optimisation here but the difference between working and not. Subjects come and go
     * constantly, and without merging a pool that has held a hundred subjects is a hundred fragments none of which
     * fits a mesh, while reporting itself almost entirely free.
     */
    public void free(int offset, int vertices) {
        if (vertices <= 0 || offset < 0) {
            return;
        }
        used -= vertices;
        int at = 0;
        while (at < free.size() && free.get(at).start() < offset) {
            at++;
        }
        int start = offset;
        int end = offset + vertices;
        // merge with the range before, if it ends exactly where this begins
        if (at > 0 && free.get(at - 1).end() == start) {
            start = free.get(at - 1).start();
            free.remove(at - 1);
            at--;
        }
        // and with the one after
        if (at < free.size() && free.get(at).start() == end) {
            end = free.get(at).end();
            free.remove(at);
        }
        free.add(at, new Range(start, end - start));
    }

    /** Vertices the pool can hold. */
    public int capacity() {
        return capacity;
    }

    /** Vertices currently reserved. */
    public int used() {
        return used;
    }

    /**
     * The largest single allocation that would succeed right now.
     *
     * <p>What a caller should look at rather than {@link #used()}: room for a thousand vertices spread over twenty
     * gaps is room for nothing.
     */
    public int largestFree() {
        int largest = 0;
        for (Range range : free) {
            largest = Math.max(largest, range.size());
        }
        return largest;
    }

    /** How many separate free stretches there are: a fragmentation report, and a test's handle. */
    public int fragments() {
        return free.size();
    }
}
