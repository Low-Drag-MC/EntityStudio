package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.deform.DeformAllocator;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import com.lowdragmc.lowdraglib2.client.shader.management.ShaderSSBO;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL42;

/**
 * Every subject's vertices as a shader pack is given them when they are batched ({@link IrisBatch}): one stretch per
 * subject, in four buffers laid out alike so one base vertex addresses a subject in all of them.
 *
 * <ul>
 *   <li>posed: position and normal, camera-relative, written by {@code es_iris_pose.comp} every pass;
 *   <li>frame: overlay, light and tangent, written by the same dispatch;
 *   <li>static: the mesh's UV and colour, copied once when the stretch is handed out;
 *   <li>extra: the mesh's {@link IrisExtraStream} (mid UV, and the tangent the dispatch turns), copied once likewise.
 * </ul>
 *
 * <p>A batched draw cannot read the mesh's own streams: its base vertex moves every attribute to the subject's
 * stretch, the static ones too. So the static ones are copied there, once per stretch, which is the copy vanilla makes
 * of a model's every vertex every frame.
 *
 * <p>Beside them, once per mesh rather than per subject, the mesh's indices and its geometry as authored: a draw binds
 * one element buffer and a dispatch one input buffer, so subjects of different meshes share a draw or a dispatch only
 * when their meshes' are in the same buffer.
 *
 * <p>Held per subject across frames and let go once unasked for, as {@link DeformPool} holds its slots, and grown the
 * same way, within the same budget of bytes.
 */
final class IrisPosedPool implements AutoCloseable {

    static final int POSED_STRIDE = MeshStreams.GEOMETRY_STRIDE;
    static final int FRAME_STRIDE = 12;
    static final int FRAME_OVERLAY_OFFSET = 0;
    static final int FRAME_LIGHT_OFFSET = 4;
    static final int FRAME_TANGENT_OFFSET = 8;
    static final int STATIC_STRIDE = MeshStreams.STATIC_STRIDE;
    static final int EXTRA_STRIDE = IrisExtraStream.STRIDE;

    private static final int BYTES_PER_VERTEX = POSED_STRIDE + FRAME_STRIDE + STATIC_STRIDE + EXTRA_STRIDE;

    /** As {@link DeformPool}'s: a subject unasked for this long is let go. */
    private static final int KEEP_FRAMES = 60;

    /** One subject's stretch, and which mesh's static streams were copied into it. */
    static final class Slot {
        private final int offset;
        private final int vertices;
        private final MeshRenderData copiedFrom;
        private final MeshShare shared;
        private long usedInFrame;

        private Slot(int offset, int vertices, MeshRenderData copiedFrom, MeshShare shared) {
            this.offset = offset;
            this.vertices = vertices;
            this.copiedFrom = copiedFrom;
            this.shared = shared;
        }

        int offset() {
            return offset;
        }

        int vertices() {
            return vertices;
        }

        /** Where its mesh's indices start in {@link #indexBuffer}, in bytes. */
        long indexByteBase() {
            return (long) shared.indexOffset * Integer.BYTES;
        }

        /** Where its mesh's own geometry starts in {@link #sourceBuffer}, in vertices. */
        int sourceBase() {
            return shared.sourceOffset;
        }
    }

    /** One mesh's indices and geometry as authored, copied once and shared by every subject of that mesh. */
    private static final class MeshShare {
        final int indexOffset;
        final int indexCount;
        final int sourceOffset;
        final int vertexCount;
        int users;

        MeshShare(int indexOffset, int indexCount, int sourceOffset, int vertexCount) {
            this.indexOffset = indexOffset;
            this.indexCount = indexCount;
            this.sourceOffset = sourceOffset;
            this.vertexCount = vertexCount;
        }
    }

    /** One buffer of per-mesh stretches, grown as the subjects' are, within a quarter of their budget. */
    private static final class Stretches {
        final int stride;

        @Nullable
        ShaderSSBO buffer;

        final DeformAllocator allocator = new DeformAllocator(0);

        Stretches(int stride) {
            this.stride = stride;
        }

        /** @return the stretch's start, or -1 when the budget is spent */
        int allocate(int count) {
            if (allocator.largestFree() < count) {
                int budget = DeformPool.budgetBytes() / 4 / stride;
                int wanted = Math.max(allocator.capacity() * 2, allocator.used() + count);
                int capacity = Math.min(budget, Math.max(wanted, 64 * 1024));
                if (capacity > allocator.capacity()) {
                    buffer = grow(buffer, allocator.capacity(), capacity, stride);
                    allocator.extend(capacity);
                }
            }
            return allocator.allocate(count);
        }

        int id() {
            return buffer == null ? 0 : buffer.id;
        }

        long bytes() {
            return (long) allocator.capacity() * stride;
        }

        void close() {
            if (buffer != null) {
                buffer.close();
                buffer = null;
            }
            allocator.reset(0);
        }
    }

    @Nullable
    private ShaderSSBO posed;

    @Nullable
    private ShaderSSBO frame;

    @Nullable
    private ShaderSSBO statics;

    @Nullable
    private ShaderSSBO extra;

    /**
     * Every pooled mesh's indices, so one multi-draw can take subjects of different meshes: the element buffer is the
     * one thing a draw cannot change between its subjects.
     */
    private final Stretches indices = new Stretches(Integer.BYTES);

    /**
     * Every pooled mesh's geometry as authored, so one posing dispatch can take subjects of different meshes: the
     * storage buffer it reads is the one thing a dispatch cannot change between them.
     */
    private final Stretches sources = new Stretches(MeshStreams.GEOMETRY_STRIDE);

    private final DeformAllocator allocator = new DeformAllocator(0);
    private final Map<Object, Slot> slots = new HashMap<>();
    private final Map<MeshRenderData, MeshShare> shares = new IdentityHashMap<>();
    private long frameIndex;
    private boolean warnedFull;

    /** Moves whenever the buffers are replaced, so vertex arrays naming the old ones are rebuilt. */
    private int generation;

    /**
     * The subject's stretch, its static streams copied in when it is new or its mesh changed.
     *
     * @return null when the budget is spent: the subject is then drawn on its own
     */
    @Nullable
    Slot acquire(Object owner, MeshRenderData mesh, IrisMeshData compat) {
        RenderSystem.assertOnRenderThread();
        int vertices = mesh.streams().vertexCount();
        if (!GlCaps.canDeformOnGpu() || vertices <= 0) {
            return null;
        }
        Slot existing = slots.get(owner);
        if (existing != null && existing.copiedFrom == mesh) {
            existing.usedInFrame = frameIndex;
            return existing;
        }
        if (existing != null) {
            free(existing);
            slots.remove(owner);
        }
        // the subject's own stretch first: a subject turned away is turned away every pass, and asking for the mesh's
        // share first would copy the mesh in and out again each time
        ensureCapacity(vertices);
        int offset = allocator.allocate(vertices);
        MeshShare shared = offset < 0 ? null : shareOf(mesh);
        if (shared == null) {
            if (offset >= 0) {
                allocator.free(offset, vertices);
            }
            if (!warnedFull) {
                warnedFull = true;
                EntityStudio.LOGGER.info(
                        "[studio] the shader pack's batch pool is full ({} of {} vertices, {} of {} indices, {} of {} "
                                + "mesh vertices used) — further subjects are drawn one by one",
                        allocator.used(),
                        allocator.capacity(),
                        indices.allocator.used(),
                        indices.allocator.capacity(),
                        sources.allocator.used(),
                        sources.allocator.capacity());
            }
            return null;
        }
        copy(mesh.staticBuffer(), statics, offset, vertices, STATIC_STRIDE);
        copy(compat.extraBuffer(), extra, offset, vertices, EXTRA_STRIDE);
        Slot slot = new Slot(offset, vertices, mesh, shared);
        slot.usedInFrame = frameIndex;
        slots.put(owner, slot);
        return slot;
    }

    /**
     * The mesh's shared indices and geometry, copied in for its first subject; null when they do not fit. A morphed
     * mesh, whose geometry is rewritten, never comes here: it is drawn one by one.
     */
    @Nullable
    private MeshShare shareOf(MeshRenderData mesh) {
        MeshShare shared = shares.get(mesh);
        if (shared == null) {
            int indexCount = mesh.streams().indexCount();
            int vertexCount = mesh.streams().vertexCount();
            if (indexCount <= 0) {
                return null;
            }
            int indexOffset = indices.allocate(indexCount);
            if (indexOffset < 0) {
                return null;
            }
            int sourceOffset = sources.allocate(vertexCount);
            if (sourceOffset < 0) {
                indices.allocator.free(indexOffset, indexCount);
                return null;
            }
            copy(mesh.indexBuffer(), indices.buffer, indexOffset, indexCount, Integer.BYTES);
            copy(mesh.geometryBuffer(), sources.buffer, sourceOffset, vertexCount, MeshStreams.GEOMETRY_STRIDE);
            shared = new MeshShare(indexOffset, indexCount, sourceOffset, vertexCount);
            shares.put(mesh, shared);
        }
        shared.users++;
        return shared;
    }

    private void release(MeshRenderData mesh, MeshShare shared) {
        if (--shared.users == 0) {
            indices.allocator.free(shared.indexOffset, shared.indexCount);
            sources.allocator.free(shared.sourceOffset, shared.vertexCount);
            shares.remove(mesh);
        }
    }

    private void free(Slot slot) {
        allocator.free(slot.offset, slot.vertices);
        release(slot.copiedFrom, slot.shared);
    }

    private static void copy(int from, @Nullable ShaderSSBO to, int offset, int vertices, int stride) {
        if (to == null) {
            return;
        }
        GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, from);
        GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, to.id);
        GL31.glCopyBufferSubData(
                GL31.GL_COPY_READ_BUFFER,
                GL31.GL_COPY_WRITE_BUFFER,
                0,
                (long) offset * stride,
                (long) vertices * stride);
        GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, 0);
        GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, 0);
    }

    private void ensureCapacity(int vertices) {
        if (allocator.largestFree() >= vertices) {
            return;
        }
        // the same bytes as the deformation pool, not the same vertices: this pool costs 52 bytes a vertex, that one 16
        int budgetVertices = DeformPool.budgetBytes() / BYTES_PER_VERTEX;
        if (allocator.capacity() >= budgetVertices) {
            return;
        }
        int wanted = Math.max(allocator.capacity() * 2, allocator.used() + vertices);
        int capacity = Math.min(budgetVertices, Math.max(wanted, 64 * 1024));
        if (capacity <= allocator.capacity()) {
            return;
        }
        // what a dispatch earlier in the frame wrote through a storage binding is read by the copies below
        GL42.glMemoryBarrier(GL42.GL_BUFFER_UPDATE_BARRIER_BIT);
        int old = allocator.capacity();
        posed = grow(posed, old, capacity, POSED_STRIDE);
        frame = grow(frame, old, capacity, FRAME_STRIDE);
        statics = grow(statics, old, capacity, STATIC_STRIDE);
        extra = grow(extra, old, capacity, EXTRA_STRIDE);
        allocator.extend(capacity);
        generation++;
        warnedFull = false;
        EntityStudio.LOGGER.info(
                "[studio] shader pack batch pool grown to {} vertices ({} KB)",
                capacity,
                (long) capacity * BYTES_PER_VERTEX / 1024);
    }

    private static ShaderSSBO grow(@Nullable ShaderSSBO old, int oldCapacity, int capacity, int stride) {
        ShaderSSBO grown = new ShaderSSBO();
        grown.createBufferData((long) capacity * stride, GL15.GL_DYNAMIC_COPY);
        if (old != null) {
            GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, old.id);
            GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, grown.id);
            GL31.glCopyBufferSubData(
                    GL31.GL_COPY_READ_BUFFER, GL31.GL_COPY_WRITE_BUFFER, 0, 0, (long) oldCapacity * stride);
            GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, 0);
            GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, 0);
            old.close();
        }
        return grown;
    }

    int posedBuffer() {
        return posed == null ? 0 : posed.id;
    }

    int frameBuffer() {
        return frame == null ? 0 : frame.id;
    }

    int staticBuffer() {
        return statics == null ? 0 : statics.id;
    }

    int extraBuffer() {
        return extra == null ? 0 : extra.id;
    }

    int indexBuffer() {
        return indices.id();
    }

    int sourceBuffer() {
        return sources.id();
    }

    int generation() {
        return generation;
    }

    long bytes() {
        return (long) allocator.capacity() * BYTES_PER_VERTEX + indices.bytes() + sources.bytes();
    }

    int slotCount() {
        return slots.size();
    }

    /** Lets go of the stretches nobody asked for in a while. Once a frame. */
    void endFrame() {
        frameIndex++;
        Iterator<Map.Entry<Object, Slot>> it = slots.entrySet().iterator();
        while (it.hasNext()) {
            Slot slot = it.next().getValue();
            if (frameIndex - slot.usedInFrame > KEEP_FRAMES) {
                free(slot);
                it.remove();
            }
        }
    }

    @Override
    public void close() {
        for (ShaderSSBO buffer : new ShaderSSBO[] {posed, frame, statics, extra}) {
            if (buffer != null) {
                buffer.close();
            }
        }
        posed = frame = statics = extra = null;
        indices.close();
        sources.close();
        allocator.reset(0);
        slots.clear();
        shares.clear();
        warnedFull = false;
        generation++;
    }
}
