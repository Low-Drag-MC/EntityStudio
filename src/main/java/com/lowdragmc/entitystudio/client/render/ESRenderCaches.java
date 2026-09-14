package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.prefab.SkinPalettePool;
import com.mojang.blaze3d.systems.RenderSystem;

/**
 * <b>Everything the render path caches, and the one call that lets go of it.</b>
 *
 * <p>Three caches keyed on asset identity — GPU buffers per mesh, a skinning palette per mesh, an
 * uploaded texture per name — each of which had a {@code clear()} method whose javadoc named a caller.
 * <b>Two of those callers did not exist.</b> {@code MeshRenderCache.releaseAll()} said "called on
 * resource reload and world unload" and was called by nothing at all, so a VAO and two GL buffers
 * were allocated for every mesh ever drawn and freed for none of them, for the life of the
 * process. That is native memory: it does not appear in a heap dump, it does not make a test fail,
 * and re-importing a model adds another set rather than replacing one.
 *
 * <p>So there is one entry point now rather than three methods that each hope somebody remembers
 * them. A new cache added to this package has exactly one place to be added to.
 *
 * <h2>When it is called</h2>
 *
 * <ul>
 *   <li><b>Logging out</b> — a world that used two hundred models should not still be holding their
 *       buffers on the title screen.
 *   <li><b>Re-import</b> — the cached meshes were rebuilt, so every one of these keys is stale by
 *       identity. {@code SourceCache} already dropped the textures here and not the rest.
 * </ul>
 *
 * <p>All three are lazy, so releasing early is never wrong — the cost of being too eager is one
 * re-upload, and the cost of being too shy is unbounded.
 */
public final class ESRenderCaches {

    private ESRenderCaches() {
    }

    /**
     * Frees every cached render resource. Safe to call from any thread and safe to call twice.
     *
     * <p>⚠️ <b>The GL half has to happen on the render thread</b>, and this is not always called from
     * it — {@code ClientPlayerNetworkEvent.LoggingOut} reaches us from the disconnect path, which is
     * the main thread when the player quits and the network thread when the connection drops.
     * Deleting a VAO from the wrong thread is undefined behaviour that usually looks like working.
     */
    public static void releaseAll() {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(ESRenderCaches::releaseAll);
            return;
        }
        com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache.releaseAll();
        // the per-renderer deformed copies too — they are the ones nothing else owns (doc 31 §3.3)
        com.lowdragmc.entitystudio.client.render.mesh.MorphedMeshes.releaseAll();
        // and the deformation pool, which is the largest single thing this mod holds on the GPU
        com.lowdragmc.entitystudio.client.render.deform.DeformScheduler.releaseAll();
        SkinPalettePool.clear();
        ESTextureCache.clear();
    }
}
