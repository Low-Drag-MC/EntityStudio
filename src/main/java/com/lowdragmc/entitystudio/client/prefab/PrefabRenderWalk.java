package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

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
        render(object, context, null);
    }

    /**
     * The same, telling {@code eachObject} about every object with components just before they are drawn: how the
     * editor's picking tells one object's pixels from the next one's.
     */
    public static void render(ESObject object, PrefabRenderContext context, @Nullable Consumer<ESObject> eachObject) {
        if (eachObject == null) {
            // its static parts merged (doc 86), which the rest of the draw passes by
            StaticBatches.draw(object, context);
            // a still tree in the level is drawn from what it was found to draw (doc 79 §6.12)
            if (StillDraws.draw(object, context)) {
                return;
            }
        }
        walk(object, context, eachObject);
    }

    /** {@link #render}, walking the tree. */
    static void walk(ESObject object, PrefabRenderContext context, @Nullable Consumer<ESObject> eachObject) {
        // a rig is mostly bones, and a bone carries nothing to draw: skipping the branch is one
        // check, walking it is a call per joint per entity per frame
        if (!object.isEnabled() || !object.isVisible() || !object.hasComponentsInSubtree()) {
            return;
        }
        if (context.isHiddenInEditor(object)) {
            return;
        }
        if (eachObject != null && !object.components().isEmpty()) {
            eachObject.accept(object);
        }
        drawComponents(object, context);
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            walk(children.get(i), context, eachObject);
        }
    }

    /** {@code object}'s own renderers and none of its children's, if the walk would reach it at all. */
    public static void renderOwn(ESObject object, PrefabRenderContext context) {
        for (ESObject at = object; at != null; at = at.parent()) {
            if (!at.isEnabled() || !at.isVisible() || context.isHiddenInEditor(at)) {
                return;
            }
        }
        drawComponents(object, context);
    }

    private static void drawComponents(ESObject object, PrefabRenderContext context) {
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            ESComponent component = components.get(i);
            if (drawsNow(component, context)) {
                ComponentDrawers.draw(component, context);
            }
        }
    }

    /**
     * Whether a component on an object the walk reached is drawn this time. Each renderer says which perspectives it is
     * in (doc 67 §6.3); the world culls as its entity (or its placed tree) was culled, an editor's view by its own
     * frustum and the draw distances, a doll not at all.
     */
    static boolean drawsNow(ESComponent component, PrefabRenderContext context) {
        PerspectivePass pass = context.pass();
        return component.isEnabled()
                && !(component instanceof MeshRendererBase renderer
                        && renderer.isStaticBatchedWhole()
                        && StaticBatches.appliesTo(context))
                && (pass == null || pass.draws(component))
                && (context.cull() != null
                        ? RenderBounds.drawn(component, context.cull())
                        : context.hiddenInEditor() == null
                                || RenderBounds.drawnInEditor(component, context.poseStack()));
    }

    /**
     * Whether anything in this tree is drawn in {@code pass}: an enabled renderer set to be drawn there, on an enabled
     * object. What decides whether a first-person pass is worth running at all — most bodies show nothing from inside,
     * and those cost this walk and no more. One that is hidden ({@link ESObject#setVisible}) counts: what shows it again
     * may be a component that only runs while the body is drawn.
     */
    public static boolean anyIn(ESObject object, PerspectivePass pass) {
        if (!object.isEnabled() || !object.hasComponentsInSubtree()) {
            return false;
        }
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            ESComponent component = components.get(i);
            if (component.isEnabled() && ComponentDrawers.draws(component) && pass.draws(component)) {
                return true;
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            if (anyIn(children.get(i), pass)) {
                return true;
            }
        }
        return false;
    }
}
