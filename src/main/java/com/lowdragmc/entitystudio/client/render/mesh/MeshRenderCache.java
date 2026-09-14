package com.lowdragmc.entitystudio.client.render.mesh;

import com.lowdragmc.entitystudio.client.render.ESShaders;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * One {@link MeshRenderData} per {@link Mesh}, shared by everything that draws it.
 *
 * <p>Geometry is immutable and identical for every user of a model, so uploading it per entity is
 * pure waste — and it was not a small one: the bench's 1744 foxes each uploaded their own copy of
 * the same 1728-vertex mesh, about <b>132 MB of VRAM for 76 KB of geometry</b>. It rendered
 * correctly and fast, which is exactly why this kind of waste survives unless something owns the
 * lifetime.
 *
 * <p>Also what makes instancing possible at all: drawing N instances in one call requires them to
 * share one vertex buffer, which they cannot do while each owns a private copy.
 *
 * <p>Keyed by identity: meshes come from a cached asset, so the same model yields the same object,
 * and identity is both cheaper and stricter than value equality on a vertex array.
 */
public final class MeshRenderCache {

    private static final Map<Mesh, MeshRenderData> MESHES = new IdentityHashMap<>();

    private MeshRenderCache() {
    }

    /**
     * The shared buffers for this mesh, uploading them on first use.
     *
     * @return null when no shader of ours loaded, which is the client's signal to take the CPU path
     *         — building buffers nothing can draw would be a leak with no symptom
     */
    @Nullable
    public static MeshRenderData get(Mesh mesh) {
        if (!ESShaders.isAvailable()) {
            return null;
        }
        return MESHES.computeIfAbsent(mesh, MeshRenderData::new);
    }

    /**
     * Releases every mesh.
     *
     * <p>Called on resource reload and world unload, through {@code ESRenderCaches} — individual
     * entities must NOT release these, because they do not own them.
     */
    public static void releaseAll() {
        MESHES.values().forEach(MeshRenderData::close);
        MESHES.clear();
    }

    /** How many meshes are resident. */
    public static int size() {
        return MESHES.size();
    }

    /** VRAM held by shared mesh geometry — the number a memory report starts from. */
    public static long gpuBytes() {
        long total = 0;
        for (MeshRenderData data : MESHES.values()) {
            total += data.gpuBytes();
        }
        return total;
    }
}
