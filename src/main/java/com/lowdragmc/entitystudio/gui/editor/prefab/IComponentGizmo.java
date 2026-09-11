package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * <b>What a component looks like to the author</b>, in the editor's viewport — the third layer of
 * the split {@link com.lowdragmc.entitystudio.client.prefab.IComponentDrawer} starts.
 *
 * <pre>
 * runtime/prefab/ESComponent          data. Both sides. Names no client type.
 * client/prefab/IComponentDrawer      how it looks IN THE GAME.
 * gui/editor/prefab/IComponentGizmo   how it looks TO THE AUTHOR, and what a click on it does.
 * </pre>
 *
 * <h2>Why this is not another method on {@code IComponentDrawer}</h2>
 *
 * <p>Two reasons, and the second is the one that settles it.
 *
 * <p><b>It is a different picture.</b> A camera's frustum, a trigger's bounds, a spawn point's arrow
 * exist to be authored against and must never appear in the game. Sharing one object with the
 * in-game drawer would mean every drawer carrying a flag about which world it is in.
 *
 * <p><b>⚠️ It has to answer about rays, and {@code client/prefab} may not.</b> Picking belongs to the
 * scene editor, which is LDLib2's, which is the editor's — and
 * {@code ArchitectureGuardTest.prefabComponentsDoNotDependOnTheEditor} forbids {@code client/prefab}
 * from naming anything under {@code gui}. So the interface that knows about {@code Ray}s and
 * selection lives here, on the editor's side of that line, by construction rather than by discipline.
 *
 * <h2>Stateless singletons, like the drawers</h2>
 *
 * <p>Registered against a component type in {@link ComponentGizmos}, one instance for every object
 * in every open document. Anything per-instance is on the component, which both sides have; a field
 * here would be per-<i>type</i> state shared by every object using it, which is the bug it looks
 * like. Same rule {@code IComponentDrawer} states, for the same reason.
 *
 * @param <T> the component type this draws handles for
 */
public interface IComponentGizmo<T extends ESComponent> {

    /**
     * Draws this component's helper geometry, with the pose stack at <b>the owning object</b>.
     *
     * <p>⚠️ Unlike {@code IComponentDrawer}, which is handed the tree root and lets each renderer
     * choose its own matrix (a skinned mesh deforms in its skeleton's space), a gizmo is always
     * about <i>this</i> object — so the transform is applied for it and there is nothing to choose.
     */
    void draw(T component, ESObject owner, GizmoContext context);

    /**
     * What a click has to hit to select this object, in the owning object's local space.
     *
     * <p>Empty by default, which is the honest answer for a component with nothing to point at: the
     * object is still selectable from the Hierarchy, and adding a shape that does not match what is
     * drawn would make the viewport lie about what is under the cursor.
     *
     * <p>⚠️ A shape, not the drawn geometry. A camera frustum is four thin lines and would be
     * unclickable; what a user aims at is the volume it encloses.
     */
    default VoxelShape pickShape(T component) {
        return Shapes.empty();
    }

    /**
     * Whether this drawing wants its object's <b>position and rotation but not its scale</b>.
     *
     * <p>False by default, which is what a gizmo describing something in the object's own space
     * wants — a physics chain's bodies are in the rig's units, so they have to be drawn through
     * whatever scales the rig.
     *
     * <p>⚠️ True for anything whose numbers are already in <b>blocks</b> and whose runtime ignores
     * the object's scale. A collider is the case: {@code ColliderComponent.writeTransform} takes the
     * composed matrix's translation and its <i>normalised</i> rotation and hands the shape's radius
     * to the physics world unchanged, so a volume on a scaled object is queried at its written size.
     * A gizmo that scaled it would be drawing a shape nothing tests against — which is exactly what
     * a 0.3-block hurt volume did when it appeared seven millimetres across.
     */
    default boolean drawsUnscaled() {
        return false;
    }
}
