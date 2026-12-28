package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

/**
 * Glow textures as a shader pack's glowing-eyes program takes them: clear wherever they do not glow.
 *
 * <p>Vanilla's eye textures are clear around the eyes, and packs count on it. Photon, Derivative and Revoxelation draw
 * that program with blending off, SEUS PTGI replaces what is there, iterationRP, iterationT and Sundial blend by the
 * texel's alpha, so a texel that is not discarded is drawn over the body under it. A glow map is opaque and black where
 * nothing glows: drawn as it is, a body with a few glowing cracks went black all over under those packs (doc 37 §11). A
 * copy with the alpha of every texel darker than {@link #DARK} cleared is drawn instead; under a pack that adds the glow,
 * which is most, those texels added next to nothing.
 *
 * <p>Copied are textures whose pixels change only with the texture object or a resource reload: a texture file of ours,
 * a resource pack's picture, and one sprite of an atlas, unless it is animated and changes in place. Not anything else
 * another mod may draw into each frame. Those are drawn as they are.
 *
 * <p>A copy is made the first time a glow is drawn, again when its texture object is replaced, and let go of once nothing
 * has drawn it for a while, and all of them while the resources reload. Render thread only.
 */
public final class GlowMasks {

    /** 0.1: under it a texel glows too little to draw, and Photon's glowing-eyes program discards an alpha under it. */
    static final int DARK = 26;

    private static final long RELEASE_AFTER_NANOS = 30_000_000_000L;

    private static final Map<ResolvedTexture, Mask> MASKS = new HashMap<>();

    private static int made;

    private GlowMasks() {}

    private static final class Mask {
        private final AbstractTexture source;
        /** The copy; null for a texture found to be drawn as it is, which {@link #texture} then is. */
        @Nullable
        private final ResourceLocation location;

        private final ResolvedTexture texture;
        private long drawn;

        private Mask(AbstractTexture source, @Nullable ResourceLocation location, ResolvedTexture texture) {
            this.source = source;
            this.location = location;
            this.texture = texture;
        }

        private void release(TextureManager textures) {
            if (location != null) {
                textures.release(location);
            }
        }
    }

    /** {@code glow}'s copy, or {@code glow} when it is not copied. A copy is whole: drawn without a texture matrix. */
    public static ResolvedTexture of(ResolvedTexture glow) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getOverlay() instanceof LoadingOverlay) {
            // a resource pack's picture is read again into the same texture object, which a copy cannot tell; none is
            // made until the reload is over, so none is made from what it replaced
            releaseAll();
            return glow;
        }
        TextureManager textures = minecraft.getTextureManager();
        AbstractTexture source = textures.getTexture(glow.texture());
        boolean atlas = source instanceof TextureAtlas;
        if (!atlas && !(source instanceof SimpleTexture) && !ESTextureCache.isFile(glow.texture())) {
            return glow;
        }
        Mask mask = MASKS.get(glow);
        if (mask == null || mask.source != source) {
            if (mask != null) {
                mask.release(textures);
            }
            mask = atlas ? ofSprite(glow, (TextureAtlas) source, textures) : make(glow, source, textures);
            MASKS.put(glow, mask);
        }
        mask.drawn = System.nanoTime();
        return mask.texture;
    }

    /** A texel with its alpha cleared when it glows less than {@link #DARK}; ABGR, as {@link NativeImage} holds it. */
    static int masked(int abgr) {
        int r = abgr & 0xFF;
        int g = (abgr >> 8) & 0xFF;
        int b = (abgr >> 16) & 0xFF;
        return Math.max(r, Math.max(g, b)) < DARK ? abgr & 0x00FFFFFF : abgr;
    }

    private static Mask make(ResolvedTexture glow, AbstractTexture source, TextureManager textures) {
        // unit 0, which every draw binds its own texture to: not one of a pack's samplers the active unit may be. Bound
        // past GlStateManager as well, which skips a bind it believes already made: Iris binds a pack's samplers by
        // unit, and reading back the wrong texture would go unnoticed. The new texture's upload below binds again
        // through it, so what it believes is true again after.
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, source.getId());
        int width = GlStateManager._getTexLevelParameter(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int height = GlStateManager._getTexLevelParameter(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        int minFilter = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER);
        int x0 = Mth.clamp(Math.round(glow.u0() * width), 0, width - 1);
        int y0 = Mth.clamp(Math.round(glow.v0() * height), 0, height - 1);
        int x1 = Mth.clamp(Math.round(glow.u1() * width), x0 + 1, width);
        int y1 = Mth.clamp(Math.round(glow.v1() * height), y0 + 1, height);
        boolean blur = glow.filter() == ResolvedTexture.Filter.AS_IS
                ? minFilter != GL11.GL_NEAREST
                        && minFilter != GL11.GL_NEAREST_MIPMAP_NEAREST
                        && minFilter != GL11.GL_NEAREST_MIPMAP_LINEAR
                : glow.filter() == ResolvedTexture.Filter.LINEAR;
        try (NativeImage whole = new NativeImage(width, height, false)) {
            whole.downloadTexture(0, false);
            return copy(source, whole, x0, y0, x1, y1, blur, textures);
        }
    }

    /** Off the picture the sprite was stitched from; one that is animated is drawn as it is. */
    private static Mask ofSprite(ResolvedTexture glow, TextureAtlas atlas, TextureManager textures) {
        for (TextureAtlasSprite sprite : atlas.getTextures().values()) {
            if (sprite.getU0() == glow.u0()
                    && sprite.getV0() == glow.v0()
                    && sprite.getU1() == glow.u1()
                    && sprite.getV1() == glow.v1()) {
                SpriteContents contents = sprite.contents();
                if (contents.getUniqueFrames().count() > 1) {
                    break;
                }
                boolean blur = glow.filter() == ResolvedTexture.Filter.LINEAR;
                return copy(
                        atlas, contents.getOriginalImage(), 0, 0, contents.width(), contents.height(), blur, textures);
            }
        }
        return new Mask(atlas, null, glow);
    }

    /** That part of {@code from}, {@link #masked}. */
    private static Mask copy(
            AbstractTexture source,
            NativeImage from,
            int x0,
            int y0,
            int x1,
            int y1,
            boolean blur,
            TextureManager textures) {
        NativeImage image = new NativeImage(x1 - x0, y1 - y0, false);
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                image.setPixelRGBA(x - x0, y - y0, masked(from.getPixelRGBA(x, y)));
            }
        }
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "pack_glow/" + made++);
        textures.register(location, new DynamicTexture(image));
        return new Mask(
                source,
                location,
                ResolvedTexture.of(location, blur ? ResolvedTexture.Filter.LINEAR : ResolvedTexture.Filter.NEAREST));
    }

    /** Lets go of every copy not drawn lately. Between frames. */
    static void sweep() {
        if (MASKS.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        MASKS.values().removeIf(mask -> {
            if (now - mask.drawn < RELEASE_AFTER_NANOS) {
                return false;
            }
            mask.release(textures);
            return true;
        });
    }

    static void releaseAll() {
        if (MASKS.isEmpty()) {
            return;
        }
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        for (Mask mask : MASKS.values()) {
            mask.release(textures);
        }
        MASKS.clear();
    }

    /** How many copies are kept. */
    public static int size() {
        return MASKS.size();
    }
}
