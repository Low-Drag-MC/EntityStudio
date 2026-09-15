package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * One {@link IrisMeshData} per {@link Mesh}, beside the {@link MeshRenderData} it extends.
 *
 * <p>Separate from {@code MeshRenderCache} rather than a field on it, for one reason worth stating:
 * <b>most players have no shader pack</b>, and this holds the twelve bytes a vertex that only a pack
 * asks for. Built on first use, so a client that never enables one never allocates it.
 *
 * <p>Keyed by identity, like the cache it parallels, and released through {@code ESRenderCaches}.
 */
public final class IrisMeshCache {

    private static final Map<Mesh, IrisMeshData> MESHES = new IdentityHashMap<>();

    private IrisMeshCache() {
    }

    public static IrisMeshData get(Mesh mesh, MeshRenderData data) {
        return MESHES.computeIfAbsent(mesh, key -> new IrisMeshData(key, data));
    }

    /** Releases every mesh's compatibility stream — on reload and world unload, like its sibling. */
    public static void releaseAll() {
        MESHES.values().forEach(IrisMeshData::close);
        MESHES.clear();
    }

    public static int size() {
        return MESHES.size();
    }

    /** VRAM the compatibility path adds — zero on a client that has never drawn under a pack. */
    public static long gpuBytes() {
        long total = 0;
        for (IrisMeshData data : MESHES.values()) {
            total += data.gpuBytes();
        }
        return total;
    }
}
