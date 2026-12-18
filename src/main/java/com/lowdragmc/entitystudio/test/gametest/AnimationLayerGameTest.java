package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.LayerBlend;
import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayerBlend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimLayerGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayerInputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * GameTests for Animation Layers on the editor side — the half JUnit cannot reach, because every node class enters its
 * registry through the ModList annotation scan: a layer authored as a document survives the asset round trip with its
 * signature, body and wires intact, and the call site's pose pins are derived from the signature rather than stored
 * beside it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AnimationLayerGameTest {

    private static final float EPS = 1e-3f;

    private AnimationLayerGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void layerNodesAreRegisteredWhereTheyBelong(GameTestHelper helper) {
        assertTrue(
                helper,
                "animgraph registry has Linked Anim Layer",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(LinkedAnimLayerEditorNode.class));
        assertTrue(
                helper,
                "layer registry has Input Pose",
                AnimLayerGraph.NODE_REGISTRY.getNodeClasses().contains(LayerInputPoseEditorNode.class));
        // "you cannot pick it" is the rule; the compile error is only the backstop
        assertTrue(
                helper,
                "Input Pose is not offered in a plain Anim Graph",
                !AnimGraph.NODE_REGISTRY.getNodeClasses().contains(LayerInputPoseEditorNode.class));

        AnimLayerGraph layerGraph = new AnimLayerGraph();
        assertTrue(
                helper,
                "a layer graph still offers every pose node",
                layerGraph.getSupportNodes().contains(SequencePlayerEditorNode.class));
        assertTrue(
                helper,
                "a layer graph offers Input Pose",
                layerGraph.getSupportNodes().contains(LayerInputPoseEditorNode.class));
        assertTrue(
                helper,
                "Output Pose stays out of the Add Node library",
                !layerGraph.getLibrarySupportNodes().contains(OutputPoseEditorNode.class));
        helper.succeed();
    }

    /**
     * A fresh layer is already the shape the feature is named after: an Input Pose feeding an
     * Output Pose. It has to be, or "add a layer" leaves the author with an empty canvas and no
     * hint that a pose was ever handed to them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNewLayerStartsWithAnInputPose(GameTestHelper helper) {
        AnimationBlueprint blueprint = blueprint(new AnimGraph());
        AbpLayer layer = blueprint.addLayer();
        assertEq(helper, "one input pose by default", 1, layer.inputCount());
        assertTrue(helper, "Input Pose node created", findNode(layer, LayerInputPoseEditorNode.class) != null);
        assertTrue(helper, "Output Pose node created", findNode(layer, OutputPoseEditorNode.class) != null);
        helper.succeed();
    }

    /** The editor's Add Layer wires the Input Pose into the Output Pose, once, so a new layer is not a T pose. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLayerAddedInTheEditorPassesItsInputThrough(GameTestHelper helper) {
        AnimationBlueprint blueprint = blueprint(new AnimGraph());
        AbpLayer layer = blueprint.addLayer();
        NodeModel input = findNode(layer, LayerInputPoseEditorNode.class);
        NodeModel output = findNode(layer, OutputPoseEditorNode.class);
        assertTrue(helper, "both nodes there", input != null && output != null);
        assertTrue(helper, "a layer made in code is left unwired", resultWires(output) == 0);
        layer.graph().passInputThrough();
        layer.graph().passInputThrough();
        assertEq(helper, "one wire into Output Pose", 1, resultWires(output));
        assertTrue(
                helper,
                "from the Input Pose",
                output.getInputsByDisplayOrder().stream()
                        .filter(port -> port.getPortId().equals("result"))
                        .flatMap(port -> port.getConnectedPorts().stream())
                        .anyMatch(port -> port.getNodeModel() == input));
        helper.succeed();
    }

    private static int resultWires(NodeModel output) {
        return output.getInputsByDisplayOrder().stream()
                .filter(port -> port.getPortId().equals("result"))
                .mapToInt(port -> port.getConnectedWires().size())
                .sum();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void layerSurvivesTheAssetRoundTrip(GameTestHelper helper) {
        AnimationBlueprint original = buildLayeredBlueprint();
        CompoundTag stored = AnimationBlueprintResource.INSTANCE.serializeBlueprint(original);
        assertTrue(helper, "layers segment present", stored.get(AnimationBlueprint.LAYERS_TAG) instanceof ListTag);

        AnimationBlueprint loaded = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(stored);
        assertEq(helper, "layer count", 1, loaded.layers().size());
        AbpLayer layer = loaded.layer("UpperBody");
        assertTrue(helper, "UpperBody survived", layer != null);
        assertEq(helper, "signature survived", List.of("Base"), layer.inputs());
        assertTrue(helper, "layer body survived", findNode(layer, SequencePlayerEditorNode.class) != null);
        assertTrue(helper, "Input Pose survived", findNode(layer, LayerInputPoseEditorNode.class) != null);

        // and it still means the same thing: the call site plays the layer's clip
        CompiledAnimGraph compiled = compile(helper, loaded, "layer round-trip");
        assertEq(helper, "layer is a linkable root", Set.of("UpperBody"), compiled.layerNames());
        AnimGraphInstance instance = instantiate(compiled, constX("aim", "spine", 4f, 1f, true));
        assertEq(helper, "the layer's pose comes out", 4f, spineX(instance, 0f), EPS);
        helper.succeed();
    }

    /**
     * A layer's fades (design doc 92 §3.4) survive the asset round trip and reach the compiled graph, where the profile
     * is resolved to a slot; a layer without fades is written exactly as before they existed, with no {@code blend}
     * entry, and one saved before them reads back as none.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void layerFadesSurviveTheAssetRoundTripAndReachTheGraph(GameTestHelper helper) {
        AnimationBlueprint plain = buildLayeredBlueprint();
        assertTrue(
                helper,
                "a new layer has no fades",
                plain.layer("UpperBody").blend().isNone());
        CompoundTag plainTag = AnimationBlueprintResource.INSTANCE.serializeBlueprint(plain);
        ListTag plainLayers = plainTag.getList(AnimationBlueprint.LAYERS_TAG, Tag.TAG_COMPOUND);
        assertTrue(helper, "and none are written", !plainLayers.getCompound(0).contains("blend"));
        CompiledAnimGraph plainGraph = compile(helper, plain, "no fades");
        assertTrue(helper, "nor compiled", plainGraph.layerBlend("UpperBody").equals(LayerBlend.NONE));

        AnimationBlueprint faded = buildLayeredBlueprint();
        IRLayerBlend blend = new IRLayerBlend(0.2f, "", 0.35f, "");
        assertTrue(helper, "the fades are taken", faded.setLayerBlend(faded.layer("UpperBody"), blend));
        CompoundTag stored = AnimationBlueprintResource.INSTANCE.serializeBlueprint(faded);
        AnimationBlueprint loaded = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(stored);
        assertEq(helper, "the fades survive", blend, loaded.layer("UpperBody").blend());
        CompiledAnimGraph compiled = compile(helper, loaded, "fades");
        LayerBlend compiledBlend = compiled.layerBlend("UpperBody");
        assertEq(helper, "blend in time compiled", 0.2f, compiledBlend.blendInTime(), EPS);
        assertEq(helper, "blend out time compiled", 0.35f, compiledBlend.blendOutTime(), EPS);
        assertEq(helper, "no profile: no slot", -1, compiledBlend.blendInProfile());

        stored.getList(AnimationBlueprint.LAYERS_TAG, Tag.TAG_COMPOUND)
                .getCompound(0)
                .remove("blend");
        AnimationBlueprint older = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(stored);
        assertTrue(
                helper,
                "a blueprint saved before the fades reads as none",
                older.layer("UpperBody").blend().isNone());
        helper.succeed();
    }

    /**
     * Renaming a layer has to rewrite its call sites, for the same reason renaming a variable
     * does: a call site whose layer no longer resolves loses its signature, and with it the pose
     * pins its wires were attached to.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void renamingALayerRewritesItsCallSites(GameTestHelper helper) {
        AnimationBlueprint blueprint = buildLayeredBlueprint();
        AbpLayer layer = blueprint.layer("UpperBody");
        assertTrue(helper, "rename accepted", blueprint.renameLayer(layer, "Weapon"));

        NodeModel call = findNode(blueprint.mainGraph(), LinkedAnimLayerEditorNode.class);
        assertTrue(helper, "call site survived", call != null);
        assertEq(
                helper,
                "call site follows the rename",
                "Weapon",
                ((LinkedAnimLayerEditorNode) ((ICustomNodeModel) call).getNode()).layerName());
        CompiledAnimGraph compiled = compile(helper, blueprint, "after rename");
        assertEq(helper, "renamed layer is the root", Set.of("Weapon"), compiled.layerNames());

        assertTrue(helper, "'Main' is refused as a layer name", !blueprint.canRenameLayer(layer, "Main"));
        helper.succeed();
    }

    /**
     * The call site's pose pins come from the signature, not from an arity option beside it —
     * which is what makes it impossible for the two to disagree.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void callSitePinsFollowTheSignature(GameTestHelper helper) {
        AnimationBlueprint blueprint = buildLayeredBlueprint();
        NodeModel call = findNode(blueprint.mainGraph(), LinkedAnimLayerEditorNode.class);
        assertEq(helper, "one pose pin", 1, posePins(call));

        blueprint.setLayerInputs(blueprint.layer("UpperBody"), List.of("Base", "Additive"));
        assertEq(helper, "two pose pins after the signature grew", 2, posePins(call));

        blueprint.setLayerInputs(blueprint.layer("UpperBody"), List.of("Base"));
        assertEq(helper, "back to one", 1, posePins(call));
        helper.succeed();
    }

    /**
     * Each call site's wire stays on its own input when the signature changes. The pins are by position, and deleting
     * the first of two inputs used to leave its wire on the first pin — now the second input — and drop the second's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void callSiteWiresFollowTheirInputWhenOneIsDeletedMovedOrRenamed(GameTestHelper helper) {
        AnimationBlueprint blueprint = buildLayeredBlueprint();
        AbpLayer layer = blueprint.layer("UpperBody");
        blueprint.setLayerInputs(layer, List.of("Base", "Extra"));
        var main = blueprint.mainGraph().graphModel;
        NodeModel call = findNode(blueprint.mainGraph(), LinkedAnimLayerEditorNode.class);
        NodeModel base = addNode(main, SequencePlayerEditorNode.class, new Vector2f(-300, 0));
        NodeModel extra = addNode(main, SequencePlayerEditorNode.class, new Vector2f(-300, 200));
        wire(main, base, "pose", call, "in0");
        wire(main, extra, "pose", call, "in1");
        NodeModel readsExtra =
                addNode(layer.graph().graphModel, LayerInputPoseEditorNode.class, new Vector2f(-240, 200));
        setOption(readsExtra, LayerInputPoseEditorNode.OPTION_INPUT, "Extra");
        assertTrue(helper, "wired as set up", sourceOf(call, "in0") == base && sourceOf(call, "in1") == extra);

        blueprint.setLayerInputs(layer, List.of("Extra"));
        assertEq(helper, "one pose pin", 1, posePins(call));
        assertTrue(helper, "Base deleted: Extra's wire moved to the pin Extra now is", sourceOf(call, "in0") == extra);
        assertEq(helper, "and its reader still reads Extra", "Extra", inputOf(readsExtra));

        blueprint.setLayerInputs(layer, List.of("Base", "Extra"));
        assertTrue(helper, "a new input in front: nothing on it", sourceOf(call, "in0") == null);
        assertTrue(helper, "and Extra's wire moved along", sourceOf(call, "in1") == extra);

        blueprint.setLayerInputs(layer, List.of("Base", "Hand"));
        assertTrue(helper, "Extra renamed Hand: the wire stays on it", sourceOf(call, "in1") == extra);
        assertEq(helper, "and its reader follows the rename", "Hand", inputOf(readsExtra));
        helper.succeed();
    }

    /**
     * A state of a state machine inside a layer offers Input Pose, as the layer's own body does — a state's body is a
     * plain Anim Graph, which is all the library used to look at — and one placed there compiles, plays the caller's
     * pose and survives the asset round trip. A state in the Main graph still does not offer it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anInputPoseCanBePlacedInAStateInsideALayer(GameTestHelper helper) {
        AnimationBlueprint blueprint = buildLayeredBlueprint();
        AbpLayer layer = blueprint.layer("UpperBody");
        var body = layer.graph().graphModel;
        NodeModel machine = addStateMachineNode(helper, layer.graph(), "aim", "aim", (rule, result) -> {});
        rewire(body, machine, "pose", findNode(layer, OutputPoseEditorNode.class), "result");
        var state = firstState(machine);
        AnimGraph stateBody = (AnimGraph) ((CustomGraphModelImpl) state.getSubgraphModel()).getGraph();
        assertTrue(
                helper,
                "a state inside a layer offers Input Pose",
                stateBody.getLibrarySupportNodes().contains(LayerInputPoseEditorNode.class));
        AnimationBlueprint other = buildLayeredBlueprint();
        NodeModel mainMachine = addStateMachineNode(helper, other.mainGraph(), "aim", "aim", (rule, result) -> {});
        AnimGraph mainState =
                (AnimGraph) ((CustomGraphModelImpl) firstState(mainMachine).getSubgraphModel()).getGraph();
        assertTrue(
                helper,
                "a state in the Main graph does not",
                !mainState.getLibrarySupportNodes().contains(LayerInputPoseEditorNode.class));

        NodeModel input = addNode(stateBody.graphModel, LayerInputPoseEditorNode.class, new Vector2f(-200, 0));
        setOption(input, LayerInputPoseEditorNode.OPTION_INPUT, "Base");
        rewire(stateBody.graphModel, input, "pose", findNode(stateBody, OutputPoseEditorNode.class), "result");
        var main = blueprint.mainGraph().graphModel;
        NodeModel caller = addNode(main, SequencePlayerEditorNode.class, new Vector2f(-300, 0));
        setOption(caller, "clip", "walk");
        wire(main, caller, "pose", findNode(blueprint.mainGraph(), LinkedAnimLayerEditorNode.class), "in0");

        CompoundTag stored = AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
        AnimationBlueprint loaded = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(stored);
        CompiledAnimGraph compiled = compile(helper, loaded, "Input Pose in a state, after the round trip");
        AnimGraphInstance instance =
                instantiate(compiled, constX("aim", "spine", 4f, 1f, true), constX("walk", "spine", 2f, 1f, true));
        assertEq(helper, "the state plays the caller's pose", 2f, spineX(instance, 0.1f), EPS);
        helper.succeed();
    }

    /** {@code to.toPort} fed by {@code from.fromPort} instead of whatever fed it. */
    private static void rewire(
            CustomGraphModelImpl model, NodeModel from, String fromPort, NodeModel to, String toPort) {
        PortModel port = to.getInputsById().get(toPort);
        model.deleteWires(new ArrayList<>(model.getWiresForPort(port)));
        wire(model, from, fromPort, to, toPort);
    }

    private static SubgraphNodeModel firstState(NodeModel machine) {
        for (var node : ((SubgraphNodeModel) machine).getSubgraphModel().getNodeModels()) {
            if (node instanceof StateNodeModel state
                    && "A".equals(state.getTitle().getString())) {
                return state;
            }
        }
        throw new IllegalStateException("no state A");
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void deletingALayerIsACompileErrorAtItsCallSites(GameTestHelper helper) {
        AnimationBlueprint blueprint = buildLayeredBlueprint();
        blueprint.removeLayer(blueprint.layer("UpperBody"));
        var result = AnimGraphCompiler.compile(AnimGraphFrontend.translate(blueprint));
        assertTrue(
                helper,
                "a dangling call site is reported, not silently ignored",
                !result.success() && String.valueOf(result.report().errors()).contains("unknown animation layer"));
        helper.succeed();
    }

    // ---- fixture

    /**
     * Main: {@code Linked Anim Layer("UpperBody") → Output}. Layer body: {@code aim → Output},
     * with the Input Pose left unwired (a full-body override, the simplest thing to assert on).
     */
    private static AnimationBlueprint buildLayeredBlueprint() {
        AnimationBlueprint blueprint = blueprint(new AnimGraph());
        AbpLayer layer = blueprint.addLayer();
        blueprint.renameLayer(layer, "UpperBody");
        blueprint.setLayerInputs(layer, List.of("Base"));

        var body = layer.graph().graphModel;
        NodeModel player = addNode(body, SequencePlayerEditorNode.class, new Vector2f(0, 0));
        setOption(player, "clip", "aim");
        wire(body, player, "pose", findNode(layer, OutputPoseEditorNode.class), "result");

        var main = blueprint.mainGraph().graphModel;
        NodeModel call = addNode(main, LinkedAnimLayerEditorNode.class, new Vector2f(0, 0));
        setOption(call, LinkedAnimLayerEditorNode.OPTION_LAYER, "UpperBody");
        wire(main, call, "pose", findNode(blueprint.mainGraph(), OutputPoseEditorNode.class), "result");
        return blueprint;
    }

    private static int posePins(NodeModel node) {
        int count = 0;
        for (var port : node.getInputsByDisplayOrder()) {
            if (port.getPortId().startsWith("in")) {
                count++;
            }
        }
        return count;
    }

    /** The node wired into {@code portId}, or null. */
    @Nullable
    private static Object sourceOf(NodeModel node, String portId) {
        PortModel port = node.getInputsById().get(portId);
        if (port == null) {
            return null;
        }
        for (WireModel wire : node.getGraphModel().getWiresForPort(port)) {
            if (wire.getToPort() == port) {
                return wire.getFromPort().getNodeModel();
            }
        }
        return null;
    }

    private static String inputOf(NodeModel inputPose) {
        return ((LayerInputPoseEditorNode) ((ICustomNodeModel) inputPose).getNode()).inputName();
    }

    private static NodeModel findNode(AbpLayer layer, Class<?> nodeClass) {
        return findNode(layer.graph(), nodeClass);
    }

    private static NodeModel findNode(Graph graph, Class<?> nodeClass) {
        for (var model : graph.graphModel.getNodeModels()) {
            if (model instanceof NodeModel nodeModel
                    && model instanceof ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())) {
                return nodeModel;
            }
        }
        return null;
    }
}
