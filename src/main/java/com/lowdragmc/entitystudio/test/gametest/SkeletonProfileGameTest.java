package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.retarget.IKRetargeter;
import com.lowdragmc.entitystudio.core.retarget.IKRig;
import com.lowdragmc.entitystudio.core.skeleton.*;
import com.lowdragmc.entitystudio.gui.editor.animgraph.*;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.*;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.IKRetargeterResource;
import com.lowdragmc.entitystudio.gui.editor.resource.IKRigResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem;
import com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonDocument;
import com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonEditorState;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.*;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The registration-dependent half of per-bone tables: the node's option definitions (from the annotation scan) and
 * the {@code Resource} wrapper the editor saves a skeleton through. JUnit drives the compiler and the binding with IR
 * built by hand, so either can be wrong while it stays green — and both fail the same way: the layer contributes
 * nothing, which looks like a mask an author has not filled in.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SkeletonProfileGameTest {

    private static final float EPS = 1e-3f;

    private SkeletonProfileGameTest() {}

    /** The first node of a class in a graph model — the fixed Output Pose, in practice. */
    private static NodeModel findNodeOf(CustomGraphModelImpl model, Class<?> nodeClass) {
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
     * {@code skeleton3()} with tables on it, in order: the editor opens on the first table a rig carries, so a
     * {@code Map.of} here would make the selection depend on hash order — a test that passes or fails by name.
     */
    private static Skeleton riggedWith(BlendProfile... profiles) {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        Map<String, BlendProfile> tables = new LinkedHashMap<>();
        for (BlendProfile profile : profiles) {
            tables.put(profile.name(), profile);
        }
        return new Skeleton(joints, new LocalPose(3), tables);
    }

    // ---- the asset itself

    /**
     * The Resource layer's save/load, which the editor's Save goes through. The JUnit codec test covers the tags; this
     * covers the registration-dependent wrapper, and the two things a map-shaped serialisation would silently lose:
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
     * A blueprint's Target Skeleton survives the asset round trip. The field exists because a rig imported into
     * {@code cache/} cannot be written, so per-bone tables are authored on a copy the blueprint has to name; lost on
     * save, the blend profile dropdown would go empty again one reload later.
     *
     * <p>Blank is absent rather than an empty string: the dirty poll compares serialized tags, so a blueprint that
     * never touched the field must write the bytes it did before the field existed, or every one would open dirty.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlueprintsTargetSkeletonSurvivesTheResourceRoundTrip(GameTestHelper helper) {
        var resource = AnimationBlueprintResource.INSTANCE;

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
        var resource = AnimationBlueprintResource.INSTANCE;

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
        onPrefab.setPreviewSubject(PreviewSubject.prefab("es:hfman"));
        var prefabTag = resource.serializeBlueprint(onPrefab);
        assertEq(
                helper,
                "a prefab subject leaves the source blank",
                "",
                prefabTag.getString(AnimationBlueprint.PREVIEW_SOURCE_TAG));
        AnimationBlueprint loaded = resource.deserializeBlueprint(prefabTag);
        assertEq(helper, "and comes back as the prefab", PreviewSubject.prefab("es:hfman"), loaded.previewSubject());
        assertEq(helper, "so the source view of it is empty", "", loaded.previewSource());
        helper.succeed();
    }

    // ---- the editor's own arithmetic, which decides every colour on screen

    /**
     * The editor's weights are the document's, not the viewport's. They used to be expanded against the preview
     * model's rig, so choosing a Preview Model changed which bones the skeleton seemed to have and what each was worth.
     * The state here is built with no viewport at all: if the numbers still come out, nothing in the path consults one.
     *
     * <p>The cache is asserted too, because it is keyed by hand: a stale entry paints the tree and the 3D bones in the
     * previous edit's colours, indistinguishable from an edit that did not take.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEditorExpandsTablesAgainstTheEditedRig(GameTestHelper helper) {
        Skeleton rig = riggedWith(new BlendProfile(
                "Upper", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("spine", 1f, true))));
        var document = new SkeletonDocument(rig);
        var state = new SkeletonEditorState(document, true);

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
     * Switching tables invalidates the weights, with no edit to help. Its own test because, as a third line of the one
     * above, it reached the new table by adding one, which bumps the document version: the version half of the cache
     * key did all the work, and a mutation that dropped the table from the key survived. Here both tables exist before
     * the state does and nothing is edited between the reads.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void switchingTablesInvalidatesTheWeights(GameTestHelper helper) {
        Skeleton rig = riggedWith(
                new BlendProfile(
                        "Upper", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("spine", 1f, true))),
                new BlendProfile(
                        "Lower", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("root", 1f, false))));
        var state = new SkeletonEditorState(new SkeletonDocument(rig), true);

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
     * The packed mask list, an encoding an author never sees. Several layers' names live in one {@code '\n'}-joined
     * option because the option set is fixed when the node is defined and the layer count is not. Setting layer 2
     * alone has to pad: a one-element list would land the name on layer 0, masking the wrong pose while looking
     * authored in the details pane.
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
     * A Blend Mask node, translated by the real front-end and resolved against the bound rig, poses only the bones the
     * table names. JUnit builds the IR by hand and the UI scenario stops at the name on the node; between them sits
     * {@code AnimGraphFrontend.putMaskRefs}, which unpacks that name into the per-layer IR key the compiler reads, and
     * a mistake there produces a layer that does nothing.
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
        var result = AnimGraphCompiler.compile(AnimGraphFrontend.translate(blueprint));
        assertTrue(helper, "the authored graph compiles: " + result.report().messages(), result.success());
        CompiledAnimGraph compiled = result.graph();

        // the table covers the arm, not the spine, and it lives ON the rig
        Skeleton rig = riggedWith(new BlendProfile(
                "upper", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("arm", 1f, true))));
        var binding = AnimGraphBinding.bind(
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
     * A transition's blend profile, authored the way the editor authors one. Every other transition test builds the IR
     * by hand; the editor writes an option on the rule's Result node ({@code RuleResultEditorNode}) and
     * {@code AnimGraphFrontend} copies it into the transition wire's attributes — one string key on two sides, so
     * renaming it on either would leave JUnit green and the feature dead in the editor.
     * {@link #anAuthoredBlendMaskReachesThePose} closes the same gap for masks.
     *
     * <p>Asserted on the pose halfway through a one-second crossfade: the listed bone has arrived, the unlisted one is
     * halfway. A profile that never reached the compiler would put both halfway, a plausible-looking transition.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthoredTransitionProfileReachesThePose(GameTestHelper helper) {
        AnimGraph root = new AnimGraph(true);
        NodeModel sm = addStateMachineNode(helper, root, "a", "b", (ruleImpl, result) -> {
            // fire immediately and crossfade over a second, with the table named on the transition
            NodeModel stateTime = addNode(ruleImpl, RuleContextEditorNodes.StateTime.class);
            NodeModel gt = addNode(ruleImpl, ExprEditorNodes.Gt.class);
            setInputConstant(gt, "b", -1f);
            wire(ruleImpl, stateTime, "out", gt, "a");
            wire(ruleImpl, gt, "out", result, "in");
            setOption(result, "duration", 1f);
            setOption(result, "blendProfile", "fastArm");
        });
        wire(root.graphModel, sm, "pose", findCustom(root.graphModel, OutputPoseEditorNode.class), "result");

        var result = AnimGraphCompiler.compile(AnimGraphFrontend.translate(new AnimationBlueprint(root)));
        assertTrue(helper, "the authored graph compiles: " + result.report().messages(), result.success());
        assertEq(
                helper,
                "the transition reserved a table for the name it was given",
                1,
                result.graph().profileCount());

        Skeleton rig = riggedWith(new BlendProfile(
                "fastArm", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm", 0.5f, true))));
        var binding = AnimGraphBinding.bind(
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
     * A branch filter naming a bone the rig does not have is warned about. Nothing else can say this: the compiler
     * never sees a skeleton (bone names are opaque strings resolved by {@code AnimGraphBinding} against whatever rig
     * the runtime binds, which lets one blueprint drive several characters), so {@code arm_L} on a rig whose bone is
     * {@code arm_l} compiles, binds, and produces a layer that contributes nothing, with only a line in the game log.
     *
     * <p>Not in JUnit: the node's options only exist after the annotation scan, and what is tested is that the check
     * reads the same option the author writes.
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
        var problems = RigValidation.check(skeleton3(), List.of(layered));
        assertEq(helper, "exactly the bone that is not there", 1, problems.size());
        String text = problems.getFirst().message().getString();
        assertTrue(helper, "it names the bone: " + text, text.contains("elbow"));
        assertTrue(helper, "and not the one that is fine: " + text, !text.contains("spine"));
        assertTrue(
                helper,
                "and it is attached to the node that wrote it",
                problems.getFirst().node() != null && problems.getFirst().node().equals(node.getUid()));

        // The control. With no rig there is nothing to check against, and a blueprint that names
        // none is legal — a check that fired anyway would warn about every graph ever opened.
        assertEq(
                helper,
                "no rig, no opinion",
                0,
                RigValidation.check(null, List.of(layered)).size());
        helper.succeed();
    }

    /**
     * A bone typed on a skeletal control (or an Anim Dynamics chain) that the rig lacks. A control whose bone does not
     * resolve is a pass-through by design, so the graph compiles, the character animates, and the node the author is
     * looking at does nothing. Every node that names a bone declares it ({@code AnimEditorNode.boneReferences}) and
     * the rig check reads them all through one path, so a new control cannot forget to be checked.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNodeNamingABoneThisRigLacksIsWarnedAbout(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel observeModel = addNode(graph.graphModel, ObserveBoneEditorNode.class);
        var observe = (ObserveBoneEditorNode) ((ICustomNodeModel) observeModel).getNode();

        assertEq(
                helper,
                "a blank bone is a node not set up yet, not a missing bone",
                0,
                RigValidation.check(skeleton3(), List.of(observe)).size());

        setOption(observeModel, "bone", BoneName.of("elbow"));
        var problems = RigValidation.check(skeleton3(), List.of(observe));
        assertEq(helper, "exactly the bone that is not there", 1, problems.size());
        String text = problems.getFirst().message().getString();
        assertTrue(helper, "it names the bone: " + text, text.contains("elbow"));
        assertTrue(
                helper,
                "and is attached to the node",
                observeModel.getUid().equals(problems.getFirst().node()));

        setOption(observeModel, "bone", BoneName.of("spine"));
        assertEq(
                helper,
                "a bone the rig has says nothing",
                0,
                RigValidation.check(skeleton3(), List.of(observe)).size());

        // the chain that predates the check: both ends, and a limit's bone
        NodeModel chainModel = addNode(graph.graphModel, AnimDynamicsEditorNode.class);
        var chain = (AnimDynamicsEditorNode) ((ICustomNodeModel) chainModel).getNode();
        setOption(chainModel, "rootBone", BoneName.of("spine"));
        setOption(chainModel, "tipBone", BoneName.of("tail_tip"));
        setOption(chainModel, "sphericalLimits", "hip|0,0.5,0|0.75|false");
        var chainProblems = RigValidation.check(skeleton3(), List.of(chain));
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
        NodeModel ikModel = addNode(graph.graphModel, TwoBoneIKEditorNode.class);
        var ik = (TwoBoneIKEditorNode) ((ICustomNodeModel) ikModel).getNode();
        setOption(ikModel, "ikBone", BoneName.of("ankle"));
        setOption(ikModel, "effectorTarget", BoneName.of("ghost"));
        assertEq(
                helper,
                "the IK bone, but not an effector bone in a space that does not read it",
                1,
                RigValidation.check(skeleton3(), List.of(ik)).size());
        setOption(ikModel, "effectorLocationSpace", "BoneSpace");
        assertEq(
                helper,
                "…and both once the space reads it",
                2,
                RigValidation.check(skeleton3(), List.of(ik)).size());
        NodeModel legModel = addNode(graph.graphModel, LegIKEditorNode.class);
        var legIk = (LegIKEditorNode) ((ICustomNodeModel) legModel).getNode();
        var leg = new LegIKDefinition();
        leg.ikFootBone = BoneName.of("spine");
        leg.fkFootBone = BoneName.of("heel");
        legIk.setLegs(List.of(leg));
        var legProblems = RigValidation.check(skeleton3(), List.of(legIk));
        assertEq(helper, "the leg row's missing foot, not its present goal or its blank shin", 1, legProblems.size());
        assertTrue(
                helper,
                "it names the foot: " + legProblems.getFirst().message().getString(),
                legProblems.getFirst().message().getString().contains("heel"));

        // Foot Placement: two bones on the body, and a leg row with an optional ball
        NodeModel feetModel = addNode(graph.graphModel, FootPlacementEditorNode.class);
        var feet = (FootPlacementEditorNode) ((ICustomNodeModel) feetModel).getNode();
        setOption(feetModel, "pelvisBone", BoneName.of("spine"));
        setOption(feetModel, "ikFootRootBone", BoneName.of("ghost"));
        var footLeg = new FootPlacementLegDefinition();
        footLeg.fkFootBone = BoneName.of("arm");
        footLeg.ikFootBone = BoneName.of("toe");
        feet.setLegs(List.of(footLeg));
        var feetProblems = RigValidation.check(skeleton3(), List.of(feet));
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
        NodeModel lookModel = addNode(graph.graphModel, LookAtEditorNode.class);
        var look = (LookAtEditorNode) ((ICustomNodeModel) lookModel).getNode();
        setOption(lookModel, "bone", BoneName.of("head"));
        setOption(lookModel, "lookAtTarget", BoneName.of("spine"));
        var lookProblems = RigValidation.check(skeleton3(), List.of(look));
        assertEq(helper, "the missing bone, not the present target", 1, lookProblems.size());
        assertTrue(
                helper,
                "it names the bone: " + lookProblems.getFirst().message().getString(),
                lookProblems.getFirst().message().getString().contains("head"));
        setOption(lookModel, "bone", BoneName.of("arm"));
        setOption(lookModel, "lookAtTarget", BoneName.of("eye"));
        lookProblems = RigValidation.check(skeleton3(), List.of(look));
        assertEq(helper, "the missing target, not the present bone", 1, lookProblems.size());
        assertTrue(
                helper,
                "it names the target: " + lookProblems.getFirst().message().getString(),
                lookProblems.getFirst().message().getString().contains("eye"));

        assertEq(
                helper,
                "no rig, no opinion",
                0,
                RigValidation.check(null, List.of(observe, chain, ik, legIk, feet, look))
                        .size());
        helper.succeed();
    }

    /**
     * The two mistakes that produce a plausible pose rather than a missing one, which is why they are worth a warning:
     * a mask that is not on the rig, and a table used on the wrong side (a transition profile as a mask, or a mask on a
     * transition).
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
        var problems = RigValidation.check(rig, List.of(layered));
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
     * The same, from the transition's side. A mask on a transition is ignored ({@code BlendProfileWeights.boneAlpha}
     * gives every bone the transition's own alpha), so the transition is an ordinary whole-skeleton crossfade: it
     * looks like it works, not like the wrong table.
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
        var wrongKind = RigValidation.check(withMask, List.of(result));
        assertEq(helper, "the wrong kind is reported", 1, wrongKind.size());
        assertTrue(
                helper,
                "and says which table: " + wrongKind.getFirst().message().getString(),
                wrongKind.getFirst().message().getString().contains("UpperBody"));

        // a rig with no such table at all
        var missing = RigValidation.check(skeleton3(), List.of(result));
        assertEq(helper, "a missing one is reported too", 1, missing.size());

        // and the right kind is silent, which is the assertion that stops this warning being noise
        Skeleton withTiming = riggedWith(new BlendProfile(
                "UpperBody", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, true))));
        assertEq(
                helper,
                "the right kind says nothing",
                0,
                RigValidation.check(withTiming, List.of(result)).size());
        helper.succeed();
    }

    /**
     * A table that is on the rig but names bones the rig does not have — a mask authored against one character and used
     * on another. Said on the node, where the author is looking.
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
        var problems = RigValidation.check(rig, List.of(layered));
        assertEq(helper, "the table resolves, so only its bones are reported", 1, problems.size());
        String text = problems.getFirst().message().getString();
        assertTrue(helper, "it names the missing bone: " + text, text.contains("hand_l"));
        assertTrue(helper, "and not the one this rig has: " + text, !text.contains("spine"));
        helper.succeed();
    }

    /**
     * What a node accepts from the Skeleton pane, and what it refuses — the refusals are the point. A bone dropped on a
     * node in Blend Mask mode would be written into an option the compiler does not read in that mode; a table dropped
     * on a branch filter would be read as a bone name no rig has. Both would look accepted and do nothing, the mistake
     * the pane exists to remove.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDropOffersOnlyWhatTheTargetCanRead(GameTestHelper helper) {
        var RIG = RigDrop.class;
        var bone = DraggedRigItem.bone("spine");
        var mask = DraggedRigItem.profile("Upper", BlendProfileMode.BLEND_MASK);
        var timing = DraggedRigItem.profile("Timing", BlendProfileMode.TIME_FACTOR);

        assertEq(helper, "a bone is a bone", "spine", RigDrop.boneOf(bone));
        assertTrue(helper, "a mask is not a bone", RigDrop.boneOf(mask) == null);
        assertTrue(helper, "nor is a transition profile", RigDrop.boneOf(timing) == null);

        assertEq(helper, "a mask is a mask", "Upper", RigDrop.maskOf(mask));
        assertTrue(helper, "a bone is not a mask", RigDrop.maskOf(bone) == null);
        // The quiet one. A transition profile used as a mask weighs every bone it does not name at its
        // default of 1 rather than 0, so the layer replaces the whole skeleton — a plausible pose, and wrong.
        assertTrue(helper, "and neither is a transition profile", RigDrop.maskOf(timing) == null);

        assertTrue(
                helper,
                "nothing at all offers nothing",
                RIG != null
                        && RigDrop.boneOf(null) == null
                        && RigDrop.maskOf(null) == null
                        && RigDrop.boneOf("a string") == null);
        helper.succeed();
    }

    /**
     * Nothing applies a drop to a node as a whole. {@code RigDrop} used to apply a drop, to layer 0, because the graph
     * view hit-tested the node body as one rectangle while a node has up to eight layers: a bone released over the
     * second layer's depth box was silently appended to the first.
     *
     * <p>By reflection, because the point is that the method does not exist: the drop targets are the layer header and
     * the bone rows, each knowing its layer, and a node-wide {@code applyTo} would bring the guess back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void noDropGuessesWhichLayerWasMeant(GameTestHelper helper) {
        for (var method : RigDrop.class.getDeclaredMethods()) {
            assertTrue(
                    helper,
                    "RigDrop only answers what was dragged, it does not apply it: " + method.getName(),
                    method.getName().equals("boneOf") || method.getName().equals("maskOf"));
        }
        for (var field : RigDrop.class.getDeclaredFields()) {
            assertTrue(
                    helper,
                    "and it names no default layer: " + field.getName(),
                    !field.getName().toLowerCase().contains("layer"));
        }
        helper.succeed();
    }

    // ---- the branch filter's encoding, which an author no longer types by hand

    /**
     * The packed filter string the details pane writes. Layers are {@code ';'}-separated and layer 2's segment has to
     * exist before it can be written: a one-element string with layer 2's bones lands them on layer 0, masking the
     * wrong pose while looking authored — the same trap as {@link #maskNamesAreKeptPerLayer}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void branchFilterBonesAreKeptPerLayer(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel node = addNode(graph.graphModel, LayeredBlendPerBoneEditorNode.class);
        var layered = (LayeredBlendPerBoneEditorNode) ((ICustomNodeModel) node).getNode();

        // Through the node's own writer, not a packing helper only the test calls: one such helper
        // proved the encoding round-trips and nothing about the node that stores it.
        assertEq(helper, "a fresh node has one layer", 1, layered.layerCount());
        layered.addLayer();
        layered.addLayer();
        assertEq(helper, "and three after two adds", 3, layered.layerCount());

        var layers = new ArrayList<>(layered.layers());
        layers.set(2, layers.get(2).withBones(List.of(new BranchFilters.Entry("arm_r", BranchFilters.INCLUDE))));
        layered.setLayers(layers);

        assertEq(helper, "layer 2 got the bone", "arm_r:0", layered.filterRef(2));
        assertEq(helper, "layer 0 stayed empty", "", layered.filterRef(0));
        assertEq(helper, "and writing one layer did not change how many there are", 3, layered.layerCount());
        helper.succeed();
    }

    /**
     * A clip whose bones this rig does not have is warned about. {@code ClipBinding} skips track joints it cannot
     * resolve and {@code AnimGraphBinding} records a diagnostic per missing joint that nothing in the editor reads, so
     * a clip authored on one rig and played on another binds, animates nothing, and leaves the character in its bind
     * pose with no message. The library makes this the normal case: four humanoid rigs, no bone name shared between
     * any two.
     *
     * <p>Driven through {@code RigValidation}, which the editor's diagnostics bar calls, not through the binding.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClipAuthoredOnAnotherRigIsWarnedAbout(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel player = addNode(graph.graphModel, SequencePlayerEditorNode.class);
        var node = (SequencePlayerEditorNode) ((ICustomNodeModel) player).getNode();

        // skeleton3 is root -> spine -> arm. This clip keys a bone it has never heard of.
        var foreign = constX("foreign", "mixamorig_LeftArm", 1f, 1f, true);
        var problems = RigValidation.check(skeleton3(), List.of(node), ref -> "foreign".equals(ref) ? foreign : null);
        assertEq(helper, "nothing yet — the node names no clip", 0, problems.size());

        setOption(player, "clip", "foreign");
        problems = RigValidation.check(skeleton3(), List.of(node), ref -> "foreign".equals(ref) ? foreign : null);
        assertEq(helper, "one warning for the clip, not one per joint", 1, problems.size());
        String text = problems.getFirst().message().getString();
        assertTrue(helper, "it names the bone that is missing: " + text, text.contains("mixamorig_LeftArm"));
        assertTrue(helper, "and says the clip animates nothing at all: " + text, text.contains("NOTHING"));

        // The control. A clip that DOES resolve must produce nothing, or this warns about every
        // graph ever opened and is worth less than no check.
        var native_ = constX("native", "spine", 1f, 1f, true);
        assertEq(
                helper,
                "a clip whose bones are on the rig is not reported",
                0,
                RigValidation.check(skeleton3(), List.of(node), ref -> "foreign".equals(ref) ? native_ : null)
                        .size());
        helper.succeed();
    }

    // ---- the layers are a list, and the pins follow it

    /**
     * Removing a layer slides the ones below it up, poses and all — the reason the layer count stopped being a number
     * an author types. Unreal does it in {@code AnimGraphNode_BlendListBase::RemovePinsFromOldPins}: drop the removed
     * index's old pins and rename every later one to {@code index - 1} before reconstruction matches them by name.
     * Without it layer 2's bones move up to row 1 while its pose stays on pin 2 and is deleted with it, silently
     * unwiring a layer the author did not touch.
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

        var reversed = new ArrayList<>(node.layers());
        Collections.reverse(reversed);
        node.setLayers(reversed);

        assertEq(helper, "still two layers", 2, node.layerCount());
        assertEq(helper, "the bones swapped", "b_bone:0", node.filterRef(0));
        assertEq(helper, "both ways", "a_bone:0", node.filterRef(1));
        assertTrue(helper, "and the poses came with them", feeder(model, layered, "blend0") == second);
        assertTrue(helper, "both ways", feeder(model, layered, "blend1") == first);
        helper.succeed();
    }

    /**
     * Editing what a layer says does not touch the wires. Asserted on wire identity, the only way to see the
     * difference (a test on the value would pass either way): renaming a bone must take the cheap path that writes the
     * two options and stops. Re-defining the node on an edit that arrives per keystroke is the bug that made every
     * field in the old details pane accept one character and lose the keyboard.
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

        var layers = new ArrayList<>(node.layers());
        layers.set(0, layers.get(0).withBones(List.of(new BranchFilters.Entry("renamed", BranchFilters.INCLUDE))));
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
     * A bone row not filled in yet survives being stored. The row list is re-read from the packed option every frame,
     * so a row the option cannot hold is swept away before anyone can type in it ({@code +} on a bone list used to do
     * visibly nothing). It is stored as {@code ":0"} and read back as an entry with no name.
     *
     * <p>And a nameless entry must not reach anything that treats it as a bone, which is why it used to be dropped:
     * both the rig check and the front-end/compile/bind path are asserted, where a blank name would come back as "the
     * rig does not have bone ''".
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

        var layers = new ArrayList<>(node.layers());
        layers.set(
                0,
                layers.get(0)
                        .withBones(List.of(
                                new BranchFilters.Entry("spine", BranchFilters.INCLUDE),
                                new BranchFilters.Entry("", BranchFilters.INCLUDE))));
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
                RigValidation.check(skeleton3(), List.of(node)).size());

        var result = AnimGraphCompiler.compile(AnimGraphFrontend.translate(new AnimationBlueprint(graph)));
        assertTrue(helper, "it compiles: " + result.report().messages(), result.success());
        Skeleton rig = riggedWith();
        var binding = AnimGraphBinding.bind(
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
        var layers = new ArrayList<>(node.layers());
        for (int i = 0; i < bones.length && i < layers.size(); i++) {
            layers.set(i, layers.get(i).withBones(List.of(new BranchFilters.Entry(bones[i], BranchFilters.INCLUDE))));
        }
        node.setLayers(layers);
    }

    /** The wire arriving at an input port, or null. */
    private static WireModel wireInto(CustomGraphModelImpl model, NodeModel node, String portId) {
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
    private static Object feeder(CustomGraphModelImpl model, NodeModel node, String portId) {
        var wire = wireInto(model, node, portId);
        return wire == null || wire.getFromPort() == null
                ? null
                : wire.getFromPort().getNodeModel();
    }

    /** One clip keying both the spine and the arm, so a per-bone transition has two bones to differ on. */
    private static Clip twoJoints(String name, float value) {
        return new Clip(
                name, 1f, true, new Track[] {track("spine", value), track("arm", value)}, Clip.NO_NOTIFIES, null);
    }

    private static Track track(String joint, float value) {
        return new Track(joint, TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            value, 0, 0, value, 0, 0
        });
    }

    /**
     * A Blend Mask graph on a rig that has no such table. Tables live on the skeleton because a blueprint follows the
     * rig, so this has to be a reported degradation, not a crash, and the layer contributes nothing rather than
     * everything.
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

        var result = AnimGraphCompiler.compile(AnimGraphFrontend.translate(new AnimationBlueprint(graph)));
        assertTrue(helper, "compiles", result.success());
        var binding = AnimGraphBinding.bind(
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

    /** Tier 1 retargeting settings (compatibleWith + per-bone TranslationRetarget) survive SkeletonResource round-trip. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSkeletonsRetargetingSurvivesResourceRoundTrip(GameTestHelper helper) {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        TranslationRetarget[] modes = {
            TranslationRetarget.ANIMATION, TranslationRetarget.ANIMATION_SCALED, TranslationRetarget.SKELETON
        };
        Skeleton rig = new Skeleton(joints, new LocalPose(3), Map.of(), List.of("es:source_rig"), modes);

        var resource = SkeletonResource.INSTANCE;
        var registries = Platform.getFrozenRegistry();
        Skeleton loaded = resource.deserializeResource(resource.serializeResource(rig, registries), registries);

        assertEq(helper, "compatible list survived", List.of("es:source_rig"), loaded.compatibleWith());
        assertEq(helper, "root mode", TranslationRetarget.ANIMATION, loaded.translationRetarget(0));
        assertEq(helper, "spine mode", TranslationRetarget.ANIMATION_SCALED, loaded.translationRetarget(1));
        assertEq(helper, "arm mode", TranslationRetarget.SKELETON, loaded.translationRetarget(2));
        helper.succeed();
    }

    /** SkeletonDocument edits to compatibleWith and subtree TranslationRetarget participate in snapshot/restore undo. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void skeletonDocumentRetargetEditsUndoAndRestore(GameTestHelper helper) {
        SkeletonDocument doc = new SkeletonDocument(skeleton3());
        var before = doc.snapshot();

        assertTrue(helper, "adds compatible skeleton", doc.addCompatibleSkeleton("es:base_humanoid"));
        doc.setTranslationRetarget("spine", TranslationRetarget.SKELETON, true);
        assertEq(helper, "spine set", TranslationRetarget.SKELETON, doc.translationRetarget("spine"));
        assertEq(helper, "child arm set by subtree", TranslationRetarget.SKELETON, doc.translationRetarget("arm"));
        assertEq(helper, "root untouched", TranslationRetarget.ANIMATION, doc.translationRetarget("root"));

        doc.restore(before);
        assertTrue(helper, "compatible cleared on restore", doc.compatibleWith().isEmpty());
        assertEq(helper, "spine restored", TranslationRetarget.ANIMATION, doc.translationRetarget("spine"));
        assertEq(helper, "arm restored", TranslationRetarget.ANIMATION, doc.translationRetarget("arm"));
        helper.succeed();
    }

    /** Tier 2 IKRig and IKRetargeter survive their Resource NBT round-trips intact. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ikRigAndRetargeterSurviveResourceRoundTrip(GameTestHelper helper) {
        var registries = Platform.getFrozenRegistry();
        IKRig rig = new IKRig(
                "es:monster_skel",
                "Pelvis",
                List.of(
                        new IKRig.Chain("Spine", "Spine1", "Spine3"),
                        new IKRig.Chain("LeftArm", "UpperArm_L", "Hand_L", "hand_l_goal")));
        IKRig loadedRig = IKRigResource.INSTANCE.deserializeResource(
                IKRigResource.INSTANCE.serializeResource(rig, registries), registries);
        assertEq(helper, "rig skeletonRef", "es:monster_skel", loadedRig.skeletonRef());
        assertEq(helper, "rig root", "Pelvis", loadedRig.retargetRoot());
        assertEq(helper, "rig chain count", 2, loadedRig.chains().size());
        assertEq(helper, "rig ikGoal", "hand_l_goal", loadedRig.chain("LeftArm").ikGoal());

        org.joml.Quaternionf offset = new org.joml.Quaternionf().rotationZ((float) Math.toRadians(30));
        IKRetargeter retargeter = new IKRetargeter(
                "es:src_ik",
                "es:tgt_ik",
                List.of(new IKRetargeter.ChainMapping("LeftArm", "LeftArm", true, true, 0.75f)),
                Map.of("UpperArm_L", offset),
                1.25f,
                1.5f);
        IKRetargeter loadedRet = IKRetargeterResource.INSTANCE.deserializeResource(
                IKRetargeterResource.INSTANCE.serializeResource(retargeter, registries), registries);
        assertEq(helper, "source rig", "es:src_ik", loadedRet.sourceIkRigRef());
        assertEq(helper, "target rig", "es:tgt_ik", loadedRet.targetIkRigRef());
        assertEq(helper, "root scale", 1.25f, loadedRet.rootHeightScaleOverride(), EPS);
        assertEq(helper, "stride scale", 1.5f, loadedRet.strideScale(), EPS);
        assertEq(helper, "mapping count", 1, loadedRet.chainMappings().size());
        assertTrue(
                helper,
                "mapping IK enabled",
                loadedRet.chainMappings().getFirst().enableIk());
        assertEq(
                helper,
                "mapping blend",
                0.75f,
                loadedRet.chainMappings().getFirst().blendToSource(),
                EPS);
        assertTrue(
                helper,
                "pose offset survived",
                Math.abs(loadedRet.targetRetargetPoseOffsets().get("UpperArm_L").dot(offset)) > 0.999f);
        helper.succeed();
    }
}
