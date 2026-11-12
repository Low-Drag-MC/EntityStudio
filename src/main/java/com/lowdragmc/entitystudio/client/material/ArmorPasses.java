package com.lowdragmc.entitystudio.client.material;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.util.Colors;
import com.lowdragmc.entitystudio.runtime.material.AtlasSpriteSource;
import com.lowdragmc.entitystudio.runtime.material.EquippedArmorMaterial;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.armortrim.ArmorTrim;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import org.jetbrains.annotations.Nullable;

/**
 * What an {@link EquippedArmorMaterial} draws: <b>vanilla's {@code HumanoidArmorLayer.renderArmorPiece},
 * rule for rule</b>, on the author's mesh instead of vanilla's armor model (design doc 48 §3.1, §5.6).
 *
 * <ol>
 *   <li>Nothing unless the slot holds an {@link ArmorItem} for that slot.</li>
 *   <li>One pass per layer of the armor's material — a leather piece's dyed base and its overlay, a
 *       mod's as many as it declares — each with the texture {@code ClientHooks.getArmorTexture} gives
 *       it and the tint {@code IClientItemExtensions.getArmorLayerTintColor} gives it; a tint of 0 skips
 *       the layer. Cutout at 0.1, both faces, as {@code armorCutoutNoCull}.</li>
 *   <li>The trim: its sprite on the armor trims sheet, the mesh's UVs mapped onto the sprite as
 *       {@code TextureAtlasSprite.wrap} maps vanilla's; a decal pattern only where the armor already is.</li>
 *   <li>The glint, when the item has one, as an overlay.</li>
 * </ol>
 *
 * The leggings read the inner model's {@code _layer_2} texture, everything else {@code _layer_1}. A shader
 * pack is told which item each pass is, as Iris tells it around vanilla's own armor.
 */
public final class ArmorPasses implements MaterialPassProviders.Provider<EquippedArmorMaterial> {

    public static final ArmorPasses INSTANCE = new ArmorPasses();

    /**
     * The passes met so far — each layer's (texture, tint) and each trim sprite, with the item a pack is
     * told it is — so drawing the same armor again makes nothing, and a crowd in iron armor draws one
     * material, which is what lets it batch. Bounded: a world of hand-dyed leather would otherwise keep
     * every colour it ever saw.
     */
    private final Map<PassKey, MaterialPass> layers = new ConcurrentHashMap<>();

    private final Map<PassKey, MaterialPass> trims = new ConcurrentHashMap<>();
    private final Map<ResourceLocation, MaterialPass> glints = new ConcurrentHashMap<>();
    /** The item a pack is told a trim is, by the trim material's asset name. */
    private final Map<String, ResourceLocation> trimItems = new ConcurrentHashMap<>();

    private static final int CACHE_LIMIT = 512;
    private static final ThreadLocal<PassKey> LOOKUP = ThreadLocal.withInitial(PassKey::new);
    private final MaterialData glint = RuntimeMaterials.enchantGlint();

    private ArmorPasses() {}

    @Override
    public void passes(EquippedArmorMaterial material, MaterialDrawContext context, Consumer<MaterialPass> out) {
        ItemStack stack = stackFor(material, context);
        if (!(stack.getItem() instanceof ArmorItem armor)
                || armor.getEquipmentSlot() != material.slot().equipment()) {
            return;
        }
        LivingEntity wearer = wearer(context);
        boolean inner = material.slot().innerModel();
        Holder<ArmorMaterial> armorMaterial = armor.getMaterial();
        ResourceLocation item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        IClientItemExtensions extensions = IClientItemExtensions.of(stack);
        int fallbackColor = extensions.getDefaultDyeColor(stack);
        List<ArmorMaterial.Layer> materialLayers = armorMaterial.value().layers();
        for (int i = 0; i < materialLayers.size(); i++) {
            ArmorMaterial.Layer layer = materialLayers.get(i);
            // vanilla always has a wearer here; a preview with nobody to stand in gets vanilla's own answer
            int tint = wearer != null
                    ? extensions.getArmorLayerTintColor(stack, wearer, layer, i, fallbackColor)
                    : layer.dyeable() ? fallbackColor : 0xFFFFFFFF;
            if (tint == 0) {
                continue;
            }
            ResourceLocation texture = ClientHooks.getArmorTexture(
                    wearer, stack, layer, inner, material.slot().equipment());
            out.accept(layerPass(texture, tint, item));
        }
        ArmorTrim trim = material.showTrim() ? stack.get(DataComponents.TRIM) : null;
        if (trim != null) {
            ResourceLocation sprite = inner ? trim.innerTexture(armorMaterial) : trim.outerTexture(armorMaterial);
            // Iris's MixinHumanoidArmorLayer#changeTrimTemp names a trim this way for the pack
            ResourceLocation trimItem = trimItems.computeIfAbsent(
                    trim.material().value().assetName(), name -> ResourceLocation.withDefaultNamespace("trim_" + name));
            out.accept(trimPass(sprite, trim.pattern().value().decal(), trimItem));
        }
        if (material.showGlint() && stack.hasFoil()) {
            // the armor's own item, as Iris keeps it set through vanilla's glint
            MaterialPass glintPass = glints.get(item);
            if (glintPass == null) {
                glintPass = new MaterialPass(glint, true, item);
                glints.put(item, glintPass);
            }
            out.accept(glintPass);
        }
    }

    /** The wearer's stack in the slot — in a preview with nothing there, the material's preview item. */
    private static ItemStack stackFor(EquippedArmorMaterial material, MaterialDrawContext context) {
        LivingEntity wearer = wearer(context);
        ItemStack worn = wearer == null
                ? ItemStack.EMPTY
                : wearer.getItemBySlot(material.slot().equipment());
        if (worn.isEmpty() && context.preview()) {
            return material.previewItem();
        }
        return worn;
    }

    @Nullable
    private static LivingEntity wearer(MaterialDrawContext context) {
        if (context.host() instanceof LivingEntity living) {
            return living;
        }
        // an asset tile has no object and no wearer: the person looking stands in, as in any preview
        return context.preview() ? Minecraft.getInstance().player : null;
    }

    private MaterialPass layerPass(ResourceLocation texture, int argb, ResourceLocation item) {
        PassKey lookup = LOOKUP.get().set(texture, argb, item);
        MaterialPass pass = layers.get(lookup);
        if (pass == null) {
            if (layers.size() >= CACHE_LIMIT) {
                layers.clear();
            }
            pass = new MaterialPass(
                    MaterialData.defaultMaterial("armor_layer")
                            .withParam(
                                    BuiltinShaders.BASE_COLOR,
                                    MaterialValue.texture(TextureBinding.of(new GameTextureSource(texture))))
                            .withParam(BuiltinShaders.TINT, MaterialValue.color(Colors.rgbaArray(argb)))
                            .withBlend(BlendMode.CUTOUT)
                            .withCutoff(0.1f)
                            .withTwoSided(true),
                    false,
                    item);
            layers.put(lookup.copy(), pass);
        }
        return pass;
    }

    private MaterialPass trimPass(ResourceLocation sprite, boolean decal, ResourceLocation item) {
        PassKey lookup = LOOKUP.get().set(sprite, decal ? 1 : 0, item);
        MaterialPass pass = trims.get(lookup);
        if (pass == null) {
            if (trims.size() >= CACHE_LIMIT) {
                trims.clear();
            }
            pass = new MaterialPass(
                    MaterialData.defaultMaterial("armor_trim")
                            .withShader(decal ? BuiltinShaders.LIT_DECAL_ID : BuiltinShaders.LIT_ID)
                            .withParam(
                                    BuiltinShaders.BASE_COLOR,
                                    MaterialValue.texture(
                                            TextureBinding.of(new AtlasSpriteSource(Sheets.ARMOR_TRIMS_SHEET, sprite))))
                            .withBlend(BlendMode.CUTOUT)
                            .withCutoff(0.1f)
                            .withTwoSided(true),
                    false,
                    item);
            trims.put(lookup.copy(), pass);
        }
        return pass;
    }

    /**
     * A cache key: a texture, a number (a layer's tint, a trim's decal flag) and an item. Looked up with a
     * reused instance per thread, so a hit makes nothing; only a stored key is a fresh copy.
     */
    private static final class PassKey {
        private ResourceLocation texture;
        private int value;
        private ResourceLocation item;

        PassKey set(ResourceLocation texture, int value, ResourceLocation item) {
            this.texture = texture;
            this.value = value;
            this.item = item;
            return this;
        }

        PassKey copy() {
            return new PassKey().set(texture, value, item);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof PassKey other
                    && value == other.value
                    && texture.equals(other.texture)
                    && item.equals(other.item);
        }

        @Override
        public int hashCode() {
            return (texture.hashCode() * 31 + value) * 31 + item.hashCode();
        }
    }
}
