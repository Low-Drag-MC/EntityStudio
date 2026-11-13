package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * Whether a skinned renderer's deformed vertices are cached (computed once into a buffer and drawn from it) or
 * recomputed by every vertex of every pass — Unreal's {@code ESkinCacheUsage}, with the same three constants.
 *
 * <p>Disabling the cache does not disable deformation: the character is skinned and looks identical either way; what
 * changes is where the arithmetic happens and whether the result is kept.
 *
 * <ul>
 *   <li>Caching costs sixteen bytes a vertex per subject and one compute dispatch, then draws for free however many
 *       passes the frame has, and costs nothing on a frame where the bones did not move.
 *   <li>Not caching costs the skinning for every vertex of every pass, plus a bone palette uploaded per instance per
 *       frame: five texels and three more per bone (356 for a 117-bone rig, against six).
 * </ul>
 *
 * <p>Which is cheaper was measured, not assumed — see {@link #AUTO}.
 *
 * <p>Unreal resolves this through four levels (global CVar, project default, per-asset LOD, per-component LOD) because
 * its asset and component are separate objects. Here a prefab's renderer component is the asset-level setting, carried
 * by every entity spawned from it, so there is one level, deliberately.
 */
public enum DeformCacheUsage implements StringRepresentable {

    /**
     * Let the renderer decide. Today that means do not cache.
     *
     * <p>A measured default, not a placeholder. In a single-pass frame (every vanilla frame: vanilla draws entities
     * once) caching lost in ten of the eleven configurations benchmarked, including both this renderer was built for
     * (doc 35 §6.5). The vertex shader runs for every vertex either way, so the dispatch adds a pass rather than
     * replacing work; it only pays when the same vertices are transformed a second time.
     *
     * <p>Also Unreal's shipping configuration: {@code Auto} follows the level above, which ships off
     * ({@code r.SkinCache.CompileShaders} defaults to 0).
     */
    AUTO("auto"),
    /**
     * Always ask for a slot in the deformation pool, for what the renderer cannot know: that a shader pack adds shadow
     * and G-buffer passes, that this character is detailed and barely moves, that the machine is CPU-bound and the
     * palette upload is what hurts.
     *
     * <p>A request, not a guarantee: the pool has a budget, and a subject that does not fit draws through the vertex
     * shader anyway. Capability and preference are not the same knob.
     */
    ENABLED("enabled"),
    /** Never take a slot: skin in the vertex shader, which is what this renderer always did. */
    DISABLED("disabled");

    private final String id;

    DeformCacheUsage(String id) {
        this.id = id;
    }

    /**
     * What is written to disk: LDLib2 keys a persisted {@code StringRepresentable} enum off this, so renaming one
     * orphans the setting in every saved prefab. Also what the dropdown row reads.
     */
    @Override
    public String getSerializedName() {
        return id;
    }
}
