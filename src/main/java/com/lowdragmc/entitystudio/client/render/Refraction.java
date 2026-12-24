package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

/**
 * What is seen through a surface that refracts (a shader graph's Refraction block), moved. The surfaces draw how far
 * into a buffer of offsets, each by a program of its own ({@link DrawMaterial#refraction}) and tested against the
 * scene's depth; the finished picture is then read by them, once for all. So a graph need not read the scene for it, the
 * picture under a shader pack is the one the pack made, and all there is in it is bent: the surfaces' own colour, and
 * what was drawn over them.
 *
 * <p>The buffer holds the sum of the offsets and of the depth biases, and the nearest depth, so what overlaps adds up
 * whatever the order it is drawn in. Made when something refracts, at the size of the scene, and let go when nothing
 * has for a while. Render thread.
 */
public final class Refraction {

    /** In place of a depth where nothing refracts: farther than anything, and still a half float. */
    private static final float NOWHERE = 65000f;

    private static final float[] NOTHING = {0f, 0f, 0f, NOWHERE};

    /**
     * A finished picture, and the depth of what it shows, which its framebuffer may have attached.
     *
     * @param framebuffer has {@code color} attached
     * @param x           the lower left corner and the size, in pixels, of the part to bend: nothing outside it is read
     */
    record Picture(int framebuffer, int color, int depth, int x, int y, int width, int height) {

        static Picture of(RenderTarget target, int depth) {
            return new Picture(
                    target.frameBufferId, target.getColorTextureId(), depth, 0, 0, target.width, target.height);
        }
    }

    private static final SceneCopy PICTURE = new SceneCopy(false, GL11.GL_LINEAR);
    private static final SceneCopy LEVEL_DEPTH = new SceneCopy(true);
    private static final ScreenPass BEND = new ScreenPass("es_refraction");

    private static int offsets;
    private static int offsetsFramebuffer;
    /** The picture's colour alone while it is bent: its depth is sampled, which nothing drawn over may have attached. */
    private static int bendFramebuffer;

    private static int width;
    private static int height;

    private static int depthAttachment;
    private static boolean refused;

    // as the offsets were drawn: what the bend needs to read them
    private static final Matrix4f INVERSE_PROJECTION = new Matrix4f();
    private static int drawnX;
    private static int drawnY;
    private static int drawnWidth;
    private static int drawnHeight;
    private static boolean surfacesInDepth;

    /** Whether the offsets are the level's, for a frame its pack is not done with. */
    private static boolean waiting;
    /** That level's depth ({@link #keepLevelDepth}), zero until then. */
    private static int levelDepth;

    private static int framesUnused;
    private static int bends;
    private static int bendsLastFrame;

    private Refraction() {}

    /**
     * Clears the offsets and binds them, over the scene's depth, for the refractions to be drawn into with the
     * projection now set. {@link #end} lets go of that depth.
     *
     * @param width      the size of the scene's depth, and of the offsets
     * @param x          the lower left corner and the size of the part of it the scene is drawn into
     * @param ownDepths  whether one of the surfaces wrote its depth into the scene's
     * @return the framebuffer, or 0 when it cannot be made over that depth
     */
    static int begin(
            int width, int height, int depth, int x, int y, int drawnWidth, int drawnHeight, boolean ownDepths) {
        framesUnused = 0;
        waiting = false;
        ensureBuffers(width, height);
        depthAttachment = hasStencil(depth) ? GL30.GL_DEPTH_STENCIL_ATTACHMENT : GL30.GL_DEPTH_ATTACHMENT;
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, offsetsFramebuffer);
        GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, depthAttachment, GL11.GL_TEXTURE_2D, depth, 0);
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            if (!refused) {
                refused = true;
                EntityStudio.LOGGER.warn("[studio] nothing refracts: no buffer over the scene's depth ({})", status);
            }
            end();
            return 0;
        }
        INVERSE_PROJECTION.set(RenderSystem.getProjectionMatrix()).invert();
        drawnX = x;
        drawnY = y;
        Refraction.drawnWidth = drawnWidth;
        Refraction.drawnHeight = drawnHeight;
        surfacesInDepth = ownDepths;
        RenderSystem.viewport(x, y, drawnWidth, drawnHeight);
        // a pack's lock would hold the mask, and a screen's scissor all outside it, and last frame's offsets stay
        IrisCompat.unlockDepthColorIfLocked();
        RenderSystem.colorMask(true, true, true, true);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        if (scissor) {
            GlStateManager._disableScissorTest();
        }
        GL30.glClearBufferfv(GL11.GL_COLOR, 0, NOTHING);
        if (scissor) {
            GlStateManager._enableScissorTest();
        }
        return offsetsFramebuffer;
    }

    /** Lets go of the scene's depth, whose name may be another texture's by the next frame. */
    static void end() {
        attach(offsetsFramebuffer, depthAttachment, 0);
    }

    /** Bends {@code picture} by the offsets last drawn. */
    static void bend(Picture picture) {
        bend(picture, 0);
    }

    /** @param spread how many pixels a colour of the picture may be off its depth */
    private static void bend(Picture picture, int spread) {
        ShaderInstance shader = BEND.shader();
        if (shader == null || offsets == 0) {
            return;
        }
        shader.setSampler("Picture", PICTURE.copy(picture.framebuffer(), picture.color()));
        shader.setSampler("Offsets", offsets);
        shader.setSampler("Depth", picture.depth());
        shader.safeGetUniform("InverseProjection").set(INVERSE_PROJECTION);
        shader.safeGetUniform("Region").set(picture.x(), picture.y(), picture.width(), (float) picture.height());
        shader.safeGetUniform("Drawn").set(drawnX, drawnY, drawnWidth, (float) drawnHeight);
        shader.safeGetUniform("SurfacesInDepth").set(surfacesInDepth ? 1 : 0);
        shader.safeGetUniform("Spread").set(spread);
        attach(bendFramebuffer, GL30.GL_COLOR_ATTACHMENT0, picture.color());
        try {
            ScreenPass.draw(
                    shader, bendFramebuffer, picture.x(), picture.y(), picture.width(), picture.height(), () -> {
                        GlStateManager._colorMask(true, true, true, false);
                        GlStateManager._disableBlend();
                    });
            bends++;
        } finally {
            attach(bendFramebuffer, GL30.GL_COLOR_ATTACHMENT0, 0);
        }
    }

    // ---- under a shader pack, whose picture is finished long after the offsets are drawn

    /** The offsets just drawn are the level's, for {@link #bendWaiting}. */
    static void waitForPack() {
        waiting = true;
        levelDepth = 0;
    }

    /**
     * Copies the depth of the level a pack has drawn, for the offsets that wait: vanilla clears the depth for its hands
     * right after, whether they are drawn or not, and again before the HUD.
     */
    static void keepLevelDepth() {
        if (waiting) {
            RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
            levelDepth = LEVEL_DEPTH.copy(main.frameBufferId, main.getDepthTextureId());
        }
    }

    /** Bends the main target by the offsets that wait for a pack to be done with it, if any do. */
    static void bendWaiting() {
        if (waiting && levelDepth != 0) {
            // a pack that blends its frames shakes each by up to a pixel, and smooths edges over one more
            bend(Picture.of(Minecraft.getInstance().getMainRenderTarget(), levelDepth), 1);
        }
        waiting = false;
    }

    /** Drops the offsets that wait: their frame broke off. */
    static void forgetWaiting() {
        waiting = false;
    }

    // ---- what it holds

    private static void ensureBuffers(int width, int height) {
        if (offsets != 0 && width == Refraction.width && height == Refraction.height) {
            return;
        }
        releaseBuffers();
        Refraction.width = width;
        Refraction.height = height;
        offsets = GlStateManager._genTexture();
        GlStateManager._bindTexture(offsets);
        GL11.glTexImage2D(
                GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, width, height, 0, GL11.GL_RGBA, GL30.GL_HALF_FLOAT, (ByteBuffer)
                        null);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._bindTexture(0);
        offsetsFramebuffer = GlStateManager.glGenFramebuffers();
        bendFramebuffer = GlStateManager.glGenFramebuffers();
        attach(offsetsFramebuffer, GL30.GL_COLOR_ATTACHMENT0, offsets);
    }

    private static void attach(int framebuffer, int attachment, int texture) {
        int saved = GlStateManager.getBoundFramebuffer();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, attachment, GL11.GL_TEXTURE_2D, texture, 0);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, saved);
    }

    private static boolean hasStencil(int depthTexture) {
        GlStateManager._bindTexture(depthTexture);
        int bits = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL30.GL_TEXTURE_STENCIL_SIZE);
        GlStateManager._bindTexture(0);
        return bits > 0;
    }

    static void endFrame() {
        bendsLastFrame = bends;
        bends = 0;
        if (offsets != 0 && ++framesUnused > ScratchCapacity.KEEP_FRAMES) {
            releaseBuffers();
        } else if (!waiting) {
            LEVEL_DEPTH.release(); // the pack is off
        }
    }

    /** Pictures bent last frame: the level's, and an editor viewport's. */
    public static int bendsLastFrame() {
        return bendsLastFrame;
    }

    /** The resources were read again: its shader is too, when next drawn with. */
    static void reloadShader() {
        BEND.release();
    }

    static void release() {
        releaseBuffers();
        BEND.release();
        refused = false;
        bends = 0;
        bendsLastFrame = 0;
    }

    private static void releaseBuffers() {
        waiting = false;
        if (offsets != 0) {
            GlStateManager._deleteTexture(offsets);
            offsets = 0;
        }
        if (offsetsFramebuffer != 0) {
            GlStateManager._glDeleteFramebuffers(offsetsFramebuffer);
            offsetsFramebuffer = 0;
        }
        if (bendFramebuffer != 0) {
            GlStateManager._glDeleteFramebuffers(bendFramebuffer);
            bendFramebuffer = 0;
        }
        PICTURE.release();
        LEVEL_DEPTH.release();
        levelDepth = 0;
        framesUnused = 0;
    }
}
