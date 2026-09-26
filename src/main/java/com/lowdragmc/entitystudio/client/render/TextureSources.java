package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Turns a material's {@link TextureBinding} into the texture a draw binds.
 *
 * <p>Three kinds of binding, three answers: nothing → the missing texture (what an untextured
 * material has always drawn); a name → {@link ESTextureCache}, the import's texture files; an
 * <b>engine source</b> → whatever the game supplies for that id at this moment for this body.
 * The last is asked per draw and never cached by name, because the same binding on two bodies is
 * two textures.
 *
 * <p>Three sources today, {@link TextureBinding#PLAYER_SKIN_ID}, {@link TextureBinding#WORLD_UI_ID} and
 * {@link TextureBinding#WHITE_ID}.
 * The next ones — the block atlas, a lightmap — go here, and a material naming a source this build
 * does not have draws the missing texture and says so once.
 */
public final class TextureSources {

    private static final Set<String> UNKNOWN_REPORTED = ConcurrentHashMap.newKeySet();

    private TextureSources() {
    }

    /** What a World UI source shows before its first picture exists: nothing, rather than the missing texture for a frame. */
    private static final ResourceLocation NO_PICTURE_YET =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "world_ui_no_picture");
    private static boolean noPictureRegistered;

    /** {@link TextureBinding#WHITE}: one white pixel, so the draw's colour is its tint. */
    private static final ResourceLocation WHITE = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "white");
    private static boolean whiteRegistered;

    private static ResourceLocation white() {
        if (!whiteRegistered) {
            NativeImage pixel = new NativeImage(1, 1, true);
            pixel.setPixelRGBA(0, 0, 0xFFFFFFFF);
            Minecraft.getInstance().getTextureManager().register(WHITE, new DynamicTexture(pixel));
            whiteRegistered = true;
        }
        return WHITE;
    }

    /**
     * @param host  the entity wearing the mesh, or null — an editor preview, an asset tile
     * @param owner the object the renderer is on, or null where there is none — an asset tile
     * @return a texture the texture manager owns; never null
     */
    public static ResourceLocation resolve(TextureBinding binding, @Nullable Entity host, @Nullable ESObject owner) {
        if (binding.isEmpty()) {
            return MissingTextureAtlasSprite.getLocation();
        }
        if (binding.isPlayerSkin()) {
            return PlayerSkinTexture.resolve(host);
        }
        if (binding.isWorldUi()) {
            return worldUi(owner);
        }
        if (binding.isWhite()) {
            return white();
        }
        if (binding.isEngineSource()) {
            if (UNKNOWN_REPORTED.add(binding.ref())) {
                EntityStudio.LOGGER.warn("[es] a material binds the engine texture source '{}', which this build does not have",
                        binding.ref());
            }
            return MissingTextureAtlasSprite.getLocation();
        }
        return ESTextureCache.get(binding.ref());
    }

    /**
     * The picture of the World UI on the renderer's own object. Asking for it is a sighting, which is
     * what keeps a World UI with no surface of its own redrawn while a mesh shows it.
     *
     * <p>An object with no World UI is a mistake worth seeing, so it draws the missing texture. No
     * object at all (an asset tile), or a World UI whose first picture is a frame away, draws nothing.
     */
    private static ResourceLocation worldUi(@Nullable ESObject owner) {
        WorldUIComponent ui = owner == null ? null : owner.getComponent(WorldUIComponent.class);
        if (owner != null && ui == null) {
            return MissingTextureAtlasSprite.getLocation();
        }
        ResourceLocation picture = ui == null ? null : ui.renderTarget();
        if (picture != null) {
            return picture;
        }
        if (!noPictureRegistered) {
            NativeImage clear = new NativeImage(1, 1, true);
            clear.setPixelRGBA(0, 0, 0);
            Minecraft.getInstance().getTextureManager().register(NO_PICTURE_YET, new DynamicTexture(clear));
            noPictureRegistered = true;
        }
        return NO_PICTURE_YET;
    }
}
