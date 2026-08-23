package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;


/**
 * One live instance of a prefab — what an entity <b>is</b> (design doc 17 §2, D1).
 *
 * <p>Instantiating is a deep copy: the tree carries per-instance mutable state (playheads, resolved
 * bindings, poses), while everything it references — meshes, materials, skeletons, blueprints — is
 * shared (doc 17 §6).
 *
 * <p>On top of the copied baseline it reconciles opt-in component state, idempotently and driven by
 * the whole desired set rather than by a stream of edits, so a client that joined late or missed a
 * packet converges on the same tree as everyone else.
 */
public final class PrefabInstance {

    private final net.minecraft.resources.ResourceLocation prefabRef;
    private final ESObject root;

    private PrefabInstance(net.minecraft.resources.ResourceLocation prefabRef, ESObject root) {
        this.prefabRef = prefabRef;
        this.root = root;
    }

    /**
     * Instantiates the named prefab, or returns null when it does not resolve.
     *
     * @param context the host this instance runs in — {@link PrefabContext#forEntity} for an
     *                entity. It also decides which library the template is read from, which is why
     *                it is required rather than settable afterwards: a server instance and a client
     *                instance of the same prefab are not read from the same place.
     */
    @Nullable
    public static PrefabInstance create(net.minecraft.resources.ResourceLocation prefabRef,
                                        PrefabContext context) {
        ESObject root = context.assets().instantiate(prefabRef);
        if (root == null) {
            return null;
        }
        root.setContext(context);
        return new PrefabInstance(prefabRef, root);
    }

    public net.minecraft.resources.ResourceLocation prefabRef() {
        return prefabRef;
    }

    public ESObject root() {
        return root;
    }

    /** The model-space height the prefab was authored at, or 0 when the asset did not record one. */
    public float unitHeight() {
        return root.unitHeight();
    }

    /**
     * Advances every component by one tick. <b>Both sides run this.</b>
     *
     * <p>There is no frame counterpart: per-frame work belongs to the side that has frames, and its
     * walk lives there ({@code client/prefab/PrefabAnimators}).
     */
    public void updateTick() {
        root.tickSubtree();
    }

}
