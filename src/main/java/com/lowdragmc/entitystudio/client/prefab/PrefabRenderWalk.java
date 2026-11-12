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
 * <p><b>Three separate reasons not to draw something</b>, and this is the only place all three meet:
 *
 * <ul>
 *   <li>it is switched <b>off</b> ({@code enabled}) — it is not happening at all;</li>
 *   <li>it is switched to <b>invisible</b> ({@code visible}) — it is happening, unseen;</li>
 *   <li>the <b>editor</b> is hiding it for this session, which is nobody else's business and is not
 *       in the asset ({@link PrefabRenderContext#hiddenInEditor}).</li>
 * </ul>
 *
 * <p>All three prune the whole subtree rather than being tested per object: hiding a parent hides
 * what is under it, and testing every descendant's ancestry instead would be quadratic. It is also
 * why the flags are read raw rather than through {@code isActiveInTree()} — descending is what
 * checks the ancestors.
 *
 * <p>The components themselves have no draw method — {@link ComponentDrawers} maps a component type to
 * the object that draws it, the same way vanilla maps an entity type to a renderer. A type with no
 * drawer is simply not drawn, which is the right answer for a mover and for anything this client
 * does not know how to render.
 */
public final class PrefabRenderWalk {

    private PrefabRenderWalk() {}

    public static void render(ESObject object, PrefabRenderContext context) {
        // a rig is mostly bones, and a bone carries nothing to draw: skipping the branch is one
        // check, walking it is a call per joint per entity per frame
        if (!object.isEnabled() || !object.isVisible() || !object.hasComponentsInSubtree()) {
            return;
        }
        if (context.isHiddenInEditor(object)) {
            return;
        }
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            ESComponent component = components.get(i);
            // the world culls as its entity was culled, an editor's view by the draw distances alone, a doll not at all
            if (component.isEnabled()
                    && (context.cull() != null
                            ? RenderBounds.drawn(component, context.cull())
                            : context.hiddenInEditor() == null
                                    || RenderBounds.drawnInEditor(component, context.poseStack()))) {
                ComponentDrawers.draw(component, context);
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            render(children.get(i), context);
        }
    }
}
