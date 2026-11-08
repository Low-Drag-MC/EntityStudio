package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;

/**
 * How one kind of component is drawn — <b>a separate object, not a method on the component</b>.
 *
 * <p>This is vanilla's own split: an {@code Entity} carries no rendering code and an
 * {@code EntityRenderer} is registered against its type. Unity's ECS netcode draws the same line
 * from the other direction — the component is data, the system that acts on it is declared
 * elsewhere and filtered by world.
 *
 * <p>The point is that the <b>component class itself never mentions a client type</b>. A renderer
 * exists on the server — the server has to know an object carries one, which joint it hangs off and
 * how big its bounds are, and a hit query needs exactly that — it merely has no drawing code to
 * load. Making drawing a method the server inherits and never calls would put {@code PoseStack} in
 * a class the dedicated server must load, which is the thing an {@code @OnlyIn} exists to paper over
 * and this design does not need.
 *
 * <p>Drawers are <b>stateless singletons</b>. Anything per-instance is either on the component
 * (structure, which both sides have) or scratch that lives no longer than one draw — see
 * {@link SkinPalettePool}. A drawer with a field would be per-type state shared by every entity
 * using that type, which is the bug it looks like.
 *
 * @param <T> the component type this draws
 */
public interface IComponentDrawer<T extends ESComponent> {

    /** Draws one component. The pose stack is at the tree root; see {@link PrefabRenderContext}. */
    void draw(T component, PrefabRenderContext context);

    /**
     * Where it draws, grown into {@code out} in the tree's space — Unreal's {@code CalcBounds} on a primitive component,
     * what it and its entity are culled by ({@link RenderBounds}). Nothing added for nothing drawn.
     *
     * @return false when it cannot say: it is never culled for the frustum — only by its draw distances, to where its
     *         object is — and neither is a prop with no box of its own, unless it is given a box of its own
     */
    default boolean bounds(T component, RenderBox out) {
        return false;
    }
}
