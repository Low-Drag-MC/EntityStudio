package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The Blend node as Unreal's Two Way Blend ({@code AnimNode_TwoWayBlend.cpp}): the alpha by each of its three
 * recipes — a number through its clamp then its scale, a switch faded in and out, a named curve as the previous update
 * finished it — and the Option category's two switches. Asserted on the spine's x: A holds it at 0, B at 10 (or ramps
 * it), so the spine reads ten times the alpha.
 */
class TwoWayBlendTest {

    private static final float EPS = 1e-3f;
    private static final int SPINE = 1;

    /** {@code Blend(A ← a, B ← b, options)}, the alpha pin from the float variable {@code alpha} and the switch from {@code on}. */
    private static AnimGraphInstance blend(Map<String, Object> options, Clip a, Clip b) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND, options);
        IRNode pa = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", a.name()));
        IRNode pb = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", b.name()));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "alpha"));
        IRNode on = g.add(NodeTypeIds.VAR_GET, opts("var", "on"));
        g.wire(pa, "pose", blend, "a");
        g.wire(pb, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(on, "out", blend, "enabled");
        g.wire(blend, "pose", out, "result");
        g.var("alpha", VarType.FLOAT, 0f);
        g.var("on", VarType.BOOL, 0f);
        return AnimGraphBinding.bind(compileOk(g.build()), skeleton3(), resolver(a, b))
                .newInstance();
    }

    private static AnimGraphInstance zeroTen(Map<String, Object> options) {
        return blend(options, constX("a", "spine", 0f, 1f, true), constX("b", "spine", 10f, 1f, true));
    }

    private static float spineX(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tx(SPINE);
    }

    // ---- Float

    @Test
    void aNumberIsTheMix() {
        AnimGraphInstance inst = zeroTen(Map.of());
        inst.setFloat(inst.paramIndex("alpha"), 0.3f);
        inst.update(0.1f);
        assertEquals(3f, spineX(inst), EPS);
    }

    /**
     * Unreal's order, {@code AlphaScaleBias.ApplyTo(AlphaScaleBiasClamp.ApplyTo(Alpha))}: the clamp first, then the
     * scale. 0.25 clamped to 0.2 and doubled is 0.4; doubled first and clamped it would be 0.2.
     */
    @Test
    void aNumberGoesThroughItsClampThenItsScaleBias() {
        AnimGraphInstance inst = zeroTen(opts(
                "alphaScaleBiasClamp/clampResult",
                true,
                "alphaScaleBiasClamp/clampMax",
                0.2f,
                "alphaScaleBias/scale",
                2f));
        inst.setFloat(inst.paramIndex("alpha"), 0.25f);
        inst.update(0.1f);
        assertEquals(4f, spineX(inst), EPS);
    }

    /** The clamp's Interp Result: a jump in the number is eased toward at the interp speed, not taken at once. */
    @Test
    void aNumberEasesTowardItsTargetAtTheClampsInterpSpeed() {
        AnimGraphInstance inst = zeroTen(
                opts("alphaScaleBiasClamp/interpResult", true, "alphaScaleBiasClamp/interpSpeedIncreasing", 5f));
        inst.update(0.1f);
        inst.setFloat(inst.paramIndex("alpha"), 1f);
        inst.update(0.1f);
        // FInterpTo: half the distance at 5 per second over a tenth
        assertEquals(5f, spineX(inst), EPS);
    }

    // ---- Bool

    /** A switch: on fades to B over Blend In Time, off back to A over Blend Out Time, along the blend option. */
    @Test
    void aSwitchFadesInAndOutOverItsOwnTimes() {
        AnimGraphInstance inst = zeroTen(opts(
                "alphaInputType",
                "Bool",
                "alphaBoolBlend/blendInTime",
                0.4f,
                "alphaBoolBlend/blendOutTime",
                0.2f,
                "alphaBoolBlend/blendOption",
                "LINEAR"));
        int on = inst.paramIndex("on");
        inst.update(0.1f);
        assertEquals(0f, spineX(inst), EPS, "off from the start: no fade in from nothing");
        inst.setBool(on, true);
        inst.update(0.1f);
        assertEquals(2.5f, spineX(inst), EPS, "a quarter of the 0.4 s blend in");
        inst.update(0.3f);
        assertEquals(10f, spineX(inst), EPS);
        inst.setBool(on, false);
        inst.update(0.1f);
        assertEquals(5f, spineX(inst), EPS, "half of the 0.2 s blend out");
    }

    // ---- Curve

    /**
     * A named curve, as the previous update finished it — Unreal's {@code GetCurveValue}. Both poses carry the curve
     * at 0.7, so whatever the mix it sums to 0.7: the first update has nothing before it and is all A, every one
     * after is 0.7 of B.
     */
    @Test
    void aCurveAlphaReadsWhatThePreviousUpdateFinishedWith() {
        AnimGraphInstance inst = blend(
                opts("alphaInputType", "Curve", "alphaCurveName", "Mix"),
                withCurve("a", 0f, "Mix", 0.7f),
                withCurve("b", 10f, "Mix", 0.7f));
        inst.update(0.1f);
        assertEquals(0f, spineX(inst), EPS, "nothing finished before the first update");
        inst.update(0.1f);
        assertEquals(7f, spineX(inst), EPS);
        inst.update(0.1f);
        assertEquals(7f, spineX(inst), EPS, "and stays there");
    }

    /** The curve path goes through the clamp table, not the outer scale and bias — as Unreal's does. */
    @Test
    void aCurveAlphaGoesThroughTheClampAndNotTheScaleBias() {
        AnimGraphInstance inst = blend(
                opts(
                        "alphaInputType",
                        "Curve",
                        "alphaCurveName",
                        "Mix",
                        "alphaScaleBiasClamp/scale",
                        0.5f,
                        "alphaScaleBias/bias",
                        0.3f),
                withCurve("a", 0f, "Mix", 0.8f),
                withCurve("b", 10f, "Mix", 0.8f));
        inst.update(0.1f);
        inst.update(0.1f);
        assertEquals(4f, spineX(inst), EPS);
    }

    // ---- Option

    /**
     * Reset Child On Activation: a pose coming back from no weight starts from its beginning — before the update
     * it comes back on (Unreal's {@code FAnimNode_TwoWayBlend::Update_AnyThread}), so that update's time is played
     * from the start: 0.1 s in, not reset afterwards to 0 and not 0.6 s in.
     */
    @Test
    void resetChildOnActivationRestartsAPoseThatComesBack() {
        for (boolean reset : new boolean[] {false, true}) {
            AnimGraphInstance inst = blend(
                    opts("resetChildOnActivation", reset),
                    constX("a", "spine", 0f, 1f, true),
                    linearX("b", "spine", 0f, 10f, 1f, false));
            int alpha = inst.paramIndex("alpha");
            inst.setFloat(alpha, 1f);
            inst.update(0.5f);
            inst.setFloat(alpha, 0f);
            inst.update(0.2f);
            inst.setFloat(alpha, 1f);
            inst.update(0.1f);
            assertEquals(reset ? 1f : 6f, spineX(inst), EPS, "reset = " + reset);
        }
    }

    /** The same for A, and through a partial alpha: relevant again is relevant again, whatever the share. */
    @Test
    void resetChildOnActivationRestartsASideComingBackToAPartialShare() {
        AnimGraphInstance inst = blend(
                opts("resetChildOnActivation", true),
                linearX("a", "spine", 0f, 10f, 1f, false),
                constX("b", "spine", 0f, 1f, true));
        int alpha = inst.paramIndex("alpha");
        inst.update(0.5f); // A alone, 0.5 s in
        inst.setFloat(alpha, 1f);
        inst.update(0.2f); // B alone: A has no weight
        inst.setFloat(alpha, 0.5f);
        inst.update(0.1f); // A back at half: restarted, 0.1 s in
        assertEquals(0.5f * 1f, spineX(inst), EPS);
    }

    /**
     * Always Update Children: the pose with no weight plays on unseen and comes back where it got to — ticked at the
     * smallest weight that counts, not at full weight: a curve it carries at 1 reaches the table at 2e-4.
     */
    @Test
    void alwaysUpdateChildrenKeepsTheHiddenPosePlaying() {
        for (boolean always : new boolean[] {false, true}) {
            AnimGraphInstance inst = blend(
                    opts("alwaysUpdateChildren", always),
                    constX("a", "spine", 0f, 1f, true),
                    new Clip(
                            "b",
                            1f,
                            false,
                            new Track[] {linearXTrack("spine", 0f, 10f, 1f)},
                            Clip.NO_NOTIFIES,
                            new ClipCurve[] {
                                new ClipCurve(
                                        "Hidden", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {1f, 1f})
                            },
                            null));
            inst.update(0.3f);
            assertEquals(
                    always ? 2f * AnimNode.RELEVANCY_EPS : 0f,
                    inst.curveValue("Hidden"),
                    1e-7f,
                    "always = " + always + ": the hidden pose's share");
            inst.setFloat(inst.paramIndex("alpha"), 1f);
            inst.update(0f);
            assertEquals(always ? 3f : 0f, spineX(inst), EPS, "always = " + always);
        }
    }

    // ---- relevance, read off the node's own alpha

    /**
     * Unreal's relevance is the node's own alpha against {@code ZERO_ANIMWEIGHT_THRESH} (1e-5) — not the accumulated
     * weight against the graph's pruning threshold (1e-4). An alpha of 5e-5 still plays B; 1 − 5e-6 no longer plays A.
     */
    @Test
    void aSideIsRelevantByTheNodesOwnAlpha() {
        AnimGraphInstance inst =
                blend(Map.of(), linearX("a", "spine", 0f, 10f, 1f, false), linearX("b", "spine", 0f, 10f, 1f, false));
        int alpha = inst.paramIndex("alpha");
        inst.setFloat(alpha, 5e-5f);
        inst.update(0.2f); // both relevant: both 0.2 s in
        inst.setFloat(alpha, 1f - 5e-6f);
        inst.update(0.3f); // only B: A stays at 0.2 s, B goes to 0.5 s
        inst.setFloat(alpha, 0f);
        inst.update(0f);
        assertEquals(2f, spineX(inst), EPS, "A was frozen at 0.2 s");
        inst.setFloat(alpha, 1f);
        inst.update(0f);
        assertEquals(5f, spineX(inst), EPS, "B played through the tiny alpha");
    }

    /** An alpha that is NaN — a pin dividing by zero — is all of B, as Unreal's FMath::Clamp makes it. */
    @Test
    void aNaNAlphaIsAllOfB() {
        AnimGraphInstance inst = zeroTen(Map.of());
        inst.setFloat(inst.paramIndex("alpha"), Float.NaN);
        inst.update(0.1f);
        assertEquals(10f, spineX(inst), EPS);
    }

    // ---- defaults

    /** Unreal's defaults: an unwired switch is on (bAlphaBoolEnabled true), and its fade is Hermite Cubic. */
    @Test
    void anUnwiredSwitchIsOnAndTheFadeIsHermiteCubic() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND, opts("alphaInputType", "Bool"));
        IRNode pa = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode pb = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "b"));
        g.wire(pa, "pose", blend, "a");
        g.wire(pb, "pose", blend, "b");
        g.wire(blend, "pose", out, "result");
        AnimGraphInstance unwired = AnimGraphBinding.bind(
                        compileOk(g.build()),
                        skeleton3(),
                        resolver(constX("a", "spine", 0f, 1f, true), constX("b", "spine", 10f, 1f, true)))
                .newInstance();
        unwired.update(0.1f);
        assertEquals(10f, spineX(unwired), EPS, "unwired, the switch is on");

        AnimGraphInstance eased = zeroTen(opts("alphaInputType", "Bool", "alphaBoolBlend/blendInTime", 0.4f));
        eased.update(0.1f);
        eased.setBool(eased.paramIndex("on"), true);
        eased.update(0.1f);
        assertEquals(10f * 0.25f * 0.25f * (3f - 2f * 0.25f), spineX(eased), EPS, "a quarter in, Hermite Cubic");
    }

    /** Back to the start, a switch that was fading starts again from where it stands — snapped, as at first. */
    @Test
    void aRewindSnapsTheSwitchAgain() {
        AnimGraphInstance inst = zeroTen(opts(
                "alphaInputType", "Bool", "alphaBoolBlend/blendInTime", 1f, "alphaBoolBlend/blendOption", "LINEAR"));
        inst.update(0.1f);
        inst.setBool(inst.paramIndex("on"), true);
        inst.update(0.1f);
        assertEquals(1f, spineX(inst), EPS, "fading in");
        inst.resetToInitial();
        inst.update(0.1f);
        assertEquals(10f, spineX(inst), EPS, "after the rewind: on at once");
    }

    /** Always Update Children is a pin Unreal hides by default ({@code PinHiddenByDefault}): wired, the wire decides. */
    @Test
    void alwaysUpdateChildrenWiredToAVariable() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode pa = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode pb = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "b"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "alpha"));
        IRNode always = g.add(NodeTypeIds.VAR_GET, opts("var", "always"));
        g.wire(pa, "pose", blend, "a");
        g.wire(pb, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(always, "out", blend, "alwaysUpdateChildren");
        g.wire(blend, "pose", out, "result");
        g.var("alpha", VarType.FLOAT, 0f);
        g.var("always", VarType.BOOL, 0f);
        AnimGraphInstance inst = AnimGraphBinding.bind(
                        compileOk(g.build()),
                        skeleton3(),
                        resolver(constX("a", "spine", 0f, 1f, true), linearX("b", "spine", 0f, 10f, 1f, false)))
                .newInstance();
        inst.update(0.2f); // off: the hidden pose stays at its start
        inst.setBool(inst.paramIndex("always"), true);
        inst.update(0.3f); // on: it plays 0.3 s unseen
        inst.setFloat(inst.paramIndex("alpha"), 1f);
        inst.update(0f);
        assertEquals(3f, spineX(inst), EPS);
    }

    /** A clip holding the spine's x, with a named curve held at a value. */
    private static Clip withCurve(String name, float spine, String curve, float value) {
        return new Clip(
                name,
                1f,
                true,
                new Track[] {linearXTrack("spine", spine, spine, 1f)},
                Clip.NO_NOTIFIES,
                new ClipCurve[] {
                    new ClipCurve(curve, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {value, value})
                },
                null);
    }
}
