package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.client.render.PlayerSkinTexture;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/** What only the client knows about a player's looks, for {@link PlayerSkinComponent}. */
public final class ClientPlayerSkins implements PlayerSkinComponent.Viewer {

    public static final ClientPlayerSkins INSTANCE = new ClientPlayerSkins();

    private ClientPlayerSkins() {}

    @Override
    public boolean slimArms(Entity wearer) {
        PlayerSkin worn = PlayerSkinTexture.skinOn(wearer);
        return worn != null && worn.model() == PlayerSkin.Model.SLIM;
    }

    /**
     * Vanilla's {@code LivingEntityRenderer}: an invisible body is not drawn for anybody it is invisible to; a teammate
     * who can see friendly invisibles sees it (vanilla draws that one see-through, this draws it whole).
     */
    @Override
    public boolean bodyHidden(Entity wearer) {
        var viewer = Minecraft.getInstance().player;
        return wearer.isInvisible() && (viewer == null || wearer.isInvisibleTo(viewer));
    }

    @Override
    @Nullable
    public Entity previewWearer() {
        return Minecraft.getInstance().player;
    }
}
