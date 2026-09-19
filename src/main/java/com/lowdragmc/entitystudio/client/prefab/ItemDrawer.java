package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent;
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

    private ItemDrawer() {
    }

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
        VanillaDrawing.drawItem(context, stack, component.displayContext(),
                owner.transform().localToWorld(), host);
    }
}
