package com.lowdragmc.entitystudio.client.prefab;

/**
 * Draws a rigid mesh at its object's transform — the Unity MeshRenderer analog, and the component
 * design doc 17 §2 needs to exist before "any object in the tree can carry a renderer" means
 * anything.
 *
 * <p>The sword on a hand is this: an object parented under the {@code hand.R} bone carrying one of
 * these. It is not skinned and it is not in the source model — it is a member of the tree like any
 * other, and it follows the hand because its parent does.
 */
public class MeshRendererComponent extends MeshRendererBase {

    @Override
    public String type() {
        return "mesh_renderer";
    }

    @Override
    public void render(PrefabRenderContext context) {
        if (owner != null && mesh() != null) {
            drawMesh(context, owner.localToWorldMatrix(), null);
        }
    }
}
