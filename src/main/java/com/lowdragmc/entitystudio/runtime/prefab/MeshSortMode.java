package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * Whether a rigid mesh's triangles are reordered back-to-front before it is drawn.
 *
 * <p>Only matters for a translucent material: alpha blending is order-dependent, so two of a model's
 * own surfaces overlapping draw in whatever order the mesh file happened to list them. Opaque and
 * cutout geometry is settled by the depth buffer and gains nothing here. Additive is commutative and
 * gains nothing either.
 *
 * <p>This is Photon's {@code RendererSetting.SortMode}, same two answers.
 *
 * <p>⚠️ Sorting and instancing are mutually exclusive <b>by construction</b>: a sorted subject needs
 * its own index order, and instancing exists to share one. Asking for {@link #DISTANCE} therefore
 * takes this renderer out of the batch.
 */
public enum MeshSortMode implements StringRepresentable {

    /** Draw in the order the mesh lists its triangles. */
    NONE("none"),
    /**
     * Reorder back to front from the camera, per draw.
     *
     * <p>Costs one index buffer of its own per subject, rewritten when the view of it has changed
     * enough to matter.
     */
    DISTANCE("distance");

    private final String id;

    MeshSortMode(String id) {
        this.id = id;
    }

    /** ⚠️ What is written to disk — renaming one orphans the setting in every saved prefab. */
    @Override
    public String getSerializedName() {
        return id;
    }
}
