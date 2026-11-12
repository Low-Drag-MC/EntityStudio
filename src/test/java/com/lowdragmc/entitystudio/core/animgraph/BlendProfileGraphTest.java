package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The two things a {@link BlendProfile} is <i>for</i>, end to end through the compiler and the
 * binding: a Layered Blend Per Bone reading a shared mask asset, and a state machine transition
 * reaching one bone before another.
 *
 * <p>Asserted on the <b>posed skeleton</b> rather than on the tables, because expanding a profile
 * correctly and then never reading it is exactly the failure that looks like success: every weight
 * is right and every bone still moves together.
 */
class BlendProfileGraphTest {

    /** {@code skeleton3()} is root → spine → arm. */
    private static final int ROOT = 0;

    private static final int SPINE = 1;
    private static final int ARM = 2;
    private static final float EPS = 1e-3f;

    /**
     * {@code skeleton3()} carrying the given tables — which is where a graph now finds them.
     *
     * <p>⚠️ Built here rather than injected through a resolver, because that <i>is</i> the change:
     * a table is a fact about a rig, so binding the same graph to a rig without it is what
     * "the table is missing" means, and there is no third place for the answer to come from.
     */
    private static Skeleton riggedWith(BlendProfile... all) {
        Map<String, BlendProfile> byName = new LinkedHashMap<>();
        for (BlendProfile profile : all) {
            byName.put(profile.name(), profile);
        }
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        return new Skeleton(joints, new LocalPose(3), byName);
    }

    private static AnimGraphBinding bind(IRGraph ir, Skeleton rig, Clip... clips) {
        return AnimGraphBinding.bind(compileOk(ir), rig, resolver(clips));
    }

    private static LocalPose evaluate(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose;
    }

    // ================================================================== layered blend

    /**
     * base ── Layered Blend Per Bone ── out, one layer at full weight.
     *
     * @param maskRef the asset a Blend Mask layer names; {@code null} selects branch-filter mode
     */
    private static IRGraph layered(
            String baseClip, String layerClip, String maskRef, String[] filterBones, int[] filterDepths) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        Map<String, Object> options = maskRef != null
                ? opts("layers", 1, "blendMode", "BlendMask", "layer0.mask", maskRef)
                : opts(
                        "layers",
                        1,
                        "blendMode",
                        "BranchFilter",
                        "layer0.bones",
                        filterBones,
                        "layer0.depths",
                        filterDepths);
        IRNode layered = g.add(NodeTypeIds.LAYERED_BLEND_PER_BONE, options);
        IRNode base = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", baseClip));
        IRNode layer = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", layerClip));
        g.wire(base, "pose", layered, "base");
        g.wire(layer, "pose", layered, "blend0");
        g.wire(layered, "pose", out, "result");
        return g.build();
    }

    @Test
    void aBlendMaskAssetDecidesWhichBonesTheLayerOwns() {
        // the mask names the arm and its subtree; the spine is not in it
        BlendProfile mask = new BlendProfile(
                "upper", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("arm", 1f, true)));
        AnimGraphInstance instance = bind(
                        layered("base", "layer", "upper", null, null),
                        riggedWith(mask),
                        constX("base", "spine", 1f, 1f, true),
                        constX("layer", "spine", 9f, 1f, true))
                .newInstance();
        // both clips key the SPINE, so the layer only reaches it if the mask lets it — which it
        // must not. A mask that silently expanded to all-ones would read 9 here.
        instance.update(0f);
        assertEquals(1f, evaluate(instance).tx(SPINE), EPS);
    }

    @Test
    void aBlendMaskAssetDoesReachTheBonesItNames() {
        BlendProfile mask = new BlendProfile(
                "upper", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("spine", 1f, true)));
        AnimGraphInstance instance = bind(
                        layered("base", "layer", "upper", null, null),
                        riggedWith(mask),
                        constX("base", "spine", 1f, 1f, true),
                        constX("layer", "spine", 9f, 1f, true))
                .newInstance();
        instance.update(0f);
        // the mirror of the test above, with one word changed in the mask — without this pair, a
        // mask that resolved to nothing at all would pass the first one
        assertEquals(9f, evaluate(instance).tx(SPINE), EPS);
    }

    @Test
    void aGradedMaskBlendsPartway() {
        // the thing a branch filter cannot express at all: one bone at 0.25
        BlendProfile mask = new BlendProfile(
                "graded", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("spine", 0.25f, false)));
        AnimGraphInstance instance = bind(
                        layered("base", "layer", "graded", null, null),
                        riggedWith(mask),
                        constX("base", "spine", 0f, 1f, true),
                        constX("layer", "spine", 8f, 1f, true))
                .newInstance();
        instance.update(0f);
        assertEquals(2f, evaluate(instance).tx(SPINE), EPS);
    }

    @Test
    void anInlineBranchFilterStillWorksExactlyAsBefore() {
        // the mode that predates the asset, unchanged: this is the regression guard on the whole
        // LayerMaskDef -> BlendProfile replacement
        AnimGraphInstance instance = bind(
                        layered("base", "layer", null, new String[] {"spine"}, new int[] {0}),
                        riggedWith(),
                        constX("base", "spine", 1f, 1f, true),
                        constX("layer", "spine", 9f, 1f, true))
                .newInstance();
        instance.update(0f);
        assertEquals(9f, evaluate(instance).tx(SPINE), EPS);
    }

    @Test
    void anInlineBranchFilterExclusionStillWins() {
        AnimGraphInstance instance = bind(
                        layered("base", "layer", null, new String[] {"root", "spine"}, new int[] {0, -1}),
                        riggedWith(),
                        constX("base", "spine", 1f, 1f, true),
                        constX("layer", "spine", 9f, 1f, true))
                .newInstance();
        instance.update(0f);
        assertEquals(1f, evaluate(instance).tx(SPINE), EPS);
    }

    @Test
    void aMissingMaskAssetIsADiagnosticAndTheLayerDoesNothing() {
        AnimGraphBinding binding = bind(
                layered("base", "layer", "nowhere", null, null),
                riggedWith(),
                constX("base", "spine", 1f, 1f, true),
                constX("layer", "spine", 9f, 1f, true));
        assertTrue(
                binding.diagnostics().stream().anyMatch(d -> d.contains("nowhere")),
                () -> "diagnostics = " + binding.diagnostics());
        AnimGraphInstance instance = binding.newInstance();
        instance.update(0f);
        // degrades to "no mask", i.e. the layer contributes nothing — never to "the whole skeleton"
        assertEquals(1f, evaluate(instance).tx(SPINE), EPS);
    }

    @Test
    void aTransitionProfileUsedAsAMaskIsReported() {
        // ⚠️ The quiet one: TIME_FACTOR defaults to 1, so used as a mask this layer would replace
        // the ENTIRE skeleton — a plausible pose, and nothing else on screen would say why.
        BlendProfile wrong = new BlendProfile(
                "timing", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, false)));
        AnimGraphBinding binding = bind(
                layered("base", "layer", "timing", null, null),
                riggedWith(wrong),
                constX("base", "spine", 1f, 1f, true),
                constX("layer", "spine", 9f, 1f, true));
        assertTrue(
                binding.diagnostics().stream().anyMatch(d -> d.contains("timing")),
                () -> "diagnostics = " + binding.diagnostics());
    }

    @Test
    void aBlendMaskLayerWithNoReferenceCompilesWithAWarning() {
        CompileResult result = AnimGraphCompiler.compile(layered("base", "layer", "", null, null));
        assertTrue(
                result.success(),
                () -> "should still compile: " + result.report().messages());
        assertTrue(
                result.report().messages().stream().anyMatch(m -> m.text().contains("blend mask")),
                () -> "messages = " + result.report().messages());
    }

    // ================================================================== transitions

    /** A ─(rule: go)→ B, crossfading over {@code duration}, optionally with a blend profile. */
    private static IRGraph machine(float duration, String profileRef) {
        return machine(duration, profileRef, Map.of());
    }

    /** @param extraAttrs transition attributes merged over the defaults (a blend mode, a curve) */
    private static IRGraph machine(float duration, String profileRef, Map<String, Object> extraAttrs) {
        return machine(duration, profileRef, extraAttrs, null);
    }

    /** @param wayBack when not null, a B ─(rule: back)→ A transition with these attributes too */
    private static IRGraph machine(
            float duration, String profileRef, Map<String, Object> extraAttrs, Map<String, Object> wayBack) {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode a = sm.add(NodeTypeIds.STATE, opts("name", "A"));
        IRNode b = sm.add(NodeTypeIds.STATE, opts("name", "B"));
        sm.wire(entry, "out", a, "in");
        sm.nest(a.id().toString(), clipBody("a"));
        sm.nest(b.id().toString(), clipBody("b"));

        GB rule = new GB(IRGraph.TRANSITION_RULE);
        IRNode result = rule.add(NodeTypeIds.RESULT);
        IRNode get = rule.add(NodeTypeIds.VAR_GET, opts("var", "go"));
        rule.wire(get, "out", result, "in");
        sm.nest("rule-ab", rule.build());
        // ⚠️ LINEAR on purpose: every number below is the per-bone FACTOR arithmetic, and the
        // default blend mode (Unreal's HermiteCubic) would fold a curve reading into each of them.
        // Which alpha each mode eases is asserted in BlendProfileWeightsTest instead.
        Map<String, Object> attrs = new LinkedHashMap<>(opts(
                "duration",
                duration,
                "hasExitTime",
                false,
                "exitTime",
                1f,
                "priority",
                0,
                "blendProfile",
                profileRef,
                "blendMode",
                "LINEAR"));
        attrs.putAll(extraAttrs);
        sm.wire(a, "out", b, "in", attrs, "rule-ab");
        if (wayBack != null) {
            GB back = new GB(IRGraph.TRANSITION_RULE);
            IRNode backResult = back.add(NodeTypeIds.RESULT);
            IRNode backGet = back.add(NodeTypeIds.VAR_GET, opts("var", "back"));
            back.wire(backGet, "out", backResult, "in");
            sm.nest("rule-ba", back.build());
            sm.wire(b, "out", a, "in", wayBack, "rule-ba");
        }

        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode machine = g.add(NodeTypeIds.STATE_MACHINE);
        g.wire(machine, "pose", out, "result");
        g.nest(machine.id().toString(), sm.build());
        g.var("go", VarType.BOOL, 0f);
        g.var("back", VarType.BOOL, 0f);
        return g.build();
    }

    /**
     * Two clips that key <b>both</b> the spine and the arm, so a per-bone transition has two bones
     * to disagree about. Built by hand because {@code TestGraphs.constX} keys only one joint.
     */
    private static Clip twoJoints(String name, float spine, float arm) {
        return new Clip(
                name,
                1f,
                true,
                new com.lowdragmc.entitystudio.core.clip.Track[] {
                    new com.lowdragmc.entitystudio.core.clip.Track(
                            "spine",
                            com.lowdragmc.entitystudio.core.clip.TrackPath.TRANSLATION,
                            com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR,
                            new float[] {0f, 1f},
                            new float[] {spine, 0, 0, spine, 0, 0}),
                    new com.lowdragmc.entitystudio.core.clip.Track(
                            "arm",
                            com.lowdragmc.entitystudio.core.clip.TrackPath.TRANSLATION,
                            com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR,
                            new float[] {0f, 1f},
                            new float[] {arm, 0, 0, arm, 0, 0})
                },
                com.lowdragmc.entitystudio.core.clip.Clip.NO_NOTIFIES,
                null);
    }

    private static AnimGraphInstance transitioning(String profileRef, BlendProfile... all) {
        return transitioning(profileRef, Map.of(), all);
    }

    private static AnimGraphInstance transitioning(
            String profileRef, Map<String, Object> extraAttrs, BlendProfile... all) {
        AnimGraphInstance instance = bind(
                        machine(1f, profileRef, extraAttrs),
                        riggedWith(all),
                        twoJoints("a", 0f, 0f),
                        twoJoints("b", 10f, 10f))
                .newInstance();
        instance.update(0f);
        instance.setBool(instance.paramIndex("go"), true);
        instance.update(0f); // fires the transition without advancing it
        return instance;
    }

    @Test
    void withoutAProfileEveryBoneCrossesTogether() {
        AnimGraphInstance instance = transitioning("");
        instance.update(0.5f);
        LocalPose pose = evaluate(instance);
        assertEquals(5f, pose.tx(SPINE), EPS);
        assertEquals(5f, pose.tx(ARM), EPS);
    }

    @Test
    void aTimeFactorProfileGetsOneBoneThereBeforeTheOther() {
        // the arm takes half the transition's time; the spine, unlisted, takes all of it
        BlendProfile fast = new BlendProfile(
                "fastArm", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm", 0.5f, true)));
        AnimGraphInstance instance = transitioning("fastArm", fast);
        instance.update(0.5f);
        LocalPose pose = evaluate(instance);
        assertEquals(5f, pose.tx(SPINE), EPS, "the unlisted bone follows the transition");
        assertEquals(10f, pose.tx(ARM), EPS, "the listed bone is already there at half time");
    }

    @Test
    void aTimeFactorOfZeroSnapsThatBoneOnTheVeryFirstFrame() {
        // ⚠️ Asserted at alpha 0, which is the frame StateMachineNode used to short-circuit to the
        // source pose. "Instantly transition into the target state" has to mean the first frame.
        BlendProfile instant = new BlendProfile(
                "instantArm", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm", 0f, true)));
        AnimGraphInstance instance = transitioning("instantArm", instant);
        LocalPose pose = evaluate(instance);
        assertEquals(0f, pose.tx(SPINE), EPS);
        assertEquals(10f, pose.tx(ARM), EPS);
    }

    @Test
    void aWeightFactorProfileScalesOneBonesShareOfTheBlend() {
        BlendProfile heavy = new BlendProfile(
                "heavyArm", BlendProfileMode.WEIGHT_FACTOR, List.of(new BlendProfile.Entry("arm", 2f, true)));
        AnimGraphInstance instance = transitioning("heavyArm", heavy);
        instance.update(0.25f);
        LocalPose pose = evaluate(instance);
        assertEquals(2.5f, pose.tx(SPINE), EPS);
        assertEquals(5f, pose.tx(ARM), EPS, "twice the transition's own weight");
    }

    @Test
    void aFinishedTransitionLeavesEveryBoneOnTheTargetHoweverItGotThere() {
        // a Weight Factor below 1 never reaches the target during the blend; the machine finishing
        // is what has to put it there, and this is the assertion that says so
        BlendProfile slow = new BlendProfile(
                "slowArm", BlendProfileMode.WEIGHT_FACTOR, List.of(new BlendProfile.Entry("arm", 0.5f, true)));
        AnimGraphInstance instance = transitioning("slowArm", slow);
        instance.update(0.5f);
        assertEquals(2.5f, evaluate(instance).tx(ARM), EPS, "short of the target mid-blend");
        instance.update(0.6f); // past the 1s duration
        LocalPose pose = evaluate(instance);
        assertEquals(10f, pose.tx(SPINE), EPS);
        assertEquals(10f, pose.tx(ARM), EPS);
    }

    /**
     * ⚠️ A profiled crossfade whose eased alpha has reached 1 before its time is up is still not
     * "all target": a Weight Factor below 1 holds its bone short of it until the machine finishes.
     * The shortcut that shows the target alone at alpha 1 would put the arm there early.
     */
    @Test
    void aProfiledCrossfadeAtFullAlphaIsNotTheTargetAlone() {
        RichCurve early = curve(0f, 0f, 0.5f, 1f, 1f, 1f);
        BlendProfile slow = new BlendProfile(
                "slowArm", BlendProfileMode.WEIGHT_FACTOR, List.of(new BlendProfile.Entry("arm", 0.5f, true)));
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("blendMode", AlphaBlendOption.CUSTOM.name());
        attrs.put("curve", RichCurveCodec.toText(early));
        AnimGraphInstance instance = transitioning("slowArm", attrs, slow);
        instance.update(0.75f); // the curve has been at 1 since half way
        LocalPose pose = evaluate(instance);
        assertEquals(10f, pose.tx(SPINE), EPS);
        assertEquals(5f, pose.tx(ARM), EPS, "half its share, as the Weight Factor says");
    }

    /**
     * ⚠️ A profiled crossfade turned back on halfway stays per-bone under the new one: the way back
     * blends from the per-bone pose on screen — the arm already there, the spine half way — and the
     * profile keeps reading its own linear time.
     */
    @Test
    void aProfiledCrossfadeTurnedBackOnStaysPerBoneUnderTheNewOne() {
        BlendProfile fast = new BlendProfile(
                "fastArm", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm", 0.5f, true)));
        AnimGraphInstance instance = bind(
                        machine(1f, "fastArm", Map.of(), opts("duration", 1f, "blendMode", "LINEAR")),
                        riggedWith(fast),
                        twoJoints("a", 0f, 0f),
                        twoJoints("b", 10f, 10f))
                .newInstance();
        instance.update(0f);
        instance.setBool(instance.paramIndex("go"), true);
        instance.update(0f); // A → B, per bone
        instance.update(0.5f);
        instance.setBool(instance.paramIndex("go"), false);
        instance.setBool(instance.paramIndex("back"), true);
        instance.update(0f); // B → A, on top of it
        LocalPose turned = evaluate(instance);
        assertEquals(5f, turned.tx(SPINE), EPS, "no jump on the spine");
        assertEquals(10f, turned.tx(ARM), EPS, "nor on the arm, which had arrived");

        // the way back is half the authored second, B having half the (uniform) weight; a quarter of
        // a second in, the first crossfade is at 0.75 — the arm long arrived — and the second at half
        instance.update(0.25f);
        LocalPose pose = evaluate(instance);
        assertEquals(7.5f * 0.5f, pose.tx(SPINE), EPS);
        assertEquals(10f * 0.5f, pose.tx(ARM), EPS);
    }

    /**
     * ⚠️ The per-bone path has to read the transition's drawn curve too. It is the one place the
     * curve can go missing without anything looking broken: every bone would still arrive, in the
     * right order, on the wrong shape — and a per-bone transition is exactly where nobody is
     * checking the shape.
     *
     * <p>The Time Factor also pins <b>which</b> alpha the curve eases: the arm's factor of 0.5
     * divides the <i>linear</i> alpha first, so at a quarter of the way through it reads the curve
     * at 0.5 while the spine reads it at 0.25 (see {@code BlendProfileWeights.boneAlpha}).
     */
    @Test
    void aProfiledTransitionReadsTheDrawnCurveTooAndPerBoneTimeIsWhatItReadsItAt() {
        RichCurve drawn = curve(0f, 0f, 0.5f, 0.1f, 1f, 1f);
        BlendProfile fast = new BlendProfile(
                "fastArm", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm", 0.5f, true)));
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("blendMode", AlphaBlendOption.CUSTOM.name());
        attrs.put("curve", RichCurveCodec.toText(drawn));
        AnimGraphInstance instance = transitioning("fastArm", attrs, fast);
        instance.update(0.25f);
        LocalPose pose = evaluate(instance);
        assertEquals(10f * AlphaBlendOption.CUSTOM.apply(0.25f, drawn), pose.tx(SPINE), EPS);
        assertEquals(10f * AlphaBlendOption.CUSTOM.apply(0.5f, drawn), pose.tx(ARM), EPS);
        // and the drawn shape is nowhere near the linear 2.5 / 5.0 those two would otherwise read
        assertTrue(
                pose.tx(SPINE) < 1f && pose.tx(ARM) < 2.5f, () -> "spine=" + pose.tx(SPINE) + " arm=" + pose.tx(ARM));
    }

    @Test
    void aMissingTransitionProfileLeavesTheOrdinaryCrossfade() {
        AnimGraphBinding binding =
                bind(machine(1f, "nowhere"), riggedWith(), twoJoints("a", 0f, 0f), twoJoints("b", 10f, 10f));
        assertTrue(
                binding.diagnostics().stream().anyMatch(d -> d.contains("nowhere")),
                () -> "diagnostics = " + binding.diagnostics());
        AnimGraphInstance instance = binding.newInstance();
        instance.update(0f);
        instance.setBool(instance.paramIndex("go"), true);
        instance.update(0f);
        instance.update(0.5f);
        LocalPose pose = evaluate(instance);
        // degrades to TIME_FACTOR's default of 1 everywhere, which IS the ordinary crossfade
        assertEquals(5f, pose.tx(SPINE), EPS);
        assertEquals(5f, pose.tx(ARM), EPS);
    }

    @Test
    void aTransitionWithNoProfileAllocatesNoSlot() {
        // ⚠️ Purely structural, and worth stating: every transition reserving a table would make the
        // binding expand one full-length weight array per transition per skeleton for nothing.
        assertEquals(0, compileOk(machine(1f, "")).profileCount());
        assertEquals(1, compileOk(machine(1f, "some")).profileCount());
    }

    @Test
    void aProfiledTransitionWithZeroDurationIsWarnedAbout() {
        CompileResult result = AnimGraphCompiler.compile(machine(0f, "some"));
        assertTrue(result.success());
        assertTrue(
                result.report().messages().stream().anyMatch(m -> m.text().contains("duration of 0")),
                () -> "messages = " + result.report().messages());
        assertFalse(result.report().hasErrors());
    }

    @Test
    void theRootBoneIsUntouchedByEitherKindOfProfile() {
        // neither clip keys the root, so it stays at the bind pose whatever the profile does — the
        // control that says these assertions are reading the pose and not the clip
        BlendProfile fast = new BlendProfile(
                "fastArm", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm", 0.5f, true)));
        AnimGraphInstance instance = transitioning("fastArm", fast);
        instance.update(0.5f);
        assertEquals(0f, evaluate(instance).tx(ROOT), EPS);
    }

    /** Linear keys at (time, value) pairs. */
    private static RichCurve curve(float... timeValues) {
        RichCurve curve = new RichCurve();
        for (int i = 0; i < timeValues.length; i += 2) {
            curve.addKey(timeValues[i], timeValues[i + 1]);
        }
        return curve;
    }
}
