package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Arrays;

/**
 * Which gizmo draws which kind of component — {@code ComponentDrawers} for the editor's viewport.
 *
 * <p>Deliberately the same shape as that one, down to the array-by-{@link
 * ESComponentType#localIndex()}: a kind with no gizmo simply has none, which is the right answer for
 * most of them, and the lookup is a subscript rather than a hash of a type string.
 *
 * <p>⚠️ Registered from {@code ESEditorGizmos} rather than beside the drawers, because this half
 * only exists when there is an editor. See {@link IComponentGizmo} for why the two are separate
 * interfaces at all.
 */
public final class ComponentGizmos {

    private static IComponentGizmo<?>[] byIndex = new IComponentGizmo<?>[0];

    private ComponentGizmos() {
    }

    public static <T extends ESComponent> void register(ESComponentType type, IComponentGizmo<T> gizmo) {
        int index = type.localIndex();
        if (index < 0) {
            throw new IllegalArgumentException(
                    "a gizmo was registered against the unregistered type '" + type.id()
                            + "' — register the type with ESComponents first, or it can never be drawn");
        }
        if (index >= byIndex.length) {
            byIndex = Arrays.copyOf(byIndex, Math.max(index + 1, ESComponents.count()));
        }
        byIndex[index] = gizmo;
    }

    /**
     * Draws every gizmo an object's components ask for.
     *
     * <p>⚠️ <b>Every component, not the first.</b> One object may carry a camera and a trigger and
     * want both drawn; this is not the "which component describes this entity" question that
     * {@code ESEntityRuntime.find} answers.
     */
    public static void draw(ESObject object, GizmoContext context) {
        for (ESComponent component : object.components()) {
            draw(component, object, context);
        }
    }

    @SuppressWarnings("unchecked")
    private static void draw(ESComponent component, ESObject owner, GizmoContext context) {
        IComponentGizmo<ESComponent> gizmo = (IComponentGizmo<ESComponent>) forType(component);
        if (gizmo != null) {
            gizmo.draw(component, owner, context);
        }
    }

    /**
     * The union of what an object's components can be clicked on, in the object's local space.
     *
     * <p>{@link Shapes#empty()} when none of them has anything to point at — an object with only a
     * mover on it is still selectable from the Hierarchy, and it would be worse for the viewport to
     * claim a hit where nothing is drawn.
     */
    @SuppressWarnings("unchecked")
    public static VoxelShape pickShape(ESObject object) {
        VoxelShape shape = Shapes.empty();
        for (ESComponent component : object.components()) {
            IComponentGizmo<ESComponent> gizmo = (IComponentGizmo<ESComponent>) forType(component);
            if (gizmo != null) {
                shape = Shapes.or(shape, gizmo.pickShape(component));
            }
        }
        return shape;
    }

    private static IComponentGizmo<?> forType(ESComponent component) {
        int index = component.componentType().localIndex();
        return index < 0 || index >= byIndex.length ? null : byIndex[index];
    }
}
