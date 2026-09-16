package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Draws <b>one item the author chose</b> at its object's transform.
 *
 * <p>The prop case: a torch on a belt, a lantern on a hook, a potion bottle on a shelf. The stack is
 * part of the prefab, so every entity spawned from it carries the same one — which is the whole
 * difference from {@link InventoryRendererComponent}, whose stack is whatever the wearer happens to
 * be carrying.
 *
 * <p>{@code allowsMultiple}: an object may carry several, as it may carry several FX players. They
 * would draw on top of each other at the same transform, which is the author's business.
 */
public class ItemRendererComponent extends ItemRendererBase {

    public static final String TYPE = "item_renderer";

    /**
     * ⚠️ Persisted <b>with its data components</b> — the count, the damage, the enchantments, a
     * custom name. That is deliberate: a glowing enchanted sword and a plain one are different
     * pictures, and an inspector that could only pick an item would be unable to author the first.
     *
     * <p>⚠️ Null rather than {@link ItemStack#EMPTY}, which is what it looks like it should be:
     * naming that constant from a field initialiser would load the item registry when the component
     * is constructed — see {@link ESComponent}'s note on field initialisers. LDLib2 persists and
     * restores a null field as one, so nothing is lost by saying so.
     */
    @Nullable
    @Configurable(name = "entitystudio.renderer.item", tips = "entitystudio.renderer.item.tips")
    private ItemStack stack;

    @Override
    public String type() {
        return TYPE;
    }

    /** What the author chose, or null for "nothing chosen". ⚠️ Not a copy: do not write to it. */
    @Nullable
    public ItemStack stack() {
        return stack;
    }

    public void setStack(@Nullable ItemStack stack) {
        this.stack = stack;
    }

    @Override
    public ItemStack stackFor(@Nullable Entity host) {
        return stack == null ? ItemStack.EMPTY : stack;
    }
}
