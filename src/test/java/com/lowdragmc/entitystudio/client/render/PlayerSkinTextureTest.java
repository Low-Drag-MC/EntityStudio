package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/** Preview skin override resolution in {@link PlayerSkinTexture#resolve(MaterialDrawContext)}. */
class PlayerSkinTextureTest {

    @Test
    void editorPreviewUsesSteveOrAlexTextureMatchingPlayerSkinComponentOnAncestor() {
        // Mirror PreviewRig's hierarchy: Preview -> Player (with PlayerSkinComponent) -> body mesh
        ESObject previewRoot = new ESObject("Preview");
        ESObject player = new ESObject("Player");
        ESObject body = new ESObject("body");
        previewRoot.addChild(player);
        player.addChild(body);
        PlayerSkinComponent skin = player.addComponent(new PlayerSkinComponent());

        MaterialDrawContext ctx = new MaterialDrawContext(null, body, true);

        skin.setPreviewSkin(PlayerSkinComponent.PreviewSkin.WIDE);
        assertEquals(
                ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png"),
                PlayerSkinTexture.resolve(ctx));

        skin.setPreviewSkin(PlayerSkinComponent.PreviewSkin.SLIM);
        assertEquals(
                ResourceLocation.withDefaultNamespace("textures/entity/player/slim/alex.png"),
                PlayerSkinTexture.resolve(ctx));
    }
}
