package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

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
        return instance(
                byBool(options, "high", "low"),
                skeleton3(),
                constX("high", "spine", 10f, 1f, true),
                constX("low", "spine", 0f, 1f, true));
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
        RichCurve drawn = new RichCurve();
        drawn.addKey(0f, 0f);
        drawn.addKey(0.25f, 0.8f);
        drawn.addKey(1f, 1f);
        String curve = RichCurveCodec.toText(drawn);
        AnimGraphInstance inst = highLow(
                opts("trueBlendTime", 0.4f, "falseBlendTime", 0.4f, "blendType", "CUSTOM", "customBlendCurve", curve));
        inst.update(0f);
        inst.setBool(inst.paramIndex("on"), true);
        inst.update(0.1f);
        assertEquals(8f, spineX(inst), EPS);
    }

    /** A Custom curve never drawn, or with its keys all at one time, compiles — and the compile says what it plays. */
    @Test
    void aCustomBlendTypeWithNoShapeIsWarnedAbout() {
        RichCurve one = new RichCurve();
        one.addKey(0.5f, 1f);
        assertTrue(blendListWarned(opts("blendType", "CUSTOM"), "never drawn"));
        assertTrue(blendListWarned(
                opts("blendType", "CUSTOM", "customBlendCurve", RichCurveCodec.toText(one)), "holds at 1.00"));
        RichCurve drawn = new RichCurve();
        drawn.addKey(0f, 0f);
        drawn.addKey(1f, 1f);
        assertFalse(blendListWarned(
                opts("blendType", "CUSTOM", "customBlendCurve", RichCurveCodec.toText(drawn)), "blend type is Custom"));
        assertFalse(
                blendListWarned(opts("blendType", "LINEAR"), "blend type is Custom"),
                "not Custom: the curve is not read");
    }

    private static boolean blendListWarned(Map<String, Object> options, String said) {
        var result = AnimGraphCompiler.compile(byBool(options, "high", "low"));
        assertTrue(result.success(), () -> "report: " + result.report().messages());
        return result.report().messages().stream().anyMatch(m -> m.text().contains(said));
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
        IRNode blend = g.add(
                NodeTypeIds.BLEND_INT,
                opts("count", 3, "blendTime0", 1f, "blendTime1", 1f, "blendTime2", 1f, "blendType", "LINEAR"));
        for (int i = 0; i < 3; i++) {
            IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "c" + i));
            g.wire(seq, "pose", blend, "pose" + i);
        }
        IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "sel"));
        g.wire(get, "out", blend, "index");
        g.wire(blend, "pose", out, "result");
        g.var("sel", VarType.INT, 0f);
        AnimGraphInstance inst = instance(
                g.build(),
                skeleton3(),
                constX("c0", "spine", 0f, 1f, true),
                constX("c1", "spine", 10f, 1f, true),
                constX("c2", "spine", 20f, 1f, true));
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
        AnimGraphInstance inst = instance(
                byBool(
                        opts(
                                "trueBlendTime",
                                1f,
                                "falseBlendTime",
                                1f,
                                "blendType",
                                "LINEAR",
                                "childUpdateMode",
                                "ResetChildOnActivate"),
                        "ramp",
                        "idle"),
                skeleton3(),
                linearX("ramp", "spine", 0f, 10f, 1f, false),
                constX("idle", "spine", 0f, 1f, true));
        int on = inst.paramIndex("on");
        inst.update(0f);
        inst.setBool(on, true);
        inst.update(0.5f); // ramp from its start (it came from no weight): at 0.5 s, weight 0.5
        inst.setBool(on, false);
        inst.update(0.25f); // ramp at 0.75 s, weight 0.25
        inst.setBool(on, true);
        inst.update(0f); // still weighted: not restarted
        assertEquals(0.25f * 7.5f, spineX(inst), EPS);
    }

    @Test
    void alwaysTickChildrenKeepsTheHiddenPosePlaying() {
        for (String mode : List.of("Default", "AlwaysTickChildren")) {
            AnimGraphInstance inst = instance(
                    byBool(opts("trueBlendTime", 0f, "falseBlendTime", 0f, "childUpdateMode", mode), "ramp", "idle"),
                    skeleton3(),
                    linearX("ramp", "spine", 0f, 10f, 2f, true),
                    constX("idle", "spine", 0f, 1f, true));
            int on = inst.paramIndex("on");
            inst.update(0f);
            inst.setBool(on, true);
            inst.update(0.5f);
            inst.setBool(on, false);
            inst.update(0.2f); // the cut's last update: 0.7 s either way
            inst.update(0.4f); // hidden: frozen, or played on to 1.1 s
            inst.setBool(on, true);
            inst.update(0f);
            assertEquals(mode.equals("Default") ? 3.5f : 5.5f, spineX(inst), EPS, mode);
        }
    }

    /**
     * Unreal ticks a hidden pose at {@code FractionalWeight(GetSmallestRelevantWeight())} — the list's weight times
     * twice the threshold of nothing. Under a list at full weight that is relevant: the hidden pose's notifies fire,
     * at that weight. Under Default the hidden pose is frozen, and its notify never comes.
     */
    @Test
    void alwaysTickChildrenTicksTheHiddenPoseAtTheSmallestRelevantWeight() {
        for (String mode : List.of("Default", "AlwaysTickChildren")) {
            AnimGraphInstance inst = instance(
                    byBool(opts("trueBlendTime", 0f, "falseBlendTime", 0f, "childUpdateMode", mode), "hidden", "idle"),
                    skeleton3(),
                    withNotifies("hidden", "spine", 1f, true, TestNotifies.point(0.5f, "unseen")),
                    constX("idle", "spine", 0f, 1f, true));
            inst.update(0f); // false is picked: the true pose is hidden from the start
            inst.update(0.6f); // the hidden pose crosses its notify, if it plays at all
            if (mode.equals("Default")) {
                assertTrue(inst.notifyQueue().isEmpty(), "a frozen pose crosses nothing");
            } else {
                assertEquals(1, inst.notifyQueue().size());
                assertEquals("unseen", inst.notifyQueue().refs().get(0).event().label());
                assertEquals(
                        2f * AnimNode.RELEVANCY_EPS,
                        inst.notifyQueue().refs().get(0).weight(),
                        1e-9f);
            }
        }
    }

    // ---- a blend profile

    /** A rig whose arm takes half the blend time to get anywhere, and the same rig under a weight-factor table. */
    private static Skeleton profiledRig() {
        BlendProfile fast = new BlendProfile(
                "fast", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm", 0.5f, false)));
        BlendProfile heavy = new BlendProfile(
                "heavy", BlendProfileMode.WEIGHT_FACTOR, List.of(new BlendProfile.Entry("arm", 2f, false)));
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        return new Skeleton(joints, new LocalPose(3), Map.of("fast", fast, "heavy", heavy));
    }

    private static AnimGraphInstance upDown(Map<String, Object> options) {
        return instance(
                byBool(options, "up", "down"), profiledRig(), twoJoints("up", 10f, 10f), twoJoints("down", 0f, 0f));
    }

    /**
     * A Time Factor of 0.5 on the arm: halfway through the fade the spine is halfway there and the arm has arrived —
     * each pose's weight per bone through {@code UBlendProfile::CalculateBoneWeight}, normalised per bone.
     */
    @Test
    void aBlendProfileFadesSomeBonesFaster() {
        AnimGraphInstance inst = upDown(
                opts("trueBlendTime", 0.2f, "falseBlendTime", 0.2f, "blendType", "LINEAR", "blendProfile", "fast"));
        inst.update(0f);
        inst.setBool(inst.paramIndex("on"), true);
        inst.update(0.1f);
        LocalPose pose = pose(inst);
        assertEquals(5f, pose.tx(SPINE), EPS);
        assertEquals(10f, pose.tx(ARM), EPS);
    }

    /**
     * Turned back mid-fade, the arm stays where it got to: the pose leaving starts its per-bone fade from the alpha it
     * had reached ({@code StartAlpha}, in {@code FAnimNode_BlendListBase::Update_AnyThread}), so its arm — already
     * all the way there — begins from all the way there. Begun from nothing, the arm would drop to half on the frame of the turn.
     */
    @Test
    void aPoseLeftMidFadeStartsItsPerBoneFadeFromWhereItHadGot() {
        AnimGraphInstance inst =
                upDown(opts("trueBlendTime", 1f, "falseBlendTime", 1f, "blendType", "LINEAR", "blendProfile", "fast"));
        int on = inst.paramIndex("on");
        inst.update(0f);
        inst.setBool(on, true);
        inst.update(0.5f);
        assertEquals(10f, pose(inst).tx(ARM), EPS);
        inst.setBool(on, false);
        inst.update(0f);
        LocalPose turned = pose(inst);
        assertEquals(5f, turned.tx(SPINE), EPS);
        assertEquals(10f, turned.tx(ARM), EPS, "no drop on the frame of the turn");
        // half of what is left of the fade (0.5 s of it): the arm, twice as fast, is back down
        inst.update(0.25f);
        LocalPose back = pose(inst);
        assertEquals(2.5f, back.tx(SPINE), EPS);
        assertEquals(0f, back.tx(ARM), EPS);
    }

    /**
     * A Weight Factor of 2 on the arm, a quarter of the way in: the pose arriving weighs {@code 0.25 × 2} on it, the
     * one leaving {@code 0.75 / 2} — Unreal's inverse for every pose but the one picked — normalised to 4 : 3.
     */
    @Test
    void aWeightFactorDividesThePosesLeaving() {
        AnimGraphInstance inst =
                upDown(opts("trueBlendTime", 1f, "falseBlendTime", 1f, "blendType", "LINEAR", "blendProfile", "heavy"));
        inst.update(0f);
        inst.setBool(inst.paramIndex("on"), true);
        inst.update(0.25f);
        LocalPose pose = pose(inst);
        assertEquals(2.5f, pose.tx(SPINE), EPS);
        assertEquals(10f * 0.5f / (0.5f + 0.375f), pose.tx(ARM), EPS);
    }

    /**
     * Three poses under a profile, each with its own weight on the arm, blended per bone in proportion: the two
     * leaving at 0.8 each, the one arriving at 0.2 — 4 : 4 : 1.
     */
    @Test
    void threePosesBlendPerBoneInProportion() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(
                NodeTypeIds.BLEND_INT,
                opts(
                        "count",
                        3,
                        "blendTime0",
                        1f,
                        "blendTime1",
                        1f,
                        "blendTime2",
                        1f,
                        "blendType",
                        "LINEAR",
                        "blendProfile",
                        "fast"));
        for (int i = 0; i < 3; i++) {
            IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "c" + i));
            g.wire(seq, "pose", blend, "pose" + i);
        }
        IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "sel"));
        g.wire(get, "out", blend, "index");
        g.wire(blend, "pose", out, "result");
        g.var("sel", VarType.INT, 0f);
        AnimGraphInstance inst = instance(
                g.build(),
                profiledRig(),
                twoJoints("c0", 0f, 0f),
                twoJoints("c1", 10f, 10f),
                twoJoints("c2", 20f, 20f));
        int sel = inst.paramIndex("sel");
        inst.update(0f);
        inst.setInt(sel, 1);
        inst.update(0.5f);
        inst.setInt(sel, 2);
        inst.update(0.1f);
        LocalPose pose = pose(inst);
        // the spine follows the main weights: 0.45, 0.45, 0.1
        assertEquals(0.45f * 10f + 0.1f * 20f, pose.tx(SPINE), EPS);
        // the arm: 0 and 1 begin from all the way (start alpha 0.5 over a factor of 0.5) and fall 0.2 of the way;
        // 2 rises 0.2 of the way
        assertEquals((0.8f * 0f + 0.8f * 10f + 0.2f * 20f) / 1.8f, pose.tx(ARM), EPS);
    }

    /**
     * Unreal's Use Separate Blend Profile For False: the fade into false takes a profile of its own — here none, so the
     * arm fades with the spine — while the fade into true keeps Blend Profile. Unticked, false fades with Blend Profile
     * too, and Blend Profile For False is not read.
     */
    @Test
    void falseCanFadeWithABlendProfileOfItsOwn() {
        for (boolean separate : new boolean[] {false, true}) {
            AnimGraphInstance inst = upDown(opts(
                    "trueBlendTime",
                    0.2f,
                    "falseBlendTime",
                    0.2f,
                    "blendType",
                    "LINEAR",
                    "blendProfile",
                    "fast",
                    "useSeparateBlendProfileForFalse",
                    separate,
                    "blendProfileForFalse",
                    ""));
            int on = inst.paramIndex("on");
            inst.update(0f);
            inst.setBool(on, true);
            inst.update(0.1f);
            assertEquals(10f, pose(inst).tx(ARM), EPS, "into true: Blend Profile either way");
            inst.update(0.2f);
            inst.setBool(on, false);
            inst.update(0.1f);
            LocalPose pose = pose(inst);
            assertEquals(5f, pose.tx(SPINE), EPS);
            assertEquals(separate ? 5f : 0f, pose.tx(ARM), EPS, "into false, separate = " + separate);
        }
    }

    /** A clip keying the spine and the arm, held. */
    private static Clip twoJoints(String name, float spine, float arm) {
        return new Clip(
                name,
                1f,
                true,
                new Track[] {
                    new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                        spine, 0, 0, spine, 0, 0
                    }),
                    new Track("arm", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                        arm, 0, 0, arm, 0, 0
                    })
                },
                Clip.NO_NOTIFIES,
                null);
    }
}
