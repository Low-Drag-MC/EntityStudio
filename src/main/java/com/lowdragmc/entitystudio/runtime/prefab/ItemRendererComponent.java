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
     * <p>⚠️ {@link ItemStack#EMPTY} rather than null, and never null afterwards: "nothing chosen" is
     * a stack that draws nothing, so the inspector has something to show and no accessor has a null
     * to guard. The cost is that naming that constant from a field initialiser loads the item
     * registry as the component is constructed, so this type cannot be built in a JVM that never
     * bootstrapped Minecraft — see {@link ESComponent}'s note on field initialisers, and do not
     * construct the whole shipped set from a plain unit test.
     */
    @NonNull
    @Configurable(name = "entitystudio.renderer.item", tips = "entitystudio.renderer.item.tips")
    private ItemStack stack = ItemStack.EMPTY;

    @Override
    public String type() {
        return TYPE;
    }

    /** What the author chose, empty for "nothing chosen". ⚠️ Not a copy: do not write to it. */
    @NonNull
    public ItemStack stack() {
        return stack;
    }

    public void setStack(@NonNull ItemStack stack) {
        this.stack = stack;
    }

    /**
     * ⚠️ The null check is <b>not</b> redundant here, however it reads next to master's
     * {@code return stack;}. There the field is {@code @NonNull} and initialised to
     * {@link ItemStack#EMPTY}; here it is null until an author picks something, because naming that
     * constant from a field initialiser loads the item registry as the component is constructed.
     * Returning it raw would hand {@code ItemDrawer} a null to call {@code isEmpty()} on.
     */
    @Override
    public ItemStack stackFor(@Nullable Entity host) {
        return stack == null ? ItemStack.EMPTY : stack;
    }
}
