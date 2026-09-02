package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;

/**
 * Draws a rigid mesh at its object's transform — the client half of
 * {@link MeshRendererComponent}.
 */
public final class MeshDrawer implements IComponentDrawer<MeshRendererComponent> {

    public static final MeshDrawer INSTANCE = new MeshDrawer();

    private MeshDrawer() {
    }

    @Override
    public void draw(MeshRendererComponent component, PrefabRenderContext context) {
        var owner = component.owner();
        if (owner != null && component.mesh() != null) {
            MeshDrawing.draw(context, component, owner.transform().localToWorld(), null);
        }
    }
}
