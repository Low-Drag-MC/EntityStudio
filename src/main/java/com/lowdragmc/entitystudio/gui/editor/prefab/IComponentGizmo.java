package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * What a component looks like to the author, in the editor's viewport: the third layer of the split
 * {@link com.lowdragmc.entitystudio.client.prefab.IComponentDrawer} starts.
 *
 * <pre>
 * runtime/prefab/ESComponent          data. Both sides. Names no client type.
 * client/prefab/IComponentDrawer      how it looks IN THE GAME.
 * gui/editor/prefab/IComponentGizmo   how it looks TO THE AUTHOR, and what a click on it does.
 * </pre>
 *
 * <p>Not another method on {@code IComponentDrawer}, for two reasons, the second decisive. It is a different
 * picture: a camera's frustum, a trigger's bounds, a spawn point's arrow are to be authored against and must never
 * appear in the game, and sharing the in-game drawer would have every drawer carry a flag about which world it is in.
 * And it has to answer about rays, which {@code client/prefab} may not: picking belongs to LDLib2's scene editor, and
 * {@code ArchitectureGuardTest.prefabComponentsDoNotDependOnTheEditor} forbids {@code client/prefab} from naming
 * anything under {@code gui}, so the interface that knows about {@code Ray}s and selection lives on the editor's side
 * of that line by construction.
 *
 * <p>Stateless singletons, like the drawers: registered against a component type in {@link ComponentGizmos}, one
 * instance for every object in every open document. Anything per-instance is on the component; a field here would be
 * per-type state shared by every object using it.
 *
 * @param <T> the component type this draws handles for
 */
public interface IComponentGizmo<T extends ESComponent> {

    /**
     * Draws this component's helper geometry, with the pose stack at the owning object. Unlike
     * {@code IComponentDrawer}, which is handed the tree root and lets each renderer choose its own matrix (a skinned
     * mesh deforms in its skeleton's space), a gizmo is always about this object, so the transform is applied for it.
     */
    void draw(T component, ESObject owner, GizmoContext context);

    /**
     * What a click has to hit to select this object, in the owning object's local space.
     *
     * <p>Empty by default, the honest answer for a component with nothing to point at: the object is still
     * selectable from the Hierarchy, and a shape that does not match what is drawn would make the viewport lie about
     * what is under the cursor.
     *
     * <p>A shape, not the drawn geometry: a camera frustum is four thin lines and would be unclickable.
     */
    default VoxelShape pickShape(T component) {
        return Shapes.empty();
    }
}
