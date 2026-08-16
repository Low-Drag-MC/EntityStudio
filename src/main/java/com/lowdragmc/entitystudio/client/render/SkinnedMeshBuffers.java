package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * One GPU buffer per submesh, shared by everything that draws it.
 *
 * <p>Geometry is immutable and identical for every user of a model, so uploading it per entity is
 * pure waste — and it was not a small one: the bench's 1744 foxes each uploaded their own copy of
 * the same 1728-vertex mesh, about <b>132 MB of VRAM for 76 KB of geometry</b>. It rendered
 * correctly and fast, which is exactly why this kind of waste survives unless something owns the
 * lifetime.
 *
 * <p>Also a prerequisite for instancing (doc 08 §4): drawing N instances in one call requires them
 * to share one vertex buffer, which they cannot do while each owns a private copy.
 *
 * <p>Keyed by identity: submeshes come from a cached asset, so the same model yields the same
 * objects, and identity is both cheaper and stricter than value equality on a vertex array.
 */
public final class SkinnedMeshBuffers {

    private static final Map<SubMesh, GpuSkinnedMesh> BUFFERS = new IdentityHashMap<>();

    private SkinnedMeshBuffers() {
    }

    /** The shared buffer for this submesh, uploading it on first use. */
    @Nullable
    public static GpuSkinnedMesh get(SubMesh submesh) {
        if (!ESShaders.isAvailable()) {
            return null;
        }
        return BUFFERS.computeIfAbsent(submesh, GpuSkinnedMesh::new);
    }

    /**
     * Releases every buffer.
     *
     * <p>Called on resource reload and world unload. Individual entities must NOT release these —
     * they do not own them.
     */
    public static void releaseAll() {
        BUFFERS.values().forEach(GpuSkinnedMesh::close);
        BUFFERS.clear();
    }

    public static int size() {
        return BUFFERS.size();
    }
}
