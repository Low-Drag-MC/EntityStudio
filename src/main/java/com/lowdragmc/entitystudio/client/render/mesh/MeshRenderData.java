package com.lowdragmc.entitystudio.client.render.mesh;

import com.lowdragmc.entitystudio.client.render.ESVertexFormats;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL32;
import org.lwjgl.system.MemoryUtil;

/**
 * One {@link Mesh} on the GPU: three vertex streams, one index buffer, and the sections that say
 * where each submesh sits in them.
 *
 * <p>Per mesh, not per submesh. A vertex array, vertex buffer and index buffer per submesh made a five-material
 * character fifteen GL objects and fifteen state changes to draw. Here a submesh is an offset ({@link MeshSection}),
 * drawn with {@code glDrawElementsBaseVertex}.
 *
 * <p>Plain GL rather than {@code BufferBuilder}/{@code VertexBuffer}: those are built around rebuilding geometry every
 * frame, and their typed vertex API cannot express joint indices.
 *
 * <p>The geometry stream is separate so something else can supply it. A {@link Binding#DEFORMED} draw reads the
 * deformation pool in place of {@link #geometryBuffer} and changes nothing else: same static stream, indices,
 * sections and lighting. That is the seam Unreal calls a passthrough vertex factory, a buffer substitution rather than
 * a second kind of renderer.
 */
public final class MeshRenderData implements AutoCloseable {

    private final MeshStreams streams;
    private final int geometryBuffer;
    private final int staticBuffer;
    /** -1 for a mesh with no joint influences: it allocates no skin stream at all. */
    private final int skinBuffer;

    private final int indexBuffer;

    /** For {@link #hullTexture}. Weakly: the shared buffers are kept while their mesh is ({@link MeshRenderCache}). */
    private final WeakReference<Mesh> mesh;

    /** Of a deformed copy, for {@link #hullTexture}: every vertex's now, packed. Null for the mesh as authored. */
    private final int @Nullable [] normals;

    private int hullBuffer = -1;
    private int hullTexture = -1;
    private int hullBytes;

    /** One vertex array per way of binding, built on first use: few meshes are drawn every way. */
    private final int[] arrays = {-1, -1, -1};

    /** Whether each of {@link #arrays} is known to hold {@link #indexBuffer} as its element binding. */
    private final boolean[] elementsOwn = new boolean[3];

    /** The vertex array a batch of {@link #drawInBatch} left bound, or 0. Render thread. */
    private static int batchArray;

    private boolean closed;

    private static int made;

    /**
     * A number of its own, what a batch hashes and sorts it by: {@code System.identityHashCode} was measured slow enough
     * on these to show up per group per frame (doc 79 §6.12). Render thread.
     */
    private final int id = made++;

    public MeshRenderData(Mesh mesh) {
        this(mesh, null);
    }

    public int id() {
        return id;
    }

    /**
     * @param deformed positions and normals to upload in place of the mesh's own, per submesh, or null for the mesh
     *                 as authored. A deformed copy's geometry stream is hinted {@code GL_DYNAMIC_DRAW} because
     *                 {@link #updateGeometry} rewrites it whenever the weights move; a shared one is never rewritten.
     */
    public MeshRenderData(Mesh mesh, @Nullable MeshStreams.Deformed[] deformed) {
        RenderSystem.assertOnRenderThread();
        this.mesh = new WeakReference<>(mesh);
        this.streams = new MeshStreams(mesh);
        this.normals = deformed == null ? null : new int[streams.vertexCount()];
        this.geometryBuffer = upload(
                streams.geometryBytes(),
                out -> writeGeometry(mesh, out, deformed),
                GL15.GL_ARRAY_BUFFER,
                deformed == null ? GL15.GL_STATIC_DRAW : GL15.GL_DYNAMIC_DRAW);
        this.staticBuffer = upload(
                streams.staticBytes(),
                out -> streams.writeStatic(mesh, out),
                GL15.GL_ARRAY_BUFFER,
                GL15.GL_STATIC_DRAW);
        this.skinBuffer = streams.isSkinned()
                ? upload(
                        streams.skinBytes(),
                        out -> streams.writeSkin(mesh, out),
                        GL15.GL_ARRAY_BUFFER,
                        GL15.GL_STATIC_DRAW)
                : -1;
        this.indexBuffer = upload(
                streams.indexBytes(),
                out -> streams.writeIndices(mesh, out),
                GL15.GL_ARRAY_BUFFER,
                GL15.GL_STATIC_DRAW);
    }

    /** The arrangement these buffers were built from: sections, counts, strides. */
    public MeshStreams streams() {
        return streams;
    }

    /** The buffer holding positions and normals: what a deformation pass reads, and a deformed draw substitutes for. */
    public int geometryBuffer() {
        return geometryBuffer;
    }

    /** The buffer holding joint indices and weights, or -1 when the mesh has none. */
    public int skinBuffer() {
        return skinBuffer;
    }

    /**
     * The buffer holding UVs and vertex colours.
     *
     * <p>Public because a shader pack's entity program wants these two attributes as well, as the same bytes: the
     * compatibility path binds this stream into a vertex array of its own rather than converting anything
     * ({@code IrisMeshData}).
     */
    public int staticBuffer() {
        return staticBuffer;
    }

    /** The mesh's own triangle order: what a vertex array built elsewhere still has to point at. */
    public int indexBuffer() {
        return indexBuffer;
    }

    /**
     * The buffer texture of the mesh's {@link HullGroups}, made when a program first reads it: few meshes are drawn by
     * one. A deformed copy's have the normals it has now, and are the mesh's as authored otherwise: two vertices a shape
     * parts are still pushed out the same way.
     */
    public int hullTexture() {
        if (hullTexture < 0 && !closed) {
            int[] groups = hullGroups(mesh.get());
            hullBytes = groups.length * Integer.BYTES;
            hullBuffer = GlStateManager._glGenBuffers();
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, hullBuffer);
            GL15.glBufferData(
                    GL15.GL_ARRAY_BUFFER, groups, normals == null ? GL15.GL_STATIC_DRAW : GL15.GL_DYNAMIC_DRAW);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
            hullTexture = GlStateManager._genTexture();
            GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, hullTexture);
            GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, GL30.GL_R32I, hullBuffer);
            GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, 0);
        }
        return Math.max(hullTexture, 0);
    }

    /** The mesh's, or none for any vertex when they are more than a buffer texture can address. */
    private int[] hullGroups(@Nullable Mesh source) {
        int most = GlCaps.maxBufferTexels();
        int[] groups = source == null ? null : HullGroups.shared(source);
        if (groups == null || groups.length > most) {
            return new int[Math.min(streams.vertexCount(), most)];
        }
        return normals == null ? groups : HullGroups.withNormals(groups, normals);
    }

    private void writeGeometry(Mesh mesh, ByteBuffer out, @Nullable MeshStreams.Deformed[] deformed) {
        streams.writeGeometry(mesh, out, deformed);
        if (normals != null) {
            for (int v = 0; v < normals.length; v++) {
                normals[v] = out.getInt(v * MeshStreams.GEOMETRY_STRIDE + MeshStreams.NORMAL_OFFSET);
            }
        }
    }

    /** Bytes of VRAM this mesh occupies, for a memory report and a test. */
    public int gpuBytes() {
        return streams.geometryBytes() + streams.staticBytes() + streams.skinBytes() + streams.indexBytes() + hullBytes;
    }

    // ------------------------------------------------------------------ drawing

    /** How a draw gets its vertices: which streams are bound, and therefore which shader fits. */
    public enum Binding {
        /** Geometry and surface, straight from this mesh: a static prop. */
        RIGID(ESVertexFormats.MESH, true, false),
        /** The above plus joints and weights: the vertex shader deforms as it draws. */
        SKINNED(ESVertexFormats.SKINNED, true, true),
        /**
         * The surface only. Position and normal come from the deformation pool, fetched in the shader by vertex id
         * ({@link ESVertexFormats#DEFORMED}): twelve bytes a vertex bound instead of thirty-six, and a crowd of
         * separately deformed subjects still batches.
         */
        DEFORMED(ESVertexFormats.DEFORMED, false, false);

        private final VertexFormat format;
        private final boolean needsGeometry;
        private final boolean needsSkin;

        Binding(VertexFormat format, boolean needsGeometry, boolean needsSkin) {
            this.format = format;
            this.needsGeometry = needsGeometry;
            this.needsSkin = needsSkin;
        }

        /** The format a shader for this binding must be registered with. */
        public VertexFormat format() {
            return format;
        }
    }

    /**
     * Draws one section. The caller has already bound its shader and set its uniforms.
     *
     * @param instances how many copies; 1 issues an ordinary draw rather than an instanced one
     */
    public void draw(MeshSection section, Binding binding, int instances) {
        draw(section, binding, instances, -1);
    }

    /**
     * @param indexOverride a different index buffer holding the same sections in the same places (a depth-sorted
     *                      order, {@code SortedMeshes}), or -1 for the mesh's own. Bound while our vertex array is
     *                      current, because the element binding is that array's state: doing it with array 0 bound
     *                      once took the process down with a driver crash.
     */
    public void draw(MeshSection section, Binding binding, int instances, int indexOverride) {
        if (closed || instances <= 0 || section.indexCount() == 0) {
            return;
        }
        endBatch();
        GlStateManager._glBindVertexArray(vertexArray(binding));
        bindElements(binding, indexOverride);
        issue(section, instances);
        unbind();
    }

    /**
     * {@link #draw} with the mesh's own order, leaving its vertex array bound for the next draw of a batch: binding
     * array 0 after each of a level's thousands of draws, and an array again before the next, was half the calls of a
     * frame's draws (doc 79 §6.12). {@link #endBatch} after the batch's last draw, and before anything else is set up
     * or drawn between two of its draws.
     */
    public void drawInBatch(MeshSection section, Binding binding, int instances) {
        if (closed || instances <= 0 || section.indexCount() == 0) {
            return;
        }
        boolean built = arrays[binding.ordinal()] >= 0;
        int array = vertexArray(binding);
        if (!built) {
            // building it bound it and then array 0
            batchArray = 0;
        }
        if (array != batchArray) {
            GlStateManager._glBindVertexArray(array);
            batchArray = array;
        }
        bindElements(binding, -1);
        issue(section, instances);
    }

    /**
     * Starts a batch of {@link #drawInBatch} knowing nothing of what is bound: whatever drew since the last batch may
     * have bound another array, and one that ended in a throw left its own number behind.
     */
    public static void beginBatch() {
        batchArray = 0;
    }

    /** Ends a batch of {@link #drawInBatch}: no vertex array of ours left bound, and vanilla told so. */
    public static void endBatch() {
        if (batchArray != 0) {
            batchArray = 0;
            unbind();
        }
    }

    /**
     * Points the bound array at the order to draw in. The binding is the vertex array's own state, so a sorted draw
     * leaves the next unsorted one reading somebody else's order unless it is bound again; skipped only when the
     * array is known to hold the mesh's own buffer, which lives as long as it does. Another buffer's name may be
     * handed out again once it is deleted, so an array left holding one is treated as holding nothing known.
     */
    private void bindElements(Binding binding, int indexOverride) {
        int b = binding.ordinal();
        if (indexOverride >= 0) {
            GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indexOverride);
            elementsOwn[b] = false;
        } else if (!elementsOwn[b]) {
            GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indexBuffer);
            elementsOwn[b] = true;
        }
    }

    private void issue(MeshSection section, int instances) {
        if (instances == 1) {
            GL32.glDrawElementsBaseVertex(
                    GL15.GL_TRIANGLES,
                    section.indexCount(),
                    GL15.GL_UNSIGNED_INT,
                    section.indexByteOffset(),
                    section.baseVertex());
        } else {
            GL32.glDrawElementsInstancedBaseVertex(
                    GL15.GL_TRIANGLES,
                    section.indexCount(),
                    GL15.GL_UNSIGNED_INT,
                    section.indexByteOffset(),
                    instances,
                    section.baseVertex());
        }
    }

    private int vertexArray(Binding binding) {
        if (arrays[binding.ordinal()] < 0) {
            arrays[binding.ordinal()] = buildVertexArray(binding);
        }
        return arrays[binding.ordinal()];
    }

    /**
     * Wires one vertex array: for each attribute the shader will look for, bind the stream it lives in and let
     * {@link VertexFormatElement#setupBufferState} create the pointer.
     *
     * <p>Vanilla's own setup on purpose: it decides that a NORMAL is normalised and a non-float UV is an integer
     * attribute, decisions that are invisible when wrong. A normal read unnormalised lights the model from a direction
     * that moves with it, and a joint index read as a float picks the wrong bone for every joint above zero. Calling
     * {@code glVertexAttribPointer} by hand would mean restating those rules and staying right about them.
     */
    private int buildVertexArray(Binding binding) {
        VertexFormat format = binding.format;
        int array = GlStateManager._glGenVertexArrays();
        GlStateManager._glBindVertexArray(array);

        if (binding.needsGeometry) {
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, geometryBuffer);
            attribute(
                    format,
                    "Position",
                    VertexFormatElement.POSITION,
                    MeshStreams.POSITION_OFFSET,
                    MeshStreams.GEOMETRY_STRIDE);
            attribute(
                    format,
                    "Normal",
                    VertexFormatElement.NORMAL,
                    MeshStreams.NORMAL_OFFSET,
                    MeshStreams.GEOMETRY_STRIDE);
        }

        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, staticBuffer);
        attribute(format, "UV0", VertexFormatElement.UV0, MeshStreams.UV0_OFFSET, MeshStreams.STATIC_STRIDE);
        attribute(format, "Color", VertexFormatElement.COLOR, MeshStreams.COLOR_OFFSET, MeshStreams.STATIC_STRIDE);

        if (binding.needsSkin) {
            if (skinBuffer < 0) {
                throw new IllegalStateException("a mesh with no joint influences cannot be drawn "
                        + "through the skinned binding — it has no skin stream, and the draw would "
                        + "read whatever was last bound");
            }
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, skinBuffer);
            attribute(format, "Joints", ESVertexFormats.JOINTS, MeshStreams.JOINTS_OFFSET, MeshStreams.SKIN_STRIDE);
            attribute(format, "Weights", ESVertexFormats.WEIGHTS, MeshStreams.WEIGHTS_OFFSET, MeshStreams.SKIN_STRIDE);
        }

        // the element array binding is part of the vertex array's state, so it is made while this
        // array is bound (draw sets it again each time, for a sorted order)
        GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indexBuffer);
        elementsOwn[binding.ordinal()] = true;
        GlStateManager._glBindVertexArray(0);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        return array;
    }

    private static void attribute(
            VertexFormat format, String name, VertexFormatElement element, int offset, int stride) {
        int index = ESVertexFormats.attributeIndex(format, name);
        if (index < 0) {
            throw new IllegalStateException("the format has no '" + name + "' attribute, so the "
                    + "shader built from it has no location to bind it to");
        }
        GlStateManager._enableVertexAttribArray(index);
        element.setupBufferState(index, offset, stride);
    }

    private interface Writer {
        void write(ByteBuffer out);
    }

    /**
     * Fills a new buffer object.
     *
     * <p>Every upload here goes through {@code GL_ARRAY_BUFFER}, including the index buffer, and that is not tidiness.
     * The {@code GL_ELEMENT_ARRAY_BUFFER} binding is part of the bound vertex array's state, not a global. Uploading
     * indices through it while somebody else's vertex array is bound rewrites their index binding, and this
     * constructor runs on first draw, which in the editor is inside LDLib2's scene renderer with one of vanilla's
     * {@code VertexBuffer} arrays bound. Its next {@code glDrawElements} then read indices from client memory at
     * address zero: a native crash in {@code nvoglv64.dll}, with a Java stack in vanilla's batching and nothing of
     * ours in it.
     *
     * <p>A buffer object is untyped, so storage created through one target is usable through any other. The element
     * binding is only ever made with one of our own vertex arrays bound ({@link #buildVertexArray} and draw).
     */
    private static int upload(int bytes, Writer writer, int target, int usage) {
        int buffer = GlStateManager._glGenBuffers();
        // memAlloc hands back a buffer in native byte order, which is what MeshStreams insists on
        ByteBuffer data = MemoryUtil.memAlloc(Math.max(bytes, 1));
        try {
            writer.write(data);
            data.flip();
            GlStateManager._glBindBuffer(target, buffer);
            GL15.glBufferData(target, data, usage);
            GlStateManager._glBindBuffer(target, 0);
        } finally {
            MemoryUtil.memFree(data);
        }
        return buffer;
    }

    /**
     * Rewrites the geometry stream from a deformed copy of the mesh.
     *
     * <p>Only the geometry stream can change: a deformation moves vertices, never adds or removes them, and never
     * touches a UV.
     */
    public void updateGeometry(Mesh mesh, MeshStreams.Deformed[] deformed) {
        if (closed) {
            return;
        }
        ByteBuffer data = MemoryUtil.memAlloc(streams.geometryBytes());
        try {
            writeGeometry(mesh, data, deformed);
            data.flip();
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, geometryBuffer);
            GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, 0L, data);
            if (hullBytes > streams.vertexCount() * Integer.BYTES) {
                GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, hullBuffer);
                GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, 0L, hullGroups(mesh));
            }
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        } finally {
            MemoryUtil.memFree(data);
        }
    }

    /**
     * Puts the vertex array binding back to none, and tells vanilla so.
     *
     * <p>{@code BufferUploader} remembers which of its immediate-mode {@code VertexBuffer}s it bound last and skips the
     * bind when the next draw wants the same one. Binding our own array and then array 0 behind its back leaves that
     * memory stale, so the next vanilla immediate draw with the same vertex format as the last one before us is issued
     * against array 0 and draws nothing. The skeleton editor's bone lines (same {@code POSITION_COLOR_NORMAL} format as
     * the ground grid flushed before the body) vanished without an error, while the transform gizmo, which alternates
     * two formats and so always re-binds, kept working.
     */
    private static void unbind() {
        GlStateManager._glBindVertexArray(0);
        BufferUploader.invalidate();
    }

    /** Whether its buffers were deleted: a mesh re-imported, unloaded, or every buffer let go of. */
    public boolean isClosed() {
        return closed;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        GlStateManager._glDeleteBuffers(geometryBuffer);
        GlStateManager._glDeleteBuffers(staticBuffer);
        if (skinBuffer >= 0) {
            GlStateManager._glDeleteBuffers(skinBuffer);
        }
        GlStateManager._glDeleteBuffers(indexBuffer);
        if (hullTexture >= 0) {
            GlStateManager._deleteTexture(hullTexture);
            GlStateManager._glDeleteBuffers(hullBuffer);
            hullTexture = -1;
        }
        for (int i = 0; i < arrays.length; i++) {
            if (arrays[i] >= 0) {
                if (arrays[i] == batchArray) {
                    // deleting it unbinds it, and its name may be handed to another array
                    batchArray = 0;
                }
                GL30.glDeleteVertexArrays(arrays[i]);
                arrays[i] = -1;
            }
        }
    }
}
