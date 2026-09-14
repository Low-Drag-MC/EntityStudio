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
 * <h2>Palettes are batched, geometry is not</h2>
 *
 * <p>Every subject's bone matrices go into one buffer and every dispatch reads its own stretch of
 * it, so a frame uploads one palette buffer rather than one per character. The dispatches themselves
 * stay separate, because each has a different mesh bound as its input — Unreal has the same
 * granularity ("dispatch calls can be merged" is still a TODO in its skin cache) and mitigates it by
 * sorting so that the pipeline state changes as rarely as possible.
 */
public final class SkinDeform implements AutoCloseable {

    /** Storage buffer binding points, matching the {@code layout(binding = N)} in es_skin.comp. */
    private static final int BINDING_GEOMETRY_IN = 0;
    private static final int BINDING_SKIN_IN = 1;
    private static final int BINDING_PALETTE = 2;
    private static final int BINDING_GEOMETRY_OUT = 3;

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

    /** Forgets the frame's palettes. Called once, before anything is queued. */
    public void beginFrame() {
        paletteFloats = 0;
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

    /** Sends this frame's palettes to the GPU. Once, however many subjects are queued. */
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
    }

    /** The frame's palette rows, as they were uploaded — what a test's oracle reads. */
    public float[] paletteRowsForFrame() {
        return java.util.Arrays.copyOf(paletteRows, paletteFloats);
    }

    // ------------------------------------------------------------------ dispatching

    /**
     * Deforms one subject's vertices into its slot.
     *
     * <p>Nothing is drawn and nothing is visible until {@link ComputeProgram#barrierBeforeDrawing()}
     * — once for the whole frame, not once per subject.
     *
     * @return false when this client cannot run it, and the caller must draw the subject the other
     *         way
     */
    public boolean dispatch(MeshRenderData mesh, DeformPool pool, DeformPool.Slot slot,
                            int paletteBase) {
        if (!isAvailable() || palettes == null || pool.buffer() == null
                || mesh.skinBuffer() < 0) {
            return false;
        }
        ComputeProgram compute = program;
        compute.use();
        bind(BINDING_GEOMETRY_IN, mesh.geometryBuffer());
        bind(BINDING_SKIN_IN, mesh.skinBuffer());
        bind(BINDING_PALETTE, palettes.id);
        bind(BINDING_GEOMETRY_OUT, pool.bufferId());
        compute.setInt("VertexCount", slot.vertices());
        // the input is the mesh's own stream, which always starts at its first vertex; the output is
        // this subject's stretch of the shared pool, which does not
        compute.setInt("InputBase", 0);
        compute.setInt("OutputBase", slot.offset());
        compute.setInt("PaletteBase", paletteBase);
        compute.dispatch(slot.vertices());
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
        attempted = false;
        paletteCapacity = 0;
        paletteFloats = 0;
    }
}
