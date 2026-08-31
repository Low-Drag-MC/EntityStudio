package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * The registration-dependent half of per-bone tables — what JUnit cannot reach.
 *
 * <p>The JUnit suite drives the compiler and the binding directly, with IR built by hand. What it
 * therefore never exercises is the part that only exists once the mod is loaded: the node's option
 * definitions (which come out of the annotation scan) and the {@code Resource} wrapper the editor
 * saves a skeleton through. Either can be wrong on its own while every JUnit test stays green — and
 * the symptom of both is the same: the layer contributes nothing, which looks exactly like a mask an
 * author simply has not filled in.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SkeletonProfileGameTest {

    private static final float EPS = 1e-3f;

    private SkeletonProfileGameTest() {
    }

    /** The first node of a class in a graph model — the fixed Output Pose, in practice. */
    private static NodeModel findNodeOf(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl model,
            Class<?> nodeClass) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel && node instanceof ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())) {
                return nodeModel;
            }
        }
        return null;
    }

    /**
     * {@code skeleton3()} with tables on it.
     *
     * <p>⚠️ Order-preserving. The editor opens on the <i>first</i> table a rig carries, so a
     * {@code Map.of} here would make which one is selected depend on hash order — a test that
     * passes or fails by name.
     */
    private static Skeleton riggedWith(BlendProfile... profiles) {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        Map<String, BlendProfile> tables = new java.util.LinkedHashMap<>();
        for (BlendProfile profile : profiles) {
            tables.put(profile.name(), profile);
        }
        return new Skeleton(joints, new LocalPose(3), tables, "");
    }

    // ---- the asset itself

    /**
     * The Resource layer's save/load, which is what the editor's Save actually goes through.
     *
     * <p>The JUnit codec test covers the tags; this covers the registration-dependent wrapper around
     * them — and, more to the point, the two things a map-shaped serialisation would silently lose:
     * duplicate bone names and their order.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSkeletonsTablesSurviveTheResourceRoundTrip(GameTestHelper helper) {
        BlendProfile original = new BlendProfile("Upper Body", BlendProfileMode.WEIGHT_FACTOR,
                List.of(new BlendProfile.Entry("spine", 2f, true),
                        new BlendProfile.Entry("arm", 0.25f, false),
                        new BlendProfile.Entry("spine", 0.5f, false)));
        Skeleton rig = riggedWith(original);

        var resource = SkeletonResource.INSTANCE;
        var registries = Platform.getFrozenRegistry();
        Skeleton loaded = resource.deserializeResource(
                resource.serializeResource(rig, registries), registries);

        assertEq(helper, "the joints came through", 3, loaded.jointCount());
        BlendProfile profile = loaded.profile("Upper Body");
        assertTrue(helper, "and so did the table", profile != null);
        assertEq(helper, "mode survived", BlendProfileMode.WEIGHT_FACTOR, profile.mode());
        assertEq(helper, "every entry survived, duplicates included", 3, profile.entries().size());
        assertEq(helper, "in order", "spine", profile.entries().get(2).bone());
        assertEq(helper, "with its own value", 0.5f, profile.entries().get(2).scale(), EPS);
        assertTrue(helper, "and its own subtree flag", !profile.entries().get(2).includeChildren());
        helper.succeed();
    }

    /** A rig with no tables writes and reads back as one with no tables, not as one with an empty map. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSkeletonWithNoTablesRoundTripsUnchanged(GameTestHelper helper) {
        var resource = SkeletonResource.INSTANCE;
        var registries = Platform.getFrozenRegistry();
        Skeleton loaded = resource.deserializeResource(
                resource.serializeResource(skeleton3(), registries), registries);
        assertEq(helper, "no tables", 0, loaded.profiles().size());
        assertEq(helper, "joints intact", 3, loaded.jointCount());
        helper.succeed();
    }

    /**
     * A blueprint's <b>Target Skeleton</b> survives the asset round trip.
     *
     * <p>The field exists because a rig imported into {@code cache/} cannot be written, so per-bone
     * tables are authored on a copy — and a blueprint that cannot name the copy can never see them.
     * A value that does not survive a save is the same as no value at all, and the symptom would be
     * the one this whole feature is about: the blend profile dropdown goes empty again, one reload
     * later.
     *
     * <p>Blank is asserted to be <b>absent</b> rather than an empty string, because the dirty poll
     * compares serialized tags: a blueprint that never touched this field must produce the same bytes
     * it did before the field existed, or every one of them would open dirty.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlueprintsTargetSkeletonSurvivesTheResourceRoundTrip(GameTestHelper helper) {
        var resource = com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource.INSTANCE;

        AnimationBlueprint blank = new AnimationBlueprint(new AnimGraph(true));
        assertTrue(helper, "an untouched blueprint writes no target skeleton tag",
                !resource.serializeBlueprint(blank).contains(AnimationBlueprint.TARGET_SKELETON_TAG));

        AnimationBlueprint original = new AnimationBlueprint(new AnimGraph(true));
        original.setPreviewSource("models/fox.es_source");
        original.setTargetSkeleton("es_skeleton(AutoTestRig)");
        AnimationBlueprint loaded = resource.deserializeBlueprint(
                resource.serializeBlueprint(original));

        assertEq(helper, "the preview model survived", "models/fox.es_source", loaded.previewSource());
        assertEq(helper, "and so did the rig it is authored against",
                "es_skeleton(AutoTestRig)", loaded.targetSkeleton());
        helper.succeed();
    }

    // ---- the editor's own arithmetic, which decides every colour on screen

    /**
     * ⚠️ <b>The editor's weights are the document's, not the viewport's.</b>
     *
     * <p>They used to be expanded against whatever rig the preview model had resolved, which meant
     * choosing a Preview Model changed which bones the skeleton appeared to have and what every one
     * of them was worth. Here the state is built with no viewport at all — if the numbers still come
     * out, nothing in the path can be consulting one.
     *
     * <p>The cache is asserted too, because it is keyed by hand: a stale entry paints the tree and
     * the 3D bones in the colours of the <i>previous</i> edit, which is indistinguishable from an
     * edit that did not take.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEditorExpandsTablesAgainstTheEditedRig(GameTestHelper helper) {
        Skeleton rig = riggedWith(new BlendProfile("Upper", BlendProfileMode.BLEND_MASK,
                List.of(new BlendProfile.Entry("spine", 1f, true))));
        var document = new com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonDocument(rig);
        var state = new com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonEditorState(
                document, true);

        assertEq(helper, "the rig is the document's", 3, state.skeleton().jointCount());
        assertEq(helper, "the named bone is in", 1f, state.weightOf("spine"), EPS);
        assertEq(helper, "its child came with it", 1f, state.weightOf("arm"), EPS);
        assertEq(helper, "and its parent did not", 0f, state.weightOf("root"), EPS);
        assertEq(helper, "a bone off this rig is worth nothing", 0f, state.weightOf("tail"), EPS);

        // an edit has to reach the numbers: same table, same state object, one version later
        document.set("Upper", "arm", 0.25f, false);
        assertEq(helper, "an edit invalidates the cache", 0.25f, state.weightOf("arm"), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>Switching tables invalidates the weights, with no edit to help.</b>
     *
     * <p>A separate test because of what happened when it was a third line of the one above: it
     * reached the new table by <i>adding</i> one, which bumps the document version — so the version
     * half of the cache key did all the work and the table half was never consulted. A mutation that
     * dropped the table from the key survived, and the assertion read perfectly.
     *
     * <p>Here both tables exist before the state does and nothing is edited between the reads, so
     * the only thing that can invalidate the cache is the one thing being tested.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void switchingTablesInvalidatesTheWeights(GameTestHelper helper) {
        Skeleton rig = riggedWith(
                new BlendProfile("Upper", BlendProfileMode.BLEND_MASK,
                        List.of(new BlendProfile.Entry("spine", 1f, true))),
                new BlendProfile("Lower", BlendProfileMode.BLEND_MASK,
                        List.of(new BlendProfile.Entry("root", 1f, false))));
        var state = new com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonEditorState(
                new com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonDocument(rig), true);

        assertEq(helper, "it opens on the first table", "Upper", state.selectedProfile());
        assertEq(helper, "under which the arm is in", 1f, state.weightOf("arm"), EPS);

        state.setSelectedProfile("Lower");
        assertEq(helper, "under the other one it is out", 0f, state.weightOf("arm"), EPS);
        assertEq(helper, "and the root is in", 1f, state.weightOf("root"), EPS);

        state.setSelectedProfile("Upper");
        assertEq(helper, "and switching back is not stale either", 1f, state.weightOf("arm"), EPS);
        helper.succeed();
    }

    // ---- the node's options, which only exist after the annotation scan

    /**
     * The node defaults to the inline branch filter, and switching it to Blend Mask changes what the
     * compiler reads. Both halves matter: a node that silently defaulted to Blend Mask would make
     * every existing saved graph's filter stop applying.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void layeredBlendDefaultsToTheInlineFilter(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel node = addNode(graph.graphModel, LayeredBlendPerBoneEditorNode.class);
        var layered = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) node).getNode();
        assertTrue(helper, "a fresh node is in branch filter mode", !layered.usesBlendMasks());
        setOption(node, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BLEND_MASK);
        assertTrue(helper, "and switching the mode sticks", layered.usesBlendMasks());
        helper.succeed();
    }

    /**
     * ⚠️ The packed mask list, which is the one piece of encoding an author never sees.
     *
     * <p>Names for several layers live in one {@code '\n'}-joined option because the option set is
     * fixed when the node is defined and the layer count is not. Setting layer 2 alone has to pad —
     * writing a one-element list would land the name on layer 0, and the mask would apply to the
     * wrong pose while looking perfectly authored in the details pane.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void maskNamesAreKeptPerLayer(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel node = addNode(graph.graphModel, LayeredBlendPerBoneEditorNode.class);
        setOption(node, "layers", 3);
        setOption(node, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BLEND_MASK);
        var layered = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) node).getNode();

        setOption(node, "masks", LayeredBlendPerBoneEditorNode.withMaskAt("", 2, "Third", 3));
        assertEq(helper, "layer 2 got the name", "Third", layered.maskRef(2));
        assertEq(helper, "layer 0 stayed empty", "", layered.maskRef(0));
        assertEq(helper, "layer 1 stayed empty", "", layered.maskRef(1));

        setOption(node, "masks",
                LayeredBlendPerBoneEditorNode.withMaskAt(layered.readStringOption("masks", ""),
                        0, "First", 3));
        assertEq(helper, "setting layer 0 left layer 2 alone", "Third", layered.maskRef(2));
        assertEq(helper, "and layer 0 took its own", "First", layered.maskRef(0));
        helper.succeed();
    }

    // ---- the full path: authored graph -> IR -> compile -> bind -> pose

    /**
     * A Blend Mask node, translated by the real front-end and resolved against the bound rig, poses
     * only the bones the table names.
     *
     * <p>This is the join the other suites each cover half of: JUnit builds the IR by hand, the UI
     * scenario stops at the name on the node. Between them sits
     * {@code AnimGraphFrontend.putMaskRefs}, which unpacks that name into the per-layer IR key the
     * compiler reads — and a mistake there produces a layer that does nothing at all.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthoredBlendMaskReachesThePose(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findNodeOf(model, OutputPoseEditorNode.class);
        NodeModel base = addNode(model, SequencePlayerEditorNode.class);
        NodeModel layer = addNode(model, SequencePlayerEditorNode.class);
        setOption(base, "clip", "base");
        setOption(layer, "clip", "layer");

        NodeModel layered = addNode(model, LayeredBlendPerBoneEditorNode.class);
        setOption(layered, "layers", 1);
        setOption(layered, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BLEND_MASK);
        setOption(layered, "masks", "upper");
        wire(model, base, "pose", layered, "base");
        wire(model, layer, "pose", layered, "blend0");
        wire(model, layered, "pose", output, "result");

        var blueprint = new AnimationBlueprint(graph);
        var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler.compile(
                AnimGraphFrontend.translate(blueprint));
        assertTrue(helper, "the authored graph compiles: " + result.report().messages(),
                result.success());
        CompiledAnimGraph compiled = result.graph();

        // the table covers the arm, not the spine, and it lives ON the rig
        Skeleton rig = riggedWith(new BlendProfile("upper", BlendProfileMode.BLEND_MASK,
                List.of(new BlendProfile.Entry("arm", 1f, true))));
        var binding = com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding.bind(
                compiled, rig,
                name -> "base".equals(name) ? constX("base", "spine", 1f, 1f, true)
                        : constX("layer", "spine", 9f, 1f, true));
        assertTrue(helper, "and binds cleanly: " + binding.diagnostics(),
                binding.diagnostics().isEmpty());

        var instance = binding.newInstance();
        instance.update(0f);
        var pose = new LocalPose(rig.jointCount());
        instance.evaluate(pose);
        assertEq(helper, "the masked-out bone kept the base pose", 1f, pose.tx(1), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A transition's blend profile, authored the way the editor authors one.</b>
     *
     * <p>This is the join nothing else crosses. Every other transition test builds the IR by hand
     * with {@code opts(..., "blendProfile", name)}; the editor instead writes an <b>option on the
     * rule's Result node</b> ({@code RuleResultEditorNode}, which the transition inspector edits),
     * and {@code AnimGraphFrontend} copies that option into the transition wire's attributes. Two
     * sides, one string key, and no test in between — so renaming the option on either side would
     * leave every JUnit test green and the feature dead in the editor. Exactly the shape that
     * {@link #anAuthoredBlendMaskReachesThePose} closes for masks.
     *
     * <p>Asserted on the pose, at half of a one-second crossfade: the listed bone has arrived and
     * the unlisted one is halfway. A profile that never reached the compiler would put both at
     * halfway, which is a perfectly plausible-looking transition.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthoredTransitionProfileReachesThePose(GameTestHelper helper) {
        AnimGraph root = new AnimGraph(true);
        NodeModel sm = addStateMachineNode(helper, root, "a", "b", (ruleImpl, result) -> {
            // fire immediately and crossfade over a second, with the table named on the transition
            NodeModel stateTime = addNode(ruleImpl,
                    com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleContextEditorNodes.StateTime.class);
            NodeModel gt = addNode(ruleImpl,
                    com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes.Gt.class);
            setInputConstant(gt, "b", -1f);
            wire(ruleImpl, stateTime, "out", gt, "a");
            wire(ruleImpl, gt, "out", result, "in");
            setOption(result, "duration", 1f);
            setOption(result, "blendProfile", "fastArm");
        });
        wire(root.graphModel, sm, "pose",
                findCustom(root.graphModel, OutputPoseEditorNode.class), "result");

        var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler.compile(
                AnimGraphFrontend.translate(new AnimationBlueprint(root)));
        assertTrue(helper, "the authored graph compiles: " + result.report().messages(),
                result.success());
        assertEq(helper, "the transition reserved a table for the name it was given",
                1, result.graph().profileCount());

        Skeleton rig = riggedWith(new BlendProfile("fastArm", BlendProfileMode.TIME_FACTOR,
                List.of(new BlendProfile.Entry("arm", 0.5f, true))));
        var binding = com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding.bind(
                result.graph(), rig,
                name -> "a".equals(name) ? twoJoints("a", 0f) : twoJoints("b", 10f));
        assertTrue(helper, "and binds cleanly: " + binding.diagnostics(),
                binding.diagnostics().isEmpty());

        var instance = binding.newInstance();
        instance.update(0f);          // enters A, the rule is already true
        instance.update(0f);          // fires the transition without advancing it
        instance.update(0.5f);        // half of the one-second crossfade
        var pose = new LocalPose(rig.jointCount());
        instance.evaluate(pose);
        assertEq(helper, "the unlisted bone is halfway across", 5f, pose.tx(1), EPS);
        assertEq(helper, "and the listed one is already there", 10f, pose.tx(2), EPS);
        helper.succeed();
    }

    /** One clip keying both the spine and the arm, so a per-bone transition has two bones to differ on. */
    private static com.lowdragmc.entitystudio.core.clip.Clip twoJoints(String name, float value) {
        return new com.lowdragmc.entitystudio.core.clip.Clip(name, 1f, true,
                new com.lowdragmc.entitystudio.core.clip.Track[]{
                        track("spine", value), track("arm", value)},
                new com.lowdragmc.entitystudio.core.clip.ClipEvent[0], null);
    }

    private static com.lowdragmc.entitystudio.core.clip.Track track(String joint, float value) {
        return new com.lowdragmc.entitystudio.core.clip.Track(joint,
                com.lowdragmc.entitystudio.core.clip.TrackPath.TRANSLATION,
                com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{value, 0, 0, value, 0, 0});
    }

    /**
     * ⚠️ The same graph on a rig that has no such table.
     *
     * <p>The whole reason tables live on the skeleton is that a blueprint follows the rig — so this
     * has to be a reported degradation and not a crash, and the layer has to contribute nothing
     * rather than everything.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigWithoutTheTableIsReportedAndDegrades(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findNodeOf(model, OutputPoseEditorNode.class);
        NodeModel base = addNode(model, SequencePlayerEditorNode.class);
        NodeModel layer = addNode(model, SequencePlayerEditorNode.class);
        setOption(base, "clip", "base");
        setOption(layer, "clip", "layer");
        NodeModel layered = addNode(model, LayeredBlendPerBoneEditorNode.class);
        setOption(layered, "layers", 1);
        setOption(layered, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BLEND_MASK);
        setOption(layered, "masks", "upper");
        wire(model, base, "pose", layered, "base");
        wire(model, layer, "pose", layered, "blend0");
        wire(model, layered, "pose", output, "result");

        var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler.compile(
                AnimGraphFrontend.translate(new AnimationBlueprint(graph)));
        assertTrue(helper, "compiles", result.success());
        var binding = com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding.bind(
                result.graph(), skeleton3(),   // a bare rig: no tables at all
                name -> "base".equals(name) ? constX("base", "spine", 1f, 1f, true)
                        : constX("layer", "spine", 9f, 1f, true));
        assertTrue(helper, "the missing table is reported: " + binding.diagnostics(),
                binding.diagnostics().stream().anyMatch(d -> d.contains("upper")));
        var instance = binding.newInstance();
        instance.update(0f);
        var pose = new LocalPose(3);
        instance.evaluate(pose);
        assertEq(helper, "and the layer contributes nothing", 1f, pose.tx(1), EPS);
        helper.succeed();
    }
}
