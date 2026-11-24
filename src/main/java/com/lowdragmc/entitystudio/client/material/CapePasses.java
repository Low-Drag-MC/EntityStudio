package com.lowdragmc.entitystudio.client.material;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.material.PlayerCapeMaterial;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * What a {@link PlayerCapeMaterial} draws: vanilla's {@code CapeLayer}, rule for rule, on the author's mesh. Nothing on
 * an invisible wearer, nor when the cape's owner has switched it off, has none, or the wearer has an elytra on (which
 * wears the cape's picture); otherwise the cape, opaque and culled, as {@code entitySolid}.
 *
 * <p>The cape is a player's: on anything else, and in a preview, the person looking lends theirs, as the player skin
 * material lends their skin.
 */
public final class CapePasses implements MaterialPassProviders.Provider<PlayerCapeMaterial> {

    public static final CapePasses INSTANCE = new CapePasses();

    /** One pass per cape picture met: every player in the same cape draws one material. */
    private final Map<ResourceLocation, MaterialPass> passes = new ConcurrentHashMap<>();

    private static final int CACHE_LIMIT = 256;

    private CapePasses() {}

    @Override
    public void passes(PlayerCapeMaterial material, MaterialDrawContext context, Consumer<MaterialPass> out) {
        if (context.host() != null && context.host().isInvisible()) {
            return;
        }
        AbstractClientPlayer owner = owner(context);
        if (owner == null || !owner.isModelPartShown(PlayerModelPart.CAPE)) {
            return;
        }
        ResourceLocation cape = owner.getSkin().capeTexture();
        if (cape == null) {
            return;
        }
        LivingEntity wearer = context.host() instanceof LivingEntity living ? living : owner;
        if (wearer.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
            return;
        }
        MaterialPass pass = passes.get(cape);
        if (pass == null) {
            if (passes.size() >= CACHE_LIMIT) {
                passes.clear();
            }
            pass = MaterialPass.of(MaterialData.defaultMaterial("player_cape")
                    .withParam(
                            BuiltinShaders.BASE_COLOR,
                            MaterialValue.texture(TextureBinding.of(new GameTextureSource(cape))))
                    .withBlend(BlendMode.OPAQUE));
            passes.put(cape, pass);
        }
        out.accept(pass);
    }

    /** Whose cape: the wearer's on a player, the person looking's on anything else. */
    @Nullable
    private static AbstractClientPlayer owner(MaterialDrawContext context) {
        if (context.host() instanceof AbstractClientPlayer player) {
            return player;
        }
        return Minecraft.getInstance().player;
    }
}
