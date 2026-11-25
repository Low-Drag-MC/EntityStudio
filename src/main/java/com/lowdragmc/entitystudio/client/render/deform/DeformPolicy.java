package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.runtime.prefab.DeformCacheUsage;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import org.jetbrains.annotations.Nullable;

/**
 * Which subjects get their deformed vertices cached, and which skin in the vertex shader.
 *
 * <p>Both draw the same picture; they differ in cost. Caching spends sixteen bytes a vertex per subject and one
 * dispatch, then draws for free however many passes the frame has, and costs nothing on a frame where the bones did not
 * move. Not caching spends the skinning itself, for every vertex of every pass, plus a bone palette per instance per
 * frame.
 *
 * <p>The default is the vertex shader, because that is what was measured. Deciding per subject from the update-rate
 * tier was dropped: in a single-pass frame (every vanilla frame, as vanilla draws entities once) the vertex shader runs
 * for every vertex either way, so the dispatch does not replace work, it adds a pass plus sixteen bytes written and
 * sixteen read per vertex. Caching lost in ten of the eleven configurations benchmarked, including both this renderer
 * was built for (doc 35 §6.5). It is also Unreal's shipping configuration: {@code r.SkinCache.CompileShaders} is 0,
 * {@code Auto} follows the level above, and the level above ships off.
 *
 * <p>Three things can flip that answer and none is visible from here: how many passes the frame will have (a shader
 * pack is the exception, handled in {@link #wants}), whether
 * this subject actually moves (knowable only after the fact, from {@link DeformPool.Slot#isCurrent}), and whether the
 * frame is CPU-bound. Until one becomes measurable an automatic rule would be a guess with a tuning knob, so the author
 * says instead, with {@link DeformCacheUsage#ENABLED} (doc 35 §7.4).
 */
public final class DeformPolicy {

    private DeformPolicy() {}

    /** Overridden globally — what a scenario flips to exercise one path or the other. */
    @Nullable
    private static Boolean override;

    /**
     * Whether this renderer's subject should have its vertices cached.
     *
     * <p>True is a request, not an outcome: the pool may be full or the client may have no compute stage, and either
     * way the subject falls back. {@code RenderPaths} says which happened.
     */
    public static boolean wants(MeshRendererBase renderer) {
        // The test switch outranks the author's setting: it exists to run a whole scene down the path
        // this machine would not otherwise take, and a prefab insisting on the other one would put a
        // hole in exactly that coverage.
        if (override != null) {
            return override;
        }
        if (!DeformScheduler.isAvailable()) {
            return false;
        }
        // Under a shader pack the answer is not the author's to give. The pack's own entity program
        // draws us there (doc 37) and has never heard of a bone, so a skinned subject reaches it as
        // final vertices or not at all: caching loses in a single-pass vanilla frame and is a
        // precondition here.
        if (IrisCompat.isUsingShaderPack()) {
            return true;
        }
        // A cloth reaches the draw only as final vertices too: blended into the pool after the skinning (doc 72
        // §4.7). Turned away, its section is drawn on the CPU.
        if (renderer instanceof SkinnedMeshRendererComponent skinned
                && skinned.clothInstance() != null
                && skinned.mesh() != null
                && skinned.clothInstance().drawsOn(skinned.mesh())) {
            return true;
        }
        return decide(renderer.deformCacheUsage());
    }

    /**
     * The rule itself, with nothing in it that needs a GL context or an entity.
     *
     * <p>Separated so it can be tested: which path a subject takes is invisible on screen, and one earlier version of
     * this rule cached nothing at all while the picture looked perfect.
     */
    public static boolean decide(DeformCacheUsage usage) {
        return switch (usage) {
            case ENABLED -> true;
            case DISABLED -> false;
            // A measured default, not a placeholder (see the class note). The same answer in the
            // editor as in the world on purpose: a preview that quietly took the other path would
            // preview a frame nobody is going to render.
            case AUTO -> false;
        };
    }

    /**
     * Forces every subject onto one path or the other, or back to the rule with {@code null}.
     *
     * <p>Exists so the fallback is actually run: a path taken only by clients this machine does not have rots
     * silently, because it keeps compiling.
     */
    public static void forceDeform(@Nullable Boolean value) {
        override = value;
    }
}
