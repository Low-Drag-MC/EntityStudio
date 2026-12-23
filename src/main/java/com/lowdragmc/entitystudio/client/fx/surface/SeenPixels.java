package com.lowdragmc.entitystudio.client.fx.surface;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import java.lang.ref.WeakReference;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * Which pixels of a texture are there and which are see-through, read back from the card: a face is often larger than
 * what is painted on it (a wing, the outer layer of a skin). From the card and not from a file, as a downloaded skin has
 * none.
 */
final class SeenPixels {

    /** What every cutout entity shader of the game leaves out below. */
    private static final int LEAST_ALPHA = 26;
    /** Larger ones are drawn down to this first, so reading one back never takes longer. */
    private static final int LARGEST = 512;
    /** One this small is read again now and then: a skin that has come in since, an animated texture. */
    private static final int REREAD_LARGEST = 128;

    private static final int REREAD_TICKS = 200;

    private record Read(WeakReference<AbstractTexture> of, @Nullable SeenPixels pixels, int at) {}

    private static final Map<ResourceLocation, Read> READ = new HashMap<>();
    private static int version;

    private final int width;
    private final int height;
    private final BitSet seen;
    private final boolean whole;

    SeenPixels(int width, int height, BitSet seen) {
        this.width = width;
        this.height = height;
        this.seen = seen;
        whole = seen.cardinality() == width * height;
    }

    boolean at(float u, float v) {
        int x = Math.floorMod((int) Math.floor(u * width), width);
        int y = Math.floorMod((int) Math.floor(v * height), height);
        return seen.get(y * width + x);
    }

    /** How many pixels it is from one place on it to one {@code u, v} further, 1 to {@code most}. */
    int between(float u, float v, int most) {
        float pixels = Math.max(Math.abs(u) * width, Math.abs(v) * height);
        return pixels < most ? Math.max(1, Math.round(pixels)) : most;
    }

    /** Null when all of it is there, or it cannot be read. Render thread. */
    @Nullable
    static SeenPixels of(@Nullable ResourceLocation id) {
        if (id == null) {
            return null;
        }
        int now = BodySurfaces.now();
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(id);
        Read read = READ.get(id);
        if (read == null
                || read.of.get() != texture
                || (now - read.at > REREAD_TICKS
                        && read.pixels != null
                        && Math.max(read.pixels.width, read.pixels.height) <= REREAD_LARGEST)) {
            SeenPixels before = read == null ? null : read.pixels;
            read = new Read(new WeakReference<>(texture), read(texture), now);
            READ.put(id, read);
            if (before == null || read.pixels == null || !before.seen.equals(read.pixels.seen)) {
                version++;
            }
        }
        return read.pixels != null && read.pixels.whole ? null : read.pixels;
    }

    /** Another number once any texture has turned out to look different: what was worked out from them is to be again. */
    static int version() {
        return version;
    }

    static void clear() {
        READ.clear();
        version++;
    }

    @Nullable
    private static SeenPixels read(AbstractTexture texture) {
        RenderSystem.assertOnRenderThread();
        texture.bind();
        int width = GlStateManager._getTexLevelParameter(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int height = GlStateManager._getTexLevelParameter(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        if (width <= 0 || height <= 0) {
            return null;
        }
        return Math.max(width, height) <= LARGEST
                ? download(width, height)
                : downloadSmaller(texture.getId(), width, height);
    }

    /** The bound texture. */
    private static SeenPixels download(int width, int height) {
        BitSet seen = new BitSet(width * height);
        try (NativeImage image = new NativeImage(width, height, false)) {
            image.downloadTexture(0, false);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if (image.getPixelRGBA(x, y) >>> 24 >= LEAST_ALPHA) {
                        seen.set(y * width + x);
                    }
                }
            }
        }
        return new SeenPixels(width, height, seen);
    }

    @Nullable
    private static SeenPixels downloadSmaller(int texture, int width, int height) {
        float share = LARGEST / (float) Math.max(width, height);
        int w = Math.max(1, Math.round(width * share));
        int h = Math.max(1, Math.round(height * share));
        int drawing = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int reading = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        // an editor's viewport is drawn clipped to its panel, and so would this be
        boolean clipped = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        int small = GlStateManager._genTexture();
        int from = GlStateManager.glGenFramebuffers();
        int to = GlStateManager.glGenFramebuffers();
        try {
            GlStateManager._bindTexture(small);
            GlStateManager._texImage2D(
                    GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, from);
            GlStateManager._glFramebufferTexture2D(
                    GL30.GL_READ_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, to);
            GlStateManager._glFramebufferTexture2D(
                    GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, small, 0);
            // a compressed one cannot be drawn from
            if (GlStateManager.glCheckFramebufferStatus(GL30.GL_READ_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE
                    || GlStateManager.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER)
                            != GL30.GL_FRAMEBUFFER_COMPLETE) {
                return null;
            }
            GlStateManager._disableScissorTest();
            GlStateManager._glBlitFrameBuffer(
                    0, 0, width, height, 0, 0, w, h, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
            return download(w, h);
        } finally {
            if (clipped) {
                GlStateManager._enableScissorTest();
            }
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, reading);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawing);
            GlStateManager._glDeleteFramebuffers(from);
            GlStateManager._glDeleteFramebuffers(to);
            GlStateManager._deleteTexture(small);
        }
    }
}
