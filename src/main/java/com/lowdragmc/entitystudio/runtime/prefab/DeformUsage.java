package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * Whether a skinned renderer's vertices are deformed once into a buffer, or deformed again by every
 * vertex of every pass.
 *
 * <p><b>Both draw the same picture.</b> This is a performance decision and nothing else, which is
 * exactly why it needs an author's answer sometimes: the two paths cross over, and the measurement
 * that decides where says the automatic rule cannot see the whole picture.
 *
 * <ul>
 *   <li>Deforming into the pool costs sixteen bytes a vertex per subject and one compute dispatch,
 *       then draws for free however many passes the frame has — and costs <b>nothing at all</b> on a
 *       frame where the bones did not move.
 *   <li>Deforming in the vertex shader costs nothing but the skinning, again for every vertex of
 *       every pass, plus a whole bone palette uploaded per instance per frame (five texels and three
 *       more per bone — three hundred and fifty-six of them for a hundred-and-seventeen-bone rig).
 * </ul>
 *
 * <p>So a large, close, rarely-moving or many-boned subject wants the pool, and a crowd of small
 * ones that are all animating does not: measured, a thousand five hundred animating copies of a
 * twenty-five-bone model lost 13% of the frame rate to it, because in a single-pass frame the vertex
 * shader still runs for every one of them and the deformation is simply one more pass on top.
 *
 * <p>This is Unreal's {@code ESkinCacheUsage { Auto, Disabled = -1, Enabled = 1 }}, and it is the
 * same three answers for the same reason. Unreal resolves it through four levels (global CVar,
 * project default, per-asset LOD, per-component LOD) because its asset and its component are
 * separate objects. Ours are not — <b>a prefab's renderer component is the asset-level setting</b>,
 * and every entity spawned from that prefab carries it — so there is one level here, deliberately.
 */
public enum DeformUsage implements StringRepresentable {

    /** Let the renderer decide. What that means today is {@code DeformPolicy}. */
    AUTO("auto"),
    /**
     * Always ask for a slot in the deformation pool.
     *
     * <p>⚠️ A <b>request</b>, not a guarantee. The pool has a budget, and a subject that does not
     * fit draws through the vertex shader anyway — that is a question of capability, while this is
     * a question of preference, and the two are not allowed to be the same knob.
     */
    ALWAYS("always"),
    /** Never take a slot: deform in the vertex shader, which is what this renderer always did. */
    NEVER("never");

    private final String id;

    DeformUsage(String id) {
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
