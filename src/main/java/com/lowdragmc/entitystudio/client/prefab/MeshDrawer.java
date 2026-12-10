package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;

/**
 * Draws a rigid mesh at its object's transform — the client half of
 * {@link MeshRendererComponent}.
 */
public final class MeshDrawer implements IComponentDrawer<MeshRendererComponent> {

    public static final MeshDrawer INSTANCE = new MeshDrawer();

    private MeshDrawer() {}

    @Override
    public void draw(MeshRendererComponent component, PrefabRenderContext context) {
        var owner = component.owner();
        if (owner != null && component.mesh() != null) {
            MeshDrawing.draw(context, component, owner.transform().localToWorld(), null);
        }
    }

    /** The mesh's own box at its object's transform — Unreal's static mesh component's. */
    @Override
    public boolean bounds(MeshRendererComponent component, RenderBox out) {
        var owner = component.owner();
        var mesh = component.mesh();
        if (owner != null && mesh != null) {
            float[] box = mesh.bounds();
            out.add(owner.transform().localToWorld(), box[0], box[1], box[2], box[3], box[4], box[5]);
        }
        return true;
    }

    /** The mesh: a re-import makes new ones. */
    @Override
    public Object boundsInputs(MeshRendererComponent component) {
        return component.mesh();
    }
}
