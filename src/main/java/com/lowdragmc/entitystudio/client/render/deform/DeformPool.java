package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import com.lowdragmc.lowdraglib2.client.shader.management.ShaderSSBO;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL15;

/**
 * Where deformed vertices live: <b>one buffer, shared, suballocated per subject</b>.
 *
 * <p>The buffer is a geometry stream like the one a mesh uploads — same sixteen bytes a vertex, same
 * meaning — so a draw that reads it is the rigid draw with a different buffer bound.
 *
 * <h2>There is a budget, and Unreal no longer has one</h2>
 *
 * <p>Unreal removed its skin cache memory limit in 5.7: five hundred characters allocate for five
 * hundred characters, with no eviction and no fallback. Defensible for a game whose cast is known at
 * build time, and not here — a Minecraft world can put an arbitrary number of custom mobs on screen
 * and nobody sized the VRAM for it. So a subject that does not fit is <b>turned away rather than
 * accommodated</b> and skins in the vertex shader instead.
 *
 * <p>⚠️ Which means "which path a subject took" partly depends on how much room there was, and no
 * screenshot can show that. It is counted ({@code RenderPaths}) for exactly that reason.
 *
 * <h2>Slots persist across frames</h2>
 *
 * <p>Deliberately — see {@link DeformAllocator}. A subject whose bones have not moved keeps its
 * vertices and skips its dispatch entirely, which is the <b>only</b> case the benchmark found where
 * caching wins outright (doc 35 §6.5).
 */
public final class DeformPool implements AutoCloseable {

    /**
     * How much VRAM deformed geometry may hold, before it starts turning subjects away —
     * {@code ESClientConfig}, default 64 MiB.
     *
     * <p>64 MiB is four million vertices: about two hundred twenty-thousand-vertex characters, or
     * two thousand foxes. For scale, Unreal's own visualisation calls a <i>single</i> mesh over
     * 10 MB red.
     *
     * <p>⚠️ Read per call rather than cached, because it is a setting now. Lowering it does not
     * shrink a pool that has already grown — {@link #ensureCapacity} only ever grows — so a change
     * lands when the pool is next released, which is world unload or re-import.
     */
    public static int budgetBytes() {
        return ESClientConfig.deformPoolBudgetBytes();
    }

    /** Frames a slot survives without being asked for, before its space goes back. */
    private static final int KEEP_FRAMES = 60;

    /** One subject's stretch of the pool. */
    public static final class Slot {
        private final int offset;
        private final int vertices;
        private long usedInFrame;
        /**
         * What the contents were deformed from. A subject whose pose has not moved since this was
         * written needs no dispatch at all — the vertices are already right.
         */
        private long contentVersion = Long.MIN_VALUE;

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

        /** Whether the contents already reflect that version, so the dispatch can be skipped. */
        public boolean isCurrent(long version) {
            return contentVersion == version;
        }

        public void markWritten(long version) {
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
     * @param owner    identifies the subject; held by identity, so it must be the same object each
     *                 frame for the slot to be found again
     * @return null when there is no room, which is an ordinary answer and means "draw it the other
     *         way"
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
            // the subject changed mesh — its old stretch is the wrong size and is nobody's now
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
     * <p>⚠️ <b>Growing throws away every slot, and that is free.</b> The contents are regenerated by
     * the next dispatch — that is what a deformation is — so there is nothing to copy. What it costs
     * is one frame in which every subject re-dispatches, which is the cost of an ordinary frame.
     */
    private void ensureCapacity(int vertices) {
        if (allocator.largestFree() >= vertices) {
            return;
        }
        int budgetVertices = budgetBytes() / MeshStreams.GEOMETRY_STRIDE;
        if (allocator.capacity() >= budgetVertices) {
            return; // at the budget: whoever does not fit is turned away
        }
        int wanted = Math.max(allocator.capacity() * 2, allocator.used() + vertices);
        int capacity = Math.min(budgetVertices, Math.max(wanted, 64 * 1024));
        if (capacity <= allocator.capacity()) {
            return;
        }
        if (geometry != null) {
            geometry.close();
        }
        geometry = new ShaderSSBO();
        geometry.createBufferData((long) capacity * MeshStreams.GEOMETRY_STRIDE, GL15.GL_DYNAMIC_COPY);
        allocator.reset(capacity);
        slots.clear();
        warnedFull = false;
        EntityStudio.LOGGER.info(
                "[studio] deformation pool grown to {} vertices ({} KB)",
                capacity,
                (long) capacity * MeshStreams.GEOMETRY_STRIDE / 1024);
    }

    /** The buffer holding every deformed vertex, or null before anything asked for room. */
    @Nullable
    public ShaderSSBO buffer() {
        return geometry;
    }

    /**
     * The GL name of that buffer — what a draw binds as its geometry stream.
     *
     * <p>Public because the whole point is that somebody else consumes it. A buffer object is
     * untyped, so the same storage a compute pass wrote through a storage binding is read through a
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
     * <p>⚠️ <b>A stall, and only a test should want one.</b> It waits for the GPU to finish, which
     * is the thing the whole pipeline is arranged to avoid. It exists because it turns "the compute
     * shader is skinning correctly" from something you believe about a screenshot into something a
     * scenario compares against {@link DeformReference}.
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

    /** Ends the frame: anything not asked for in a while gives its space back. */
    public void endFrame() {
        frame++;
        if (slots.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<Object, Slot>> it = slots.entrySet().iterator();
        while (it.hasNext()) {
            Slot slot = it.next().getValue();
            if (frame - slot.usedInFrame <= KEEP_FRAMES) {
                continue;
            }
            allocator.free(slot.offset, slot.vertices);
            it.remove();
        }
    }

    /** The current frame number — what a caller stamps a slot with. */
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
