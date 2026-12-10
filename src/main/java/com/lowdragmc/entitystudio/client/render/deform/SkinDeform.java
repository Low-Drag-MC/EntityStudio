package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.ScratchCapacity;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.lowdraglib2.client.shader.management.ShaderSSBO;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Arrays;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL43;

/**
 * Skinning as a deformation stage: bone matrices in, a geometry stream out.
 *
 * <p>Meant to be one stage of several (morph targets would be next, then anything that moves vertices), composing by
 * writing the same stream in order. That is Unreal's arrangement: its skin cache folds morph and cloth into the same
 * dispatch, and its deformer graph is a second producer of the same buffer that the draw path cannot tell from the
 * first. It stays cheap because the draw binds a geometry stream, not "the output of skinning", so a second stage is a
 * second writer and not a change to the renderer.
 *
 * <p>A frame is three buffers and one dispatch per mesh. Every subject's bone matrices go into one palette buffer and
 * every subject's (where it writes, which palette it reads) into one subject table, so the copies of a model share both
 * input buffers and read their own row of the table by the dispatch's y index. That makes a crowd one dispatch.
 *
 * <p>Unreal has this merge as an open TODO in {@code GPUSkinCache.h} and meanwhile sorts so the pipeline state changes
 * as rarely as possible. Our case is easier: a crowd here is the same mesh by construction, as instanced drawing groups
 * by mesh too.
 */
public final class SkinDeform implements AutoCloseable {

    /** Storage buffer binding points, matching the {@code layout(binding = N)} in es_skin.comp. */
    private static final int BINDING_GEOMETRY_IN = 0;

    private static final int BINDING_SKIN_IN = 1;
    private static final int BINDING_PALETTE = 2;
    private static final int BINDING_GEOMETRY_OUT = 3;
    private static final int BINDING_SUBJECTS = 4;

    /** How many points from 0 the skinning and the cloth after it use, put back by the scheduler around them. */
    static final int STORAGE_BINDINGS = BINDING_SUBJECTS + 1;

    /** Three vec4 rows per bone: an affine transform without its constant fourth row. */
    private static final int FLOATS_PER_BONE = 12;

    @Nullable
    private ComputeProgram program;

    private boolean attempted;

    @Nullable
    private ShaderSSBO palettes;

    private float[] paletteRows = new float[0];
    private int paletteFloats;
    private int paletteCapacity;
    /** Floats the palettes hold room for, here and on the GPU: what frames have needed lately. */
    private final ScratchCapacity paletteRoom = new ScratchCapacity(4096);

    @Nullable
    private ShaderSSBO subjects;
    /** Pairs of (outputBase, paletteBase), one per subject, in dispatch-group order. */
    private int[] subjectTable = new int[0];

    private int subjectInts;
    private int subjectCapacity;
    private final ScratchCapacity subjectRoom = new ScratchCapacity(2048);

    /** Whether this client can run it at all. Compiles on first ask, and at most once. */
    public boolean isAvailable() {
        if (!attempted) {
            attempted = true;
            program = ComputeProgram.load(
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "shaders/es_skin.comp"));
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
     * @return the row this subject's palette starts at, counted in vec4s (what the dispatch takes)
     */
    public int addPalette(SkinPalette palette) {
        int base = paletteFloats / 4;
        int needed = paletteFloats + palette.size() * FLOATS_PER_BONE;
        if (paletteRoom.request(needed) || paletteRows.length < needed) {
            paletteRows = Arrays.copyOf(paletteRows, paletteRoom.capacity());
        }
        int at = paletteFloats;
        for (int i = 0; i < palette.size(); i++) {
            Matrix4f m = palette.matrix(i);
            // rows of the affine transform; JOML's mNM is column N, row M. The same packing the
            // draw shaders use, so a palette means one thing in this renderer.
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
     * <p>Called in dispatch-group order, not in the order subjects asked for their slots: the kernel addresses this
     * table by its own y index, so a mesh's subjects have to be contiguous in it.
     *
     * @return the index this subject landed at, so a group knows where its own run starts
     */
    public int addSubject(int outputBase, int paletteBase) {
        if (subjectRoom.request(subjectInts + 2) || subjectTable.length < subjectInts + 2) {
            subjectTable = Arrays.copyOf(subjectTable, subjectRoom.capacity());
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
        if (palettes == null || paletteCapacity != paletteRoom.capacity()) {
            if (palettes != null) {
                palettes.close();
            }
            palettes = new ShaderSSBO();
            paletteCapacity = paletteRoom.capacity();
            palettes.createBufferData((long) paletteCapacity * Float.BYTES, GL15.GL_STREAM_DRAW);
        }
        palettes.bufferSubData(0L, Arrays.copyOf(paletteRows, paletteFloats));

        if (subjectInts == 0) {
            return;
        }
        if (subjects == null || subjectCapacity != subjectRoom.capacity()) {
            if (subjects != null) {
                subjects.close();
            }
            subjects = new ShaderSSBO();
            subjectCapacity = subjectRoom.capacity();
            subjects.createBufferData((long) subjectCapacity * Integer.BYTES, GL15.GL_STREAM_DRAW);
        }
        subjects.bufferSubData(0L, Arrays.copyOf(subjectTable, subjectInts));
    }

    /**
     * Ends the frame: the palettes and the subject table shrink to what frames have needed lately, and go once nothing
     * is skinned on the GPU ({@link ScratchCapacity}).
     */
    public void endFrame() {
        if (paletteRoom.endFrame()) {
            if (palettes != null) {
                palettes.close();
                palettes = null;
            }
            paletteCapacity = 0;
            paletteRows = new float[0];
        }
        if (subjectRoom.endFrame()) {
            if (subjects != null) {
                subjects.close();
                subjects = null;
            }
            subjectCapacity = 0;
            subjectTable = new int[0];
        }
    }

    /** The frame's palette rows, as they were uploaded: what a test's oracle reads. */
    public float[] paletteRowsForFrame() {
        return Arrays.copyOf(paletteRows, paletteFloats);
    }

    // ------------------------------------------------------------------ dispatching

    /**
     * Deforms a whole mesh's subjects in one dispatch.
     *
     * <p>Every copy of one model reads the same two input buffers and differs only in where it writes and which
     * palette it reads, so they go out together: x is the vertex, y is the subject.
     *
     * <p>Measured: one dispatch per subject made a crowd of 1497 cost 1497 dispatches of nine GL calls each, thirteen
     * thousand driver calls a frame. Merging took the compute path from 79.5 to 85.6 fps (the calls were worth about
     * 0.5 ms); it still loses to the vertex shader in a single-pass frame, for the reason in {@link DeformPolicy} (doc
     * 35 §6.5).
     *
     * <p>Nothing is visible to drawing until {@link ComputeProgram#barrierBeforeDrawing()}, once for the whole frame,
     * not once per group.
     *
     * @param subjectBase where this mesh's run starts in the subject table
     * @param count       how many subjects are in that run
     * @return false when this client cannot run it, and the caller must draw them the other way
     */
    public boolean dispatchGroup(MeshRenderData mesh, DeformPool pool, int subjectBase, int count) {
        if (!isAvailable()
                || palettes == null
                || subjects == null
                || pool.buffer() == null
                || mesh.skinBuffer() < 0
                || count <= 0) {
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
        // subject writes is in the table, not a uniform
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
        paletteRows = new float[0];
        paletteRoom.reset();
        subjectCapacity = 0;
        subjectInts = 0;
        subjectTable = new int[0];
        subjectRoom.reset();
    }
}
