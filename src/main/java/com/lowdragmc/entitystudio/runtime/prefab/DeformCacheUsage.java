package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * Whether a skinned renderer's deformed vertices are <b>cached</b> — computed once into a buffer and
 * drawn from it — or recomputed by every vertex of every pass.
 *
 * <p>⚠️ <b>Disabling the cache does not disable deformation.</b> The character is skinned either way
 * and looks identical either way; what changes is where the arithmetic happens and whether the
 * result is kept. The name says <i>cache</i> for that reason, and so does Unreal's: this is
 * {@code ESkinCacheUsage { Auto = 0, Disabled = -1, Enabled = 1 }}, three answers to the same
 * question, and the constants are its constants so that a reader who knows one knows the other.
 *
 * <ul>
 *   <li>Caching costs sixteen bytes a vertex per subject and one compute dispatch, then draws for
 *       free however many passes the frame has — and costs <b>nothing at all</b> on a frame where
 *       the bones did not move.
 *   <li>Not caching costs the skinning itself, again for every vertex of every pass, plus a whole
 *       bone palette uploaded per instance per frame: five texels and three more per bone, which is
 *       three hundred and fifty-six of them for a hundred-and-seventeen-bone rig against six.
 * </ul>
 *
 * <p>Which is cheaper was measured rather than assumed, and the answer surprised the person who
 * built it — see {@link AUTO}.
 *
 * <p>Unreal resolves this through four levels (global CVar, project default, per-asset LOD,
 * per-component LOD) because its asset and its component are separate objects. Ours are not —
 * <b>a prefab's renderer component is the asset-level setting</b>, and every entity spawned from
 * that prefab carries it — so there is one level here, deliberately.
 */
public enum DeformCacheUsage implements StringRepresentable {

    /**
     * Let the renderer decide. <b>Today that means: do not cache.</b>
     *
     * <p>⚠️⚠️ A measured default, not a placeholder. In a single-pass frame — which is every vanilla
     * frame, because vanilla draws entities once — caching lost in ten of the eleven configurations
     * benchmarked, including both of the ones this renderer was built for (doc 35 §6.5). The vertex
     * shader runs for every vertex either way, so the dispatch does not <i>replace</i> that work, it
     * <i>adds</i> a pass; what it buys back only exists when the same vertices are transformed a
     * second time.
     *
     * <p>This is also Unreal's shipping configuration: {@code r.SkinCache.CompileShaders} defaults
     * to 0, {@code Auto} means "follow the level above", and the level above ships off.
     */
    AUTO("auto"),
    /**
     * Always ask for a slot in the deformation pool.
     *
     * <p>For what the renderer cannot know: that a shader pack will add a shadow pass and a G-buffer
     * pass, that this character is detailed and barely moves, that this machine is CPU-bound and the
     * palette upload is what hurts.
     *
     * <p>⚠️ A <b>request</b>, not a guarantee. The pool has a budget, and a subject that does not fit
     * draws through the vertex shader anyway — that is a question of capability, while this is a
     * question of preference, and the two are not allowed to be the same knob.
     */
    ENABLED("enabled"),
    /** Never take a slot: skin in the vertex shader, which is what this renderer always did. */
    DISABLED("disabled");

    private final String id;

    DeformCacheUsage(String id) {
        this.id = id;
    }

    /**
     * ⚠️ <b>What is written to disk.</b> LDLib2 keys a persisted enum off
     * {@code getSerializedName()} when the constant is {@code StringRepresentable}, so renaming one
     * of these orphans the setting in every saved prefab. It is also what the dropdown row reads.
     */
    @Override
    public String getSerializedName() {
        return id;
    }
}
