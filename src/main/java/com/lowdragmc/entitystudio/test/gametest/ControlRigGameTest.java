package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.control.ControlRigBindings;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ControlRigNode;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigGraphLogic;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ControlRigEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults;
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
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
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
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;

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
        assertTrue(helper, "and listed", BuiltInControlRigs.ids().contains(RIG.toString()));
        assertTrue(
                helper,
                "with what else Java registered, for the editor's registered folder",
                ESAssets.registeredRefs(ESAssetKinds.CONTROL_RIG).contains(RIG.toString()));
        assertTrue(
                helper,
                "a library with nothing of its own still finds it",
                ESAssets.NONE.get(ESAssetKinds.CONTROL_RIG, RIG.toString()) == registered);
        assertTrue(
                helper,
                "and by the panel's spelling of it, which a pick from the registered folder stores",
                ESAssets.NONE.get(ESAssetKinds.CONTROL_RIG, RegistryRefs.pickerRef(RIG.toString())) == registered);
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

    private static final ResourceLocation GRAPH_RIG =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test/lift_graph");

    /**
     * A rig whose logic is a graph, on an entity: registered and named by a blueprint's node like one written in
     * Java, compiled once for every body that runs it, and driven through a pin of the node. The graph lifts the
     * spine from where the animation has it by its Lift variable.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigThatIsAGraphRunsOnARealEntityAndTakesItsPins(GameTestHelper helper) {
        RigGraphBuilder g = new RigGraphBuilder();
        var spine = g.unit("hierarchy.get_transform")
                .set("item", RigElementKey.bone("spine"))
                .set("space", RigSpace.LOCAL);
        var parts = g.unit("math.transform.break").in("transform", spine.out("transform"));
        var up = g.unit("math.vector.make").in("y", g.getVariable("Lift").out("value"));
        var lifted = g.unit("math.vector.add").in("a", parts.out("translation")).in("b", up.out("result"));
        var to = g.unit("math.transform.make")
                .in("translation", lifted.out("result"))
                .in("rotation", parts.out("rotation"))
                .in("scale", parts.out("scale"));
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit("hierarchy.set_transform")
                        .set("item", RigElementKey.bone("spine"))
                        .set("space", RigSpace.LOCAL)
                        .in("transform", to.out("result")));
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .importBonesOnBind()
                .variables(v -> v.input("Lift", RigType.FLOAT, LIFT))
                .graph(g.build())
                .build();
        assertEq(helper, "the graph compiled clean", List.of(), definition.graphMessages());
        BuiltInControlRigs.register(GRAPH_RIG, definition);

        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        NodeModel rig = rigGraph(main);
        setOption(rig, ControlRigEditorNode.OPTION_RIG, GRAPH_RIG.toString());
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationBlueprintComponent abp = giveBlueprint(pig, blueprint, clipLibrary());
        frameThenTick(pig);
        AnimGraphInstance instance = abp.instance();
        LocalPose pose = new LocalPose(instance.binding().skeleton().jointCount());
        instance.evaluate(pose);
        ControlRigNode node = instance.nodesOf(ControlRigNode.class).get(0);
        ControlRig running = node.rig(instance);
        assertTrue(helper, "the node runs the rig", running != null && node.hasEvaluated(instance));
        assertTrue(helper, "whose logic is the compiled graph", running.logic() instanceof RigGraphLogic);
        assertEq(helper, "the animation went in", 1f, pose.tx(SPINE), EPS);
        assertEq(helper, "and the graph lifted it by its variable's own value", LIFT, pose.ty(SPINE), EPS);
        assertTrue(helper, "with nothing to say", running.context().messages().isEmpty());

        // the variable as a pin of the node, with a number typed on it: another body, the same compiled program
        ControlRigEditorNode editorNode = (ControlRigEditorNode) ((ICustomNodeModel) rig).getNode();
        var lift = new ControlRigBindings.PinSpec(ControlRigBindings.Target.VARIABLE, false, "Lift");
        assertEq(helper, "the rig offers its variable", List.of(lift), editorNode.offeredPins());
        editorNode.setPin(lift, true);
        setInputConstant(rig, ControlRigBindings.pinPort(lift), 3.5f);
        Pig second = pig(helper, new BlockPos(3, 2, 1));
        AnimationBlueprintComponent other = giveBlueprint(second, blueprint, clipLibrary());
        frameThenTick(second);
        LocalPose driven = new LocalPose(other.instance().binding().skeleton().jointCount());
        other.instance().evaluate(driven);
        assertEq(helper, "what is typed on the pin is what the graph reads", 3.5f, driven.ty(SPINE), EPS);
        ControlRig otherRig =
                other.instance().nodesOf(ControlRigNode.class).get(0).rig(other.instance());
        assertTrue(
                helper,
                "one program for both bodies, each with values of its own",
                ((RigGraphLogic) otherRig.logic()).program() == ((RigGraphLogic) running.logic()).program()
                        && ((RigGraphLogic) otherRig.logic()).memory() != ((RigGraphLogic) running.logic()).memory());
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

    private static final ResourceLocation DRIVEN_RIG =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test/driven_by_pins");

    /**
     * Lifts the spine by its Lift variable while On, the height of its Offset, and its height and raise controls,
     * all of it times the height of its size control: one of each thing a pin drives, and each with a value of its
     * own to start from that is not nothing (a Lift of two, an Offset of a half, a raise of a quarter, a size of one).
     */
    private static ControlRigDefinition drivenByPins() {
        return ControlRigDefinition.builder()
                .importBonesOnBind()
                .variables(v -> v.input("Lift", RigType.FLOAT, 2f)
                        .input("On", RigType.BOOL, true)
                        .input("Offset", RigType.VECTOR3, new Vector3f(0f, 0.5f, 0f))
                        .input("Aim", RigType.TRANSFORM, null)
                        .output("Done", RigType.FLOAT))
                .hierarchy(controller -> {
                    controller.addControl(
                            "height", null, new RigControlSettings(RigControlType.FLOAT), null, null, null);
                    controller.addControl(
                            "raise",
                            null,
                            new RigControlSettings(RigControlType.FLOAT),
                            new RigControlValue()
                                    .setIdentity(RigControlType.FLOAT)
                                    .setFloat(0.25f),
                            null,
                            null);
                    controller.addControl("size", null, new RigControlSettings(RigControlType.SCALE), null, null, null);
                    controller.addControl(
                            "whole", null, new RigControlSettings(RigControlType.EULER_TRANSFORM), null, null, null);
                })
                .userEvents("Recoil")
                .logic(() -> new RigLogic() {
                    private final Trs scratch = new Trs();
                    private final RigControlValue size = new RigControlValue();

                    @Override
                    public void forwardsSolve(RigContext context) {
                        var variables = context.variables();
                        float lift = variables.getBool(variables.index("On"))
                                ? variables.getFloat(variables.index("Lift"))
                                : 0f;
                        lift += variables.<Vector3f>get(variables.index("Offset")).y;
                        lift += context.rig().getControlFloat("height", 0f)
                                + context.rig().getControlFloat("raise", 0f);
                        context.rig().getControlValue(context.hierarchy().findControl("size"), size);
                        RigBoneElement spine = context.hierarchy().findBone("spine");
                        context.hierarchy().getLocalTransform(spine, scratch);
                        scratch.translation.y += lift * size.values[1];
                        context.hierarchy().setLocalTransform(spine, scratch, true);
                    }
                })
                .build();
    }

    private static float spineHeight(GameTestHelper helper, AnimationBlueprint blueprint, String label) {
        CompiledAnimGraph compiled = compile(helper, blueprint, label);
        AnimGraphInstance instance = instantiate(compiled, constX("a", "spine", 1f, 4f, false));
        ControlRigNode node = instance.nodesOf(ControlRigNode.class).get(0);
        node.preUpdate(instance, BuiltInControlRigs.get(DRIVEN_RIG.toString()), new Matrix4f(), RigWorld.NONE);
        instance.update(1f / 20f);
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.ty(SPINE);
    }

    /**
     * The Details offer the rig's input variables and the controls a pin can set, and ticking one gives the node a
     * pin that the compiled node reads: with the variable's own default on it until something is typed or wired, so
     * that making a pin of a variable changes nothing by itself.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigsVariablesAndControlsBecomePinsOfTheNode(GameTestHelper helper) {
        BuiltInControlRigs.register(DRIVEN_RIG, drivenByPins());
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var heightVar = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(heightVar, "Height");
        EsVariableDefaults.set(heightVar, 0.25f);
        blueprint.refreshVariableTypedNodes();
        NodeModel rig = rigGraph(main);
        setOption(rig, ControlRigEditorNode.OPTION_RIG, DRIVEN_RIG.toString());
        ControlRigEditorNode node = (ControlRigEditorNode) ((ICustomNodeModel) rig).getNode();

        var lift = new ControlRigBindings.PinSpec(ControlRigBindings.Target.VARIABLE, false, "Lift");
        var on = new ControlRigBindings.PinSpec(ControlRigBindings.Target.VARIABLE, false, "On");
        var offset = new ControlRigBindings.PinSpec(ControlRigBindings.Target.VARIABLE, true, "Offset");
        var height = new ControlRigBindings.PinSpec(ControlRigBindings.Target.CONTROL, false, "height");
        var raise = new ControlRigBindings.PinSpec(ControlRigBindings.Target.CONTROL, false, "raise");
        var size = new ControlRigBindings.PinSpec(ControlRigBindings.Target.CONTROL, true, "size");
        assertEq(
                helper,
                "what the rig offers: its inputs a pin can carry and its controls a pin can set, and not its "
                        + "output, its transform variable or its transform control",
                List.of(lift, on, offset, height, raise, size),
                node.offeredPins());
        assertTrue(helper, "nothing is a pin until ticked", node.pins().isEmpty());
        assertEq(
                helper,
                "the rig as it is by itself: a Lift of two, an Offset of a half, a raise of a quarter",
                2.75f,
                spineHeight(helper, blueprint, "bare"),
                EPS);

        node.setPin(lift, true);
        node.setPin(on, true);
        node.setPin(offset, true);
        node.setPin(height, true);
        node.setPin(raise, true);
        node.setPin(size, true);
        PortModel liftPort = inputPort(rig, ControlRigBindings.pinPort(lift));
        assertTrue(helper, "ticked, Lift is a pin", liftPort != null);
        assertEq(helper, "a number", TypeHandles.FLOAT, liftPort.getDataTypeHandle());
        assertEq(
                helper,
                "On is an on-off pin",
                TypeHandles.BOOL,
                inputPort(rig, ControlRigBindings.pinPort(on)).getDataTypeHandle());
        assertEq(
                helper,
                "Offset a vector",
                AnimTypeHandles.VECTOR,
                inputPort(rig, ControlRigBindings.pinPort(offset)).getDataTypeHandle());
        // every kind of pin: a number and a vector variable, a number control with a value of its own, and a scale
        // control, which a pin left at nothing would shrink the whole lift to nothing with
        assertEq(
                helper,
                "with nothing typed or wired each pin holds what its variable or control has by itself: no change",
                2.75f,
                spineHeight(helper, blueprint, "pinned"),
                EPS);

        // typed on a pin, and wired from the blueprint's variable
        setInputConstant(rig, ControlRigBindings.pinPort(lift), 3f);
        NodeModel get = addNode(main.graphModel, GetVariableEditorNodes.GetFloat.class, new Vector2f(0, 200));
        setOption(get, "var", "Height");
        wire(main.graphModel, get, "out", rig, ControlRigBindings.pinPort(height));
        assertEq(
                helper,
                "three typed on Lift, a quarter wired to height, over the half and the quarter left alone",
                4f,
                spineHeight(helper, blueprint, "set"),
                EPS);
        setInputConstant(rig, ControlRigBindings.pinPort(on), false);
        assertEq(helper, "On switched off on its pin", 1f, spineHeight(helper, blueprint, "off"), EPS);

        // a pin taken away leaves the others, and their wires, where they were
        int wires = main.graphModel.getWireModels().size();
        node.setPin(lift, false);
        node.setPin(on, false);
        assertTrue(helper, "unticked, Lift is no pin", inputPort(rig, ControlRigBindings.pinPort(lift)) == null);
        assertEq(
                helper,
                "the wire into height is still there",
                wires,
                main.graphModel.getWireModels().size());
        assertEq(
                helper,
                "Lift is the rig's own two again, and height still follows the variable",
                3f,
                spineHeight(helper, blueprint, "unpinned"),
                EPS);
        helper.succeed();
    }

    /** The curve lists and the event queue, written as the Details write them, reach the compiled node. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNodesCurveMappingsAndEventQueueReachTheCompiledNode(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        NodeModel rig = rigGraph(main);
        setOption(rig, ControlRigEditorNode.OPTION_RIG, DRIVEN_RIG.toString());
        setOption(rig, ControlRigBindings.OPTION_CURVE_INPUTS, "Reach>Lift;Half>");
        setOption(rig, ControlRigBindings.OPTION_CURVE_OUTPUTS, "Done>Result");
        setOption(rig, ControlRigBindings.OPTION_EVENT_QUEUE, "Backwards Solve;Recoil");

        CompiledAnimGraph compiled = compile(helper, blueprint, "bindings");
        AnimGraphInstance instance = instantiate(compiled, constX("a", "spine", 1f, 4f, false));
        ControlRigBindings bindings =
                instance.nodesOf(ControlRigNode.class).get(0).bindings();
        assertEq(helper, "one curve to a variable; the half-typed row is not one", 1, bindings.curveInputCount());
        assertEq(helper, "the curve", "Reach", bindings.curveInput(0).curve());
        assertEq(helper, "the variable", "Lift", bindings.curveInput(0).variable());
        assertEq(helper, "one variable to a curve", 1, bindings.curveOutputCount());
        assertEq(helper, "the variable", "Done", bindings.curveOutput(0).variable());
        assertEq(helper, "the curve", "Result", bindings.curveOutput(0).curve());
        assertEq(helper, "the queue, in order", List.of("Backwards Solve", "Recoil"), List.of(bindings.eventQueue()));
        helper.succeed();
    }
}
