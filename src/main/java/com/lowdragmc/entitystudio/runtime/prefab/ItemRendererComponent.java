package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import lombok.NonNull;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Draws <b>one item the author chose</b> at its object's transform — a torch on a belt, a lantern on
 * a hook. The stack is part of the prefab, so every entity spawned from it carries the same one,
 * which is the whole difference from {@link InventoryRendererComponent}.
 */
public class ItemRendererComponent extends ItemRendererBase {

    public static final String TYPE = "item_renderer";

    /**
     * ⚠️ Persisted <b>with its data components</b> — damage, enchantments, a custom name. A glowing
     * sword and a plain one are different pictures, and an inspector that could only pick an item
     * could not author the first.
     *
     * <p>⚠️ Null rather than {@link ItemStack#EMPTY}: naming that constant from a field initialiser
     * would load the item registry as the component is constructed — see {@link ESComponent}'s note
     * on field initialisers.
     */
    @NonNull
    @Configurable(name = "entitystudio.renderer.item", tips = "entitystudio.renderer.item.tips")
    private ItemStack stack = ItemStack.EMPTY;

    @Override
    public String type() {
        return TYPE;
    }

    /** What the author chose, or null for "nothing chosen". ⚠️ Not a copy: do not write to it. */
    @NonNull
    public ItemStack stack() {
        return stack;
    }

    public void setStack(@NonNull ItemStack stack) {
        this.stack = stack;
    }

    @Override
    public ItemStack stackFor(@Nullable Entity host) {
        return stack == null ? ItemStack.EMPTY : stack;
    }
}
