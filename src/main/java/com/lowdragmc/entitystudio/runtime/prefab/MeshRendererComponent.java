package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Draws a rigid mesh at its object's transform — Unity's MeshRenderer, what makes doc 17 §2's "any object in the tree
 * can carry a renderer" mean anything. The sword on a hand is an object under the {@code hand.R} bone carrying one: not
 * skinned, not in the source model, and following the hand because its parent does.
 */
public class MeshRendererComponent extends MeshRendererBase {

    /**
     * Whether copies of this mesh may be drawn together in one call. On by default and almost always right: a crowd of
     * identical props is one draw instead of hundreds. Off where batching cannot serve, chiefly {@link #sortMode},
     * which needs an index order of its own.
     *
     * <p>A request: instancing also needs its shaders loaded, and a group of one issues an ordinary draw either way.
     */
    @Configurable(name = "es.renderer.gpu_instancing", tips = "es.renderer.gpu_instancing.tips")
    private boolean gpuInstancing = true;

    /** Whether this mesh's own triangles are depth-sorted before drawing — see {@link MeshSortMode}. */
    @Configurable(name = "es.renderer.sort_mode", tips = "es.renderer.sort_mode.tips")
    private MeshSortMode sortMode = MeshSortMode.NONE;

    /**
     * The author's word that this mesh does not move within its prefab: in the level it is drawn merged with the others
     * that say so and are drawn alike, a few draws for thousands of parts (doc 86). One that moves, or is given another
     * mesh or material, is drawn on its own again.
     *
     * @implNote Unity's Batching Static, on the renderer rather than the object: only a mesh renderer is merged.
     */
    @Configurable(name = "es.renderer.static_batching", tips = "es.renderer.static_batching.tips")
    private boolean staticBatching;

    @Override
    public String type() {
        return "mesh_renderer";
    }

    /**
     * Whether this renderer may join an instanced batch. Sorting wins over the switch, since both cannot be honoured
     * and only one was asked for by name. Photon resolves it the other way (its instanced path returns before looking
     * at the sort mode), which leaves a setting on screen that silently does nothing.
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
        drawStateChanged();
    }

    public boolean isStaticBatching() {
        return staticBatching;
    }

    @ConfigSetter(field = "staticBatching")
    public void setStaticBatching(boolean staticBatching) {
        this.staticBatching = staticBatching;
        drawStateChanged();
    }
}
