package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.SkinPalettePool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.iris.IrisMeshCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MorphedMeshes;
import com.lowdragmc.entitystudio.client.render.mesh.SortedMeshes;
import com.lowdragmc.entitystudio.gui.editor.physics.BodyLines;
import com.mojang.blaze3d.systems.RenderSystem;

/**
 * <b>Everything the render path caches, and the one call that lets go of it.</b>
 *
 * <p>One entry point rather than a {@code clear()} on each cache, because the last arrangement had
 * three of those and two were called by nobody — a VAO and two GL buffers per mesh ever drawn, held
 * for the life of the process. Native memory does not show in a heap dump and does not fail a test.
 * A cache added to this package has exactly one place to be added to.
 *
 * <p>Called on <b>logging out</b> and on <b>re-import</b> (the cached meshes were rebuilt, so every
 * key here is stale by identity). All of it is lazy, so releasing early costs one re-upload and
 * releasing late costs an unbounded amount.
 */
public final class ESRenderCaches {

    private ESRenderCaches() {}

    /**
     * Frees every cached render resource. Safe from any thread and safe to call twice.
     *
     * <p>⚠️ <b>The GL half has to happen on the render thread</b> and this is not always called from
     * it: {@code ClientPlayerNetworkEvent.LoggingOut} arrives on the main thread when the player
     * quits and on the network thread when the connection drops. Deleting a VAO from the wrong
     * thread is undefined behaviour that usually looks like working.
     */
    public static void releaseAll() {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(ESRenderCaches::releaseAll);
            return;
        }
        MeshRenderCache.releaseAll();
        // the per-renderer deformed copies too — those are the ones nothing else owns (doc 31 §3.3)
        MorphedMeshes.releaseAll();
        SortedMeshes.releaseAll();
        // ⚠️ Its vertex arrays are keyed on a shader-pack program, and a reload is exactly when
        // those are relinked — so this is a correctness release as much as a lifetime one
        IrisMeshCache.releaseAll();
        // and the deformation pool, the largest single thing this mod holds on the GPU
        DeformScheduler.releaseAll();
        // and the two draw paths' own scratch, which nothing freed until these two lines existed
        InstanceBatcher.releaseAll();
        MeshDrawCall.releaseAll();
        SkinPalettePool.clear();
        ESTextureCache.clear();
        RenderBounds.clear();
        BodyLines.releaseAll();
        ColliderOutlines.releaseAll();
        NavDebugRenderer.releaseAll();
    }
}
