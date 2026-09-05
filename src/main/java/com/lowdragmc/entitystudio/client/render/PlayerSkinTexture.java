package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.material.MaterialData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The player's own skin as a material's base color texture — what {@link MaterialData#PLAYER_SKIN}
 * resolves to.
 *
 * <p>Resolution needs an entity, which is why this is not a name in {@link ESTextureCache}: the same
 * material on two players is two textures. A player host answers with its own skin — the one the
 * skin manager already holds, so nothing is loaded here and nothing is ever released. Any other host
 * gets the default skin its UUID picks, exactly as vanilla dresses a player it has no profile for.
 * With no host at all — the editor's preview, an asset tile — the local player stands in, so the
 * editor shows what the game will show the person looking at it.
 *
 * <p>⚠️ Never enters {@code ESTextureCache}. Its {@code clear()} releases every location it holds,
 * and releasing a skin texture would pull it out from under vanilla's own player renderer.
 *
 * <p>⚠️ A slim-armed skin ({@code PlayerSkin.Model.SLIM}) draws on whatever arms the mesh has.
 * Vanilla swaps the whole model for those; a mesh is one geometry, so a 4-pixel arm on a 3-pixel
 * skin shows one stretched column. The author of the mesh decides which arm to model, as they do for
 * any character.
 */
public final class PlayerSkinTexture {

    private PlayerSkinTexture() {
    }

    /**
     * @param host the entity wearing the mesh, or null when there is none
     * @return a texture the texture manager already owns; never the missing texture
     */
    public static ResourceLocation resolve(@Nullable Entity host) {
        if (host instanceof AbstractClientPlayer player) {
            return player.getSkin().texture();
        }
        if (host != null) {
            return DefaultPlayerSkin.get(host.getUUID()).texture();
        }
        LocalPlayer local = Minecraft.getInstance().player;
        return local != null ? local.getSkin().texture() : DefaultPlayerSkin.getDefaultTexture();
    }
}
