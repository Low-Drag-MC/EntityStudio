package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.FloatBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryUtil;

/**
 * Draws one section of one mesh, for one subject: rigid or deformed, the editor or the world.
 *
 * <p>One class for both, because the difference is which program is bound and whether a bone palette goes up with it.
 * Everything else (the light and overlay textures vanilla owns, the uniform set it populates, the state an entity
 * render type would have set) is the same question with the same answer, and it had been got wrong in two files.
 *
 * <p>The palette goes up through a raw {@code glUniform4fv}: vanilla's {@code Uniform} covers scalars, vectors and a
 * single matrix, an array of 256 is outside what its json schema and upload path can express, and shoehorning it in
 * would mean 256 separate uniform lookups per entity per frame.
 *
 * <p>Each matrix is three {@code vec4} rows: a bone transform is affine, so its fourth row is always (0,0,0,1) and
 * shipping it would waste a quarter of the uniform budget and the bandwidth. Declaring the array as {@code mat4x3}
 * saves nothing: drivers pad each matrix column to a full vec4 register, so 256 of them occupy the same 1024 registers
 * as 256 {@code mat4} and blow the limit ("Constant register limit exceeded ... more than 1024 registers needed",
 * measured). Rows packed by hand are the only form that costs three registers a bone, which is why the shader uses
 * {@code vec4[]} and not a matrix type.
 */
public final class MeshDrawCall {

    /** Storage buffer binding for the deformation pool, matching es_deformed.vsh. */
    private static final int POOL_BINDING = 4;

    private static final int MAX_BONES = 256;
    /** Three vec4 rows per bone (the class note says why this is not a matrix type). */
    private static final int FLOATS_PER_BONE = 12;

    private static final Matrix4f POSE_VIEW = new Matrix4f();

    private static FloatBuffer paletteBuffer;
    private static int paletteLocation = -1;
    private static int paletteProgram = -1;

    private static FloatBuffer customDataBuffer;
    private static int customDataLocation = -1;
    private static int customDataProgram = -1;

    private MeshDrawCall() {}

    /**
     * Draws one section with the given per-subject constants.
     *
     * @param palette       the bone matrices, already refreshed for this frame, or null for rigid geometry
     * @param sortedIndices a depth-sorted index buffer for this subject ({@code SortedMeshes}), or -1 for the mesh's
     *                      own
     * @param customData    the subject's custom primitive data, or null for none: 0 wherever the program reads past it
     * @return false when the GPU path is unavailable and the caller must fall back
     */
    public static boolean draw(
            MeshRenderData mesh,
            MeshSection section,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot slot,
            PoseStack.Pose pose,
            DrawMaterial material,
            int packedLight,
            int packedOverlay,
            int sortedIndices,
            @Nullable float[] customData) {
        // Three ways to get a vertex, in order of preference: already deformed into the pool,
        // deformed by the vertex shader as it draws, or not deformed at all. The first two produce
        // the same picture.
        boolean fromPool = slot != null;
        boolean deformInShader = !fromPool && palette != null;
        MeshRenderData.Binding binding = fromPool
                ? MeshRenderData.Binding.DEFORMED
                : deformInShader ? MeshRenderData.Binding.SKINNED : MeshRenderData.Binding.RIGID;
        ShaderPrograms.Variant variant = ShaderPrograms.Variant.of(binding, false);
        // the pass's own shader; one whose program could not be built is drawn plain rather than lost
        ShaderInstance own = ShaderPrograms.get(material.shader(), material.purpose(), variant);
        if (own == null && material.purpose() != ShaderPrograms.Purpose.REFRACTION) {
            material = material.asLit(MaterialDrawContext.NONE);
            own = ShaderPrograms.get(material.shader(), variant);
        }
        if (own == null) {
            return false;
        }
        ShaderInstance shader = own;
        Minecraft minecraft = Minecraft.getInstance();
        // The light map and overlay have to be switched on, not merely read: vanilla binds them
        // around a render pass, and outside that pass unit 2 holds whatever was there last.
        // Sampling it unbound returned black, which blacked out every pixel and left the wrong
        // texture bound for everything drawn afterwards.
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        minecraft.gameRenderer.overlayTexture().setupOverlayColor();

        // Set explicitly because we are not going through a RenderType, which is also what lets the
        // material's blend mode and two-sidedness, and its shader's depth state, be honoured: a
        // RenderType is a fixed bundle, and those are exactly what it fixes.
        material.applyState();

        RenderSystem.setShader(() -> shader);

        // what the pose has of the view goes back to the matrix the view is in: ModelMat stands in the world
        Matrix4f poseView = IrisCompat.poseView(POSE_VIEW);
        boolean viewInPose = (poseView.properties() & Matrix4fc.PROPERTY_IDENTITY) == 0;
        if (viewInPose) {
            RenderSystem.getModelViewStack().pushMatrix().mul(poseView);
            RenderSystem.applyModelViewMatrix();
        }

        // Let vanilla populate the uniforms it owns (samplers, matrices, fog, colour modulator)
        // instead of copying them by hand: copying read the light directions off whichever shader
        // was bound last, and characters came out lit darker than everything around them.
        shader.setDefaultUniforms(
                VertexFormat.Mode.TRIANGLES,
                RenderSystem.getModelViewMatrix(),
                RenderSystem.getProjectionMatrix(),
                minecraft.getWindow());
        RenderSystem.setupShaderLights(shader);

        // the pass's textures and parameter values, every one of them: the program is shared
        material.upload(shader);
        // The subject's transform goes in its own uniform rather than into ModelViewMat. Folded in,
        // the draw lands in the right place but the shader's `Position` is still in model space, and
        // the fog distance is computed from it: a character a hundred blocks away never faded.
        var modelMat = shader.getUniform("ModelMat");
        if (modelMat != null) {
            modelMat.set(poseView.invert().mul(pose.pose()));
        }
        if (viewInPose) {
            RenderSystem.getModelViewStack().popMatrix();
            RenderSystem.applyModelViewMatrix();
        }

        var vertexColor = shader.getUniform("VertexColor");
        if (vertexColor != null) {
            vertexColor.set(material.r(), material.g(), material.b(), material.a());
        }
        var lightCoord = shader.getUniform("LightCoord");
        if (lightCoord != null) {
            lightCoord.set(packedLight & 0xFFFF, packedLight >> 16 & 0xFFFF);
        }
        var overlayCoord = shader.getUniform("OverlayCoord");
        if (overlayCoord != null) {
            overlayCoord.set(packedOverlay & 0xFFFF, packedOverlay >> 16 & 0xFFFF);
        }

        var poolBase = shader.getUniform("PoolBase");
        if (poolBase != null && fromPool) {
            poolBase.set(slot.offset());
        }

        LatePass.beforeApply(shader);
        shader.apply();
        LatePass.afterApply(material);
        if ((packedLight & LevelLightVolume.PER_VERTEX) != 0) {
            LevelLightVolume.bind(shader.getId());
        }
        if (deformInShader) {
            uploadPalette(shader, palette);
        }
        // the material actually drawn: es:lit, standing in for a graph that did not build, reads none
        if (material.customDataTexels() > 0) {
            uploadCustomData(shader, material.customDataTexels(), customData);
        }
        if (HullSampler.reads(shader.getId())) {
            HullSampler.bind(mesh);
        }
        int borrowed = 0;
        if (fromPool) {
            // the pool is bound as a storage buffer for the draw, the same buffer the compute pass
            // wrote through: a buffer object is untyped, so no copy happens anywhere
            borrowed = StorageBindings.at(POOL_BINDING);
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, POOL_BINDING, DeformScheduler.poolBufferId());
        }
        boolean mirrored = Winding.mirrored(pose.pose());
        Winding.begin(mirrored);
        if (BackThenFront.splits(material, sortedIndices >= 0)) {
            BackThenFront.back();
            mesh.draw(section, binding, 1, sortedIndices);
            BackThenFront.front();
            mesh.draw(section, binding, 1, sortedIndices);
            BackThenFront.end();
        } else {
            mesh.draw(section, binding, 1, sortedIndices);
        }
        Winding.end(mirrored);
        if (fromPool) {
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, POOL_BINDING, borrowed);
        }
        shader.clear();

        // symmetric teardown: leaving these on is what corrupted the terrain behind the entities
        minecraft.gameRenderer.overlayTexture().teardownOverlayColor();
        minecraft.gameRenderer.lightTexture().turnOffLightLayer();
        material.clearState();
        return true;
    }

    private static void uploadPalette(ShaderInstance shader, SkinPalette palette) {
        int program = shader.getId();
        if (program != paletteProgram) {
            paletteProgram = program;
            paletteLocation = GL20.glGetUniformLocation(program, "Palette");
        }
        if (paletteLocation < 0) {
            return;
        }
        if (paletteBuffer == null) {
            paletteBuffer = MemoryUtil.memAllocFloat(MAX_BONES * FLOATS_PER_BONE);
        }
        int bones = Math.min(palette.size(), MAX_BONES);
        paletteBuffer.clear();
        for (int i = 0; i < bones; i++) {
            Matrix4f m = palette.matrix(i);
            // rows of the affine transform; JOML's mNM is column N, row M
            paletteBuffer.put(m.m00()).put(m.m10()).put(m.m20()).put(m.m30());
            paletteBuffer.put(m.m01()).put(m.m11()).put(m.m21()).put(m.m31());
            paletteBuffer.put(m.m02()).put(m.m12()).put(m.m22()).put(m.m32());
        }
        paletteBuffer.flip();
        GL20.glUniform4fv(paletteLocation, paletteBuffer);
    }

    /** {@code CustomData}, a raw array as the palette is: what the program reads, the rest of a texel past it 0. */
    private static void uploadCustomData(ShaderInstance shader, int texels, @Nullable float[] customData) {
        int program = shader.getId();
        if (program != customDataProgram) {
            customDataProgram = program;
            customDataLocation = GL20.glGetUniformLocation(program, "CustomData");
        }
        if (customDataLocation < 0) {
            return;
        }
        if (customDataBuffer == null) {
            customDataBuffer = MemoryUtil.memAllocFloat(MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS);
        }
        int floats = Math.min(texels * 4, MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS);
        int given = customData == null ? 0 : Math.min(customData.length, floats);
        customDataBuffer.clear();
        for (int i = 0; i < floats; i++) {
            customDataBuffer.put(i < given ? customData[i] : 0f);
        }
        customDataBuffer.flip();
        GL20.glUniform4fv(customDataLocation, customDataBuffer);
    }

    /**
     * Forgets the cached {@code Palette} and {@code CustomData} locations: GL recycles program names (see
     * {@code ShaderPrograms.close}).
     */
    public static void invalidateProgramCache() {
        paletteProgram = -1;
        paletteLocation = -1;
        customDataProgram = -1;
        customDataLocation = -1;
    }

    /** Frees the palette and custom data scratch, through {@code ESRenderCaches}. */
    public static void releaseAll() {
        RenderSystem.assertOnRenderThread();
        if (paletteBuffer != null) {
            MemoryUtil.memFree(paletteBuffer);
            paletteBuffer = null;
        }
        if (customDataBuffer != null) {
            MemoryUtil.memFree(customDataBuffer);
            customDataBuffer = null;
        }
        invalidateProgramCache();
    }

    /** The overlay a normally-rendered entity uses. */
    public static int defaultOverlay() {
        return OverlayTexture.NO_OVERLAY;
    }
}
