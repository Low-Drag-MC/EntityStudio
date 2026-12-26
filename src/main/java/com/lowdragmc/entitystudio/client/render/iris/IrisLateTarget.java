package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.ScratchCapacity;
import com.lowdragmc.entitystudio.client.render.ScreenPass;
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
 * A layer the late pass draws into under a shader pack (design doc 77 §3.4): a colour of its own that can hold more than
 * white, over a depth that is the pack's own, so that what is drawn is hidden behind the lit world and hides what comes
 * after it, or a copy of that. It is as large as the part of its buffers the pack draws the level into, and laid over
 * the pack's picture when that is lit. Render thread.
 *
 * <p>Its alpha is how much of the picture is still seen past what was drawn into it, all of it at first ({@link
 * DrawMaterial#applyLayerAlpha}). Not how much was drawn, which an opaque pass could not write: its shader puts out the
 * alpha of its texture, whatever that is.
 */
public final class IrisLateTarget {

    private static final ScreenPass COMPOSITE = new ScreenPass("es_iris_composite");

    private int framebuffer;
    private int colorTexture;
    private int width;
    private int height;
    private int attachedDepthTexture;
    private boolean attachedDepthStencil;
    /** GL gives a deleted depth texture's name out again: what tells a pack's new depth from its old one. */
    private int attachedDepthVersion;
    /** What {@link IrisCompat#pipelineGeneration} was when the framebuffer was made. */
    private int pipelineGeneration = -1;

    /** The same colour over a copy of that depth, or 0 while none was asked for. */
    private int copyFramebuffer;

    private int copiedDepthTexture;
    private int copiedDepthVersion;
    private boolean copyUsed;

    private int framesUnused;

    // ---- the pack's side

    /** This frame's target as the pack lays it out, or null when there is nowhere to composite into. */
    @Nullable
    public static IrisFrameTarget resolve() {
        IrisFrameTarget target = com.lowdragmc.photon.client.compat.iris.IrisCompat.resolveFrameTarget(true);
        return target == null || !target.canComposite() ? null : target;
    }

    /** How much of a buffer that is {@code whole} pixels long the pack draws the level into, from the lower left. */
    public static int drawn(int whole, float scale) {
        return Math.max(1, Math.round(whole * scale));
    }

    /** The pack's depth this frame: what the late pass is depth-tested against and writes into. */
    public static int depthTexture(IrisFrameTarget target) {
        return target.depthTexture() != 0
                ? target.depthTexture()
                : Minecraft.getInstance().getMainRenderTarget().getDepthTextureId();
    }

    // ---- a layer

    /** {@link #bind} over the pack's own depth. */
    public boolean bind(IrisFrameTarget target, int width, int height) {
        return bind(
                depthTexture(target),
                target.depthTexture() != 0 && target.depthStencil(),
                target.depthBufferVersion(),
                width,
                height);
    }

    /**
     * Makes the layer ready over a depth at least as large, from its lower left corner on, and binds it. What it holds
     * stays: {@link #clear}.
     *
     * @param depthVersion another once {@code depth} is the name of another texture
     * @return false when it cannot be drawn into over that depth
     */
    public boolean bind(int depth, boolean depthStencil, int depthVersion, int width, int height) {
        framesUnused = 0;
        int generation = IrisCompat.pipelineGeneration();
        if (generation != pipelineGeneration) {
            // the depth attached may be gone, and its name another texture's
            release();
            pipelineGeneration = generation;
        }
        ensureColor(width, height);
        if (!attachDepth(depth, depthStencil, depthVersion)) {
            return false;
        }
        bindAgain();
        return true;
    }

    /** As {@link #bind} left it. */
    public void bindAgain() {
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        RenderSystem.viewport(0, 0, width, height);
    }

    /** Empties the colour of the layer, which is bound; the depth is not touched. */
    public void clear() {
        // a pack's lock would hold the mask, the clear would clear nothing and last frame's layer be laid over again
        IrisCompat.unlockDepthColorIfLocked();
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.clearColor(0f, 0f, 0f, 1f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
    }

    public int framebuffer() {
        return framebuffer;
    }

    /** The depth it is bound over. */
    public int depthTexture() {
        return attachedDepthTexture;
    }

    /**
     * A framebuffer to draw into the layer with over a copy of its depth, which then keeps what is drawn: the layer's
     * own where that cannot be had.
     *
     * @param depth   of the same format, and as large as the layer at least
     * @param version another once {@code depth} is the name of another texture
     */
    public int overCopy(int depth, int version) {
        copyUsed = true;
        if (copyFramebuffer != 0 && copiedDepthTexture == depth && copiedDepthVersion == version) {
            return copyFramebuffer;
        }
        releaseCopy();
        copyFramebuffer = GlStateManager.glGenFramebuffers();
        attachColor(copyFramebuffer);
        if (!attachDepth(copyFramebuffer, depth, attachedDepthStencil)) {
            releaseCopy();
            return framebuffer;
        }
        copiedDepthTexture = depth;
        copiedDepthVersion = version;
        return copyFramebuffer;
    }

    public int colorTexture() {
        return colorTexture;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /**
     * Lays it over what a framebuffer shows, stretched over the first {@code width} by {@code height} pixels of it.
     *
     * @param coverage whether the alpha there is how much is covered, and grows by what the layer covers
     */
    public void layOver(int framebuffer, int width, int height, boolean coverage) {
        ShaderInstance shader = COMPOSITE.shader();
        if (shader == null || colorTexture == 0) {
            return;
        }
        shader.setSampler("DiffuseSampler", colorTexture);
        ScreenPass.draw(shader, framebuffer, 0, 0, width, height, () -> {
            GlStateManager._colorMask(true, true, true, coverage);
            GlStateManager._enableBlend();
            GlStateManager._blendEquation(GL14.GL_FUNC_ADD);
            GlStateManager._blendFuncSeparate(
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        });
    }

    /** Lets go of what it holds once it was not bound for a while. */
    public void endFrame() {
        if (framebuffer != 0 && ++framesUnused > ScratchCapacity.KEEP_FRAMES) {
            release();
        }
        if (!copyUsed) {
            releaseCopy(); // it would keep the memory of a depth let go of
        }
        copyUsed = false;
    }

    private void releaseCopy() {
        if (copyFramebuffer != 0) {
            GlStateManager._glDeleteFramebuffers(copyFramebuffer);
            copyFramebuffer = 0;
        }
    }

    public void release() {
        releaseCopy();
        if (colorTexture != 0) {
            GlStateManager._deleteTexture(colorTexture);
            colorTexture = 0;
        }
        if (framebuffer != 0) {
            GlStateManager._glDeleteFramebuffers(framebuffer);
            framebuffer = 0;
        }
        width = 0;
        height = 0;
        attachedDepthTexture = 0;
        attachedDepthStencil = false;
        attachedDepthVersion = 0;
        pipelineGeneration = -1;
    }

    private void ensureColor(int width, int height) {
        if (framebuffer != 0 && width == this.width && height == this.height) {
            return;
        }
        releaseCopy();
        if (colorTexture != 0) {
            GlStateManager._deleteTexture(colorTexture);
        }
        if (framebuffer == 0) {
            framebuffer = GlStateManager.glGenFramebuffers();
        }
        colorTexture = GlStateManager._genTexture();
        GlStateManager._bindTexture(colorTexture);
        GL11.glTexImage2D(
                GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, width, height, 0, GL11.GL_RGBA, GL30.GL_HALF_FLOAT, (ByteBuffer)
                        null);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._bindTexture(0);
        attachColor(framebuffer);
        this.width = width;
        this.height = height;
    }

    private void attachColor(int framebuffer) {
        int saved = GlStateManager.getBoundFramebuffer();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GlStateManager._glFramebufferTexture2D(
                GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colorTexture, 0);
        GL30.glDrawBuffers(GL30.GL_COLOR_ATTACHMENT0);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, saved);
    }

    private boolean attachDepth(int depth, boolean depthStencil, int depthVersion) {
        if (attachedDepthTexture == depth
                && attachedDepthStencil == depthStencil
                && attachedDepthVersion == depthVersion) {
            return true;
        }
        releaseCopy();
        boolean complete = attachDepth(framebuffer, depth, depthStencil);
        attachedDepthTexture = complete ? depth : 0;
        attachedDepthStencil = depthStencil;
        attachedDepthVersion = depthVersion;
        return complete;
    }

    /** @return whether the framebuffer can be drawn into so */
    private static boolean attachDepth(int framebuffer, int depth, boolean depthStencil) {
        int saved = GlStateManager.getBoundFramebuffer();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        // the other attachment cleared first: a pack reloaded may have gone from depth to depth-stencil
        int attachment = depthStencil ? GL30.GL_DEPTH_STENCIL_ATTACHMENT : GL30.GL_DEPTH_ATTACHMENT;
        int other = depthStencil ? GL30.GL_DEPTH_ATTACHMENT : GL30.GL_DEPTH_STENCIL_ATTACHMENT;
        GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, other, GL11.GL_TEXTURE_2D, 0, 0);
        GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, attachment, GL11.GL_TEXTURE_2D, depth, 0);
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, saved);
        return status == GL30.GL_FRAMEBUFFER_COMPLETE;
    }

    /** The resources were read again: the shader every layer is laid over with is too, when next drawn with. */
    public static void reloadShader() {
        COMPOSITE.release();
    }
}
