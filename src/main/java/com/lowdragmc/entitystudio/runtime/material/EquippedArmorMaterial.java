package com.lowdragmc.entitystudio.runtime.material;

import com.lowdragmc.entitystudio.core.material.MaterialType;
import com.lowdragmc.entitystudio.core.material.MaterialTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.item.ItemStack;

/**
 * <b>Whatever armor the wearer has on in one slot</b>, drawn on a mesh whose UVs follow vanilla's
 * armor texture layout — the built-in {@code es:equipped_armor} kind of material (design doc 48 §5.6).
 *
 * <p>What it draws is decided on the client, draw by draw, exactly as vanilla's
 * {@code HumanoidArmorLayer.renderArmorPiece} decides: nothing unless the slot holds armor for that
 * slot; one pass per layer of the armor's material, each with the texture and tint NeoForge's hooks
 * give it (a leather piece is two, its dyed base and its overlay); the trim's sprite; and the glint
 * when the item has one. The mesh is the author's — vanilla's armor model is not drawn.
 *
 * <p>The mesh's UVs are what vanilla's armor model has, normalised over the 64×32 sheet: {@code layer_1}
 * for the helmet, chestplate and boots, {@code layer_2} for the leggings, the left limbs mirrored onto the
 * right limbs' regions. Armor from a mod that replaces vanilla's model ({@code getGenericArmorModel},
 * GeckoLib) has a texture laid out for that model instead, and does not fit (doc 48 §8).
 */
public final class EquippedArmorMaterial extends ConfiguredMaterial {

    public static final MaterialType<EquippedArmorMaterial> TYPE = MaterialTypes.register(
            type("es:equipped_armor", EquippedArmorMaterial.class, EquippedArmorMaterial::new));

    @Configurable(name = "es.material.armor.slot", tips = "es.material.armor.slot.tip")
    private ArmorSlot slot = ArmorSlot.CHEST;

    @Configurable(name = "es.material.armor.show_trim", tips = "es.material.armor.show_trim.tip")
    private boolean showTrim = true;

    @Configurable(name = "es.material.armor.show_glint", tips = "es.material.armor.show_glint.tip")
    private boolean showGlint = true;

    /**
     * What a preview shows when the person at the keyboard has nothing in the slot — an editor has no
     * wearer, and the local player stands in for one. Never read in the world.
     */
    @Configurable(name = "es.material.armor.preview_item", tips = "es.material.armor.preview_item.tip")
    private ItemStack previewItem = ItemStack.EMPTY;

    public EquippedArmorMaterial() {
    }

    public EquippedArmorMaterial(ArmorSlot slot) {
        this.slot = slot;
    }

    @Override
    public MaterialType<?> materialType() {
        return TYPE;
    }

    public ArmorSlot slot() {
        return slot;
    }

    public boolean showTrim() {
        return showTrim;
    }

    public boolean showGlint() {
        return showGlint;
    }

    public ItemStack previewItem() {
        return previewItem == null ? ItemStack.EMPTY : previewItem;
    }

    public EquippedArmorMaterial withPreviewItem(ItemStack stack) {
        EquippedArmorMaterial copy = (EquippedArmorMaterial) copy();
        copy.previewItem = stack == null ? ItemStack.EMPTY : stack.copy();
        return copy;
    }

    public EquippedArmorMaterial withShowTrim(boolean show) {
        EquippedArmorMaterial copy = (EquippedArmorMaterial) copy();
        copy.showTrim = show;
        return copy;
    }

    public EquippedArmorMaterial withShowGlint(boolean show) {
        EquippedArmorMaterial copy = (EquippedArmorMaterial) copy();
        copy.showGlint = show;
        return copy;
    }
}
