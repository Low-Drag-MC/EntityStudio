package com.lowdragmc.entitystudio.client.render.mesh;

import com.lowdragmc.entitystudio.client.render.ESShaders;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import org.jetbrains.annotations.Nullable;

/**
 * One {@link MeshRenderData} per {@link Mesh}, shared by everything that draws it.
 *
 * <p>Geometry is immutable and identical for every user of a model, so uploading it per entity is waste, and not a
 * small one: when 1744 bench subjects each uploaded their own copy of the same 1728-vertex mesh, that was about 132 MB
 * of VRAM for 76 KB of geometry, while rendering correctly and fast.
 *
 * <p>Also what makes instancing possible: drawing N instances in one call requires them to share one vertex buffer.
 *
 * <p>Keyed by identity: meshes come from a cached asset, so the same model yields the same object, and identity is
 * cheaper and stricter than value equality on a vertex array. Kept while the mesh is, so an unloaded model's buffers
 * are deleted once nothing draws it ({@link MeshKeyed}).
 */
public final class MeshRenderCache {

    private static final MeshKeyed<MeshRenderData> MESHES = new MeshKeyed<>(MeshRenderData::close);

    private MeshRenderCache() {}

    /**
     * The shared buffers for this mesh, uploading them on first use.
     *
     * @return null when no shader of ours loaded, the client's signal to take the CPU path; building buffers nothing
     *         can draw would be a leak with no symptom
     */
    @Nullable
    public static MeshRenderData get(Mesh mesh) {
        if (!ESShaders.isAvailable()) {
            return null;
        }
        return MESHES.computeIfAbsent(mesh, MeshRenderData::new);
    }

    /** The buffers this mesh has, when it has been uploaded; never uploads it. */
    @Nullable
    public static MeshRenderData peek(Mesh mesh) {
        return MESHES.get(mesh);
    }

    /**
     * Releases every mesh, through {@code ESRenderCaches} (logging out, re-import). Individual entities must not
     * release these: they do not own them.
     */
    public static void releaseAll() {
        MESHES.clear();
    }

    /** Deletes one mesh's buffers now, for its only user replacing it: nothing else may still draw it. */
    public static void release(Mesh mesh) {
        MESHES.release(mesh);
    }

    /** Deletes the buffers of every mesh nothing holds any more. Once a frame. */
    public static void sweep() {
        MESHES.sweep();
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
