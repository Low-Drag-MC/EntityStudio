package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.lowdraglib2.client.shader.management.ShaderSSBO;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL43;

/**
 * Skinning as a deformation stage: bone matrices in, a geometry stream out.
 *
 * <p>One of several eventually — morph targets are the next, and after that anything that moves
 * vertices. They compose by writing the same stream in order, which is Unreal's arrangement: its
 * skin cache folds morph and cloth into the same dispatch, and its deformer graph is a second,
 * unrelated producer of the same buffer that the draw path cannot tell apart from the first.
 *
 * <p>{@link #outputs()} says which streams a stage writes <i>before</i> it runs, so the draw knows
 * what to bind without asking what happened. That is Unreal's {@code EMeshDeformerOutputBuffer},
 * and it is the thing that keeps adding a stage from being a change to the renderer.
 *
 * <h2>A frame is three buffers and one dispatch per mesh</h2>
 *
 * <p>Every subject's bone matrices go into one palette buffer, and every subject's <i>(where I write,
 * which palette I read)</i> goes into one subject table, so the only thing left that differs between
 * the copies of a model is nothing at all: they share both input buffers and read their own row of
 * the table by the dispatch's y index. That is what makes a crowd one dispatch.
 *
 * <p>Unreal has this merge as an open TODO in {@code GPUSkinCache.h} and mitigates it meanwhile by
 * sorting so the pipeline state changes as rarely as possible. Our case is easier: a crowd here is
 * the same mesh by construction, because that is also what instanced drawing groups by.
 */
public final class SkinDeform implements AutoCloseable {

    /** Storage buffer binding points, matching the {@code layout(binding = N)} in es_skin.comp. */
    private static final int BINDING_GEOMETRY_IN = 0;
    private static final int BINDING_SKIN_IN = 1;
    private static final int BINDING_PALETTE = 2;
    private static final int BINDING_GEOMETRY_OUT = 3;
    private static final int BINDING_SUBJECTS = 4;

    /** Three vec4 rows per bone — an affine transform without its constant fourth row. */
    private static final int FLOATS_PER_BONE = 12;

    @Nullable
    private ComputeProgram program;
    private boolean attempted;

    @Nullable
    private ShaderSSBO palettes;
    private float[] paletteRows = new float[0];
    private int paletteFloats;
    private int paletteCapacity;

    @Nullable
    private ShaderSSBO subjects;
    /** Pairs of (outputBase, paletteBase), one per subject, in dispatch-group order. */
    private int[] subjectTable = new int[0];
    private int subjectInts;
    private int subjectCapacity;

    /** Which streams this stage writes — declared, so the draw side never has to ask. */
    public int outputs() {
        return DeformOutput.POSITION | DeformOutput.NORMAL;
    }

    /** Whether this client can run it at all. Compiles on first ask, and at most once. */
    public boolean isAvailable() {
        if (!attempted) {
            attempted = true;
            program = ComputeProgram.load(ResourceLocation.fromNamespaceAndPath(
                    EntityStudio.MODID, "shaders/es_skin.comp"));
        }
        return program != null;
    }

    // ------------------------------------------------------------------ palettes

    /** Forgets the frame's palettes and subjects. Called once, before anything is queued. */
    public void beginFrame() {
        paletteFloats = 0;
        subjectInts = 0;
    }

    /**
     * Adds one subject's bone matrices to this frame's palette buffer.
     *
     * @return the row this subject's palette starts at, counted in vec4s — what the dispatch takes
     */
    public int addPalette(SkinPalette palette) {
        int base = paletteFloats / 4;
        int needed = paletteFloats + palette.size() * FLOATS_PER_BONE;
        if (paletteRows.length < needed) {
            paletteRows = java.util.Arrays.copyOf(paletteRows, Math.max(needed, 4096));
        }
        int at = paletteFloats;
        for (int i = 0; i < palette.size(); i++) {
            Matrix4f m = palette.matrix(i);
            // rows of the affine transform; JOML's mNM is column N, row M. The same packing the
            // draw shaders use, so a palette means one thing in this renderer rather than two.
            paletteRows[at++] = m.m00();
            paletteRows[at++] = m.m10();
            paletteRows[at++] = m.m20();
            paletteRows[at++] = m.m30();
            paletteRows[at++] = m.m01();
            paletteRows[at++] = m.m11();
            paletteRows[at++] = m.m21();
            paletteRows[at++] = m.m31();
            paletteRows[at++] = m.m02();
            paletteRows[at++] = m.m12();
            paletteRows[at++] = m.m22();
            paletteRows[at++] = m.m32();
        }
        paletteFloats = at;
        return base;
    }

    /**
     * Records where one subject writes and which palette it reads.
     *
     * <p>⚠️ Called in <b>dispatch-group order</b>, not in the order subjects asked for their slots:
     * the kernel addresses this table by its own y index, so a mesh's subjects have to be
     * contiguous in it.
     *
     * @return the index this subject landed at, so a group knows where its own run starts
     */
    public int addSubject(int outputBase, int paletteBase) {
        if (subjectTable.length < subjectInts + 2) {
            subjectTable = java.util.Arrays.copyOf(subjectTable, Math.max(subjectInts + 2, 2048));
        }
        int index = subjectInts / 2;
        subjectTable[subjectInts++] = outputBase;
        subjectTable[subjectInts++] = paletteBase;
        return index;
    }

    /** Sends this frame's palettes and subject table to the GPU. Once, however many are queued. */
    public void uploadPalettes() {
        RenderSystem.assertOnRenderThread();
        if (paletteFloats == 0) {
            return;
        }
        if (palettes == null || paletteCapacity < paletteFloats) {
            if (palettes != null) {
                palettes.close();
            }
            palettes = new ShaderSSBO();
            paletteCapacity = Math.max(paletteFloats, 4096);
            palettes.createBufferData((long) paletteCapacity * Float.BYTES, GL15.GL_STREAM_DRAW);
        }
        palettes.bufferSubData(0L, java.util.Arrays.copyOf(paletteRows, paletteFloats));

        if (subjectInts == 0) {
            return;
        }
        if (subjects == null || subjectCapacity < subjectInts) {
            if (subjects != null) {
                subjects.close();
            }
            subjects = new ShaderSSBO();
            subjectCapacity = Math.max(subjectInts, 2048);
            subjects.createBufferData((long) subjectCapacity * Integer.BYTES, GL15.GL_STREAM_DRAW);
        }
        subjects.bufferSubData(0L, java.util.Arrays.copyOf(subjectTable, subjectInts));
    }

    /** The frame's palette rows, as they were uploaded — what a test's oracle reads. */
    public float[] paletteRowsForFrame() {
        return java.util.Arrays.copyOf(paletteRows, paletteFloats);
    }

    // ------------------------------------------------------------------ dispatching

    /**
     * Deforms <b>a whole mesh's subjects in one dispatch</b>.
     *
     * <p>Every copy of one model reads the same two input buffers and differs only in where it
     * writes and which palette it reads, so they go out together: x is the vertex, y is the subject.
     *
     * <p>⚠️ <b>Measured, not assumed.</b> One dispatch per subject made a crowd of 1497 foxes cost
     * 1497 dispatches of nine GL calls each — thirteen thousand driver calls a frame, about 2.1 ms,
     * which was more than the entire GPU cost of the skinning and made the compute path <i>lose</i>
     * to the vertex shader it replaced (79.5 fps against 94.8). Unreal has the same merge as an open
     * TODO in {@code GPUSkinCache.h}; our case is easier, because a crowd is one mesh by
     * construction.
     *
     * <p>Nothing is visible to drawing until {@link ComputeProgram#barrierBeforeDrawing()} — once
     * for the whole frame, not once per group.
     *
     * @param subjectBase where this mesh's run starts in the subject table
     * @param count       how many subjects are in that run
     * @return false when this client cannot run it, and the caller must draw them the other way
     */
    public boolean dispatchGroup(MeshRenderData mesh, DeformPool pool, int subjectBase, int count) {
        if (!isAvailable() || palettes == null || subjects == null || pool.buffer() == null
                || mesh.skinBuffer() < 0 || count <= 0) {
            return false;
        }
        ComputeProgram compute = program;
        compute.use();
        bind(BINDING_GEOMETRY_IN, mesh.geometryBuffer());
        bind(BINDING_SKIN_IN, mesh.skinBuffer());
        bind(BINDING_PALETTE, palettes.id);
        bind(BINDING_GEOMETRY_OUT, pool.bufferId());
        bind(BINDING_SUBJECTS, subjects.id);
        int vertices = mesh.streams().vertexCount();
        compute.setInt("VertexCount", vertices);
        // the input is the mesh's own stream, which always starts at its first vertex; where each
        // subject writes is in the table, which is why it is no longer a uniform
        compute.setInt("InputBase", 0);
        compute.setInt("SubjectBase", subjectBase);
        compute.dispatch(vertices, count);
        compute.release();
        return true;
    }

    private static void bind(int index, int buffer) {
        GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, index, buffer);
    }

    @Override
    public void close() {
        if (program != null) {
            program.close();
            program = null;
        }
        if (palettes != null) {
            palettes.close();
            palettes = null;
        }
        if (subjects != null) {
            subjects.close();
            subjects = null;
        }
        attempted = false;
        paletteCapacity = 0;
        paletteFloats = 0;
        subjectCapacity = 0;
        subjectInts = 0;
    }
}
