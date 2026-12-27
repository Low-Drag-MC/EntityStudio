package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import com.lowdragmc.lowdraglib2.client.shader.management.ShaderSSBO;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL42;

/**
 * Where deformed vertices live: one buffer, shared, suballocated per subject.
 *
 * <p>The buffer is a geometry stream like the one a mesh uploads (same sixteen bytes a vertex, same meaning), so a
 * draw that reads it is the rigid draw with a different buffer bound.
 *
 * <p>There is a budget, where Unreal no longer has one: it removed its skin cache memory limit in 5.7, so five hundred
 * characters allocate for five hundred, with no eviction and no fallback. Defensible for a game whose cast is known at
 * build time, not for a Minecraft world that can put any number of custom mobs on screen. So a subject that does not
 * fit is turned away and skins in the vertex shader instead. Which path a subject took therefore partly depends on
 * how much room there was, which no screenshot shows; it is counted ({@code RenderPaths}).
 *
 * <p>Slots persist across frames ({@link DeformAllocator}): a subject whose bones have not moved keeps its vertices and
 * skips its dispatch, the only case where caching wins outright, and one the benchmark never exercised (doc 35 §6.5).
 */
public final class DeformPool implements AutoCloseable {

    /**
     * How much VRAM deformed geometry may hold before it starts turning subjects away ({@code ESClientConfig},
     * default 64 MiB).
     *
     * <p>64 MiB is four million vertices: about two hundred characters of twenty thousand vertices, or two thousand
     * small mobs. For scale, Unreal's own visualisation calls a single mesh over 10 MB red.
     *
     * <p>A ceiling, not a size: the pool grows to what its subjects need, up to this, and gives back what they stop
     * needing ({@link #endFrame}). Read per call because it is a setting; lowering it stops the pool growing past the
     * new figure, but what is held over it is only given back as its subjects leave.
     */
    public static int budgetBytes() {
        return ESClientConfig.deformPoolBudgetBytes();
    }

    /** Frames a slot survives without being asked for, before its space goes back. */
    private static final int KEEP_FRAMES = 60;

    /** The least the pool is while it holds anything: a megabyte. */
    private static final int MINIMUM_VERTICES = 64 * 1024;

    /** One subject's stretch of the pool. */
    public static final class Slot {
        private final int offset;
        private final int vertices;
        private long usedInFrame;
        /**
         * What the contents were deformed from. A subject whose pose has not moved since this was written needs no
         * dispatch: the vertices are already right.
         */
        private long contentVersion = Long.MIN_VALUE;

        /** The mesh they are of: another of the owner's may have as many vertices. */
        @Nullable
        private MeshRenderData content;

        private Slot(int offset, int vertices) {
            this.offset = offset;
            this.vertices = vertices;
        }

        /** Where this subject's vertices start, counted in vertices. */
        public int offset() {
            return offset;
        }

        public int vertices() {
            return vertices;
        }

        /** Whether the contents already are that mesh at that version, so the dispatch can be skipped. */
        public boolean isCurrent(MeshRenderData mesh, long version) {
            return content == mesh && contentVersion == version;
        }

        public void markWritten(MeshRenderData mesh, long version) {
            content = mesh;
            contentVersion = version;
        }
    }

    @Nullable
    private ShaderSSBO geometry;

    private DeformAllocator allocator = new DeformAllocator(0);
    private final Map<Object, Slot> slots = new HashMap<>();
    private long frame;
    private boolean warnedFull;

    /**
     * The stretch reserved for this owner, reserving one on first ask.
     *
     * @param owner identifies the subject; held by identity, so it must be the same object each frame for the slot
     *              to be found again
     * @return null when there is no room: an ordinary answer meaning "draw it the other way"
     */
    @Nullable
    public Slot acquire(Object owner, int vertices) {
        RenderSystem.assertOnRenderThread();
        if (!GlCaps.canDeformOnGpu() || vertices <= 0) {
            return null;
        }
        Slot existing = slots.get(owner);
        if (existing != null && existing.vertices == vertices) {
            existing.usedInFrame = frame;
            return existing;
        }
        if (existing != null) {
            // the subject changed mesh: its old stretch is the wrong size and is nobody's now
            allocator.free(existing.offset, existing.vertices);
            slots.remove(owner);
        }
        ensureCapacity(vertices);
        int offset = allocator.allocate(vertices);
        if (offset < 0) {
            if (!warnedFull) {
                warnedFull = true;
                EntityStudio.LOGGER.info(
                        "[studio] the deformation pool is full ({} of {} vertices "
                                + "used, largest free {}) — further subjects deform in the vertex "
                                + "shader instead",
                        allocator.used(),
                        allocator.capacity(),
                        allocator.largestFree());
            }
            return null;
        }
        Slot slot = new Slot(offset, vertices);
        slot.usedInFrame = frame;
        slots.put(owner, slot);
        return slot;
    }

    /**
     * Grows the buffer to fit at least {@code vertices} more, up to the budget.
     *
     * <p>Every slot is kept where it is and its vertices copied across. Growing happens while a frame is being asked
     * for: subjects already queued dispatch at their offsets after this, and subjects skipped because their vertices
     * were already there draw from those offsets — into, and out of, whatever buffer the pool has at the flush.
     * Reallocated from zero instead, the queued ones would write over each other and the skipped ones keep garbage for
     * good, as nothing makes them dispatch again.
     */
    private void ensureCapacity(int vertices) {
        // -1 at the budget too: whoever does not fit is turned away
        int capacity = allocator.growTarget(vertices, MINIMUM_VERTICES, budgetBytes() / MeshStreams.GEOMETRY_STRIDE);
        if (capacity < 0) {
            return;
        }
        resize(capacity, allocator.highWater());
        allocator.extend(capacity);
        warnedFull = false;
        EntityStudio.LOGGER.info(
                "[studio] deformation pool grown to {} vertices ({} KB)",
                capacity,
                (long) capacity * MeshStreams.GEOMETRY_STRIDE / 1024);
    }

    /**
     * Moves the pool to a buffer of {@code capacity} vertices, the first {@code keep} copied across; to none at 0.
     *
     * <p>A dispatch earlier in the frame (a preview's own flush, the frame's skinning) wrote the old buffer through a
     * storage binding, which a copy only sees after a barrier.
     */
    private void resize(int capacity, int keep) {
        ShaderSSBO resized = null;
        if (capacity > 0) {
            resized = new ShaderSSBO();
            resized.createBufferData((long) capacity * MeshStreams.GEOMETRY_STRIDE, GL15.GL_DYNAMIC_COPY);
        }
        if (geometry != null) {
            if (resized != null && keep > 0) {
                GL42.glMemoryBarrier(GL42.GL_BUFFER_UPDATE_BARRIER_BIT);
                GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, geometry.id);
                GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, resized.id);
                GL31.glCopyBufferSubData(
                        GL31.GL_COPY_READ_BUFFER,
                        GL31.GL_COPY_WRITE_BUFFER,
                        0,
                        0,
                        (long) keep * MeshStreams.GEOMETRY_STRIDE);
                GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, 0);
                GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, 0);
            }
            geometry.close();
        }
        geometry = resized;
    }

    /**
     * Gives back the end of the pool once what is held has drawn away from it ({@link DeformAllocator#shrinkTarget}),
     * and the whole of it once nothing is held. Every slot stays where it is, its vertices copied, so a subject that
     * skips its dispatch next frame still finds them.
     *
     * <p>After the level's flush: a draw later in the frame (a late pass, the hands, an editor's viewport) fetches the
     * buffer when it draws ({@link #bufferId}), as it does after a growth.
     */
    private void trim() {
        int target = allocator.shrinkTarget(MINIMUM_VERTICES);
        if (target < 0) {
            return;
        }
        int was = allocator.capacity();
        resize(target, allocator.highWater());
        if (target == 0) {
            allocator.reset(0);
        } else {
            allocator.shrink(target);
        }
        EntityStudio.LOGGER.debug("[studio] deformation pool shrunk from {} to {} vertices", was, target);
    }

    /** The stretch held for this owner, without asking for one or keeping it alive; null when it holds none. */
    @Nullable
    public Slot slotOf(Object owner) {
        return slots.get(owner);
    }

    /** The buffer holding every deformed vertex, or null before anything asked for room. */
    @Nullable
    public ShaderSSBO buffer() {
        return geometry;
    }

    /**
     * The GL name of that buffer: what a draw binds as its geometry stream.
     *
     * <p>A buffer object is untyped, so the storage a compute pass wrote through a storage binding is read through a
     * vertex array binding without a copy. It is also what a VFX system would attach to.
     */
    public int bufferId() {
        return geometry == null ? 0 : geometry.id;
    }

    /** Vertices the pool can hold, and how many are spoken for. */
    public int capacity() {
        return allocator.capacity();
    }

    public int used() {
        return allocator.used();
    }

    /** How many subjects hold a slot right now. */
    public int slotCount() {
        return slots.size();
    }

    public long bytes() {
        return (long) allocator.capacity() * MeshStreams.GEOMETRY_STRIDE;
    }

    /**
     * Reads deformed vertices back, four floats a vertex.
     *
     * <p>A stall, and only a test should want one: it waits for the GPU to finish, which the pipeline is arranged to
     * avoid. It lets a scenario compare the compute shader's output against {@link DeformReference}.
     */
    public float[] readBack(Slot slot) {
        if (geometry == null) {
            return new float[0];
        }
        float[] out = new float[slot.vertices * 4];
        ComputeProgram.barrierBeforeDrawing();
        geometry.getSubData((long) slot.offset * MeshStreams.GEOMETRY_STRIDE, out);
        return out;
    }

    /** Ends the frame: anything not asked for in a while gives its space back, and the pool what it no longer needs. */
    public void endFrame() {
        frame++;
        Iterator<Map.Entry<Object, Slot>> it = slots.entrySet().iterator();
        while (it.hasNext()) {
            Slot slot = it.next().getValue();
            if (frame - slot.usedInFrame <= KEEP_FRAMES) {
                continue;
            }
            allocator.free(slot.offset, slot.vertices);
            it.remove();
        }
        trim();
    }

    /** The current frame number: what a caller stamps a slot with. */
    public long frame() {
        return frame;
    }

    @Override
    public void close() {
        if (geometry != null) {
            geometry.close();
            geometry = null;
        }
        allocator.reset(0);
        slots.clear();
        warnedFull = false;
    }
}
