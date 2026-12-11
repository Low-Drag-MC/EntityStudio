package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.render.mesh.MeshKeyed;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;

/**
 * One {@link IrisMeshData} per {@link Mesh}, beside the {@link MeshRenderData} it extends.
 *
 * <p>Separate from {@code MeshRenderCache} rather than a field on it because most players have no shader pack, and
 * this holds the twelve bytes a vertex that only a pack asks for. Built on first use, so a client that never enables
 * one never allocates it.
 *
 * <p>Keyed by identity and kept while the mesh is, like the cache it parallels, and released through
 * {@code ESRenderCaches}.
 */
public final class IrisMeshCache {

    private static final MeshKeyed<IrisMeshData> MESHES = new MeshKeyed<>(IrisMeshData::close);

    /** The {@link IrisCompat#pipelineGeneration} the resident vertex arrays were built under. */
    private static int pipelineGeneration;

    private IrisMeshCache() {}

    public static IrisMeshData get(Mesh mesh, MeshRenderData data) {
        noticePipeline();
        return MESHES.computeIfAbsent(mesh, key -> new IrisMeshData(key, data));
    }

    /**
     * Forgets what was kept against the pack's programs once Iris has made new ones. Asked before anything keyed on a
     * program is used: by every {@link #get}, and by the pack's batch for each subject it queues, though it looks the
     * mesh up only when the subject is new ({@code IrisPosedPool.acquire}).
     */
    public static void noticePipeline() {
        // Polled, because Iris's API has no reload callback. The arrays are keyed on program names, which GL gives
        // out again once Iris deletes its programs; keeping them would bind a deleted program's attribute locations
        // for whichever new program got its name, and leak the arrays when none does.
        int generation = IrisCompat.pipelineGeneration();
        if (generation != pipelineGeneration) {
            pipelineGeneration = generation;
            MESHES.values().forEach(IrisMeshData::forgetPrograms);
            IrisProgramAttributes.reset();
            IrisPbrBindings.reset();
        }
    }

    /** Releases every mesh's compatibility stream, through {@code ESRenderCaches} like its sibling. */
    public static void releaseAll() {
        MESHES.clear();
    }

    /** Deletes one mesh's stream now, beside {@code MeshRenderCache.release}. */
    public static void release(Mesh mesh) {
        MESHES.release(mesh);
    }

    /** Deletes the stream of every mesh nothing holds any more. Once a frame. */
    public static void sweep() {
        MESHES.sweep();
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
