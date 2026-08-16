package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;

import java.util.List;

/**
 * Draws a prefab tree: walk it, and let every renderer component queue itself (design doc 17 §2).
 *
 * <p>This one function is the whole of "an entity renders a prefab instance" (D1). Which meshes
 * exist, which bone they follow and what material they use are all properties of the tree, so a
 * sword mounted on a hand and a body mesh are the same case and the renderer has no idea which is
 * which.
 *
 * <p>Invisible subtrees are pruned rather than skipped per object: hiding a parent hides what is
 * under it, and testing every descendant's ancestry instead would be quadratic.
 */
public final class PrefabRenderWalk {

    private PrefabRenderWalk() {
    }

    public static void render(ESObject object, PrefabRenderContext context) {
        // a rig is mostly bones, and a bone carries nothing to draw: skipping the branch is one
        // check, walking it is a call per joint per entity per frame
        if (!object.isVisible() || !object.hasComponentsInSubtree()) {
            return;
        }
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            if (components.get(i) instanceof IPrefabRenderer renderer) {
                renderer.render(context);
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            render(children.get(i), context);
        }
    }
}
