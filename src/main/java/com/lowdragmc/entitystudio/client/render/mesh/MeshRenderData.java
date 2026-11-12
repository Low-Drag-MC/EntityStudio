package com.lowdragmc.entitystudio.client.render.mesh;

import com.lowdragmc.entitystudio.client.render.ESVertexFormats;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.nio.ByteBuffer;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;
import org.lwjgl.system.MemoryUtil;

/**
 * One {@link Mesh} on the GPU: three vertex streams, one index buffer, and the sections that say
 * where each submesh sits in them.
 *
 * <p><b>Per mesh, not per submesh.</b> What this replaced allocated a vertex array, a vertex buffer
 * and an index buffer for every submesh, so a five-material character cost fifteen GL objects and
 * fifteen state changes to draw. Here a submesh is an offset — {@link MeshSection} — and drawing one
 * is {@code glDrawElementsBaseVertex} against buffers that were already bound for the one before it.
 *
 * <p>Driven with plain GL rather than {@code BufferBuilder}/{@code VertexBuffer}: those are built
 * around rebuilding geometry every frame and their typed vertex API cannot express joint indices,
 * so using them would mean fighting the assumption this class exists to break.
 *
 * <h2>Why the geometry stream is separate</h2>
 *
 * <p>So that something else can supply it. A {@link Binding#DEFORMED} draw reads the deformation
 * pool in place of {@link #geometryBuffer} and <b>changes nothing else</b> — same static stream,
 * same indices, same sections, same lighting. That is the seam Unreal calls a passthrough vertex
 * factory, and it is a buffer substitution rather than a second kind of renderer.
 */
public final class MeshRenderData implements AutoCloseable {

    private final MeshStreams streams;
    private final int geometryBuffer;
    private final int staticBuffer;
    /** -1 for a mesh with no joint influences — it allocates no skin stream at all. */
    private final int skinBuffer;

    private final int indexBuffer;

    /** One vertex array per way of binding, built on first use: few meshes are drawn every way. */
    private final int[] arrays = {-1, -1, -1};

    private boolean closed;

    public MeshRenderData(Mesh mesh) {
        this(mesh, null);
    }

    /**
     * @param deformed positions and normals to upload in place of the mesh's own, per submesh, or
     *                 null for the mesh as authored. A deformed copy's geometry stream is hinted
     *                 {@code GL_DYNAMIC_DRAW} because {@link #updateGeometry} rewrites it whenever
     *                 the weights move; a shared one is never rewritten at all.
     */
    public MeshRenderData(Mesh mesh, @Nullable MeshStreams.Deformed[] deformed) {
        RenderSystem.assertOnRenderThread();
        this.streams = new MeshStreams(mesh);
        this.geometryBuffer = upload(
                streams.geometryBytes(),
                out -> streams.writeGeometry(out, deformed),
                GL15.GL_ARRAY_BUFFER,
                deformed == null ? GL15.GL_STATIC_DRAW : GL15.GL_DYNAMIC_DRAW);
        this.staticBuffer =
                upload(streams.staticBytes(), streams::writeStatic, GL15.GL_ARRAY_BUFFER, GL15.GL_STATIC_DRAW);
        this.skinBuffer = streams.isSkinned()
                ? upload(streams.skinBytes(), streams::writeSkin, GL15.GL_ARRAY_BUFFER, GL15.GL_STATIC_DRAW)
                : -1;
        this.indexBuffer =
                upload(streams.indexBytes(), streams::writeIndices, GL15.GL_ARRAY_BUFFER, GL15.GL_STATIC_DRAW);
    }

    /** The arrangement these buffers were built from — sections, counts, strides. */
    public MeshStreams streams() {
        return streams;
    }

    /**
     * The buffer holding positions and normals — public because it is what a deformation pass reads,
     * and what a deformed draw substitutes for.
     */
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
     * <p>Public for the same reason {@link #geometryBuffer()} is, one level further out: a shader
     * pack's entity program wants these two attributes as well, and it is the <b>same bytes</b> —
     * the compatibility path binds this stream into a vertex array of its own rather than
     * converting anything ({@code IrisMeshData}).
     */
    public int staticBuffer() {
        return staticBuffer;
    }

    /** The mesh's own triangle order — what a vertex array built elsewhere still has to point at. */
    public int indexBuffer() {
        return indexBuffer;
    }

    /** Bytes of VRAM this mesh occupies — what a memory report and a test both want. */
    public int gpuBytes() {
        return streams.geometryBytes() + streams.staticBytes() + streams.skinBytes() + streams.indexBytes();
    }

    // ------------------------------------------------------------------ drawing

    /** How a draw gets its vertices — which streams are bound, and therefore which shader fits. */
    public enum Binding {
        /** Geometry and surface, straight from this mesh — a static prop. */
        RIGID(ESVertexFormats.MESH, true, false),
        /** The above plus joints and weights: the vertex shader deforms as it draws. */
        SKINNED(ESVertexFormats.SKINNED, true, true),
        /**
         * <b>The surface only.</b> Position and normal come from the deformation pool, fetched in
         * the shader by vertex id — see {@link ESVertexFormats#DEFORMED}. Twelve bytes a vertex
         * bound instead of thirty-six, and a crowd of separately-deformed subjects still batches.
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
     * @param instances how many copies; 1 issues an ordinary draw rather than an instanced one, so
     *                  the single-subject path does not pay for machinery it is not using
     */
    public void draw(MeshSection section, Binding binding, int instances) {
        draw(section, binding, instances, -1);
    }

    /**
     * @param indexOverride a different index buffer holding the same sections in the same places —
     *                      a depth-sorted order ({@code SortedMeshes}) — or -1 for the mesh's own.
     *                      ⚠️ Bound while OUR vertex array is current, because the element binding is
     *                      that array's state: doing it with array 0 bound is what took the process
     *                      down with a driver crash once already.
     */
    public void draw(MeshSection section, Binding binding, int instances, int indexOverride) {
        if (closed || instances <= 0 || section.indexCount() == 0) {
            return;
        }
        GlStateManager._glBindVertexArray(vertexArray(binding));
        // ⚠️ Unconditional, not "only when overridden": the binding is the vertex array's own state,
        // so a sorted draw would leave the next unsorted one reading somebody else's order. One GL
        // call to make the draw say what it means instead of depending on what came before it.
        GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indexOverride >= 0 ? indexOverride : indexBuffer);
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
        unbind();
    }

    private int vertexArray(Binding binding) {
        if (arrays[binding.ordinal()] < 0) {
            arrays[binding.ordinal()] = buildVertexArray(binding);
        }
        return arrays[binding.ordinal()];
    }

    /**
     * Wires one vertex array: for each attribute the shader will look for, bind the stream it lives
     * in and let {@link VertexFormatElement#setupBufferState} create the pointer.
     *
     * <p>⚠️ <b>Vanilla's own setup, deliberately.</b> It is what decides that a NORMAL is normalised
     * and a non-float UV is an integer attribute, and those two decisions are exactly the ones that
     * are invisible when wrong — a normal read unnormalised lights the model from a direction that
     * moves with it, and a joint index read as a float picks the wrong bone for every joint above
     * zero. Calling {@code glVertexAttribPointer} by hand here would mean restating those rules and
     * being right about them for ever.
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

        // the element array binding is part of the vertex array's state, so this is the last thing
        // it needs and nothing has to re-bind it per draw
        GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indexBuffer);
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
     * <p>⚠️⚠️⚠️ <b>Every upload here goes through {@code GL_ARRAY_BUFFER}, including the index
     * buffer, and that is not a tidiness choice.</b> The {@code GL_ELEMENT_ARRAY_BUFFER} binding is
     * <i>part of the bound vertex array's state</i>, not a global. Uploading indices through it
     * while somebody else's vertex array happens to be bound rewrites <i>their</i> index binding —
     * and this constructor runs on first draw, which in the editor is in the middle of LDLib2's
     * scene renderer with one of vanilla's {@code VertexBuffer} arrays bound. Its next
     * {@code glDrawElements} then read indices from client memory at address zero and the driver
     * took the process down with it: a native crash in {@code nvoglv64.dll}, with a Java stack
     * pointing at vanilla's own batching and nothing of ours in it.
     *
     * <p>A buffer object is untyped, so storage created through one target is usable through any
     * other. The element binding is made exactly once, inside {@link #buildVertexArray}, where the
     * vertex array it belongs to is the one we just created.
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
     * <p>Only the geometry stream can change — a deformation moves vertices, it never adds or
     * removes them, and it never touches a UV.
     */
    public void updateGeometry(Mesh mesh, MeshStreams.Deformed[] deformed) {
        if (closed) {
            return;
        }
        ByteBuffer data = MemoryUtil.memAlloc(streams.geometryBytes());
        try {
            streams.writeGeometry(data, deformed);
            data.flip();
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, geometryBuffer);
            GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, 0L, data);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        } finally {
            MemoryUtil.memFree(data);
        }
    }

    /**
     * Puts the vertex array binding back to none — <b>and tells vanilla so</b>.
     *
     * <p>⚠️ {@code BufferUploader} remembers which of its immediate-mode {@code VertexBuffer}s it
     * bound last and skips the bind when the next draw wants the same one. Binding our own array and
     * then array 0 behind its back leaves that memory stale, so the next vanilla immediate draw with
     * the <i>same vertex format</i> as the last one before us is issued against array 0 and draws
     * nothing. That is exactly one line batch: the editor's ground grid is flushed before the body,
     * so the skeleton editor's bone lines — same {@code POSITION_COLOR_NORMAL} format, flushed after
     * it — vanished without an error, while the transform gizmo, which alternates two formats and so
     * always re-binds, kept working and made the loss look like anything but this.
     */
    private static void unbind() {
        GlStateManager._glBindVertexArray(0);
        BufferUploader.invalidate();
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
        for (int i = 0; i < arrays.length; i++) {
            if (arrays[i] >= 0) {
                GL30.glDeleteVertexArrays(arrays[i]);
                arrays[i] = -1;
            }
        }
    }
}
