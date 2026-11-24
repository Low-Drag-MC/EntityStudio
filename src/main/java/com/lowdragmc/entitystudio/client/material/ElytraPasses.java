package com.lowdragmc.entitystudio.client.material;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.runtime.material.EquippedElytraMaterial;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * What an {@link EquippedElytraMaterial} draws: vanilla's {@code ElytraLayer}, rule for rule, on the author's mesh.
 * Nothing unless the chest slot holds an elytra; then one pass with a player's own elytra picture, or their cape's when
 * they show it, or the elytra's own ({@code textures/entity/elytra.png}), cut out at 0.1 and both faces as
 * {@code armorCutoutNoCull}; and the glint over it when the item has one.
 */
public final class ElytraPasses implements MaterialPassProviders.Provider<EquippedElytraMaterial> {

    /** {@code ElytraLayer.WINGS_LOCATION}. */
    private static final ResourceLocation WINGS = ResourceLocation.withDefaultNamespace("textures/entity/elytra.png");

    private static final ResourceLocation ELYTRA_ITEM = BuiltInRegistries.ITEM.getKey(Items.ELYTRA);
    private static final int CACHE_LIMIT = 256;

    /** After the fields it is built from: the glint pass reads {@link #ELYTRA_ITEM}. */
    public static final ElytraPasses INSTANCE = new ElytraPasses();

    private final Map<ResourceLocation, MaterialPass> passes = new ConcurrentHashMap<>();
    private final MaterialPass glint = new MaterialPass(RuntimeMaterials.enchantGlint(), true, ELYTRA_ITEM);

    private ElytraPasses() {}

    @Override
    public void passes(EquippedElytraMaterial material, MaterialDrawContext context, Consumer<MaterialPass> out) {
        LivingEntity wearer = wearer(context);
        if (wearer == null) {
            return;
        }
        ItemStack stack = wearer.getItemBySlot(EquipmentSlot.CHEST);
        if (!stack.is(Items.ELYTRA)) {
            return;
        }
        ResourceLocation texture = WINGS;
        if (wearer instanceof AbstractClientPlayer player) {
            PlayerSkin skin = player.getSkin();
            if (skin.elytraTexture() != null) {
                texture = skin.elytraTexture();
            } else if (skin.capeTexture() != null && player.isModelPartShown(PlayerModelPart.CAPE)) {
                texture = skin.capeTexture();
            }
        }
        MaterialPass pass = passes.get(texture);
        if (pass == null) {
            if (passes.size() >= CACHE_LIMIT) {
                passes.clear();
            }
            pass = new MaterialPass(
                    MaterialData.defaultMaterial("elytra")
                            .withParam(
                                    BuiltinShaders.BASE_COLOR,
                                    MaterialValue.texture(TextureBinding.of(new GameTextureSource(texture))))
                            .withBlend(BlendMode.CUTOUT)
                            .withCutoff(0.1f)
                            .withTwoSided(true),
                    false,
                    ELYTRA_ITEM);
            passes.put(texture, pass);
        }
        out.accept(pass);
        if (material.showGlint() && stack.hasFoil()) {
            out.accept(glint);
        }
    }

    @Nullable
    private static LivingEntity wearer(MaterialDrawContext context) {
        if (context.host() instanceof LivingEntity living) {
            return living;
        }
        // a preview has no wearer: the person looking stands in, as for armor
        return context.preview() ? Minecraft.getInstance().player : null;
    }
}
