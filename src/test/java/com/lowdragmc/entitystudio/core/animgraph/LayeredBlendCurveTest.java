package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.CurveBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Layered Blend Per Bone's Curve Blend Option, Unreal's {@code ECurveBlendOption} as {@code BlendCurves} applies it
 * ({@code AnimationRuntime.cpp:276-348}): the base at weight 1, the layer at its weight. The base plays C = 3 and
 * D = 1, the layer C = 2 and E = 5, at a layer weight of 0.5 over a filter that takes its bones whole.
 */
class LayeredBlendCurveTest {

    private static final float EPS = 1e-3f;

    private static Clip withCurves(String name, String c1, float v1, String c2, float v2) {
        return new Clip(
                name,
                1f,
                true,
                new Track[] {linearXTrack("spine", 0f, 0f, 1f)},
                Clip.NO_NOTIFIES,
                new ClipCurve[] {held(c1, v1), held(c2, v2)},
                null);
    }

    private static ClipCurve held(String name, float value) {
        return new ClipCurve(name, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {value, value});
    }

    /** The layered blend alone, or (at {@code nodeWeight < 1}) as one branch of a Blend whose other branch is silent. */
    private static AnimGraphInstance instance(String option, float nodeWeight) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        Map<String, Object> options = new LinkedHashMap<>(opts(
                "layers",
                1,
                "layer0.bones",
                new String[] {"spine"},
                "layer0.depths",
                new int[] {0},
                "pin.weight0",
                0.5f));
        if (option != null) {
            options.put("curveBlendOption", option);
        }
        IRNode layered = g.add(NodeTypeIds.LAYERED_BLEND_PER_BONE, options);
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "base")), "pose", layered, "base");
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "layer")), "pose", layered, "blend0");
        if (nodeWeight >= 1f) {
            g.wire(layered, "pose", out, "result");
        } else {
            IRNode blend = g.add(NodeTypeIds.BLEND, opts("pin.alpha", 1f - nodeWeight));
            g.wire(layered, "pose", blend, "a");
            g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "silent")), "pose", blend, "b");
            g.wire(blend, "pose", out, "result");
        }
        Clip base = withCurves("base", "C", 3f, "D", 1f);
        Clip layer = withCurves("layer", "C", 2f, "E", 5f);
        Clip silent = constX("silent", "spine", 0f, 1f, true);
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(g.build()), skeleton3(), resolver(base, layer, silent))
                .newInstance();
        instance.update(0.1f);
        return instance;
    }

    private static void assertCurves(CurveBlendOption option, float c, float d, float e) {
        AnimGraphInstance instance = instance(option.name(), 1f);
        assertEquals(c, instance.curveValue("C"), EPS, option + ": C, which both play");
        assertEquals(d, instance.curveValue("D"), EPS, option + ": D, the base's only");
        assertEquals(e, instance.curveValue("E"), EPS, option + ": E, the layer's only");
    }

    @Test
    void overrideLetsTheLayerSetTheCurvesItPlaysWhole() {
        assertCurves(CurveBlendOption.OVERRIDE, 2f, 1f, 5f);
    }

    @Test
    void doNotOverrideKeepsTheBasesAndOnlyAddsWhatItLacks() {
        assertCurves(CurveBlendOption.DO_NOT_OVERRIDE, 3f, 1f, 5f);
    }

    @Test
    void blendByWeightSumsTheBaseAndTheLayerAtItsWeight() {
        assertCurves(CurveBlendOption.BLEND_BY_WEIGHT, 3f + 2f * 0.5f, 1f, 5f * 0.5f);
    }

    @Test
    void normalizeByWeightDividesThatSumByTheWeights() {
        assertCurves(CurveBlendOption.NORMALIZE_BY_WEIGHT, 4f / 1.5f, 1f / 1.5f, 2.5f / 1.5f);
    }

    @Test
    void useBasePoseDropsTheLayersCurves() {
        assertCurves(CurveBlendOption.USE_BASE_POSE, 3f, 1f, 0f);
        AnimGraphInstance instance = instance(CurveBlendOption.USE_BASE_POSE.name(), 1f);
        assertEquals(0, instance.curveShares(instance.curveIndex("E")), "E was not played, not played at 0");
        assertTrue(instance.curveShares(instance.curveIndex("C")) > 0);
    }

    @Test
    void useMaxAndMinValueTakeTheLargestAndTheSmallest() {
        assertCurves(CurveBlendOption.USE_MAX_VALUE, 3f, 1f, 5f);
        assertCurves(CurveBlendOption.USE_MIN_VALUE, 2f, 1f, 5f);
    }

    /** A graph saved before the option existed reads as Unreal's default, not as the old sum (3 + 1). */
    @Test
    void aGraphWithoutTheOptionOverrides() {
        assertEquals(2f, instance(null, 1f).curveValue("C"), EPS);
    }

    /** At half its weight the node contributes half of what it combined, as any player's share does. */
    @Test
    void theCombinationIsScaledByTheNodesOwnWeight() {
        AnimGraphInstance instance = instance(CurveBlendOption.OVERRIDE.name(), 0.5f);
        assertEquals(1f, instance.curveValue("C"), EPS, "the layer's 2, at the node's 0.5");
        assertEquals(0.5f, instance.curveValue("D"), EPS, "the base's 1, at the node's 0.5");
    }
}
