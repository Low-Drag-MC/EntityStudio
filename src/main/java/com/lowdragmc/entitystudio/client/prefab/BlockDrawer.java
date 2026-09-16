package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;

/**
 * Draws a block state at its object's transform — the client half of {@link BlockRendererComponent}.
 */
public final class BlockDrawer implements IComponentDrawer<BlockRendererComponent> {

    public static final BlockDrawer INSTANCE = new BlockDrawer();

    private BlockDrawer() {
    }

    @Override
    public void draw(BlockRendererComponent component, PrefabRenderContext context) {
        var owner = component.owner();
        if (owner != null) {
            VanillaDrawing.drawBlock(context, component.blockState(),
                    owner.transform().localToWorld());
        }
    }
}
