package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfile;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfileMode;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendProfileResource;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * The blend profile's registration-dependent half — what JUnit cannot reach.
 *
 * <p>The JUnit suite drives the compiler and the binding directly, with a resolver written by the
 * test. What it therefore never exercises is the part that only exists once the mod is loaded: the
 * node's option definitions (which come out of the annotation scan), the {@code Resource} wrapper
 * the editor saves through, and the {@code PrefabAssets} chain a live component resolves a reference
 * along. Each of those can be wrong on its own while every JUnit test stays green — and the symptom
 * of all three is the same: the layer contributes nothing, which looks exactly like a mask an author
 * simply has not filled in.
 */
@GameTestHolder(EntityStudio.MODID)
public final class BlendProfileGameTest {

    private static final float EPS = 1e-3f;

    private BlendProfileGameTest() {
    }

    /** The first node of a class in a graph model — the fixed Output Pose, in practice. */
    private static NodeModel findNodeOf(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl model,
            Class<?> nodeClass) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())) {
                return nodeModel;
            }
        }
        return null;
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
    public static void blendProfileSurvivesResourceRoundTrip(GameTestHelper helper) {
        BlendProfile original = new BlendProfile("Upper Body", BlendProfileMode.WEIGHT_FACTOR,
                List.of(new BlendProfile.Entry("spine", 2f, true),
                        new BlendProfile.Entry("arm", 0.25f, false),
                        new BlendProfile.Entry("spine", 0.5f, false)),
                "models/fox.es_source");

        var resource = BlendProfileResource.INSTANCE;
        var registries = Platform.getFrozenRegistry();
        BlendProfile loaded = resource.deserializeResource(
                resource.serializeResource(original, registries), registries);

        assertEq(helper, "name survived", "Upper Body", loaded.name());
        assertEq(helper, "mode survived", BlendProfileMode.WEIGHT_FACTOR, loaded.mode());
        assertEq(helper, "preview source survived", "models/fox.es_source", loaded.previewSource());
        assertEq(helper, "every entry survived, duplicates included", 3, loaded.entries().size());
        assertEq(helper, "in order", "spine", loaded.entries().get(2).bone());
        assertEq(helper, "with its own value", 0.5f, loaded.entries().get(2).scale(), EPS);
        assertTrue(helper, "and its own subtree flag", !loaded.entries().get(2).includeChildren());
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
        var layered = (LayeredBlendPerBoneEditorNode)
                ((com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel) node).getNode();
        assertTrue(helper, "a fresh node is in branch filter mode", !layered.usesBlendMasks());
        setOption(node, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BLEND_MASK);
        assertTrue(helper, "and switching the mode sticks", layered.usesBlendMasks());
        helper.succeed();
    }

    /**
     * ⚠️ The packed mask list, which is the one piece of encoding an author never sees.
     *
     * <p>References for several layers live in one {@code '\n'}-joined option because the option set
     * is fixed when the node is defined and the layer count is not. Setting layer 2 alone has to pad
     * — writing a one-element list would land the reference on layer 0, and the mask would apply to
     * the wrong pose while looking perfectly authored in the details pane.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void maskReferencesAreKeptPerLayer(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel node = addNode(graph.graphModel, LayeredBlendPerBoneEditorNode.class);
        setOption(node, "layers", 3);
        setOption(node, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BLEND_MASK);
        var layered = (LayeredBlendPerBoneEditorNode)
                ((com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel) node).getNode();

        setOption(node, "masks", LayeredBlendPerBoneEditorNode.withMaskAt("", 2, "third", 3));
        assertEq(helper, "layer 2 got the reference", "third", layered.maskRef(2));
        assertEq(helper, "layer 0 stayed empty", "", layered.maskRef(0));
        assertEq(helper, "layer 1 stayed empty", "", layered.maskRef(1));

        setOption(node, "masks",
                LayeredBlendPerBoneEditorNode.withMaskAt(layered.readStringOption("masks", ""),
                        0, "first", 3));
        assertEq(helper, "setting layer 0 left layer 2 alone", "third", layered.maskRef(2));
        assertEq(helper, "and layer 0 took its own", "first", layered.maskRef(0));
        helper.succeed();
    }

    // ---- the full path: authored graph -> IR -> compile -> bind -> pose

    /**
     * A Blend Mask node, translated by the real front-end and resolved by the real bind path, poses
     * only the bones the profile names.
     *
     * <p>This is the join the other suites each cover half of: JUnit builds the IR by hand, the UI
     * scenario stops at the reference on the node. Between them sits
     * {@code AnimGraphFrontend.putMaskRefs}, which unpacks that reference into the per-layer IR key
     * the compiler reads — and a mistake there produces a layer that does nothing at all.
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

        Skeleton skeleton = skeleton3();   // root -> spine -> arm
        BlendProfile mask = new BlendProfile("upper", BlendProfileMode.BLEND_MASK,
                List.of(new BlendProfile.Entry("arm", 1f, true)), "");
        var binding = com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding.bind(
                compiled, skeleton,
                name -> "base".equals(name) ? constX("base", "spine", 1f, 1f, true)
                        : constX("layer", "spine", 9f, 1f, true),
                name -> null,
                name -> "upper".equals(name) ? mask : null);
        assertTrue(helper, "and binds cleanly: " + binding.diagnostics(),
                binding.diagnostics().isEmpty());

        var instance = binding.newInstance();
        instance.update(0f);
        var pose = new com.lowdragmc.entitystudio.core.skeleton.LocalPose(skeleton.jointCount());
        instance.evaluate(pose);
        // the mask covers the arm, not the spine — so the layer's 9 must not reach the spine
        assertEq(helper, "the masked-out bone kept the base pose", 1f, pose.tx(1), EPS);
        helper.succeed();
    }

}
