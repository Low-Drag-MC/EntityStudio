package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.DeformCacheUsage;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which subjects get a deformed copy of their geometry, and which deform in the vertex shader.</b>
 *
 * <p>Both paths draw the same picture. They differ in what they cost:
 *
 * <ul>
 *   <li>Deforming into the pool spends VRAM — sixteen bytes a vertex, per subject — and one compute
 *       dispatch, and then draws for free however many passes the frame has, and costs <b>nothing at
 *       all</b> on a frame where the subject did not move.
 *   <li>Deforming in the vertex shader spends nothing but the skinning itself, again for every vertex
 *       of every pass, and uploads a whole bone palette per instance per frame.
 * </ul>
 *
 * <h2>⚠️⚠️⚠️ The default is the vertex shader, because that is what was measured</h2>
 *
 * <p>This class used to try to decide per subject, from the update-rate tier. That is gone, and the
 * reason is doc 35 §6.5: in a <b>single-pass</b> frame — which is every vanilla frame, because
 * vanilla draws entities once — deforming into a buffer <b>loses in ten of the eleven configurations
 * measured</b>, including both of the ones this renderer was built for. A crowd of fifteen hundred
 * loses 1.5 ms; fifty twenty-thousand-vertex characters lose 0.05 ms of a 0.7 ms frame. Nothing was
 * faster except a scene with one subject in it, and that was inside the noise.
 *
 * <p>The arithmetic is not subtle once stated: the vertex shader still runs for every vertex either
 * way, so the dispatch is not <i>replacing</i> work, it is <i>adding</i> a pass — plus sixteen bytes
 * written and sixteen read per vertex. What it buys back only exists when the same vertices are
 * transformed a second time, and in vanilla they never are.
 *
 * <p>So there is no cleverness here any more. <b>{@link DeformCacheUsage#AUTO} does not deform</b>, and
 * this is exactly Unreal's shipping configuration: {@code r.SkinCache.CompileShaders} is 0 by
 * default, {@code Auto} means "follow the level above", and the level above ships off. An author who
 * knows something the renderer cannot — that a shader pack will add passes, that this character
 * barely moves, that this machine is CPU-bound and the palette upload is the problem — says so with
 * {@link DeformCacheUsage#ENABLED}.
 *
 * <h2>What would make AUTO worth writing again</h2>
 *
 * <p>Three things can flip the answer, and <b>none of them is visible from here</b>: how many passes
 * the frame will have (unknown until shader-pack support exists), whether this subject is actually
 * moving (knowable only after the fact, from {@code DeformPool.Slot#isCurrent}), and whether the
 * frame is CPU-bound (where the deformed path's six-texel instance beats a hundred-and-seventeen-bone
 * palette's three hundred and fifty-six). Doc 35 Q7 is where that is tracked. Until one of them is
 * measurable, an automatic rule would be a guess with a tuning knob attached.
 */
public final class DeformPolicy {

    private DeformPolicy() {
    }

    /** Overridden globally — what a scenario flips to exercise one path or the other. */
    @Nullable
    private static Boolean override;

    /**
     * Whether this renderer's subject should deform into the pool.
     *
     * <p>⚠️ True is a <i>request</i>, not an outcome: the pool may be full, the client may have no
     * compute stage, and either way the subject falls back. {@code RenderPaths} says which happened.
     */
    public static boolean wants(MeshRendererBase renderer) {
        // ⚠️ The test switch outranks the author's setting, and has to: it exists to run a whole
        // scene down the path this machine would not otherwise take, and a prefab that insisted on
        // the other one would put a hole in exactly the coverage it is there to provide.
        if (override != null) {
            return override;
        }
        return DeformScheduler.isAvailable() && decide(renderer.deformCacheUsage());
    }

    /**
     * The rule itself, with nothing in it that needs a GL context or an entity.
     *
     * <p>Separated so it can be <i>tested</i>: which path a subject takes is invisible on screen and
     * expensive to observe in a running client, and it is the kind of decision that is quietly wrong
     * for a whole release — this project has already shipped one version of it that deformed nothing
     * at all while the picture looked perfect.
     *
     * <p>⚠️ It takes the author's setting and <b>nothing else</b>, which is the whole point of the
     * class note: every input an automatic rule would want is either unknowable here or was measured
     * and found not to help. When one of them becomes measurable it gains a parameter, and this
     * signature changing is the review that deserves.
     */
    public static boolean decide(DeformCacheUsage usage) {
        return switch (usage) {
            case ENABLED -> true;
            case DISABLED -> false;
            // ⚠️⚠️⚠️ Not a placeholder, a measured default — see the class note and doc 35 §6.5.
            // It is also the same answer in the editor as in the world, deliberately: a preview that
            // quietly took the other path would be a preview of a frame nobody is going to render,
            // and "the editor is like the world but not the world" has cost this project a real bug
            // before. An author who enables the cache sees it enabled in the viewport too.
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

    /** Whether the rule is being overridden — what a report says instead of quoting a decision. */
    public static boolean isOverridden() {
        return override != null;
    }
}
