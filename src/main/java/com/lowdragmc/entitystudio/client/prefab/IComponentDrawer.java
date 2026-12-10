package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;

/**
 * How one kind of component is drawn — a separate object, not a method on the component. Vanilla's own split: an
 * {@code Entity} carries no rendering code and an {@code EntityRenderer} is registered against its type.
 *
 * <p>So the component class never mentions a client type. A renderer exists on the server too — the server has to
 * know an object carries one, which joint it hangs off and how big its bounds are, and a hit query needs exactly that
 * — it merely has no drawing code to load. Drawing as a method the server inherits and never calls would put
 * {@code PoseStack} in a class the dedicated server must load, which is what {@code @OnlyIn} exists to paper over.
 *
 * <p>Drawers are stateless singletons. Anything per-instance is on the component (structure, which both sides have)
 * or scratch that lives no longer than one draw ({@link SkinPalettePool}). A drawer with a field would be per-type
 * state shared by every entity using that type.
 *
 * @param <T> the component type this draws
 */
public interface IComponentDrawer<T extends ESComponent> {

    /** Draws one component. The pose stack is at the tree root; see {@link PrefabRenderContext}. */
    void draw(T component, PrefabRenderContext context);

    /**
     * Where it draws, grown into {@code out} in the tree's space — Unreal's {@code CalcBounds} on a primitive
     * component, what it and its entity are culled by ({@link RenderBounds}). Nothing added for nothing drawn.
     *
     * @return false when it cannot say: then it is culled by draw distance only, measured to its object
     */
    default boolean bounds(T component, RenderBox out) {
        return false;
    }

    /** {@link #boundsInputs} of a drawer whose bounds may change while its component and object do not. */
    Object UNFIXED = new Object();

    /**
     * What {@link #bounds} answers from besides its object's place and the component's switches, compared by identity:
     * while it is the same object, so is the box, and a tree of such boxes is not measured again every frame
     * (doc 79 §6.9). {@link #UNFIXED} for bounds that move by themselves — a pose, a cloth, a size set on the
     * component.
     */
    default Object boundsInputs(T component) {
        return UNFIXED;
    }
}
