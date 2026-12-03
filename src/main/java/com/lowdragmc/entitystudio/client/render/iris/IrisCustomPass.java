package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.SceneTextures;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.MeshDrawCall;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.photon.client.compat.iris.IrisCompositeMode;
import com.lowdragmc.photon.client.compat.iris.IrisFrameTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

/**
 * Track B under Iris shader packs: renders custom-shader meshes into an offscreen HDR FBO sharing the pack's live
 * depth buffer at {@code AFTER_PARTICLES}, then composites via Photon's {@code IrisCompat} (design doc 75).
 */
public final class IrisCustomPass {

    private record QueuedDraw(
            MeshRenderData data,
            MeshSection section,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot deformSlot,
            Matrix4f pose,
            Matrix3f normal,
            DrawMaterial material,
            int packedLight,
            int packedOverlay,
            int sortedIndices) {}

    private static final List<QueuedDraw> QUEUE = new ArrayList<>();

    private static int offscreenFbo;
    private static int colorTexture;
    private static int attachedDepthTexture;
    private static boolean attachedDepthStencil;
    private static int fboWidth;
    private static int fboHeight;

    private static boolean pendingAfterPack;
    private static float pendingUvScaleX = 1f;
    private static float pendingUvScaleY = 1f;

    private static boolean flushing;

    @Nullable
    private static ShaderInstance compositeShader;

    private static boolean compositeAttempted;

    private static int customDraws;
    private static int customDrawsLastFrame;
    private static int customBatches;
    private static int customBatchesLastFrame;
    private static int composites;
    private static int compositesLastFrame;

    private IrisCustomPass() {}

    public static void queue(
            MeshRenderData data,
            MeshSection section,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot deformSlot,
            PoseStack.Pose pose,
            DrawMaterial material,
            int packedLight,
            int packedOverlay,
            int sortedIndices) {
        QUEUE.add(new QueuedDraw(
                data,
                section,
                palette,
                deformSlot,
                new Matrix4f(pose.pose()),
                new Matrix3f(pose.normal()),
                material,
                packedLight,
                packedOverlay,
                sortedIndices));
    }

    /** Whether the queued passes are being drawn now: the one time a pack's mask lock is lifted for our programs. */
    public static boolean isFlushing() {
        return flushing;
    }

    public static void flushLevel(Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        if (QUEUE.isEmpty()) {
            return;
        }
        IrisFrameTarget target = com.lowdragmc.photon.client.compat.iris.IrisCompat.resolveFrameTarget(true);
        if (target == null || !target.canComposite()) {
            QUEUE.clear();
            return;
        }
        boolean afterPack = target.compositeMode() == IrisCompositeMode.AFTER_PACK;
        var mainTarget = Minecraft.getInstance().getMainRenderTarget();
        int width = afterPack ? mainTarget.width : target.width();
        int height = afterPack ? mainTarget.height : target.height();
        if (width <= 0 || height <= 0) {
            QUEUE.clear();
            return;
        }
        int depthTex = target.depthTexture() != 0 ? target.depthTexture() : mainTarget.getDepthTextureId();
        boolean depthStencil = target.depthTexture() != 0 && target.depthStencil();

        if (!ensureFramebuffer(width, height, depthTex, depthStencil)) {
            QUEUE.clear();
            return;
        }

        QUEUE.sort((a, b) -> {
            int da = a.material().depthWrite() ? 0 : 1;
            int db = b.material().depthWrite() ? 0 : 1;
            return da != db
                    ? Integer.compare(da, db)
                    : Integer.compare(a.material().order(), b.material().order());
        });

        int savedFbo = GlStateManager.getBoundFramebuffer();
        int[] savedViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, savedViewport);

        float scale = afterPack ? 1f : com.lowdragmc.photon.client.compat.iris.IrisCompat.gbufferRenderScale();
        int drawW = Math.max(1, Math.round(width * scale));
        int drawH = Math.max(1, Math.round(height * scale));

        IrisCompat.unlockDepthColorIfLocked();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, offscreenFbo);
        RenderSystem.viewport(0, 0, drawW, drawH);
        // Clear color only; depth is the pack's live world depth buffer.
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.clearColor(0f, 0f, 0f, 0f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);

        var mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();
        mvStack.set(modelViewMatrix);
        RenderSystem.applyModelViewMatrix();
        Matrix4f savedProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        RenderSystem.setProjectionMatrix(new Matrix4f(projectionMatrix), VertexSorting.DISTANCE_TO_ORIGIN);

        SceneTextures.set(target.sceneColorTexture(), target.sceneDepthTexture());
        flushing = true;
        try {
            boolean canBatch = InstanceBatcher.isAvailable();
            PoseStack scratch = new PoseStack();
            for (int phase = 0; phase < 2; phase++) {
                boolean wantDepthWrite = phase == 0;
                int batchedInPhase = 0;
                for (QueuedDraw draw : QUEUE) {
                    if (draw.material().depthWrite() != wantDepthWrite) {
                        continue;
                    }
                    if (canBatch && draw.sortedIndices() < 0) {
                        InstanceBatcher.enqueue(
                                draw.data(),
                                draw.section(),
                                draw.material(),
                                draw.pose(),
                                draw.palette(),
                                draw.deformSlot(),
                                draw.packedLight(),
                                draw.packedOverlay());
                        batchedInPhase++;
                        customDraws++;
                    } else {
                        scratch.pushPose();
                        scratch.last().pose().set(draw.pose());
                        scratch.last().normal().set(draw.normal());
                        if (MeshDrawCall.draw(
                                draw.data(),
                                draw.section(),
                                draw.palette(),
                                draw.deformSlot(),
                                scratch.last(),
                                draw.material(),
                                draw.packedLight(),
                                draw.packedOverlay(),
                                draw.sortedIndices())) {
                            customDraws++;
                            customBatches++;
                        }
                        scratch.popPose();
                    }
                }
                if (batchedInPhase > 0) {
                    InstanceBatcher.flush();
                    customBatches += InstanceBatcher.drawnOrdersLastFlush().length;
                }
            }
        } finally {
            flushing = false;
            SceneTextures.clear();
            QUEUE.clear();
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(savedProj, VertexSorting.DISTANCE_TO_ORIGIN);
            restoreFramebuffer(savedFbo, savedViewport);
        }

        if (afterPack) {
            pendingAfterPack = true;
            pendingUvScaleX = (float) drawW / width;
            pendingUvScaleY = (float) drawH / height;
        } else {
            int compositeFbo = com.lowdragmc.photon.client.compat.iris.IrisCompat.compositeFramebuffer(target);
            if (compositeFbo != 0) {
                compositeInto(
                        compositeFbo,
                        drawW,
                        drawH,
                        (float) drawW / width,
                        (float) drawH / height,
                        !target.primaryIsSceneColor());
            }
        }
    }

    public static void flushAfterPack() {
        if (!pendingAfterPack) {
            return;
        }
        pendingAfterPack = false;
        if (colorTexture == 0) {
            return;
        }
        var mainTarget = Minecraft.getInstance().getMainRenderTarget();
        compositeInto(
                mainTarget.frameBufferId, mainTarget.width, mainTarget.height, pendingUvScaleX, pendingUvScaleY, false);
    }

    private static void compositeInto(
            int dstFbo, int dstW, int dstH, float uvScaleX, float uvScaleY, boolean writeAlpha) {
        ShaderInstance shader = compositeShader();
        if (shader == null) {
            return;
        }
        int savedFbo = GlStateManager.getBoundFramebuffer();
        int[] savedViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, savedViewport);

        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, dstFbo);
        RenderSystem.viewport(0, 0, dstW, dstH);

        shader.setSampler("DiffuseSampler", colorTexture);
        var uvScale = shader.getUniform("UvScale");
        if (uvScale != null) {
            uvScale.set(uvScaleX, uvScaleY);
        }
        shader.apply();
        try {
            // Unlock AFTER shader.apply(): Iris's MixinShaderInstance locks depth/color on non-Iris shaders.
            IrisCompat.unlockDepthColorIfLocked();
            GlStateManager._colorMask(true, true, true, writeAlpha);
            GlStateManager._disableDepthTest();
            GlStateManager._depthMask(false);
            GlStateManager._disableCull();
            GlStateManager._enableBlend();
            GlStateManager._blendEquation(GL14.GL_FUNC_ADD);
            GlStateManager._blendFuncSeparate(
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

            BufferBuilder buf =
                    Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION);
            buf.addVertex(-1f, -1f, 0f);
            buf.addVertex(3f, -1f, 0f);
            buf.addVertex(-1f, 3f, 0f);
            BufferUploader.draw(buf.buildOrThrow());
            composites++;
        } finally {
            shader.clear();
            GlStateManager._colorMask(true, true, true, true);
            RenderSystem.defaultBlendFunc();
            GlStateManager._disableBlend();
            GlStateManager._enableCull();
            GlStateManager._depthMask(true);
            GlStateManager._enableDepthTest();
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            restoreFramebuffer(savedFbo, savedViewport);
        }
    }

    private static void restoreFramebuffer(int savedFbo, int[] savedViewport) {
        var mainTarget = Minecraft.getInstance().getMainRenderTarget();
        if (savedFbo == mainTarget.frameBufferId) {
            mainTarget.bindWrite(false);
        } else {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, savedFbo);
        }
        RenderSystem.viewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3]);
    }

    @Nullable
    private static ShaderInstance compositeShader() {
        if (compositeShader != null) {
            return compositeShader;
        }
        if (compositeAttempted) {
            return null;
        }
        compositeAttempted = true;
        try {
            compositeShader = new ShaderInstance(
                    Minecraft.getInstance().getResourceManager(),
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "es_iris_composite"),
                    DefaultVertexFormat.POSITION);
        } catch (IOException e) {
            EntityStudio.LOGGER.warn("[Iris compat] failed to load es_iris_composite shader", e);
        }
        return compositeShader;
    }

    private static boolean ensureFramebuffer(int width, int height, int depthTex, boolean depthStencil) {
        boolean resized = offscreenFbo == 0 || width != fboWidth || height != fboHeight;
        if (resized) {
            if (colorTexture != 0) {
                GlStateManager._deleteTexture(colorTexture);
            }
            if (offscreenFbo == 0) {
                offscreenFbo = GlStateManager.glGenFramebuffers();
            }
            colorTexture = GlStateManager._genTexture();
            GlStateManager._bindTexture(colorTexture);
            GL11.glTexImage2D(
                    GL11.GL_TEXTURE_2D,
                    0,
                    GL30.GL_RGBA16F,
                    width,
                    height,
                    0,
                    GL11.GL_RGBA,
                    GL30.GL_HALF_FLOAT,
                    (ByteBuffer) null);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GlStateManager._bindTexture(0);

            int saved = GlStateManager.getBoundFramebuffer();
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, offscreenFbo);
            GlStateManager._glFramebufferTexture2D(
                    GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colorTexture, 0);
            GL30.glDrawBuffers(GL30.GL_COLOR_ATTACHMENT0);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, saved);
            fboWidth = width;
            fboHeight = height;
            attachedDepthTexture = 0;
        }
        if (attachedDepthTexture != depthTex || attachedDepthStencil != depthStencil) {
            int saved = GlStateManager.getBoundFramebuffer();
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, offscreenFbo);
            // Clear the opposite depth attachment first in case depthStencil flipped across pack reload.
            int attachment = depthStencil ? GL30.GL_DEPTH_STENCIL_ATTACHMENT : GL30.GL_DEPTH_ATTACHMENT;
            int other = depthStencil ? GL30.GL_DEPTH_ATTACHMENT : GL30.GL_DEPTH_STENCIL_ATTACHMENT;
            GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, other, GL11.GL_TEXTURE_2D, 0, 0);
            GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, attachment, GL11.GL_TEXTURE_2D, depthTex, 0);
            int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, saved);
            if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
                attachedDepthTexture = 0;
                return false;
            }
            attachedDepthTexture = depthTex;
            attachedDepthStencil = depthStencil;
        }
        return true;
    }

    public static void endFrame() {
        customDrawsLastFrame = customDraws;
        customBatchesLastFrame = customBatches;
        compositesLastFrame = composites;
        customDraws = 0;
        customBatches = 0;
        composites = 0;
    }

    public static int customDrawsLastFrame() {
        return customDrawsLastFrame;
    }

    public static int customBatchesLastFrame() {
        return customBatchesLastFrame;
    }

    public static int compositesLastFrame() {
        return compositesLastFrame;
    }

    public static void releaseAll() {
        QUEUE.clear();
        pendingAfterPack = false;
        flushing = false;
        if (colorTexture != 0) {
            GlStateManager._deleteTexture(colorTexture);
            colorTexture = 0;
        }
        if (offscreenFbo != 0) {
            GlStateManager._glDeleteFramebuffers(offscreenFbo);
            offscreenFbo = 0;
        }
        fboWidth = 0;
        fboHeight = 0;
        attachedDepthTexture = 0;
        attachedDepthStencil = false;
        if (compositeShader != null) {
            compositeShader.close();
            compositeShader = null;
        }
        compositeAttempted = false;
        customDraws = 0;
        customDrawsLastFrame = 0;
        customBatches = 0;
        customBatchesLastFrame = 0;
        composites = 0;
        compositesLastFrame = 0;
    }
}
