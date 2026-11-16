package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FirstPersonRender;
import com.lowdragmc.entitystudio.runtime.prefab.ThirdPersonRender;
import java.util.List;

/**
 * Draws a prefab tree: walk it, and let every renderer component queue itself (design doc 17 §2).
 *
 * <p>This one function is the whole of "an entity renders a prefab instance" (D1). Which meshes exist, which bone they
 * follow and what material they use are properties of the tree, so a sword mounted on a hand and a body mesh are the
 * same case to the renderer.
 *
 * <p>Three separate reasons not to draw something, and this is the only place all three meet:
 *
 * <ul>
 *   <li>switched off ({@code enabled}) — not happening at all;
 *   <li>invisible ({@code visible}) — happening, unseen;
 *   <li>hidden by the editor for this session, which is not in the asset
 *       ({@link PrefabRenderContext#hiddenInEditor}).
 * </ul>
 *
 * <p>All three prune the whole subtree rather than being tested per object: hiding a parent hides what is under it,
 * and testing every descendant's ancestry would be quadratic. That is also why the flags are read raw rather than
 * through {@code isActiveInTree()}: descending is what checks the ancestors.
 *
 * <p>Components have no draw method: {@link ComponentDrawers} maps a component type to the object that draws it, as
 * vanilla maps an entity type to a renderer.
 */
public final class PrefabRenderWalk {

    private PrefabRenderWalk() {}

    public static void render(ESObject object, PrefabRenderContext context) {
        render(
                object,
                context,
                object.parent() == null
                        ? ThirdPersonRender.ROOT
                        : object.parent().thirdPersonRenderInTree(),
                object.parent() == null
                        ? FirstPersonRender.ROOT
                        : object.parent().firstPersonRenderInTree());
    }

    /**
     * The walk, carrying the perspective settings down as it goes (doc 67 §6.3). Unlike the three switches these do not
     * prune: a child may say something its parent does not — a first-person rig under a body hidden in first person —
     * so an object not drawn in this pass still has its children looked at.
     */
    private static void render(
            ESObject object,
            PrefabRenderContext context,
            ThirdPersonRender parentThirdPerson,
            FirstPersonRender parentFirstPerson) {
        // a rig is mostly bones, and a bone carries nothing to draw: skipping the branch is one
        // check, walking it is a call per joint per entity per frame
        if (!object.isEnabled() || !object.isVisible() || !object.hasComponentsInSubtree()) {
            return;
        }
        if (context.isHiddenInEditor(object)) {
            return;
        }
        ThirdPersonRender thirdPerson = object.thirdPersonRender().resolve(parentThirdPerson);
        FirstPersonRender firstPerson = object.firstPersonRender().resolve(parentFirstPerson);
        PerspectivePass pass = context.pass();
        if (pass == null || pass.draws(thirdPerson, firstPerson)) {
            List<ESComponent> components = object.components();
            for (int i = 0; i < components.size(); i++) {
                ESComponent component = components.get(i);
                // the world culls as its entity was culled, an editor's view by the draw distances alone, a doll not
                // at all
                if (component.isEnabled()
                        && (context.cull() != null
                                ? RenderBounds.drawn(component, context.cull())
                                : context.hiddenInEditor() == null
                                        || RenderBounds.drawnInEditor(component, context.poseStack()))) {
                    ComponentDrawers.draw(component, context);
                }
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            render(children.get(i), context, thirdPerson, firstPerson);
        }
    }

    /**
     * Whether anything in this tree is drawn in {@code pass}: an enabled, visible object in it, set to be drawn there,
     * carrying something that draws. What decides whether a first-person pass is worth running at all — most bodies
     * show nothing from inside, and those cost this walk and no more.
     */
    public static boolean anyIn(ESObject root, PerspectivePass pass) {
        return anyIn(root, pass, ThirdPersonRender.ROOT, FirstPersonRender.ROOT);
    }

    private static boolean anyIn(
            ESObject object,
            PerspectivePass pass,
            ThirdPersonRender parentThirdPerson,
            FirstPersonRender parentFirstPerson) {
        if (!object.isEnabled() || !object.isVisible() || !object.hasComponentsInSubtree()) {
            return false;
        }
        ThirdPersonRender thirdPerson = object.thirdPersonRender().resolve(parentThirdPerson);
        FirstPersonRender firstPerson = object.firstPersonRender().resolve(parentFirstPerson);
        if (pass.draws(thirdPerson, firstPerson)) {
            List<ESComponent> components = object.components();
            for (int i = 0; i < components.size(); i++) {
                ESComponent component = components.get(i);
                if (component.isEnabled() && ComponentDrawers.draws(component)) {
                    return true;
                }
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            if (anyIn(children.get(i), pass, thirdPerson, firstPerson)) {
                return true;
            }
        }
        return false;
    }
}
