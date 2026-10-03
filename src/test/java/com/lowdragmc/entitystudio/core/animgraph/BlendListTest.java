package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Blend Poses by Bool / by Int as Unreal's blend list ({@code AnimNode_BlendListBase.cpp}): the blend type and its
 * drawn curve, a blend time per pose, a pick changed mid-fade, three poses fading at once, the child update modes and
 * a blend profile. Asserted on the posed skeleton: the spine's x, which each pose's clip holds at its own value.
 */
class BlendListTest {

    private static final int SPINE = 1;
    private static final int ARM = 2;
    private static final float EPS = 1e-3f;

    private static AnimGraphInstance instance(IRGraph ir, Skeleton rig, Clip... clips) {
        return AnimGraphBinding.bind(compileOk(ir), rig, resolver(clips)).newInstance();
    }

    private static LocalPose pose(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose;
    }

    private static float spineX(AnimGraphInstance instance) {
        return pose(instance).tx(SPINE);
    }

    /** true ← {@code trueClip}, false ← {@code falseClip}, picked by the bool {@code on}. */
    private static IRGraph byBool(Map<String, Object> options, String trueClip, String falseClip) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND_BOOL, options);
        IRNode t = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", trueClip));
        IRNode f = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", falseClip));
        IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "on"));
        g.wire(t, "pose", blend, "true");
        g.wire(f, "pose", blend, "false");
        g.wire(get, "out", blend, "active");
        g.wire(blend, "pose", out, "result");
        g.var("on", VarType.BOOL, 0f);
        return g.build();
    }

    private static AnimGraphInstance highLow(Map<String, Object> options) {
        return instance(byBool(options, "high", "low"), skeleton3(),
                constX("high", "spine", 10f, 1f, true), constX("low", "spine", 0f, 1f, true));
    }

    // ---- the blend type

    @Test
    void aLinearBlendTypeIsAStraightRamp() {
        AnimGraphInstance inst = highLow(opts("trueBlendTime", 0.4f, "falseBlendTime", 0.4f, "blendType", "LINEAR"));
        inst.update(0f);
        inst.setBool(inst.paramIndex("on"), true);
        inst.update(0.1f);
        assertEquals(2.5f, spineX(inst), EPS);
    }

    /** Unreal's default is Hermite Cubic, not linear: a quarter of the way through is 0.156, not 0.25. */
    @Test
    void theDefaultBlendTypeIsHermiteCubic() {
        AnimGraphInstance inst = highLow(opts("trueBlendTime", 0.4f, "falseBlendTime", 0.4f));
        inst.update(0f);
        inst.setBool(inst.paramIndex("on"), true);
        inst.update(0.1f);
        assertEquals(10f * 0.25f * 0.25f * (3f - 2f * 0.25f), spineX(inst), EPS);
    }

    @Test
    void aCustomBlendTypeFollowsTheDrawnCurve() {
        // most of the way there a quarter of the way through
        String curve = new BlendCurve(Interpolation.LINEAR, new float[]{0f, 0.25f, 1f},
                new float[]{0f, 0.8f, 1f}).encode();
        AnimGraphInstance inst = highLow(opts("trueBlendTime", 0.4f, "falseBlendTime", 0.4f,
                "blendType", "CUSTOM", "customBlendCurve", curve));
        inst.update(0f);
        inst.setBool(inst.paramIndex("on"), true);
        inst.update(0.1f);
        assertEquals(8f, spineX(inst), EPS);
    }

    // ---- the blend times

    /** True Blend Time is the fade into true, False Blend Time the fade into false. */
    @Test
    void eachPoseFadesInOverItsOwnBlendTime() {
        AnimGraphInstance inst = highLow(opts("trueBlendTime", 0.4f, "falseBlendTime", 0.1f, "blendType", "LINEAR"));
        int on = inst.paramIndex("on");
        inst.update(0f);
        inst.setBool(on, true);
        inst.update(0.2f);
        assertEquals(5f, spineX(inst), EPS);
        inst.update(0.2f);
        assertEquals(10f, spineX(inst), EPS);
        inst.setBool(on, false);
        inst.update(0.05f);
        assertEquals(5f, spineX(inst), EPS);
    }

    /**
     * Unreal's {@code RemainingBlendTime = BlendTime[Child] * WeightDifference}: turned back halfway, the false pose
     * has only half its weight to win back, and takes half its blend time to do it.
     */
    @Test
    void aPickChangedMidFadeTakesOnlyWhatIsLeftOfTheBlendTime() {
        AnimGraphInstance inst = highLow(opts("trueBlendTime", 1f, "falseBlendTime", 1f, "blendType", "LINEAR"));
        int on = inst.paramIndex("on");
        inst.update(0f);
        inst.setBool(on, true);
        inst.update(0.5f);
        assertEquals(5f, spineX(inst), EPS);
        inst.setBool(on, false);
        inst.update(0.25f);
        assertEquals(2.5f, spineX(inst), EPS);
        inst.update(0.25f);
        assertEquals(0f, spineX(inst), EPS);
    }

    /** Picked again before the first fade has finished, three poses hold weight at once, and the weights sum to 1. */
    @Test
    void threePosesFadeAtOnce() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND_INT, opts("count", 3, "blendTime0", 1f, "blendTime1", 1f,
                "blendTime2", 1f, "blendType", "LINEAR"));
        for (int i = 0; i < 3; i++) {
            IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "c" + i));
            g.wire(seq, "pose", blend, "pose" + i);
        }
        IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "sel"));
        g.wire(get, "out", blend, "index");
        g.wire(blend, "pose", out, "result");
        g.var("sel", VarType.INT, 0f);
        AnimGraphInstance inst = instance(g.build(), skeleton3(), constX("c0", "spine", 0f, 1f, true),
                constX("c1", "spine", 10f, 1f, true), constX("c2", "spine", 20f, 1f, true));
        int sel = inst.paramIndex("sel");
        inst.update(0f);
        inst.setInt(sel, 1);
        inst.update(0.5f);
        assertEquals(5f, spineX(inst), EPS);
        inst.setInt(sel, 2);
        inst.update(0.25f);
        // 0 and 1 each fall from 0.5 toward 0 over the whole second (0.375 left), 2 rises from 0 (0.25)
        assertEquals(0.375f * 0f + 0.375f * 10f + 0.25f * 20f, spineX(inst), EPS);
    }

    // ---- what the poses not shown do

    /** Reset Child On Activate restarts a pose only when it comes back from no weight at all — Unreal's condition. */
    @Test
    void resetChildOnActivateLeavesAPoseThatStillHadWeight() {
        AnimGraphInstance inst = instance(byBool(opts("trueBlendTime", 1f, "falseBlendTime", 1f, "blendType", "LINEAR",
                        "childUpdateMode", "ResetChildOnActivate"), "ramp", "idle"), skeleton3(),
                linearX("ramp", "spine", 0f, 10f, 1f, false), constX("idle", "spine", 0f, 1f, true));
        int on = inst.paramIndex("on");
        inst.update(0f);
        inst.setBool(on, true);
        inst.update(0.5f);            // ramp from its start (it came from no weight): at 0.5 s, weight 0.5
        inst.setBool(on, false);
        inst.update(0.25f);           // ramp at 0.75 s, weight 0.25
        inst.setBool(on, true);
        inst.update(0f);              // still weighted: not restarted
        assertEquals(0.25f * 7.5f, spineX(inst), EPS);
    }

    @Test
    void alwaysTickChildrenKeepsTheHiddenPosePlaying() {
        for (String mode : List.of("Default", "AlwaysTickChildren")) {
            AnimGraphInstance inst = instance(byBool(opts("trueBlendTime", 0f, "falseBlendTime", 0f,
                            "childUpdateMode", mode), "ramp", "idle"), skeleton3(),
                    linearX("ramp", "spine", 0f, 10f, 2f, true), constX("idle", "spine", 0f, 1f, true));
            int on = inst.paramIndex("on");
            inst.update(0f);
            inst.setBool(on, true);
            inst.update(0.5f);
            inst.setBool(on, false);
            inst.update(0.2f);        // the cut's last update: 0.7 s either way
            inst.update(0.4f);        // hidden: frozen, or played on to 1.1 s
            inst.setBool(on, true);
            inst.update(0f);
            assertEquals(mode.equals("Default") ? 3.5f : 5.5f, spineX(inst), EPS, mode);
        }
    }

    // ---- a blend profile

    /**
     * A Time Factor of 0.5 on the arm: halfway through the fade the spine is halfway there and the arm has arrived —
     * each pose's weight per bone through {@code UBlendProfile::CalculateBoneWeight}, normalised per bone.
     */
    @Test
    void aBlendProfileFadesSomeBonesFaster() {
        BlendProfile fast = new BlendProfile("fast", BlendProfileMode.TIME_FACTOR,
                List.of(new BlendProfile.Entry("arm", 0.5f, false)));
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        Skeleton rig = new Skeleton(joints, new LocalPose(3), Map.of("fast", fast));
        AnimGraphInstance inst = instance(byBool(opts("trueBlendTime", 0.2f, "falseBlendTime", 0.2f,
                "blendType", "LINEAR", "blendProfile", "fast"), "up", "down"), rig,
                twoJoints("up", 10f, 10f), twoJoints("down", 0f, 0f));
        inst.update(0f);
        inst.setBool(inst.paramIndex("on"), true);
        inst.update(0.1f);
        LocalPose pose = pose(inst);
        assertEquals(5f, pose.tx(SPINE), EPS);
        assertEquals(10f, pose.tx(ARM), EPS);
    }

    /** A clip keying the spine and the arm, held. */
    private static Clip twoJoints(String name, float spine, float arm) {
        return new Clip(name, 1f, true, new Track[]{
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[]{0f, 1f},
                        new float[]{spine, 0, 0, spine, 0, 0}),
                new Track("arm", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[]{0f, 1f},
                        new float[]{arm, 0, 0, arm, 0, 0})},
                Clip.NO_NOTIFIES, null);
    }
}
