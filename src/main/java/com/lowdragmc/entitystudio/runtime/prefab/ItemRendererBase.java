package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * What the two item renderers share: <b>a display context, and one question about where the stack
 * comes from.</b> None of this mod's mesh pipeline is involved — see {@code client/prefab/
 * VanillaDrawing}, which is also where the drawing lives.
 */
public abstract class ItemRendererBase extends ESComponent {

    /**
     * Which of the item model's authored transforms to apply first.
     *
     * <p>⚠️ {@code none} by default, which is the identity — unit size, centred here, the model's own
     * facing. That makes this object's transform the whole of where the item ends up, which is the
     * tool an author has; every other value folds in a rotation and a scale Minecraft chose for a
     * context this is not. {@code thirdperson_righthand} is the one worth knowing about: it is what
     * a held item looks like in the world.
     */
    @Configurable(name = "entitystudio.renderer.display_context",
            tips = "entitystudio.renderer.display_context.tips")
    private ItemDisplayContext displayContext = ItemDisplayContext.NONE;

    public ItemDisplayContext displayContext() {
        return displayContext;
    }

    public void setDisplayContext(ItemDisplayContext context) {
        this.displayContext = context == null ? ItemDisplayContext.NONE : context;
    }

    /**
     * The stack to draw this frame, or {@link ItemStack#EMPTY}.
     *
     * @param host the entity wearing this tree, or null — see {@code VanillaDrawing.hostFor}
     */
    public abstract ItemStack stackFor(@Nullable Entity host);
}
