package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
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
 * <p>One source today, {@link TextureBinding#PLAYER_SKIN_ID}. The next ones — the block atlas, a
 * lightmap — register here, and a material naming a source this build does not have draws the
 * missing texture and says so once.
 */
public final class TextureSources {

    private static final Set<String> UNKNOWN_REPORTED = ConcurrentHashMap.newKeySet();

    private TextureSources() {
    }

    /**
     * @param host the entity wearing the mesh, or null — an editor preview, an asset tile
     * @return a texture the texture manager owns; never null
     */
    public static ResourceLocation resolve(TextureBinding binding, @Nullable Entity host) {
        if (binding.isEmpty()) {
            return MissingTextureAtlasSprite.getLocation();
        }
        if (binding.isPlayerSkin()) {
            return PlayerSkinTexture.resolve(host);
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
}
