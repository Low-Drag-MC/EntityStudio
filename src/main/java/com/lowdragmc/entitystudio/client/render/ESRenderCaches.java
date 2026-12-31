package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.prefab.MaterialPassCache;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.SkinPalettePool;
import com.lowdragmc.entitystudio.client.prefab.StaticBatches;
import com.lowdragmc.entitystudio.client.prefab.WorldUIPanel;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.iris.IrisBatch;
import com.lowdragmc.entitystudio.client.render.iris.IrisMeshCache;
import com.lowdragmc.entitystudio.client.render.iris.IrisVertexLight;
import com.lowdragmc.entitystudio.client.render.iris.PackFaceSplit;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.client.render.mesh.HullGroups;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MorphedMeshes;
import com.lowdragmc.entitystudio.client.render.mesh.SortedMeshes;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.gui.editor.physics.BodyLines;
import com.lowdragmc.entitystudio.runtime.prefab.ClothBuilds;
import com.mojang.blaze3d.systems.RenderSystem;

/**
 * Everything the render path caches, and the one call that lets go of it.
 *
 * <p>One entry point rather than a {@code clear()} on each cache: when there were three of those, two were called by
 * nobody, holding a VAO and two GL buffers per mesh ever drawn for the life of the process. Native memory does not
 * show in a heap dump and does not fail a test. A cache added to this package belongs here.
 *
 * <p>Called on logging out and on re-import (the cached meshes were rebuilt, so every key here is stale by identity).
 * All of it is lazy, so releasing early costs one re-upload and releasing late costs an unbounded amount.
 */
public final class ESRenderCaches {

    private ESRenderCaches() {}

    /**
     * Frees what is kept for an asset nothing holds any more: the buffers of a mesh collected once it was unloaded and
     * nothing drew it, a released texture not drawn lately (doc 66 §7.1), the level's light no mesh asked for lately
     * (doc 82). Render thread, once a frame.
     */
    public static void sweep() {
        WorldUIPanel.sweep();
        PackFaceSplit.sweep();
        MeshRenderCache.sweep();
        HullGroups.sweep();
        IrisMeshCache.sweep();
        ESTextureCache.sweep();
        GlowMasks.sweep();
        LevelLightVolume.sweep();
        IrisVertexLight.sweep();
        FallbackBuffers.sweep();
    }

    /**
     * Frees every cached render resource. Safe from any thread and safe to call twice.
     *
     * <p>The GL half has to run on the render thread, and this is not always called from it:
     * {@code ClientPlayerNetworkEvent.LoggingOut} arrives on the main thread when the player quits and on the network
     * thread when the connection drops. Deleting a VAO from the wrong thread is undefined behaviour that usually looks
     * like working.
     */
    public static void releaseAll() {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(ESRenderCaches::releaseAll);
            return;
        }
        MeshRenderCache.releaseAll();
        // the per-renderer deformed copies, which nothing else owns (doc 31 §3.3)
        MorphedMeshes.releaseAll();
        HullGroups.releaseAll();
        SortedMeshes.releaseAll();
        IrisMeshCache.releaseAll();
        PackFaceSplit.releaseAll();
        GlowMasks.releaseAll();
        WorldUIPanel.releaseAll();
        // the deformation pool, the largest single thing this mod holds on the GPU
        DeformScheduler.releaseAll();
        // and the shader pack's batch pool beside it (doc 37 §8)
        IrisBatch.releaseAll();
        // the passes drawn late, the scene they read and their target under a pack (doc 77 §3.4)
        LatePass.releaseAll();
        // the shader graphs found by reference, compiled against the library this session had
        ShaderGraphs.forget();
        // the passes kept per section, which hold resolved textures and programs (doc 79 §6.9)
        MaterialPassCache.releaseAll();
        // the cloth builds kept for sharing, each holding its cloth, mesh and rig, and so the mesh's buffers above
        ClothBuilds.clear();
        // the draw paths' own scratch
        InstanceBatcher.releaseAll();
        MeshDrawCall.releaseAll();
        FallbackBuffers.releaseAll();
        // the level's light kept for meshes lit where their vertices are, which holds on to the level (doc 82)
        LevelLightVolume.releaseAll();
        IrisVertexLight.releaseAll();
        SkinPalettePool.clear();
        ESTextureCache.clear();
        // the merged static parts, which hold their renderers marked and their meshes' buffers (doc 86)
        StaticBatches.clear();
        RenderBounds.clear();
        BodyLines.releaseAll();
        ColliderOutlines.releaseAll();
        NavDebugRenderer.releaseAll();
        // the last body drawn, which holds on to the level it was in
        MoverVisualOffset.forget();
    }
}
