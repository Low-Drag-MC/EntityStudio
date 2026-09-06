package com.lowdragmc.entitystudio.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The engine texture source {@link com.lowdragmc.entitystudio.core.material.TextureBinding#PLAYER_SKIN}:
 * <b>the wearer's own skin on a player, the local player's on everything else.</b>
 *
 * <p>Resolution needs an entity, which is why this is not a name in {@link ESTextureCache}: the same
 * material on two players is two textures. A player host answers with its own skin — the one the
 * skin manager already holds, so nothing is loaded here and nothing is ever released. Anything
 * that is not a player — a mob wearing the prefab, a {@code studio_entity}, no host at all in the
 * editor's preview or an asset tile — answers with the skin of the person looking, so the same
 * prefab reads as "me" on every machine and as "them" only on the player it belongs to. (The first
 * version dressed a non-player host in the default skin its UUID picks, Steve or Alex; that made a
 * mob in the built-in material look like a stranger on every client at once.)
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
        LocalPlayer local = Minecraft.getInstance().player;
        return local != null ? local.getSkin().texture() : DefaultPlayerSkin.getDefaultTexture();
    }
}
