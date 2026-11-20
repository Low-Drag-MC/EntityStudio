package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ControlRigNode;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ControlRigEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.controlrig.BuiltInControlRigs;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.PinnableValue;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * A Control Rig from the places an author and a mod meet it: the anim graph node drawn in the editor, and a rig
 * registered in Java named by that node on a real entity.
 *
 * <p>What the node does with a rig once it has one is {@code ControlRigNodeTest}'s; what a rig does is the
 * {@code core.controlrig} suites'. Here it is the joins: the node's settings through export and compile, the rig
 * setting as a pin of the right type, and a reference resolving through the registered source to a rig that moves
 * the bones the entity is drawn with.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ControlRigGameTest {

    private static final float EPS = 1e-3f;
    private static final int SPINE = 1;
    private static final ResourceLocation RIG =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test/lift_the_spine");
    private static final float LIFT = 2f;

    private ControlRigGameTest() {}

    /** Lifts the spine by {@link #LIFT} over wherever the pose has it. */
    private static final class Lift implements RigLogic {
        private final Trs scratch = new Trs();

        @Override
        public void forwardsSolve(RigContext context) {
            RigBoneElement spine = context.hierarchy().findBone("spine");
            context.hierarchy().getLocalTransform(spine, scratch);
            scratch.translation.y += LIFT;
            context.hierarchy().setLocalTransform(spine, scratch, true);
        }
    }

    private static ControlRigDefinition lifting() {
        return ControlRigDefinition.builder()
                .importBonesOnBind()
                .logic(Lift::new)
                .build();
    }

    /** {@code SequencePlayer(a) → Control Rig → Output}, and the rig node. */
    private static NodeModel rigGraph(AnimGraph main) {
        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", "a");
        NodeModel rig = addNode(main.graphModel, ControlRigEditorNode.class, new Vector2f(200, 0));
        wire(main.graphModel, player, "pose", rig, "source");
        wire(main.graphModel, rig, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");
        return rig;
    }

    @Nullable
    private static PortModel inputPort(NodeModel node, String id) {
        for (var port : node.getInputPorts()) {
            if (id.equals(port.getPortId())) {
                return port;
            }
        }
        return null;
    }

    /**
     * What an author sets on the node is what the compiled node holds: the rig's name, the three settings of its
     * own, and the alpha and LOD rows it shares with every node that moves bones.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aControlRigNodesSettingsReachTheCompiledNode(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        NodeModel rig = rigGraph(main);
        setOption(rig, ControlRigEditorNode.OPTION_RIG, RIG.toString());
        // each the opposite of its default, so one that did not arrive shows
        setOption(rig, "resetInputPoseToInitial", false);
        setOption(rig, "transferInputPose", false);
        setOption(rig, "setInitialTransformsFromSkeleton", true);
        setOption(rig, "lodThreshold", 2);

        CompiledAnimGraph compiled = compile(helper, blueprint, "control rig");
        AnimGraphInstance instance = instantiate(compiled, constX("a", "spine", 1f, 4f, false));
        var nodes = instance.nodesOf(ControlRigNode.class);
        assertEq(helper, "the graph has its Control Rig node", 1, nodes.size());
        ControlRigNode node = nodes.get(0);
        assertEq(helper, "the rig's name arrived", RIG.toString(), node.rigRef(instance));
        assertTrue(helper, "Reset Input Pose arrived", !node.settings().resetInputPoseToInitial);
        assertTrue(helper, "Transfer Input Pose arrived", !node.settings().transferInputPose);
        assertTrue(helper, "Set Initial Transforms arrived", node.settings().setInitialTransformsFromSkeleton);

        instance.setLodLevel(3);
        instance.update(1f / 20f);
        assertEq(helper, "and the LOD threshold gates it", 0f, node.actualAlpha(instance), EPS);
        instance.setLodLevel(2);
        instance.update(1f / 20f);
        assertEq(helper, "at the threshold it runs", 1f, node.actualAlpha(instance), EPS);
        helper.succeed();
    }

    /**
     * The rig is a setting until it is promoted, and then a pin of the Control Rig asset type: the type a Control
     * Rig variable's getter has, so that a graph can choose its rig while it runs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theRigIsASettingThatCanBeMadeAPinOfItsOwnType(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        NodeModel rig = rigGraph(main);
        assertTrue(helper, "a setting to begin with", inputPort(rig, ControlRigEditorNode.OPTION_RIG) == null);

        setOption(rig, ControlRigEditorNode.OPTION_RIG, new PinnableValue<>(true, RIG.toString()));
        rig.defineNode();
        PortModel port = inputPort(rig, ControlRigEditorNode.OPTION_RIG);
        assertTrue(helper, "promoted, the node has a rig pin", port != null);
        assertEq(
                helper,
                "of the Control Rig asset type",
                EsAssetTypeHandles.of(ESAssetKinds.CONTROL_RIG),
                port.getDataTypeHandle());
        assertEq(
                helper,
                "the pose wires survived the promotion",
                2,
                main.graphModel.getWireModels().size());

        setOption(rig, ControlRigEditorNode.OPTION_RIG, new PinnableValue<>(false, RIG.toString()));
        rig.defineNode();
        assertTrue(helper, "and back", inputPort(rig, ControlRigEditorNode.OPTION_RIG) == null);
        helper.succeed();
    }

    /**
     * A rig registered in Java is an asset like any other: found by its id through whatever library a tree has,
     * with no file behind it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigRegisteredInJavaIsFoundByItsId(GameTestHelper helper) {
        ControlRigDefinition definition = lifting();
        BuiltInControlRigs.register(RIG, definition);
        ControlRigDefinition registered = BuiltInControlRigs.get(RIG.toString());
        assertTrue(helper, "registered under its id", registered != null);
        assertTrue(helper, "and listed", BuiltInControlRigs.ids().contains(RIG));
        assertTrue(
                helper,
                "a library with nothing of its own still finds it",
                ESAssets.NONE.get(ESAssetKinds.CONTROL_RIG, RIG.toString()) == registered);
        assertTrue(
                helper,
                "and so does one with files, asked first",
                clipLibrary().get(ESAssetKinds.CONTROL_RIG, RIG.toString()) == registered);
        assertTrue(
                helper,
                "a name nobody registered is nothing",
                ESAssets.NONE.get(ESAssetKinds.CONTROL_RIG, "es:test/no_such_rig") == null);
        assertTrue(
                helper,
                "nor is a file reference looked for here",
                BuiltInControlRigs.get("file(./ldlib2/assets/es/rig.esrig)") == null);
        helper.succeed();
    }

    /**
     * The whole chain on an entity: a blueprint whose Control Rig node names a rig registered in Java, on a real
     * component, driven as a frame drives it. The component finds the rig, hands it to the node with where the
     * entity stands, and the pose that comes out has the rig's work in it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigNamedByABlueprintMovesTheBonesOfARealEntity(GameTestHelper helper) {
        BuiltInControlRigs.register(RIG, lifting());
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        NodeModel rig = rigGraph(main);
        setOption(rig, ControlRigEditorNode.OPTION_RIG, RIG.toString());

        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationBlueprintComponent abp = giveBlueprint(pig, blueprint, clipLibrary());
        assertTrue(helper, "the blueprint resolved", abp != null && abp.instance() != null);
        AnimGraphInstance instance = abp.instance();
        ControlRigNode node = instance.nodesOf(ControlRigNode.class).get(0);

        // as a frame drives it, not advance(): what the game thread hands a rig (which rig, where it stands, the
        // ground) is handed in the frame pass, before the pose is worked out
        frameThenTick(pig);
        LocalPose pose = new LocalPose(instance.binding().skeleton().jointCount());
        instance.evaluate(pose);
        ControlRig running = node.rig(instance);
        assertTrue(helper, "the component found the rig and the node runs it", running != null);
        assertTrue(helper, "it ran this frame", node.hasEvaluated(instance));
        assertEq(helper, "the animation went in", 1f, pose.tx(SPINE), EPS);
        assertEq(helper, "and the rig's work came out", LIFT, pose.ty(SPINE), EPS);
        var at = pig.position();
        assertEq(
                helper,
                "the rig was told where the entity stands",
                (float) at.y,
                running.context().toWorldTransform().translation.y,
                0.1f);

        // a name nothing is registered under: the node passes the animation through, and says so once in the log
        setOption(rig, ControlRigEditorNode.OPTION_RIG, "es:test/no_such_rig");
        Pig second = pig(helper, new BlockPos(3, 2, 1));
        AnimationBlueprintComponent other = giveBlueprint(second, blueprint, clipLibrary());
        frameThenTick(second);
        LocalPose untouched =
                new LocalPose(other.instance().binding().skeleton().jointCount());
        other.instance().evaluate(untouched);
        assertEq(helper, "with no such rig the animation is all there is", 0f, untouched.ty(SPINE), EPS);
        assertEq(helper, "untouched", 1f, untouched.tx(SPINE), EPS);
        helper.succeed();
    }

    private static final String OVERLAY = "estest:rig_overlay";

    /**
     * Main: {@code Linked Anim Layer("Body") → Output}; the layer plays clip a, through a Control Rig node when
     * {@code rigged}. One of these linked into another serves its call site, which is what a layer overlay is.
     */
    private static AnimationBlueprint layered(boolean rigged) {
        AnimationBlueprint blueprint = blueprint(new AnimGraph());
        AbpLayer layer = blueprint.addLayer();
        blueprint.renameLayer(layer, "Body");
        blueprint.setLayerInputs(layer, List.of("Base"));
        var body = layer.graph().graphModel;
        NodeModel player = addNode(body, SequencePlayerEditorNode.class, new Vector2f(0, 0));
        setOption(player, "clip", "a");
        NodeModel last = player;
        if (rigged) {
            NodeModel rig = addNode(body, ControlRigEditorNode.class, new Vector2f(200, 0));
            setOption(rig, ControlRigEditorNode.OPTION_RIG, RIG.toString());
            wire(body, player, "pose", rig, "source");
            last = rig;
        }
        wire(body, last, "pose", findCustom(body, OutputPoseEditorNode.class), "result");
        var main = blueprint.mainGraph().graphModel;
        NodeModel call = addNode(main, LinkedAnimLayerEditorNode.class, new Vector2f(0, 0));
        setOption(call, LinkedAnimLayerEditorNode.OPTION_LAYER, "Body");
        wire(main, call, "pose", findCustom(main, OutputPoseEditorNode.class), "result");
        return blueprint;
    }

    /**
     * A Control Rig node in a blueprint linked in as a layer is handed its rig like one in the blueprint itself. A
     * linked layer is a graph instance of its own, and what is handed over on the game thread is handed per
     * instance: one that was left out would pass its pose through and say nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigInsideALinkedLayerIsHandedItsRigToo(GameTestHelper helper) {
        BuiltInControlRigs.register(RIG, lifting());
        AnimationBlueprint overlay = layered(true);
        CompoundTag overlayIr = AnimGraphIRCodec.write(AnimGraphFrontend.translate(overlay));
        CompoundTag overlayEvent = overlay.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());
        ESAssets assets = clipAssets(ref -> constX("a", "spine", 1f, 1f, true), ref -> null, ref -> null)
                .source(AssetSource.of(ESAssetKinds.BLUEPRINT_IR, ref -> OVERLAY.equals(ref) ? overlayIr : null))
                .source(AssetSource.of(
                        ESAssetKinds.BLUEPRINT_EVENT_GRAPH, ref -> OVERLAY.equals(ref) ? overlayEvent : null))
                .build();
        AnimationBlueprint base = layered(false);
        CompoundTag baseIr = AnimGraphIRCodec.write(AnimGraphFrontend.translate(base));
        CompoundTag baseEvent = base.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());
        ESObject root = new ESObject();
        PrefabInstance.in(assets).editor(true).adopt(root);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setSkeletonRef("s");
        component.setLiveIr(() -> baseIr);
        component.setLiveEventGraph(() -> baseEvent);
        component.setLayers(List.of(new AssetRef(OVERLAY)));
        root.addComponent(component);
        component.resolveNow();

        // the frame pass, in its two halves
        component.updateFrame(1f / 60f);
        component.evaluateFrame();
        AnimGraphInstance layer = component.linkedInstances().get(OVERLAY);
        assertTrue(helper, "the overlay was linked", layer != null);
        assertTrue(
                helper,
                "the base has no Control Rig node of its own",
                component.instance().nodesOf(ControlRigNode.class).isEmpty());
        // one per place the layer's body is compiled into the overlay, so not counted: each of them is handed its rig
        var nodes = layer.nodesOf(ControlRigNode.class);
        assertTrue(helper, "the overlay has its Control Rig node", !nodes.isEmpty());
        boolean ran = false;
        for (ControlRigNode node : nodes) {
            assertTrue(helper, "and it was handed its rig", node.rig(layer) != null);
            ran |= node.hasEvaluated(layer);
        }
        assertTrue(helper, "which ran", ran);
        LocalPose pose = new LocalPose(component.instance().binding().skeleton().jointCount());
        component.instance().evaluate(pose);
        assertEq(helper, "the pose the body is drawn with has the rig's work in it", LIFT, pose.ty(SPINE), EPS);
        assertEq(helper, "over the layer's animation", 1f, pose.tx(SPINE), EPS);
        helper.succeed();
    }
}
