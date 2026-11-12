package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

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
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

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

    private SkeletonProfileGameTest() {}

    /** The first node of a class in a graph model — the fixed Output Pose, in practice. */
    private static NodeModel findNodeOf(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl model, Class<?> nodeClass) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof ICustomNodeModel custom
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
        return new Skeleton(joints, new LocalPose(3), tables);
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
        BlendProfile original = new BlendProfile(
                "Upper Body",
                BlendProfileMode.WEIGHT_FACTOR,
                List.of(
                        new BlendProfile.Entry("spine", 2f, true),
                        new BlendProfile.Entry("arm", 0.25f, false),
                        new BlendProfile.Entry("spine", 0.5f, false)));
        Skeleton rig = riggedWith(original);

        var resource = SkeletonResource.INSTANCE;
        var registries = Platform.getFrozenRegistry();
        Skeleton loaded = resource.deserializeResource(resource.serializeResource(rig, registries), registries);

        assertEq(helper, "the joints came through", 3, loaded.jointCount());
        BlendProfile profile = loaded.profile("Upper Body");
        assertTrue(helper, "and so did the table", profile != null);
        assertEq(helper, "mode survived", BlendProfileMode.WEIGHT_FACTOR, profile.mode());
        assertEq(
                helper,
                "every entry survived, duplicates included",
                3,
                profile.entries().size());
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
        Skeleton loaded = resource.deserializeResource(resource.serializeResource(skeleton3(), registries), registries);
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
        assertTrue(
                helper,
                "an untouched blueprint writes no target skeleton tag",
                !resource.serializeBlueprint(blank).contains(AnimationBlueprint.TARGET_SKELETON_TAG));

        AnimationBlueprint original = new AnimationBlueprint(new AnimGraph(true));
        original.setPreviewSource("models/fox.es_source");
        original.setTargetSkeleton("es_skeleton(AutoTestRig)");
        AnimationBlueprint loaded = resource.deserializeBlueprint(resource.serializeBlueprint(original));

        assertEq(helper, "the preview model survived", "models/fox.es_source", loaded.previewSource());
        assertEq(
                helper,
                "and so did the rig it is authored against",
                "es_skeleton(AutoTestRig)",
                loaded.targetSkeleton());
        helper.succeed();
    }

    /**
     * The preview subject can be a prefab as well as a Source Model. A prefab subject is written
     * under its own tag and read back as one; a Source Model subject — every blueprint written
     * before the prefab kind existed — keeps the byte layout it had, so none of them opens dirty.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlueprintsPreviewPrefabSurvivesTheResourceRoundTrip(GameTestHelper helper) {
        var resource = com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource.INSTANCE;

        AnimationBlueprint onSource = new AnimationBlueprint(new AnimGraph(true));
        onSource.setPreviewSource("models/fox.es_source");
        var sourceTag = resource.serializeBlueprint(onSource);
        assertTrue(
                helper,
                "a Source Model subject writes no prefab tag",
                !sourceTag.contains(AnimationBlueprint.PREVIEW_PREFAB_TAG));
        assertEq(
                helper,
                "and the source tag as before",
                "models/fox.es_source",
                sourceTag.getString(AnimationBlueprint.PREVIEW_SOURCE_TAG));
        assertEq(
                helper,
                "which reads back as the same subject",
                PreviewSubject.source("models/fox.es_source"),
                resource.deserializeBlueprint(sourceTag).previewSubject());

        AnimationBlueprint onPrefab = new AnimationBlueprint(new AnimGraph(true));
        onPrefab.setPreviewSubject(PreviewSubject.prefab("entitystudio:hfman"));
        var prefabTag = resource.serializeBlueprint(onPrefab);
        assertEq(
                helper,
                "a prefab subject leaves the source blank",
                "",
                prefabTag.getString(AnimationBlueprint.PREVIEW_SOURCE_TAG));
        AnimationBlueprint loaded = resource.deserializeBlueprint(prefabTag);
        assertEq(
                helper,
                "and comes back as the prefab",
                PreviewSubject.prefab("entitystudio:hfman"),
                loaded.previewSubject());
        assertEq(helper, "so the source view of it is empty", "", loaded.previewSource());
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
        Skeleton rig = riggedWith(new BlendProfile(
                "Upper", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("spine", 1f, true))));
        var document = new com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonDocument(rig);
        var state = new com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonEditorState(document, true);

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
                new BlendProfile(
                        "Upper", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("spine", 1f, true))),
                new BlendProfile(
                        "Lower", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("root", 1f, false))));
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
        setOption(node, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BLEND_MASK);
        var layered = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) node).getNode();

        setOption(node, "masks", LayeredBlendPerBoneEditorNode.withMaskAt("", 2, "Third", 3));
        assertEq(helper, "layer 2 got the name", "Third", layered.maskRef(2));
        assertEq(helper, "layer 0 stayed empty", "", layered.maskRef(0));
        assertEq(helper, "layer 1 stayed empty", "", layered.maskRef(1));

        setOption(
                node,
                "masks",
                LayeredBlendPerBoneEditorNode.withMaskAt(layered.readStringOption("masks", ""), 0, "First", 3));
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
        setOption(layered, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BLEND_MASK);
        setOption(layered, "masks", "upper");
        wire(model, base, "pose", layered, "base");
        wire(model, layer, "pose", layered, "blend0");
        wire(model, layered, "pose", output, "result");

        var blueprint = new AnimationBlueprint(graph);
        var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler.compile(
                AnimGraphFrontend.translate(blueprint));
        assertTrue(helper, "the authored graph compiles: " + result.report().messages(), result.success());
        CompiledAnimGraph compiled = result.graph();

        // the table covers the arm, not the spine, and it lives ON the rig
        Skeleton rig = riggedWith(new BlendProfile(
                "upper", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("arm", 1f, true))));
        var binding = com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding.bind(
                compiled,
                rig,
                name -> "base".equals(name)
                        ? constX("base", "spine", 1f, 1f, true)
                        : constX("layer", "spine", 9f, 1f, true));
        assertTrue(
                helper,
                "and binds cleanly: " + binding.diagnostics(),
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
            NodeModel stateTime = addNode(
                    ruleImpl,
                    com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleContextEditorNodes.StateTime.class);
            NodeModel gt =
                    addNode(ruleImpl, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes.Gt.class);
            setInputConstant(gt, "b", -1f);
            wire(ruleImpl, stateTime, "out", gt, "a");
            wire(ruleImpl, gt, "out", result, "in");
            setOption(result, "duration", 1f);
            setOption(result, "blendProfile", "fastArm");
        });
        wire(root.graphModel, sm, "pose", findCustom(root.graphModel, OutputPoseEditorNode.class), "result");

        var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler.compile(
                AnimGraphFrontend.translate(new AnimationBlueprint(root)));
        assertTrue(helper, "the authored graph compiles: " + result.report().messages(), result.success());
        assertEq(
                helper,
                "the transition reserved a table for the name it was given",
                1,
                result.graph().profileCount());

        Skeleton rig = riggedWith(new BlendProfile(
                "fastArm", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm", 0.5f, true))));
        var binding = com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding.bind(
                result.graph(), rig, name -> "a".equals(name) ? twoJoints("a", 0f) : twoJoints("b", 10f));
        assertTrue(
                helper,
                "and binds cleanly: " + binding.diagnostics(),
                binding.diagnostics().isEmpty());

        var instance = binding.newInstance();
        instance.update(0f); // enters A, the rule is already true
        instance.update(0f); // fires the transition without advancing it
        instance.update(0.5f); // half of the one-second crossfade
        var pose = new LocalPose(rig.jointCount());
        instance.evaluate(pose);
        assertEq(helper, "the unlisted bone is halfway across", 5f, pose.tx(1), EPS);
        assertEq(helper, "and the listed one is already there", 10f, pose.tx(2), EPS);
        helper.succeed();
    }

    // ---- the rig check, which is the only thing that says a bone name is wrong before run time

    /**
     * ⚠️⚠️ <b>A branch filter naming a bone the rig does not have is warned about.</b>
     *
     * <p>Nothing else in the stack can say this. The compiler never sees a skeleton — bone names
     * travel through the IR as opaque strings and are resolved by {@code AnimGraphBinding} against
     * whatever rig the runtime binds to, which is what lets one blueprint drive several characters.
     * So {@code arm_L} on a rig whose bone is {@code arm_l} compiles clean, binds, and produces a
     * layer that contributes nothing: the character just does not move its arm, and the only trace
     * is a line in the game log after the fact.
     *
     * <p>Checked here rather than in JUnit because the node's options only exist after the mod's
     * annotation scan, and because the thing being tested is precisely that the check reads the same
     * option the author writes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBranchFilterBoneThatIsNotOnTheRigIsWarnedAbout(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel node = addNode(graph.graphModel, LayeredBlendPerBoneEditorNode.class);
        setOption(node, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BRANCH_FILTER);
        setOption(node, "filters", "spine:0, elbow:0");
        var layered = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) node).getNode();

        // skeleton3 is root -> spine -> arm: it has "spine" and has never heard of "elbow"
        var problems =
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(layered));
        assertEq(helper, "exactly the bone that is not there", 1, problems.size());
        String text = problems.getFirst().message().getString();
        assertTrue(helper, "it names the bone: " + text, text.contains("elbow"));
        assertTrue(helper, "and not the one that is fine: " + text, !text.contains("spine"));
        assertTrue(
                helper,
                "and it is attached to the node that wrote it",
                problems.getFirst().node() != null && problems.getFirst().node().equals(node.getUid()));

        // ⚠️ The control. With no rig there is nothing to check against, and a blueprint that names
        // none is legal — a check that fired anyway would warn about every graph ever opened.
        assertEq(
                helper,
                "no rig, no opinion",
                0,
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(null, List.of(layered))
                        .size());
        helper.succeed();
    }

    /**
     * ⚠️ <b>A bone typed on a skeletal control (or an Anim Dynamics chain) that the rig lacks.</b>
     *
     * <p>The quietest of all: a control whose bone does not resolve is a pass-through by design, so
     * the graph compiles, the character animates, and the one node the author is looking at does
     * nothing. Every node that names a bone outright declares it
     * ({@code AnimEditorNode.boneReferences}) and the rig check reads them all through one path —
     * so a new control cannot forget to be checked.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNodeNamingABoneThisRigLacksIsWarnedAbout(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel observeModel = addNode(
                graph.graphModel, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ObserveBoneEditorNode.class);
        var observe = (com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ObserveBoneEditorNode)
                ((ICustomNodeModel) observeModel).getNode();

        assertEq(
                helper,
                "a blank bone is a node not set up yet, not a missing bone",
                0,
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(observe))
                        .size());

        setOption(observeModel, "bone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("elbow"));
        var problems =
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(observe));
        assertEq(helper, "exactly the bone that is not there", 1, problems.size());
        String text = problems.getFirst().message().getString();
        assertTrue(helper, "it names the bone: " + text, text.contains("elbow"));
        assertTrue(
                helper,
                "and is attached to the node",
                observeModel.getUid().equals(problems.getFirst().node()));

        setOption(observeModel, "bone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine"));
        assertEq(
                helper,
                "a bone the rig has says nothing",
                0,
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(observe))
                        .size());

        // the chain that predates the check: both ends, and a limit's bone
        NodeModel chainModel = addNode(
                graph.graphModel, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode.class);
        var chain = (com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode)
                ((ICustomNodeModel) chainModel).getNode();
        setOption(chainModel, "rootBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine"));
        setOption(chainModel, "tipBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("tail_tip"));
        setOption(chainModel, "sphericalLimits", "hip|0,0.5,0|0.75|false");
        var chainProblems =
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(chain));
        assertEq(helper, "the tip and the limit's bone, not the root", 2, chainProblems.size());
        assertTrue(
                helper,
                "the tip: " + chainProblems.get(0).message().getString(),
                chainProblems.get(0).message().getString().contains("tail_tip"));
        assertTrue(
                helper,
                "the limit's bone: " + chainProblems.get(1).message().getString(),
                chainProblems.get(1).message().getString().contains("hip"));

        // the IK nodes: a bone on the body, a bone in a settings table read only for its space, and a leg row
        NodeModel ikModel = addNode(
                graph.graphModel, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.TwoBoneIKEditorNode.class);
        var ik = (com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.TwoBoneIKEditorNode)
                ((ICustomNodeModel) ikModel).getNode();
        setOption(ikModel, "ikBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("ankle"));
        setOption(ikModel, "effectorTarget", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("ghost"));
        assertEq(
                helper,
                "the IK bone, but not an effector bone in a space that does not read it",
                1,
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(ik))
                        .size());
        setOption(ikModel, "effectorLocationSpace", "BoneSpace");
        assertEq(
                helper,
                "…and both once the space reads it",
                2,
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(ik))
                        .size());
        NodeModel legModel =
                addNode(graph.graphModel, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode.class);
        var legIk = (com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode)
                ((ICustomNodeModel) legModel).getNode();
        var leg = new com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition();
        leg.ikFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine");
        leg.fkFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("heel");
        legIk.setLegs(List.of(leg));
        var legProblems =
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(legIk));
        assertEq(helper, "the leg row's missing foot, not its present goal or its blank shin", 1, legProblems.size());
        assertTrue(
                helper,
                "it names the foot: " + legProblems.getFirst().message().getString(),
                legProblems.getFirst().message().getString().contains("heel"));

        // Foot Placement: two bones on the body, and a leg row with an optional ball
        NodeModel feetModel = addNode(
                graph.graphModel, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode.class);
        var feet = (com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode)
                ((ICustomNodeModel) feetModel).getNode();
        setOption(feetModel, "pelvisBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine"));
        setOption(feetModel, "ikFootRootBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("ghost"));
        var footLeg = new com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition();
        footLeg.fkFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("arm");
        footLeg.ikFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("toe");
        feet.setLegs(List.of(footLeg));
        var feetProblems =
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(feet));
        assertEq(
                helper,
                "the missing IK root and the row's missing IK foot; not the pelvis, the FK foot or the blank ball",
                2,
                feetProblems.size());
        assertTrue(
                helper,
                "the IK root: " + feetProblems.get(0).message().getString(),
                feetProblems.get(0).message().getString().contains("ghost"));
        assertTrue(
                helper,
                "the IK foot: " + feetProblems.get(1).message().getString(),
                feetProblems.get(1).message().getString().contains("toe"));

        // Look At: the bone on the body, and the target bone in its table
        NodeModel lookModel =
                addNode(graph.graphModel, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LookAtEditorNode.class);
        var look = (com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LookAtEditorNode)
                ((ICustomNodeModel) lookModel).getNode();
        setOption(lookModel, "bone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("head"));
        setOption(lookModel, "lookAtTarget", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine"));
        var lookProblems =
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(look));
        assertEq(helper, "the missing bone, not the present target", 1, lookProblems.size());
        assertTrue(
                helper,
                "it names the bone: " + lookProblems.getFirst().message().getString(),
                lookProblems.getFirst().message().getString().contains("head"));
        setOption(lookModel, "bone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("arm"));
        setOption(lookModel, "lookAtTarget", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("eye"));
        lookProblems = com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(look));
        assertEq(helper, "the missing target, not the present bone", 1, lookProblems.size());
        assertTrue(
                helper,
                "it names the target: " + lookProblems.getFirst().message().getString(),
                lookProblems.getFirst().message().getString().contains("eye"));

        assertEq(
                helper,
                "no rig, no opinion",
                0,
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(
                                null, List.of(observe, chain, ik, legIk, feet, look))
                        .size());
        helper.succeed();
    }

    /**
     * The two mistakes that produce a <b>plausible pose</b> rather than a missing one, which is why
     * they are worth a warning at all: a mask that is not on the rig, and a table used on the wrong
     * side (a transition profile as a mask, or a mask on a transition).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMaskOfTheWrongKindOrNoKindIsWarnedAbout(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel node = addNode(graph.graphModel, LayeredBlendPerBoneEditorNode.class);
        setOption(node, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BLEND_MASK);
        setOption(node, "masks", "Upper\nTiming");
        var layered = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) node).getNode();

        // the rig has "Timing", which is a transition profile, and has never heard of "Upper"
        Skeleton rig = riggedWith(new BlendProfile(
                "Timing", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, false))));
        var problems = com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(rig, List.of(layered));
        assertEq(helper, "one per layer", 2, problems.size());
        assertTrue(
                helper,
                "layer 0's mask is missing: " + problems.get(0).message().getString(),
                problems.get(0).message().getString().contains("Upper"));
        assertTrue(
                helper,
                "layer 1's is the wrong kind: " + problems.get(1).message().getString(),
                problems.get(1).message().getString().contains("Timing"));
        helper.succeed();
    }

    /**
     * The same, from the transition's side — and the one that is quietest of all: a mask defaults
     * every bone it does not name to 0, so used as a transition profile it gives them "no time at
     * all" and they snap. That reads as a broken transition, not as the wrong table.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTransitionNamingAMaskIsWarnedAbout(GameTestHelper helper) {
        AnimGraph root = new AnimGraph(true);
        NodeModel[] resultHolder = new NodeModel[1];
        addStateMachineNode(helper, root, "a", "b", (ruleImpl, result) -> {
            setOption(result, "duration", 1f);
            setOption(result, "blendProfile", "UpperBody");
            resultHolder[0] = result;
        });
        var result = (RuleResultEditorNode) ((ICustomNodeModel) resultHolder[0]).getNode();

        Skeleton withMask = riggedWith(new BlendProfile(
                "UpperBody", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("spine", 1f, true))));
        var wrongKind = com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(withMask, List.of(result));
        assertEq(helper, "the wrong kind is reported", 1, wrongKind.size());
        assertTrue(
                helper,
                "and says which table: " + wrongKind.getFirst().message().getString(),
                wrongKind.getFirst().message().getString().contains("UpperBody"));

        // a rig with no such table at all
        var missing = com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(result));
        assertEq(helper, "a missing one is reported too", 1, missing.size());

        // and the right kind is silent, which is the assertion that stops this warning being noise
        Skeleton withTiming = riggedWith(new BlendProfile(
                "UpperBody", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, true))));
        assertEq(
                helper,
                "the right kind says nothing",
                0,
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(withTiming, List.of(result))
                        .size());
        helper.succeed();
    }

    /**
     * A table that is on the rig but names bones the rig does not have — the case of a mask authored
     * against one character and used on another. The node is where the author is looking, so that is
     * where it is said.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTableNamingBonesThisRigLacksIsWarnedAbout(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel node = addNode(graph.graphModel, LayeredBlendPerBoneEditorNode.class);
        setOption(node, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BLEND_MASK);
        setOption(node, "masks", "Upper");
        var layered = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) node).getNode();

        Skeleton rig = riggedWith(new BlendProfile(
                "Upper",
                BlendProfileMode.BLEND_MASK,
                List.of(new BlendProfile.Entry("spine", 1f, true), new BlendProfile.Entry("hand_l", 1f, true))));
        var problems = com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(rig, List.of(layered));
        assertEq(helper, "the table resolves, so only its bones are reported", 1, problems.size());
        String text = problems.getFirst().message().getString();
        assertTrue(helper, "it names the missing bone: " + text, text.contains("hand_l"));
        assertTrue(helper, "and not the one this rig has: " + text, !text.contains("spine"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>What a node accepts from the Skeleton pane, and what it refuses.</b>
     *
     * <p>The refusals are the point. A bone dropped on a node in Blend Mask mode would be written
     * into an option the compiler does not read in that mode; a table dropped on a branch filter
     * would be read as a bone name no rig has. Both look accepted and do nothing — which is the
     * class of mistake the pane exists to remove, so it had better not be the one it adds.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDropOffersOnlyWhatTheTargetCanRead(GameTestHelper helper) {
        var RIG = com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop.class;
        var bone = com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem.bone("spine");
        var mask = com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem.profile(
                "Upper", BlendProfileMode.BLEND_MASK);
        var timing = com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem.profile(
                "Timing", BlendProfileMode.TIME_FACTOR);

        assertEq(
                helper,
                "a bone is a bone",
                "spine",
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop.boneOf(bone));
        assertTrue(
                helper,
                "a mask is not a bone",
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop.boneOf(mask) == null);
        assertTrue(
                helper,
                "nor is a transition profile",
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop.boneOf(timing) == null);

        assertEq(
                helper,
                "a mask is a mask",
                "Upper",
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop.maskOf(mask));
        assertTrue(
                helper,
                "a bone is not a mask",
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop.maskOf(bone) == null);
        // ⚠️ The quiet one. A transition profile used as a mask gives every bone it does not name
        // "no time at all" rather than zero weight, so the character still poses — plausibly, and
        // wrongly. It reads as a broken transition, never as the wrong table.
        assertTrue(
                helper,
                "and neither is a transition profile",
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop.maskOf(timing) == null);

        assertTrue(
                helper,
                "nothing at all offers nothing",
                RIG != null
                        && com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop.boneOf(null) == null
                        && com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop.maskOf(null) == null
                        && com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop.boneOf("a string") == null);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>Nothing applies a drop to a node as a whole any more.</b>
     *
     * <p>This is the regression guard for the worst bug this node has had. {@code RigDrop} used to
     * <i>apply</i> a drop, and it applied it to layer 0, because a node body is one rectangle and a
     * node has up to eight layers. The graph view hit-tested that rectangle — so a bone released
     * over the <b>second</b> layer's depth box, a control that took no drop of its own, was appended
     * to the <b>first</b> layer, silently.
     *
     * <p>Asserted by reflection because the point is that the method does not exist: the targets are
     * the layer header and the bone rows, each of which knows which layer it is, and re-introducing
     * a node-wide {@code applyTo} would bring the guess back with it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void noDropGuessesWhichLayerWasMeant(GameTestHelper helper) {
        for (var method : com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop.class.getDeclaredMethods()) {
            assertTrue(
                    helper,
                    "RigDrop only answers what was dragged, it does not apply it: " + method.getName(),
                    method.getName().equals("boneOf") || method.getName().equals("maskOf"));
        }
        for (var field : com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop.class.getDeclaredFields()) {
            assertTrue(
                    helper,
                    "and it names no default layer: " + field.getName(),
                    !field.getName().toLowerCase().contains("layer"));
        }
        helper.succeed();
    }

    // ---- the branch filter's encoding, which an author no longer types by hand

    /**
     * ⚠️ The packed filter string, which is the one piece of encoding the details pane writes.
     *
     * <p>Layers are {@code ';'}-separated and the segment for layer 2 has to <b>exist</b> before it
     * can be written: a one-element string with layer 2's bones in it lands them on layer 0, where
     * they mask the wrong pose while looking perfectly authored. The mask list documents the same
     * trap; this is the other half of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void branchFilterBonesAreKeptPerLayer(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel node = addNode(graph.graphModel, LayeredBlendPerBoneEditorNode.class);
        var layered = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) node).getNode();

        // ⚠️ Through the node's own writer, not a packing helper called from the test alone. This
        // used to build the packed string with a BranchFilters.withLayer nothing shipped called any
        // more, so it proved the encoding round-trips and nothing about the node that stores it.
        assertEq(helper, "a fresh node has one layer", 1, layered.layerCount());
        layered.addLayer();
        layered.addLayer();
        assertEq(helper, "and three after two adds", 3, layered.layerCount());

        var layers = new java.util.ArrayList<>(layered.layers());
        layers.set(
                2,
                layers.get(2)
                        .withBones(List.of(new com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters.Entry(
                                "arm_r", com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters.INCLUDE))));
        layered.setLayers(layers);

        assertEq(helper, "layer 2 got the bone", "arm_r:0", layered.filterRef(2));
        assertEq(helper, "layer 0 stayed empty", "", layered.filterRef(0));
        assertEq(helper, "and writing one layer did not change how many there are", 3, layered.layerCount());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A clip whose bones this rig does not have is said out loud.</b>
     *
     * <p>The quietest failure in the whole animation system: {@code ClipBinding} skips track joints
     * it cannot resolve, {@code AnimGraphBinding} records a diagnostic per missing joint — and
     * nothing in the editor has ever read {@code diagnostics()}. A clip authored on one rig and
     * played on another binds "successfully", animates nothing, and the character stands in its
     * bind pose with no message anywhere. The library makes this the <i>normal</i> case: four
     * humanoid rigs, four naming conventions, no shared bone name between any two.
     *
     * <p>⚠️ Driven through {@code RigValidation}, which is what the editor's diagnostics bar calls —
     * not through the binding, which nothing in the editor reads.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClipAuthoredOnAnotherRigIsWarnedAbout(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel player = addNode(graph.graphModel, SequencePlayerEditorNode.class);
        var node = (com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode)
                ((ICustomNodeModel) player).getNode();

        // skeleton3 is root -> spine -> arm. This clip keys a bone it has never heard of.
        var foreign = constX("foreign", "mixamorig_LeftArm", 1f, 1f, true);
        var problems = com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(
                skeleton3(), List.of(node), ref -> "foreign".equals(ref) ? foreign : null);
        assertEq(helper, "nothing yet — the node names no clip", 0, problems.size());

        setOption(player, "clip", "foreign");
        problems = com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(
                skeleton3(), List.of(node), ref -> "foreign".equals(ref) ? foreign : null);
        assertEq(helper, "one warning for the clip, not one per joint", 1, problems.size());
        String text = problems.getFirst().message().getString();
        assertTrue(helper, "it names the bone that is missing: " + text, text.contains("mixamorig_LeftArm"));
        assertTrue(helper, "and says the clip animates nothing at all: " + text, text.contains("NOTHING"));

        // ⚠️ The control. A clip that DOES resolve must produce nothing, or this warns about every
        // graph ever opened and is worth less than no check.
        var native_ = constX("native", "spine", 1f, 1f, true);
        assertEq(
                helper,
                "a clip whose bones are on the rig is not reported",
                0,
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(
                                skeleton3(), List.of(node), ref -> "foreign".equals(ref) ? native_ : null)
                        .size());
        helper.succeed();
    }

    // ---- the layers are a list, and the pins follow it

    /**
     * ⚠️⚠️ <b>Removing a layer slides the ones below it up — poses and all.</b>
     *
     * <p>This is the whole reason the layer count stopped being a number an author types. Unreal
     * does it in {@code AnimGraphNode_BlendListBase::RemovePinsFromOldPins}
     * ({@code AnimGraphNode_BlendListBase.cpp:104-131}): it drops the removed index's old pins and
     * renames every later one to {@code index - 1} before reconstruction matches them back up by
     * name. Without that step the bones of layer 2 move up to row 1 while <b>the pose stays on pin
     * 2 and is then deleted with it</b> — a silent unwiring of a layer the author did not touch, and
     * the kind of thing nobody notices until the character stops moving its arm.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void removingALayerSlidesTheOnesBelowItUp(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel layered = addNode(model, LayeredBlendPerBoneEditorNode.class);
        var node = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) layered).getNode();
        node.addLayer();
        node.addLayer();
        assertEq(helper, "three layers", 3, node.layerCount());
        assertTrue(
                helper,
                "and a third pin pair exists",
                layered.getInputsById().get("blend2") != null
                        && layered.getInputsById().get("weight2") != null);

        NodeModel first = addNode(model, SequencePlayerEditorNode.class);
        NodeModel second = addNode(model, SequencePlayerEditorNode.class);
        NodeModel third = addNode(model, SequencePlayerEditorNode.class);
        wire(model, first, "pose", layered, "blend0");
        wire(model, second, "pose", layered, "blend1");
        wire(model, third, "pose", layered, "blend2");
        nameLayers(node, "a_bone", "b_bone", "c_bone");

        node.removeLayer(1);

        assertEq(helper, "two layers left", 2, node.layerCount());
        assertTrue(helper, "and only two pin pairs", layered.getInputsById().get("blend2") == null);
        assertEq(helper, "layer 0 kept its bone", "a_bone:0", node.filterRef(0));
        assertEq(helper, "and the third layer's bone moved up a row", "c_bone:0", node.filterRef(1));
        assertTrue(helper, "layer 0 still takes the first pose", feeder(model, layered, "blend0") == first);
        assertTrue(
                helper,
                "and layer 1 takes the THIRD pose, on the pin that layer now is",
                feeder(model, layered, "blend1") == third);
        helper.succeed();
    }

    /** Re-ordering the rows carries each layer's pose to the pin it moved to. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void reorderingLayersCarriesTheirPoses(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel layered = addNode(model, LayeredBlendPerBoneEditorNode.class);
        var node = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) layered).getNode();
        node.addLayer();

        NodeModel first = addNode(model, SequencePlayerEditorNode.class);
        NodeModel second = addNode(model, SequencePlayerEditorNode.class);
        wire(model, first, "pose", layered, "blend0");
        wire(model, second, "pose", layered, "blend1");
        nameLayers(node, "a_bone", "b_bone");

        var reversed = new java.util.ArrayList<>(node.layers());
        java.util.Collections.reverse(reversed);
        node.setLayers(reversed);

        assertEq(helper, "still two layers", 2, node.layerCount());
        assertEq(helper, "the bones swapped", "b_bone:0", node.filterRef(0));
        assertEq(helper, "both ways", "a_bone:0", node.filterRef(1));
        assertTrue(helper, "and the poses came with them", feeder(model, layered, "blend0") == second);
        assertTrue(helper, "both ways", feeder(model, layered, "blend1") == first);
        helper.succeed();
    }

    /**
     * ⚠️ <b>Editing what a layer says does not touch the wires.</b>
     *
     * <p>Asserted on wire <i>identity</i>, which is the only way to see the difference: renaming a
     * bone must take the cheap path that writes the two options and stops. The expensive one
     * re-defines the node — and this edit arrives once per keystroke, so re-defining here is exactly
     * the bug that made every field in the old details pane accept one character and lose the
     * keyboard. A test on the resulting value would pass either way.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void editingALayerLeavesTheWiresAlone(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel layered = addNode(model, LayeredBlendPerBoneEditorNode.class);
        var node = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) layered).getNode();
        node.addLayer();
        NodeModel first = addNode(model, SequencePlayerEditorNode.class);
        wire(model, first, "pose", layered, "blend0");
        nameLayers(node, "a_bone", "b_bone");

        var wireBefore = wireInto(model, layered, "blend0");
        assertTrue(helper, "there is a wire to watch", wireBefore != null);

        var layers = new java.util.ArrayList<>(node.layers());
        layers.set(
                0,
                layers.get(0)
                        .withBones(List.of(new com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters.Entry(
                                "renamed", com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters.INCLUDE))));
        node.setLayers(layers);

        assertEq(helper, "the bone was renamed", "renamed:0", node.filterRef(0));
        assertTrue(
                helper,
                "and the very same wire is still there, not a rebuilt one",
                wireInto(model, layered, "blend0") == wireBefore);
        helper.succeed();
    }

    /** The last layer stays: a node with none compiles to an error, not to a passthrough. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theLastLayerCannotBeRemoved(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel layered = addNode(graph.graphModel, LayeredBlendPerBoneEditorNode.class);
        var node = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) layered).getNode();
        nameLayers(node, "a_bone");

        node.removeLayer(0);

        assertEq(helper, "the layer is still there", 1, node.layerCount());
        assertEq(helper, "with what it said", "a_bone:0", node.filterRef(0));
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A bone row that has not been filled in yet survives being stored.</b>
     *
     * <p>The row list is re-read from the packed option every frame, so a row the option cannot hold
     * is a row that is swept away again before anyone can type in it — which is what {@code +} on a
     * bone list used to do: nothing at all, visibly. It is stored as {@code ":0"} and read back as an
     * entry with no name.
     *
     * <p>And then the second half, which is the reason it was dropped on the way in to begin with: a
     * nameless entry must not reach anything that treats it as a bone. Both boundaries are asserted
     * here — the rig check, and the whole front-end/compile/bind path, where a blank name would come
     * back as "the rig does not have bone ''".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnfilledBoneRowSurvivesButIsNotABone(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findNodeOf(model, OutputPoseEditorNode.class);
        NodeModel base = addNode(model, SequencePlayerEditorNode.class);
        NodeModel over = addNode(model, SequencePlayerEditorNode.class);
        setOption(base, "clip", "base");
        setOption(over, "clip", "layer");
        NodeModel layered = addNode(model, LayeredBlendPerBoneEditorNode.class);
        var node = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) layered).getNode();
        wire(model, base, "pose", layered, "base");
        wire(model, over, "pose", layered, "blend0");
        wire(model, layered, "pose", output, "result");

        var layers = new java.util.ArrayList<>(node.layers());
        layers.set(
                0,
                layers.get(0)
                        .withBones(List.of(
                                new com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters.Entry(
                                        "spine", com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters.INCLUDE),
                                new com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters.Entry(
                                        "", com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters.INCLUDE))));
        node.setLayers(layers);

        var readBack = node.layers().getFirst().bones();
        assertEq(helper, "both rows came back out of the option", 2, readBack.size());
        assertEq(
                helper,
                "and the unfilled one is still blank",
                "",
                readBack.get(1).bone());

        assertEq(
                helper,
                "the rig check does not call a blank row a missing bone",
                0,
                com.lowdragmc.entitystudio.gui.editor.animgraph.RigValidation.check(skeleton3(), List.of(node))
                        .size());

        var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler.compile(
                AnimGraphFrontend.translate(new AnimationBlueprint(graph)));
        assertTrue(helper, "it compiles: " + result.report().messages(), result.success());
        Skeleton rig = riggedWith();
        var binding = com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding.bind(
                result.graph(),
                rig,
                name -> "base".equals(name)
                        ? constX("base", "spine", 1f, 1f, true)
                        : constX("layer", "spine", 9f, 1f, true));
        assertTrue(
                helper,
                "and binds without inventing a bone called '': " + binding.diagnostics(),
                binding.diagnostics().isEmpty());

        var instance = binding.newInstance();
        instance.update(0f);
        var pose = new LocalPose(rig.jointCount());
        instance.evaluate(pose);
        assertEq(helper, "and the named bone did get the layer", 9f, pose.tx(1), EPS);
        helper.succeed();
    }

    /** Gives layer i the bone named i, through the node's own writer. */
    private static void nameLayers(LayeredBlendPerBoneEditorNode node, String... bones) {
        var layers = new java.util.ArrayList<>(node.layers());
        for (int i = 0; i < bones.length && i < layers.size(); i++) {
            layers.set(
                    i,
                    layers.get(i)
                            .withBones(List.of(new com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters.Entry(
                                    bones[i], com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters.INCLUDE))));
        }
        node.setLayers(layers);
    }

    /** The wire arriving at an input port, or null. */
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel wireInto(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl model,
            NodeModel node,
            String portId) {
        var port = node.getInputsById().get(portId);
        if (port == null) {
            return null;
        }
        for (var wire : model.getWiresForPort(port)) {
            if (wire.getToPort() == port) {
                return wire;
            }
        }
        return null;
    }

    /** The node feeding an input port, or null. */
    private static Object feeder(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl model,
            NodeModel node,
            String portId) {
        var wire = wireInto(model, node, portId);
        return wire == null || wire.getFromPort() == null
                ? null
                : wire.getFromPort().getNodeModel();
    }

    /** One clip keying both the spine and the arm, so a per-bone transition has two bones to differ on. */
    private static com.lowdragmc.entitystudio.core.clip.Clip twoJoints(String name, float value) {
        return new com.lowdragmc.entitystudio.core.clip.Clip(
                name,
                1f,
                true,
                new com.lowdragmc.entitystudio.core.clip.Track[] {track("spine", value), track("arm", value)},
                com.lowdragmc.entitystudio.core.clip.Clip.NO_NOTIFIES,
                null);
    }

    private static com.lowdragmc.entitystudio.core.clip.Track track(String joint, float value) {
        return new com.lowdragmc.entitystudio.core.clip.Track(
                joint,
                com.lowdragmc.entitystudio.core.clip.TrackPath.TRANSLATION,
                com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR,
                new float[] {0f, 1f},
                new float[] {value, 0, 0, value, 0, 0});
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
        setOption(layered, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BLEND_MASK);
        setOption(layered, "masks", "upper");
        wire(model, base, "pose", layered, "base");
        wire(model, layer, "pose", layered, "blend0");
        wire(model, layered, "pose", output, "result");

        var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler.compile(
                AnimGraphFrontend.translate(new AnimationBlueprint(graph)));
        assertTrue(helper, "compiles", result.success());
        var binding = com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding.bind(
                result.graph(),
                skeleton3(), // a bare rig: no tables at all
                name -> "base".equals(name)
                        ? constX("base", "spine", 1f, 1f, true)
                        : constX("layer", "spine", 9f, 1f, true));
        assertTrue(
                helper,
                "the missing table is reported: " + binding.diagnostics(),
                binding.diagnostics().stream().anyMatch(d -> d.contains("upper")));
        var instance = binding.newInstance();
        instance.update(0f);
        var pose = new LocalPose(3);
        instance.evaluate(pose);
        assertEq(helper, "and the layer contributes nothing", 1f, pose.tx(1), EPS);
        helper.succeed();
    }
}
