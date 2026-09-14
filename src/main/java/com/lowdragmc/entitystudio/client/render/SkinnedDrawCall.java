package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL20;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;

/**
 * Binds the skinning shader, uploads a bone palette, and draws (design doc 08 §2.2).
 *
 * <p>The palette goes up through a raw {@code glUniformMatrix4x3fv}. Vanilla's {@code Uniform}
 * covers scalars, vectors and a single matrix — an array of 256 of them is outside what its json
 * schema and upload path can express, and shoehorning it in would mean 256 separate uniform
 * lookups per entity per frame, which is the cost this whole exercise exists to remove.
 *
 * <p>Matrices are packed as {@code mat4x3}: a bone transform is affine, so its fourth row is
 * always (0,0,0,1) and shipping it would waste a quarter of both the uniform budget and the
 * upload bandwidth.
 */
public final class SkinnedDrawCall {

    private static final int MAX_BONES = 256;
    /** Three vec4 rows per bone — see the shader for why this is not a matrix type. */
    private static final int FLOATS_PER_BONE = 12;

    private static FloatBuffer paletteBuffer;
    private static int paletteLocation = -1;
    private static int paletteProgram = -1;

    private SkinnedDrawCall() {
    }

    /**
     * Draws one submesh with the given palette and per-entity constants.
     *
     * @return false when the GPU path is unavailable and the caller must fall back
     */
    public static boolean draw(com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData mesh,
                               com.lowdragmc.entitystudio.client.render.mesh.MeshSection section,
                               SkinPalette palette, PoseStack.Pose pose,
                               ResourceLocation texture, float r, float g, float b, float a,
                               int packedLight, int packedOverlay) {
        ShaderInstance shader = ESShaders.skinned();
        if (shader == null) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        // The light map and overlay have to be switched ON, not merely read: they are textures
        // vanilla binds around a render pass, and outside that pass unit 2 holds whatever was
        // there last. Sampling it unbound returned black, which multiplied every skinned pixel to
        // black AND left the wrong texture bound for everything drawn afterwards.
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        minecraft.gameRenderer.overlayTexture().setupOverlayColor();

        // entityCutoutNoCull's state, set explicitly because we are not going through a RenderType
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();

        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.setShader(() -> shader);

        // Let vanilla populate the uniforms it owns — samplers, matrices, fog, colour modulator —
        // instead of copying them by hand. The hand-rolled version read the light directions off
        // whichever shader happened to be bound last, which is stale by definition and showed up
        // as characters lit noticeably darker than everything around them.
        shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLES,
                RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(),
                Minecraft.getInstance().getWindow());
        RenderSystem.setupShaderLights(shader);

        shader.setSampler("Sampler0", minecraft.getTextureManager().getTexture(texture).getId());
        if (shader.MODEL_VIEW_MATRIX != null) {
            // the entity's own transform lives in the pose stack, and the shader only multiplies
            // by ModelViewMat, so that one uniform has to carry both
            shader.MODEL_VIEW_MATRIX.set(new Matrix4f(RenderSystem.getModelViewMatrix())
                    .mul(pose.pose()));
        }

        var vertexColor = shader.getUniform("VertexColor");
        if (vertexColor != null) {
            vertexColor.set(r, g, b, a);
        }
        var lightCoord = shader.getUniform("LightCoord");
        if (lightCoord != null) {
            lightCoord.set(packedLight & 0xFFFF, packedLight >> 16 & 0xFFFF);
        }
        var overlayCoord = shader.getUniform("OverlayCoord");
        if (overlayCoord != null) {
            overlayCoord.set(packedOverlay & 0xFFFF, packedOverlay >> 16 & 0xFFFF);
        }

        shader.apply();
        uploadPalette(shader, palette);
        mesh.draw(section, com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData.Binding.SKINNED, 1);
        shader.clear();

        // symmetric teardown: leaving these on is what corrupted the terrain behind the entities
        minecraft.gameRenderer.overlayTexture().teardownOverlayColor();
        minecraft.gameRenderer.lightTexture().turnOffLightLayer();
        RenderSystem.enableCull();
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

    /** The overlay a normally-rendered entity uses. */
    public static int defaultOverlay() {
        return OverlayTexture.NO_OVERLAY;
    }
}
