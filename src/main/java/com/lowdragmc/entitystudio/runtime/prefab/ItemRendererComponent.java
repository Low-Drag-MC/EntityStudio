package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.script.ScriptProperty;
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
     * <b>The item it draws</b>, with its data components — damage, enchantments, a custom name: a glowing sword and a
     * plain one are different pictures. Empty draws nothing. A script reads and writes a copy, so a graph holding it
     * can change it without changing what is drawn.
     */
    // ⚠️ Persisted with its data components, or an inspector that could only pick an item could not author the glowing
    // sword. ⚠️ ItemStack.EMPTY rather than null, and never null afterwards: "nothing chosen" is a stack that draws
    // nothing, so the inspector has something to show and no accessor has a null to guard. The cost is that naming that
    // constant from a field initialiser loads the item registry as the component is constructed, so this type cannot be
    // built in a JVM that never bootstrapped Minecraft — see ESComponent's note on field initialisers, and do not
    // construct the whole shipped set from a plain unit test.
    @NonNull
    @Configurable(name = "entitystudio.renderer.item", tips = "entitystudio.renderer.item.tips")
    @ScriptProperty(name = "item", getter = "itemCopy", setter = "setItemCopy", category = "es_rendering")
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

    /** The item it draws as a script reads it: a copy, so a graph holding it cannot change what is drawn. */
    public ItemStack itemCopy() {
        return stack.copy();
    }

    public void setItemCopy(@Nullable ItemStack item) {
        this.stack = item == null ? ItemStack.EMPTY : item.copy();
    }

    @Override
    public ItemStack stackFor(@Nullable Entity host) {
        return stack;
    }
}
