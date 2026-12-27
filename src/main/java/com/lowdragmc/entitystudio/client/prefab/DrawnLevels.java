package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The level of detail each mesh renderer was last drawn at in one of the editor's viewports, for its statistics.
 * Render thread.
 */
public final class DrawnLevels {

    /** Without those drawn at 0. */
    private final Map<MeshRendererBase, Integer> levels = new WeakHashMap<>();

    private int version;

    public void drew(MeshRendererBase renderer, int level) {
        Integer before = level == 0 ? levels.remove(renderer) : levels.put(renderer, level);
        if ((before == null ? 0 : before) != level) {
            version++;
        }
    }

    /** 0, the mesh itself, for a renderer not drawn yet. */
    public int of(MeshRendererBase renderer) {
        return levels.getOrDefault(renderer, 0);
    }

    /** Another number whenever an answer of {@link #of} changed. */
    public int version() {
        return version;
    }
}
