package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.ScreenPass;
import com.lowdragmc.photon.client.compat.iris.IrisCompositeMode;
import com.lowdragmc.photon.client.compat.iris.IrisFrameTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

/**
 * Where the late pass draws under a shader pack (design doc 77 §3.4): an HDR framebuffer of its own over the pack's
 * depth, so what it draws is hidden behind the lit world and writes its depth into it, then laid over the pack's frame
 * as Photon lays its particles — into the pack's target when the pack composites after particles, or over the finished
 * frame before the HUD when it does not. Render thread.
 *
 * <p>Its alpha is how much of the pack's frame is still seen past what was drawn into it, all of it at first ({@link
 * DrawMaterial#applyLayerAlpha}). Not how much was drawn, which an opaque pass could not write: its shader puts out the
 * alpha of its texture, whatever that is.
 */
public final class IrisLateTarget {

    private static int framebuffer;
    private static int colorTexture;
    private static int attachedDepthTexture;
    private static boolean attachedDepthStencil;
    /** GL gives a deleted depth texture's name out again: what tells a pack's new depth from its old one. */
    private static int attachedDepthVersion;
    /** What {@link IrisCompat#pipelineGeneration} was when the framebuffer was made. */
    private static int pipelineGeneration = -1;

    private static int fboWidth;
    private static int fboHeight;

    private static boolean pendingAfterPack;
    private static float pendingUvScaleX = 1f;
    private static float pendingUvScaleY = 1f;

    private static final ScreenPass COMPOSITE = new ScreenPass("es_iris_composite");

    private static int composites;
    private static int compositesLastFrame;

    private IrisLateTarget() {}

    /** This frame's target as the pack lays it out, or null when there is nowhere to composite into. */
    @Nullable
    public static IrisFrameTarget resolve() {
        IrisFrameTarget target = com.lowdragmc.photon.client.compat.iris.IrisCompat.resolveFrameTarget(true);
        return target == null || !target.canComposite() ? null : target;
    }

    /**
     * The size the late pass draws at: the pack's buffers, scaled as the pack scales its gbuffers. Composited after the
     * pack too: its depth still holds the world in the scaled corner, and the composite stretches that corner out.
     */
    public static int[] drawSize(IrisFrameTarget target) {
        boolean afterPack = target.compositeMode() == IrisCompositeMode.AFTER_PACK;
        var main = Minecraft.getInstance().getMainRenderTarget();
        return drawSize(afterPack ? main.width : target.width(), afterPack ? main.height : target.height());
    }

    /** {@code width} and {@code height}, then how much of that the pack draws the level into, from the lower left. */
    public static int[] drawSize(int width, int height) {
        float scale = com.lowdragmc.photon.client.compat.iris.IrisCompat.gbufferRenderScale();
        return new int[] {width, height, Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale))
        };
    }

    /** The pack's depth this frame: what the late pass is depth-tested against and writes into. */
    public static int depthTexture(IrisFrameTarget target) {
        return target.depthTexture() != 0
                ? target.depthTexture()
                : Minecraft.getInstance().getMainRenderTarget().getDepthTextureId();
    }

    /**
     * Makes the framebuffer ready for {@code target}, binds it and clears its colour; the depth is the pack's live one.
     *
     * @return the framebuffer, or 0 when one cannot be made over the pack's depth
     */
    public static int bind(IrisFrameTarget target, int[] size) {
        int generation = IrisCompat.pipelineGeneration();
        if (generation != pipelineGeneration) {
            // the depth attached may be gone, and its name another texture's
            releaseFramebuffer();
            pipelineGeneration = generation;
        }
        int depth = depthTexture(target);
        boolean depthStencil = target.depthTexture() != 0 && target.depthStencil();
        if (!ensureFramebuffer(size[0], size[1], depth, depthStencil, target.depthBufferVersion())) {
            return 0;
        }
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        RenderSystem.viewport(0, 0, size[2], size[3]);
        // a pack's lock would hold the mask, the clear would clear nothing and last frame's layer be laid over again
        IrisCompat.unlockDepthColorIfLocked();
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.clearColor(0f, 0f, 0f, 1f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        return framebuffer;
    }

    /** Lays what was drawn over the pack's frame: now, or before the HUD when the pack composites after particles. */
    public static void composite(IrisFrameTarget target, int[] size) {
        int width = size[0], height = size[1], drawW = size[2], drawH = size[3];
        if (target.compositeMode() == IrisCompositeMode.AFTER_PACK) {
            pendingAfterPack = true;
            pendingUvScaleX = (float) drawW / width;
            pendingUvScaleY = (float) drawH / height;
            return;
        }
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

    /** The composite left for after the pack's own passes, before the HUD. */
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
        ShaderInstance shader = COMPOSITE.shader();
        if (shader == null) {
            return;
        }
        shader.setSampler("DiffuseSampler", colorTexture);
        var uvScale = shader.getUniform("UvScale");
        if (uvScale != null) {
            uvScale.set(uvScaleX, uvScaleY);
        }
        ScreenPass.draw(shader, dstFbo, 0, 0, dstW, dstH, () -> {
            GlStateManager._colorMask(true, true, true, writeAlpha);
            GlStateManager._enableBlend();
            GlStateManager._blendEquation(GL14.GL_FUNC_ADD);
            GlStateManager._blendFuncSeparate(
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        });
        composites++;
    }

    /** The resources were read again: its shader is too, when next drawn with. */
    public static void reloadShader() {
        COMPOSITE.release();
    }

    private static boolean ensureFramebuffer(
            int width, int height, int depthTex, boolean depthStencil, int depthVersion) {
        boolean resized = framebuffer == 0 || width != fboWidth || height != fboHeight;
        if (resized) {
            if (colorTexture != 0) {
                GlStateManager._deleteTexture(colorTexture);
            }
            if (framebuffer == 0) {
                framebuffer = GlStateManager.glGenFramebuffers();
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
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GlStateManager._glFramebufferTexture2D(
                    GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colorTexture, 0);
            GL30.glDrawBuffers(GL30.GL_COLOR_ATTACHMENT0);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, saved);
            fboWidth = width;
            fboHeight = height;
            attachedDepthTexture = 0;
        }
        if (attachedDepthTexture != depthTex
                || attachedDepthStencil != depthStencil
                || attachedDepthVersion != depthVersion) {
            int saved = GlStateManager.getBoundFramebuffer();
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            // the other attachment cleared first: a pack reloaded may have gone from depth to depth-stencil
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
            attachedDepthVersion = depthVersion;
        }
        return true;
    }

    public static void endFrame() {
        compositesLastFrame = composites;
        composites = 0;
        if (framebuffer != 0 && !IrisCompat.isUsingShaderPack()) {
            release();
        }
    }

    public static int compositesLastFrame() {
        return compositesLastFrame;
    }

    public static void release() {
        releaseFramebuffer();
        COMPOSITE.release();
        composites = 0;
        compositesLastFrame = 0;
    }

    private static void releaseFramebuffer() {
        pendingAfterPack = false;
        if (colorTexture != 0) {
            GlStateManager._deleteTexture(colorTexture);
            colorTexture = 0;
        }
        if (framebuffer != 0) {
            GlStateManager._glDeleteFramebuffers(framebuffer);
            framebuffer = 0;
        }
        fboWidth = 0;
        fboHeight = 0;
        attachedDepthTexture = 0;
        attachedDepthStencil = false;
        attachedDepthVersion = 0;
        pipelineGeneration = -1;
    }
}
