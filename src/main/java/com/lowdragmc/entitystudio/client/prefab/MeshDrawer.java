package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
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

    /**
     * Whether {@code component} is a rigid renderer this drawer draws, as its kind's drawer: what a still tree may draw
     * again from what it was drawn with ({@link MeshDrawing.KeptDraw}). Not a subclass, which may draw otherwise.
     */
    static boolean drawsKept(ESComponent component) {
        return component.getClass() == MeshRendererComponent.class && ComponentDrawers.drawerOf(component) == INSTANCE;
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
