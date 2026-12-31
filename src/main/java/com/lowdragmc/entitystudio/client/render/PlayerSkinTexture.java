package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The engine texture source {@link com.lowdragmc.entitystudio.core.material.TextureBinding#PLAYER_SKIN}: the
 * wearer's own skin on a player, the local player's on everything else.
 *
 * <p>Resolution needs an entity, which is why this is not a name in {@link ESTextureCache}: the same material on two
 * players is two textures. A player host answers with its own skin, which the skin manager already holds, so nothing
 * is loaded or released here. Anything else (a mob wearing the prefab, a {@code studio_entity}, no host in the
 * editor's preview or an asset tile) answers with the skin of the person looking, so the prefab reads as "me" on
 * every machine. Dressing a non-player in the default skin its UUID picks was rejected: it made a mob look like a
 * stranger on every client at once.
 *
 * <p>Never enters {@code ESTextureCache}: its {@code clear()} releases every location it holds, and releasing a skin
 * would pull it out from under vanilla's own player renderer.
 *
 * <p>A slim-armed skin ({@code PlayerSkin.Model.SLIM}) draws on whatever arms the mesh has. Vanilla swaps the whole
 * model; a mesh is one geometry, so a 4-pixel arm on a 3-pixel skin shows one stretched column. The mesh's author
 * decides which arm to model.
 */
public final class PlayerSkinTexture {

    private static final ResourceLocation STEVE =
            ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
    private static final ResourceLocation ALEX =
            ResourceLocation.withDefaultNamespace("textures/entity/player/slim/alex.png");

    private PlayerSkinTexture() {}

    /**
     * Resolves for a material draw: in an editor preview, respects a {@link PlayerSkinComponent}'s preview skin
     * override so the texture always matches the wide/slim arms it shows; otherwise falls back to {@link #resolve(Entity)}.
     */
    public static ResourceLocation resolve(MaterialDrawContext context) {
        if (context.preview() && context.owner() != null) {
            for (ESObject node = context.owner(); node != null; node = node.parent()) {
                PlayerSkinComponent skin = node.getComponent(PlayerSkinComponent.class);
                if (skin != null && skin.isEnabled()) {
                    if (skin.previewSkin() == PlayerSkinComponent.PreviewSkin.WIDE) {
                        return STEVE;
                    }
                    if (skin.previewSkin() == PlayerSkinComponent.PreviewSkin.SLIM) {
                        return ALEX;
                    }
                    break;
                }
            }
        }
        return resolve(context.host());
    }

    /**
     * @param host the entity wearing the mesh, or null when there is none
     * @return a texture the texture manager already owns; never the missing texture
     */
    public static ResourceLocation resolve(@Nullable Entity host) {
        PlayerSkin skin = skinOn(host);
        return skin != null ? skin.texture() : DefaultPlayerSkin.getDefaultTexture();
    }

    /** Whose skin {@code host} is drawn in, the arms to go with it included; null with no player here at all. */
    @Nullable
    public static PlayerSkin skinOn(@Nullable Entity host) {
        AbstractClientPlayer player = host instanceof AbstractClientPlayer own ? own : Minecraft.getInstance().player;
        return player == null ? null : player.getSkin();
    }
}
