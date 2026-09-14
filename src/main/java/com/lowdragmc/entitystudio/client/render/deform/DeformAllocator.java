package com.lowdragmc.entitystudio.client.render.deform;

import java.util.ArrayList;
import java.util.List;

/**
 * Who owns which stretch of the deformation pool — <b>pure arithmetic over one array of ranges</b>.
 *
 * <h2>Why there is a pool at all, rather than a buffer per subject</h2>
 *
 * <p>Unreal gives every skinned component its own allocation and never moves it. That works there
 * and it would work here, except for one thing this project cares about more than Unreal does: a
 * crowd of a thousand identical mobs. Drawing them in one call needs their deformed vertices to be
 * reachable from one buffer, because a vertex shader can only fetch from what is bound — so a
 * private buffer per subject is a private draw call per subject, and the crowd instancing that this
 * renderer already had would be lost the day deformation arrived.
 *
 * <p>One pool, suballocated, keeps it: every instance of a group deforms into the same buffer at its
 * own offset, and the draw reads {@code pool[offset + gl_VertexID]}.
 *
 * <h2>Why the slots persist, rather than being handed out afresh each frame</h2>
 *
 * <p>Because the best thing the compute path does is <b>not run</b>. A character standing still has
 * the same bone matrices this frame as last, so its deformed vertices are already in the pool and
 * the dispatch can be skipped entirely — which is where Unreal's skin cache gets most of its win
 * ({@code GPUSkinCache.cpp} checks the bone buffer's revision number and does nothing when it
 * matches). That only works if a subject's stretch of the pool is still <i>its</i> stretch next
 * frame, which is what makes this a real allocator rather than a bump pointer.
 *
 * <p><b>Counted in vertices, not bytes.</b> Every consumer indexes the pool by vertex, the stride is
 * a property of the layout rather than of the allocation, and offsets in vertices are what the
 * shaders take.
 *
 * <p>No GL here at all — this is a list of integer ranges, and it is tested as one.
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
     * Reserves {@code vertices} contiguous vertices.
     *
     * <p>First fit rather than best fit, and the difference is smaller than it looks: allocations
     * here are whole meshes, so the sizes repeat — a second fox asks for exactly what the first one
     * did — and first fit reuses a freed stretch immediately where best fit would pick over it.
     *
     * @return the offset, or -1 when no single stretch is big enough. ⚠️ <b>-1 is an ordinary
     *         answer, not an error</b>: the caller's response is to draw that subject the other way,
     *         which is what a fallback is for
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
     * <p>⚠️ <b>Coalescing is not an optimisation here, it is the difference between working and
     * not.</b> Subjects come and go constantly — an entity walks out of view, its slot is freed, a
     * different one walks in — and without merging, a pool that has held a hundred subjects is a
     * hundred fragments none of which fits a mesh, while reporting itself almost entirely free.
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
     * <p>What a caller should look at rather than {@link #used()}: a pool with room for a thousand
     * vertices spread over twenty gaps has room for nothing.
     */
    public int largestFree() {
        int largest = 0;
        for (Range range : free) {
            largest = Math.max(largest, range.size());
        }
        return largest;
    }

    /** How many separate free stretches there are — a fragmentation report, and a test's handle. */
    public int fragments() {
        return free.size();
    }
}
