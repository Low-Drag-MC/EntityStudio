package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ItemDisplay;
import com.lowdragmc.entitystudio.runtime.prefab.ItemRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent;

/**
 * Draws an item at its object's transform — the client half of {@link ItemRendererComponent} and of
 * {@link InventoryRendererComponent}.
 *
 * <p>One drawer for both: they differ only in the answer to {@link ItemRendererBase#stackFor}.
 */
public final class ItemDrawer implements IComponentDrawer<ItemRendererBase> {

    public static final ItemDrawer INSTANCE = new ItemDrawer();

    private ItemDrawer() {}

    @Override
    public void draw(ItemRendererBase component, PrefabRenderContext context) {
        var owner = component.owner();
        if (owner == null) {
            return;
        }
        var host = VanillaDrawing.hostFor(component);
        var stack = component.stackFor(host);
        if (stack.isEmpty()) {
            return;
        }
        if (component.displayContext() == ItemDisplay.WORN_ON_HEAD) {
            VanillaDrawing.drawWornOnHead(context, stack, owner.transform().localToWorld(), host);
            return;
        }
        VanillaDrawing.drawItem(
                context,
                stack,
                component.displayContextOn(host),
                owner.transform().localToWorld(),
                host);
    }

    /**
     * A block either way round its object: an item model is a block's size, and its display transform moves and
     * scales it by less than that — vanilla keeps no bounds of a model to ask.
     */
    @Override
    public boolean bounds(ItemRendererBase component, RenderBox out) {
        var owner = component.owner();
        if (owner != null) {
            out.add(owner.transform().localToWorld(), -1f, -1f, -1f, 1f, 1f, 1f);
        }
        return true;
    }

    /** Nothing but its object's place: the same box whatever the item. */
    @Override
    public Object boundsInputs(ItemRendererBase component) {
        return this;
    }
}
