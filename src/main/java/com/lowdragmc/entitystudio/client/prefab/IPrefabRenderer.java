package com.lowdragmc.entitystudio.client.prefab;

/**
 * The client-side drawing capability a component may have (design doc 17 §3'.1).
 *
 * <p>Drawing is deliberately <b>not</b> on {@code ESComponent}: a renderer exists on the server too
 * — the server has to know an object carries one, which joint it hangs off, how big its bounds are
 * — it merely does not execute a draw. Making drawing a capability rather than a base-class method
 * is what lets the structure be shared while the behaviour stays per side.
 */
public interface IPrefabRenderer {

    /** Draws the owning object. The pose stack is at the tree root; see {@link PrefabRenderContext}. */
    void render(PrefabRenderContext context);
}
