package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.runtime.prefab.DeformCacheUsage;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which subjects get their deformed vertices cached, and which skin in the vertex shader.</b>
 *
 * <p>Both draw the same picture; they differ in cost. Caching spends sixteen bytes a vertex per
 * subject and one dispatch, then draws for free however many passes the frame has — and costs
 * nothing at all on a frame where the bones did not move. Not caching spends the skinning itself,
 * for every vertex of every pass, plus a bone palette per instance per frame.
 *
 * <h2>⚠️⚠️⚠️ The default is the vertex shader, because that is what was measured</h2>
 *
 * <p>This class used to decide per subject from the update-rate tier. That is gone. In a
 * <b>single-pass</b> frame — every vanilla frame, because vanilla draws entities once — the vertex
 * shader still runs for every vertex either way, so the dispatch does not <i>replace</i> work, it
 * <i>adds</i> a pass plus sixteen bytes written and sixteen read per vertex. Caching therefore lost
 * in ten of the eleven configurations benchmarked, including both of the ones this renderer was
 * built for (doc 35 §6.5 has the table). It is also Unreal's shipping configuration:
 * {@code r.SkinCache.CompileShaders} is 0, {@code Auto} follows the level above, and the level above
 * ships off.
 *
 * <p>Three things can flip that answer and <b>none of them is visible from here</b>: how many passes
 * the frame will have (unknown until shader-pack support exists), whether this subject actually
 * moves (knowable only after the fact, from {@link DeformPool.Slot#isCurrent}), and whether the
 * frame is CPU-bound. Until one becomes measurable an automatic rule would be a guess with a tuning
 * knob attached — so the author says instead, with {@link DeformCacheUsage#ENABLED}. Doc 35 Q7
 * tracks it.
 */
public final class DeformPolicy {

    private DeformPolicy() {
    }

    /** Overridden globally — what a scenario flips to exercise one path or the other. */
    @Nullable
    private static Boolean override;

    /**
     * Whether this renderer's subject should have its vertices cached.
     *
     * <p>⚠️ True is a <i>request</i>, not an outcome: the pool may be full or the client may have no
     * compute stage, and either way the subject falls back. {@code RenderPaths} says which happened.
     */
    public static boolean wants(MeshRendererBase renderer) {
        // ⚠️ The test switch outranks the author's setting, and has to: it exists to run a whole
        // scene down the path this machine would not otherwise take, and a prefab that insisted on
        // the other one would put a hole in exactly the coverage it is there to provide.
        if (override != null) {
            return override;
        }
        if (!DeformScheduler.isAvailable()) {
            return false;
        }
        // ⭐⭐⭐ Under a shader pack the answer is not the author's to give. The pack's own entity
        // program is what draws us there (doc 37), and it has never heard of a bone — so a skinned
        // subject reaches it as final vertices or not at all. This is the third of the three things
        // the class note says would flip the default, arriving: caching loses in a single-pass
        // vanilla frame and is a precondition here.
        if (IrisCompat.isUsingShaderPack()) {
            return true;
        }
        return decide(renderer.deformCacheUsage());
    }

    /**
     * The rule itself, with nothing in it that needs a GL context or an entity.
     *
     * <p>Separated so it can be <i>tested</i>: which path a subject takes is invisible on screen, and
     * this project has already shipped one version of this rule that cached nothing at all while the
     * picture looked perfect.
     */
    public static boolean decide(DeformCacheUsage usage) {
        return switch (usage) {
            case ENABLED -> true;
            case DISABLED -> false;
            // ⚠️⚠️ A measured default, not a placeholder — see the class note. Also the same answer
            // in the editor as in the world, deliberately: a preview that quietly took the other
            // path would be a preview of a frame nobody is going to render.
            case AUTO -> false;
        };
    }

    /**
     * Forces every subject onto one path or the other, or back to the rule with {@code null}.
     *
     * <p>Exists so the fallback is actually run. A path taken only by clients this machine does not
     * have is a path that rots, and it rots silently — it keeps compiling.
     */
    public static void forceDeform(@Nullable Boolean value) {
        override = value;
    }
}
