package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ItemRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent;
import net.minecraft.world.entity.Entity;

/**
 * Draws an item at its object's transform — the client half of {@link ItemRendererComponent} and of
 * {@link InventoryRendererComponent}.
 *
 * <p>One drawer for both, registered against both types: they differ only in the answer to "which
 * stack", which is {@link ItemRendererBase#stackFor}, and a second class here would be the same six
 * lines with a different import.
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
        Entity host = VanillaDrawing.hostFor(component);
        VanillaDrawing.drawItem(context, component.stackFor(host), component.displayContext(),
                owner.transform().localToWorld(), host);
    }
}
