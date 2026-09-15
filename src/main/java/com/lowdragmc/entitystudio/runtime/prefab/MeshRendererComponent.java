package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Draws a rigid mesh at its object's transform — the Unity MeshRenderer analog, and the component
 * design doc 17 §2 needs to exist before "any object in the tree can carry a renderer" means
 * anything.
 *
 * <p>The sword on a hand is this: an object parented under the {@code hand.R} bone carrying one of
 * these. It is not skinned and it is not in the source model — it is a member of the tree like any
 * other, and it follows the hand because its parent does.
 */
public class MeshRendererComponent extends MeshRendererBase {

    /**
     * Whether copies of this mesh may be drawn together in one call.
     *
     * <p>On by default and almost always right: a crowd of identical props is one draw instead of
     * hundreds. Turned off for the cases batching cannot serve — chiefly {@link #sortMode}, which
     * needs an index order of its own.
     *
     * <p>⚠️ A <b>request</b>. Instancing also needs its shaders to have loaded, and a group of one
     * issues an ordinary draw either way.
     */
    @Configurable(name = "entitystudio.renderer.gpu_instancing",
            tips = "entitystudio.renderer.gpu_instancing.tips")
    private boolean gpuInstancing = true;

    /** Whether this mesh's own triangles are depth-sorted before drawing — see {@link MeshSortMode}. */
    @Configurable(name = "entitystudio.renderer.sort_mode",
            tips = "entitystudio.renderer.sort_mode.tips")
    private MeshSortMode sortMode = MeshSortMode.NONE;

    @Override
    public String type() {
        return "mesh_renderer";
    }

    /**
     * Whether this renderer may join an instanced batch.
     *
     * <p>⚠️ Sorting wins over the switch, because the two cannot both be honoured and only one of
     * them was asked for by name. Photon resolves it the other way — its instanced path returns
     * before it ever looks at the sort mode — which leaves a setting on screen that silently does
     * nothing, and this project has paid for that shape before.
     */
    @Override
    public boolean allowsInstancing() {
        return gpuInstancing && sortMode == MeshSortMode.NONE;
    }

    public void setGpuInstancing(boolean instancing) {
        this.gpuInstancing = instancing;
    }

    @Override
    public MeshSortMode sortMode() {
        return sortMode;
    }

    public void setSortMode(MeshSortMode mode) {
        this.sortMode = mode == null ? MeshSortMode.NONE : mode;
    }
}
