package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.DeformUsage;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which subjects get a deformed copy of their geometry, and which deform in the vertex shader.</b>
 *
 * <p>Both paths draw the same picture. They differ in what they cost, and the costs cross over:
 *
 * <ul>
 *   <li>Deforming into the pool spends VRAM — sixteen bytes a vertex, per subject — and one dispatch,
 *       and then draws for free however many passes the frame has, and costs <b>nothing at all</b> on
 *       a frame where the subject did not move.
 *   <li>Deforming in the vertex shader spends nothing but the skinning itself, again for every vertex
 *       of every pass, and uploads a whole bone palette per instance per frame.
 * </ul>
 *
 * <p>So the pool wins for a subject that is large, close, or drawn several times (a shader pack adds
 * a shadow pass and a G-buffer pass), and loses for a distant crowd where the geometry memory dwarfs
 * the arithmetic saved. Unreal draws the same conclusion and leaves it to a per-asset and
 * per-component setting; its shipping default does not even compile the compute path.
 *
 * <h2>The metric is one this renderer already had</h2>
 *
 * <p>Update-rate tier 1 means "drawn at full rate", which {@code ESUpdateRate} decides from the
 * subject's screen-projected radius — the same measure Unreal picks a mesh LOD with. A subject
 * important enough to animate every frame is a subject worth deforming once instead of once per
 * pass, and one throttled to every second or fourth frame is by definition small or far away.
 *
 * <p>⚠️ <b>Deliberately not a new significance system.</b> A second opinion about how important a
 * subject is would be a second thing to tune and a second thing to be wrong, and the first one is
 * already measured, already tested and already driving a decision of exactly this shape.
 *
 * <h2>And an author can overrule all of it</h2>
 *
 * <p>{@link DeformUsage} on the renderer component wins over the automatic rule, because the rule
 * cannot see the two things that decide the answer: how many passes the frame will have, and whether
 * this particular character actually moves. A twenty-thousand-vertex model that stands still is the
 * best case there is for the pool, and nothing measurable at draw time distinguishes it from one
 * that never stops — until after the fact.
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
        if (!DeformScheduler.isAvailable()) {
            return false;
        }
        Entity host = renderer.hostEntity();
        ESEntityRuntime runtime = host == null ? null : ESEntityRuntime.of(host);
        int updateRate = runtime == null ? 1 : runtime.updateRate().updateRate();
        return decide(renderer.deformUsage(), host != null, updateRate);
    }

    /**
     * The rule itself, with nothing in it that needs a GL context or an entity.
     *
     * <p>Separated so it can be <i>tested</i>: which path a subject takes is invisible on screen and
     * expensive to observe in a running client, and it is the kind of decision that is quietly wrong
     * for a whole release. Everything above this line is gathering the three inputs.
     *
     * @param inWorld    false for the editor preview, which has no entity behind it
     * @param updateRate the subject's URO tier — 1 is every frame, and bigger is rarer
     */
    public static boolean decide(DeformUsage usage, boolean inWorld, int updateRate) {
        return switch (usage) {
            case NEVER -> false;
            case ALWAYS -> true;
            // the editor preview: one subject, looked at closely, and the thing an author is judging
            // the result by. It is also the case where a pool of one costs nothing.
            case AUTO -> !inWorld || updateRate
                    < com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate.UNSEEN_RATE;
            // ⚠️ AUTO's world rule is NOT "tier 1". The update-rate tiers are Unreal's defaults for
            // skipping ANIMATION, and they are far more aggressive than they sound: measured, a
            // humanoid is only at full rate within about 1.3 blocks, and past 1.9 it is already down
            // to every third frame. Gating deformation on that would mean almost nothing was ever
            // deformed, which is the state this first ran in — the counters said zero and the
            // picture said nothing at all.
            //
            // What the tier is good for here is the other end: a subject throttled all the way down
            // is far enough away that it would occupy pool space it barely benefits from.
            //
            // ⚠️⚠️ And that is the whole of it, which the bench says is not enough (doc 35 §6.5,
            // Q6): a crowd that all fits and is all animating takes this path and loses 13% of the
            // frame rate to it. Until there is a measurement of the other end — a few high-detail
            // characters — this rule has exactly one scene behind it, and that scene disagrees with
            // it. NEVER and ALWAYS are how an author escapes it in the meantime.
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
