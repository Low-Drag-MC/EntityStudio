package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.render.mesh.MeshKeyed;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;

/**
 * One skin palette per mesh, reused across every entity drawing that mesh.
 *
 * <p>On each renderer component, a crowd of a hundred characters sharing one mesh held a hundred palettes. Nothing
 * needs one to survive past a draw: it is filled from the bones and consumed within the same call
 * ({@code InstanceBatcher.enqueue} copies the floats into its instance buffer before returning). Keeping it off the
 * component also lets the component be a server class: per-instance client state is what makes a shared class
 * client-only.
 *
 * <p>Identity-keyed: two meshes with equal contents are still two uploads and two palettes, and a mesh's identity is
 * what the rest of the client render path keys on.
 */
public final class SkinPalettePool {

    /** Kept while the mesh is: an unloaded model's palette goes once nothing draws it. */
    private static final MeshKeyed<SkinPalette> PALETTES = new MeshKeyed<>(palette -> {});

    private SkinPalettePool() {}

    static SkinPalette forMesh(Mesh mesh) {
        return PALETTES.computeIfAbsent(mesh, SkinPalette::new);
    }

    /**
     * Drops every palette — the meshes they were sized to are gone. Reached through
     * {@link com.lowdragmc.entitystudio.client.render.ESRenderCaches}, not directly.
     */
    public static void clear() {
        PALETTES.clear();
    }
}
