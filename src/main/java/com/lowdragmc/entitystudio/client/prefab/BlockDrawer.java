package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;

/**
 * Draws a block state at its object's transform — the client half of {@link BlockRendererComponent}.
 */
public final class BlockDrawer implements IComponentDrawer<BlockRendererComponent> {

    public static final BlockDrawer INSTANCE = new BlockDrawer();

    private BlockDrawer() {}

    @Override
    public void draw(BlockRendererComponent component, PrefabRenderContext context) {
        var owner = component.owner();
        if (owner != null) {
            VanillaDrawing.drawBlock(
                    context, component.blockState(), owner.transform().localToWorld(), component.lightSampling());
        }
    }

    /** The block's cube, centred on its object as it is drawn. */
    @Override
    public boolean bounds(BlockRendererComponent component, RenderBox out) {
        var owner = component.owner();
        var state = component.blockState();
        if (owner != null && state != null && !state.isAir()) {
            out.add(owner.transform().localToWorld(), -0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f);
        }
        return true;
    }

    /** The block state: air draws nothing. */
    @Override
    public Object boundsInputs(BlockRendererComponent component) {
        return component.blockState();
    }
}
