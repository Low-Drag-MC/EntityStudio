package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * One skin palette per mesh, reused across every entity drawing that mesh.
 *
 * <p>A palette used to live on each renderer component, which meant a crowd of a hundred characters
 * sharing one mesh held a hundred of them. It does not have to: the palette is filled from the
 * bones and consumed within the same call — {@code InstanceBatcher.enqueue} copies the floats into
 * its instance buffer before returning — so nothing needs it to survive past a draw.
 *
 * <p>Keeping it out of the component is also what lets the component be a server class. Per-instance
 * client state is the thing that makes a shared class client-only.
 *
 * <p>Identity-keyed: two meshes with equal contents are still two uploads and two palettes, and a
 * mesh's identity is what the rest of the client render path already keys on.
 */
public final class SkinPalettePool {

    private static final Map<Mesh, SkinPalette> PALETTES = new IdentityHashMap<>();

    private SkinPalettePool() {
    }

    static SkinPalette forMesh(Mesh mesh) {
        SkinPalette palette = PALETTES.get(mesh);
        if (palette == null) {
            palette = new SkinPalette(mesh);
            PALETTES.put(mesh, palette);
        }
        return palette;
    }

    /**
     * Drops every palette — the meshes they were sized to are gone.
     *
     * <p>⚠️ Reached through {@link com.lowdragmc.entitystudio.client.render.ESRenderCaches}, not
     * directly. This method existed with that same javadoc and <b>no caller at all</b>, which is
     * exactly the shape a cache leak takes: a cleanup that documents a lifecycle it does not have.
     */
    public static void clear() {
        PALETTES.clear();
    }
}
