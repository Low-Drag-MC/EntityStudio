package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * What the two item renderers share: <b>a display context, and one question about where the stack
 * comes from.</b>
 *
 * <p>The geometry is Minecraft's own — an item model, with its overrides, its enchantment glint and
 * whatever custom renderer its mod gave it — so none of this mod's mesh pipeline is involved and
 * none of its settings apply. There is no instancing question and no deformation question: there is
 * one submission through the frame's vanilla buffer, exactly as a held item makes.
 *
 * <p><b>There is no draw here</b>, for the same reason {@link MeshRendererBase} has none: a renderer
 * is a fact about an object that both sides know, and drawing is a client-only consequence living in
 * {@code client/prefab/ItemDrawer}.
 */
public abstract class ItemRendererBase extends ESComponent {

    /**
     * Which of the item model's authored transforms to apply before drawing.
     *
     * <p>Defaults to {@code none}, which is the identity: the item is drawn at unit size, centred on
     * this object's origin, facing the way the model was authored. That makes the object's own
     * transform the whole of where the item ends up, which is the tool an author actually has —
     * every other value folds in a rotation and a scale Minecraft chose for a context this is not.
     *
     * <p>{@code thirdperson_righthand} is the one worth knowing about: it is what a held item looks
     * like in the world, proportions included, and is what to pick when the object hangs off a hand.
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
     * The stack to draw this frame — {@link ItemStack#EMPTY} to draw nothing, which is ordinary.
     *
     * @param host the entity wearing this tree, or null. Null in the editor, where the drawer
     *             substitutes the local player so that there is something to look at.
     */
    public abstract ItemStack stackFor(@Nullable Entity host);
}
