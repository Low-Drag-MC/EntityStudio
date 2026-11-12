package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * How named curves blend: {@code Σ(weight × value)} over every player that ran.
 *
 * <p>Not an approximation of Unreal's rule — it <b>is</b> the rule. {@code BlendCurves} overrides
 * with the first input scaled by its weight and then accumulates the rest scaled by theirs
 * ({@code AnimationRuntime.cpp:230-241}), and {@code Accumulate} is a union by name with
 * {@code value += other × weight} ({@code AnimCurveTypes.h:817-829, 919-932}). Starting at zero and
 * adding every contribution is the same arithmetic.
 *
 * <p>The failure this file exists to prevent is the plausible-looking one: last-writer-wins. With
 * two clips whose curves agree, or with any blend sitting at 0 or 1, last-writer-wins gives the
 * right answer — so every case here is deliberately mid-blend with values that disagree.
 */
public class ClipCurveBlendTest {

    private static final float EPS = 1e-4f;

    private static Clip clipWithCurve(String name, String curveName, float value) {
        return new Clip(
                name,
                1f,
                true,
                new Track[] {
                    new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                        0, 0, 0, 0, 0, 0
                    })
                },
                Clip.NO_NOTIFIES,
                new ClipCurve[] {
                    new ClipCurve(curveName, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {value, value})
                },
                null);
    }

    private static Clip clipWithNoCurves(String name) {
        return constX(name, "spine", 0f, 1f, true);
    }

    /** {@code Blend(a, b, alpha = Mix)} — one knob, so a mid-blend is easy to ask for. */
    private static IRGraph blendGraph() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode a = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode b = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "b"));
        IRNode mix = g.add(NodeTypeIds.VAR_GET, opts("var", "Mix"));
        g.wire(a, "pose", blend, "a");
        g.wire(b, "pose", blend, "b");
        g.wire(mix, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");
        g.var("Mix", VarType.FLOAT, 0f);
        return g.build();
    }

    private static AnimGraphInstance blended(float mix, Clip... clips) {
        AnimGraphInstance inst = AnimGraphBinding.bind(compileOk(blendGraph()), skeleton3(), resolver(clips))
                .newInstance();
        inst.setFloat(inst.paramIndex("Mix"), mix);
        return inst;
    }

    /**
     * ⚠️ <b>Both sides carry a non-zero, unequal value on purpose.</b> The obvious fixture — one
     * side at 0, the other at 1 — cannot fail: {@code 0.5x0 + 0.5x1} and "the last player to run
     * overwrites, and it happened to be the one at 0.5x1" are both 0.5. This test was written that
     * way first, and a mutation to last-writer-wins left it green.
     */
    @Test
    void twoPlayersAtHalfWeightGiveTheWeightedSum() {
        AnimGraphInstance inst = blended(0.5f, clipWithCurve("a", "FootIK", 2f), clipWithCurve("b", "FootIK", 1f));
        inst.update(0.1f);
        assertEquals(1.5f, inst.curveValue("FootIK"), EPS, "0.5x2 + 0.5x1, not either term alone");
    }

    /**
     * An uneven blend, with three distinguishable answers: the weighted sum is 7, a plain average
     * is 6, and last-writer-wins is 6 or 1 depending on which side the tree walks last.
     */
    @Test
    void anUnevenBlendIsWeightedNotAveragedAndNotOverwritten() {
        AnimGraphInstance inst = blended(0.25f, clipWithCurve("a", "FootIK", 8f), clipWithCurve("b", "FootIK", 4f));
        inst.update(0.1f);
        assertEquals(7f, inst.curveValue("FootIK"), EPS, "0.75x8 + 0.25x4");
    }

    /**
     * A curve only one side carries contributes {@code value × weight}, not its full value — the
     * union rule, and the one place "blend" and "the side that has it wins" visibly differ.
     */
    @Test
    void aCurveOnlyOneSideHasStillArrivesScaledByItsWeight() {
        AnimGraphInstance inst = blended(0.25f, clipWithNoCurves("a"), clipWithCurve("b", "Fire", 8f));
        inst.update(0.1f);
        assertEquals(2f, inst.curveValue("Fire"), EPS, "0.25 x 8, not 8");
    }

    /** A branch below the relevancy epsilon is never updated, so it contributes nothing at all. */
    @Test
    void aPrunedBranchContributesNothing() {
        AnimGraphInstance inst = blended(0f, clipWithNoCurves("a"), clipWithCurve("b", "Fire", 8f));
        inst.update(0.1f);
        assertEquals(0f, inst.curveValue("Fire"), EPS);
    }

    /** Cleared every update, or a curve would ratchet upward for as long as the entity lives. */
    @Test
    void theAccumulatorIsClearedEachUpdate() {
        AnimGraphInstance inst = blended(1f, clipWithNoCurves("a"), clipWithCurve("b", "Fire", 3f));
        for (int i = 0; i < 10; i++) {
            inst.update(0.02f);
        }
        assertEquals(3f, inst.curveValue("Fire"), EPS);
    }

    @Test
    void aNameNoClipCarriesReadsAsZeroAndIsNotInTheTable() {
        AnimGraphInstance inst = blended(0.5f, clipWithCurve("a", "FootIK", 1f), clipWithCurve("b", "FootIK", 1f));
        inst.update(0.1f);
        assertEquals(0f, inst.curveValue("Nonexistent"), EPS);
        assertEquals(-1, inst.curveIndex("Nonexistent"));
    }

    /**
     * Interning gives a reader a slot before anything writes it — so a node that asks for a curve
     * name gets a stable index rather than {@code -1} forever, and starts reading real values the
     * moment a clip carrying that name is played.
     */
    @Test
    void interningCreatesASlotThatStartsAtZero() {
        AnimGraphInstance inst = blended(0.5f, clipWithCurve("a", "FootIK", 1f), clipWithCurve("b", "FootIK", 1f));
        int slot = inst.internCurve("Later");
        assertTrue(slot >= 0);
        assertEquals(slot, inst.internCurve("Later"), "interning twice is the same slot");
        inst.update(0.1f);
        assertEquals(0f, inst.curveValue(slot), EPS);
        assertEquals(1f, inst.curveValue("FootIK"), EPS, "and the real one still works");
    }

    // ---- linked layers

    /**
     * A linked layer's curve reaches the graph that linked it.
     *
     * <p>In Unreal a curve rides the pose, so a layer's arrives at the parent for free. Ours are
     * accumulated per instance, which means the handover is a thing that can be forgotten — and
     * forgetting it looks exactly like "my Get Curve Value node returns zero", with the overlay
     * visibly playing and nothing logged.
     *
     * <p>The name is one the parent's own clips do not carry, on purpose: a parent table fixed at
     * bind time would have no slot for it and would drop it just as quietly.
     */
    @Test
    void aLinkedLayersCurveReachesTheGraphThatLinkedIt() {
        Clip base = clipWithNoCurves("base");
        Clip swing = clipWithCurve("swing", "SwordArc", 6f);

        AnimGraphInstance caller = AnimGraphBinding.bind(compileOk(callerGraph()), skeleton3(), resolver(base, swing))
                .newInstance();
        AnimGraphInstance overlay = AnimGraphBinding.bind(compileOk(overlayGraph()), skeleton3(), resolver(base, swing))
                .newInstance();
        assertEquals(-1, caller.curveIndex("SwordArc"), "no clip of the base blueprint defines it");
        assertEquals(1, caller.linkLayers(overlay));

        caller.update(0.1f);

        assertEquals(6f, caller.curveValue("SwordArc"), EPS);
        assertEquals(6f, overlay.curveValue("SwordArc"), EPS, "and the layer still has its own");
    }

    /** Hoisting adds, so two frames must not leave the parent holding twice the value. */
    @Test
    void hoistingDoesNotAccumulateAcrossFrames() {
        AnimGraphInstance caller = AnimGraphBinding.bind(
                        compileOk(callerGraph()),
                        skeleton3(),
                        resolver(clipWithNoCurves("base"), clipWithCurve("swing", "SwordArc", 6f)))
                .newInstance();
        AnimGraphInstance overlay = AnimGraphBinding.bind(
                        compileOk(overlayGraph()),
                        skeleton3(),
                        resolver(clipWithNoCurves("base"), clipWithCurve("swing", "SwordArc", 6f)))
                .newInstance();
        caller.linkLayers(overlay);
        for (int i = 0; i < 5; i++) {
            caller.update(0.05f);
        }
        assertEquals(6f, caller.curveValue("SwordArc"), EPS);
    }

    /** Main: {@code base → Linked Anim Layer("UpperBody") → Output}, with a pass-through of its own. */
    private static IRGraph callerGraph() {
        GB body = new GB(IRGraph.LAYER);
        IRNode bodyOut = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode bodyIn = body.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        body.wire(bodyIn, "pose", bodyOut, "result");

        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode call = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "base"));
        g.wire(player, "pose", call, "in0");
        g.wire(call, "pose", out, "result");
        g.layer("UpperBody", body.build(), "Base");
        return g.build();
    }

    /** A blueprint that exists only to implement {@code UpperBody} — the weapon overlay shape. */
    private static IRGraph overlayGraph() {
        GB body = new GB(IRGraph.LAYER);
        IRNode bodyOut = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode bodyPlayer = body.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "swing"));
        body.wire(bodyPlayer, "pose", bodyOut, "result");

        GB g = new GB(IRGraph.ANIMGRAPH);
        g.add(NodeTypeIds.OUTPUT_POSE);
        g.layer("UpperBody", body.build(), "Base");
        return g.build();
    }

    // ---- blend spaces

    /**
     * A blend space blends its samples' curves by the same weights it blends their poses by.
     *
     * <p>Worth its own case: the blend space owns its playhead and its sample weights, so its curve
     * contribution goes through a different path from the sequence player's, and "the blend space
     * silently produces no curves" is invisible from the pose.
     */
    @Test
    void aBlendSpaceBlendsItsSamplesCurves() {
        BlendSpace space = new BlendSpace(
                "locomotion",
                new BlendSpace.Axis("Speed", 0f, 10f),
                null,
                List.of(new BlendSpace.Sample("walk", 0f, 0f), new BlendSpace.Sample("run", 10f, 0f)));

        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode bs = g.add(NodeTypeIds.BLEND_SPACE, opts("blendSpace", "locomotion"));
        IRNode getX = g.add(NodeTypeIds.VAR_GET, opts("var", "Speed"));
        g.wire(getX, "out", bs, "x");
        g.wire(bs, "pose", out, "result");
        g.var("Speed", VarType.FLOAT, 0f);

        AnimGraphInstance inst = AnimGraphBinding.bind(
                        compileOk(g.build()),
                        skeleton3(),
                        resolver(clipWithCurve("walk", "Stride", 8f), clipWithCurve("run", "Stride", 4f)),
                        name -> "locomotion".equals(name) ? space : null)
                .newInstance();

        inst.setFloat(inst.paramIndex("Speed"), 2.5f);
        inst.update(0.1f);
        assertEquals(7f, inst.curveValue("Stride"), 1e-3f, "0.75x8 + 0.25x4, a quarter of the way to run");
    }
}
