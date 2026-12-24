package com.lowdragmc.entitystudio.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

/**
 * A copy of a framebuffer's colour or depth as it was before the passes that sample it (design doc 77 §3.4): what a
 * shader graph's Scene Color and Scene Depth read, and what {@link Refraction} bends, so a pass never samples the
 * target it is drawn into — reading and writing one texture in a draw is undefined. The copy keeps the source's own
 * format, so the depth a pack wrote with its stencil is copied as it is, and can be drawn over in its place. Render
 * thread.
 */
final class SceneCopy {

    private final boolean depth;
    private final int filter;
    private int texture;
    private int width;
    private int height;
    private int format;
    private int version;
    private int framesUnused;

    SceneCopy(boolean depth) {
        this(depth, GL11.GL_NEAREST);
    }

    /** @param filter how it is sampled between its pixels, {@code GL_NEAREST} or {@code GL_LINEAR} */
    SceneCopy(boolean depth, int filter) {
        this.depth = depth;
        this.filter = filter;
    }

    /** All of it, see {@link #copy(int, int, int, int)}. */
    int copy(int framebuffer, int attached) {
        return copy(framebuffer, attached, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    /**
     * Copies what {@code framebuffer} holds — its first colour attachment, or its depth — into this copy, made again
     * when the size or the format changed.
     *
     * @param attached the texture attached there, whose format the copy takes
     * @param width    the size of the part copied, from the lower left corner on; no more of it than there is
     * @return the copy's texture
     */
    int copy(int framebuffer, int attached, int width, int height) {
        framesUnused = 0;
        GlStateManager._bindTexture(attached);
        width = Math.min(width, GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH));
        height = Math.min(height, GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT));
        int format = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT);
        int savedRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
        if (!depth) {
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
        }
        if (texture == 0) {
            texture = GlStateManager._genTexture();
        }
        GlStateManager._bindTexture(texture);
        if (width != this.width || height != this.height || format != this.format) {
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL11.glCopyTexImage2D(GL11.GL_TEXTURE_2D, 0, format, 0, 0, width, height, 0);
            this.width = width;
            this.height = height;
            this.format = format;
            version++;
        } else {
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
        }
        GlStateManager._bindTexture(0);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, savedRead);
        return texture;
    }

    /** What was last copied, or 0. */
    int texture() {
        return texture;
    }

    /** Another after each time the texture was made or changed its size or format, which its name does not tell. */
    int version() {
        return version;
    }

    /** Lets go of the texture once nothing was copied for a while. */
    void endFrame() {
        if (texture != 0 && ++framesUnused > ScratchCapacity.KEEP_FRAMES) {
            release();
        }
    }

    void release() {
        if (texture != 0) {
            GlStateManager._deleteTexture(texture);
            texture = 0;
        }
        width = 0;
        height = 0;
        format = 0;
    }
}
