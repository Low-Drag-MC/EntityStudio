package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animdynamics.*;
import com.lowdragmc.entitystudio.core.animgraph.*;
import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.compile.SettingsOptions;
import com.lowdragmc.entitystudio.core.animgraph.control.*;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.*;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.gui.editor.animgraph.*;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.*;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.PinnableValue;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.LerpNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.InputOutputPortsNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * GameTests for the animation graph editor stack — what JUnit cannot reach because node registration goes through the
 * ModList annotation scan: node registries, fixed-node guarantees, edit graph → IR → compile → run, and NBT
 * round-trips of the edit model. The round-trips take the path an undo snapshot restore takes, which is where nested
 * local subgraphs used to get dropped (the acceptsSubgraphGraph gate).
 */
@GameTestHolder(EntityStudio.MODID)
public final class AnimGraphGameTest {

    private static final float EPS = 1e-3f;

    private AnimGraphGameTest() {}

    /**
     * A setting an author pins becomes an input port of that setting's type — Unreal's {@code Pin} dropdown (design
     * doc 39 §8). The asset kind's type, not the String the option is stored as: a Clip variable's getter has to
     * connect to it, and a String pin would accept any text box and reject the variable. Both directions, so a switch
     * that only ever added a port fails.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void pinningASettingGivesTheNodeAPortOfItsType(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var player = addNode(graph.graphModel, SequencePlayerEditorNode.class);

        assertTrue(helper, "unpinned, the clip is a setting and nothing else", inputPort(player, "clip") == null);

        setOption(player, "clip", new PinnableValue<>(true, ""));
        player.defineNode();

        var port = inputPort(player, "clip");
        assertTrue(helper, "pinned, the node grew a clip port", port != null);
        assertEq(
                helper,
                "and it carries the Clip asset kind's own type",
                EsAssetTypeHandles.of(ESAssetKinds.CLIP),
                port.getDataTypeHandle());

        setOption(player, "clip", new PinnableValue<>(false, ""));
        player.defineNode();
        assertTrue(helper, "and turning it off takes the port away again", inputPort(player, "clip") == null);
        helper.succeed();
    }

    /**
     * A pinned setting compiles from its port value (design doc 39 §8). Once pinned, the Details row is gone and the
     * port's default is the only place an author can type; a translation that kept reading the option would silently
     * play the old value. The two values differ on purpose: the port is seeded from the option (PinnableOptions), so
     * equal values would pass whichever one the translation read.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPinnedSettingCompilesFromItsPort(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var player = addNode(graph.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", new PinnableValue<>(true, "from_the_option"));
        player.defineNode();
        setInputConstant(player, "clip", "from_the_port");

        var ir = AnimGraphFrontend.translate(blueprint(graph));
        String compiled = null;
        for (var node : ir.nodes()) {
            if ("anim.sequence_player".equals(node.typeId())) {
                compiled = String.valueOf(node.options().get("clip"));
            }
        }
        assertEq(helper, "the port's value is what reached the IR", "from_the_port", compiled);
        helper.succeed();
    }

    /**
     * An Aim Offset made in the editor carries its blend space into the IR and compiles. The front end copied the
     * option only for the Blend Space player, so every Aim Offset an author placed failed with "no blend space
     * assigned" while its title named the space.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAimOffsetMadeInTheEditorCompilesWithItsBlendSpace(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var aim = addNode(graph.graphModel, AimOffsetEditorNode.class);
        setOption(aim, "blendSpace", "estest:bow_aim");
        var base = addNode(graph.graphModel, SequencePlayerEditorNode.class);
        setOption(base, "clip", "estest:stand");
        wire(graph.graphModel, base, "pose", aim, "base");
        wire(graph.graphModel, aim, "pose", findCustom(graph.graphModel, OutputPoseEditorNode.class), "result");

        var ir = AnimGraphFrontend.translate(blueprint(graph));
        String carried = null;
        for (var node : ir.nodes()) {
            if (NodeTypeIds.AIM_OFFSET.equals(node.typeId())) {
                carried = String.valueOf(node.options().get("blendSpace"));
            }
        }
        assertEq(helper, "the blend space reached the IR", "estest:bow_aim", carried);
        var result = AnimGraphCompiler.compile(ir);
        assertTrue(helper, "and it compiles: " + result.report().messages(), result.success());
        helper.succeed();
    }

    /**
     * A setting pinned from the start, written through the authoring API, compiles the value written. A blend list's
     * blend times are pins by default (Unreal's {@code PinShownByDefault}), and the pin keeps the constant it was made
     * with across the redefine a write does, so the write has to reach the pin as well: the sword example wrote 0.15 s
     * and played 0.1 until it did.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSettingPinnedFromTheStartCompilesTheValueWritten(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var pick = addNode(graph.graphModel, BlendByEditorNodes.ByBool.class);
        assertTrue(helper, "the blend times start as pins", inputPort(pick, "trueBlendTime") != null);
        setOption(pick, "trueBlendTime", 0.15f);
        setOption(pick, "falseBlendTime", 0.3f);
        assertTrue(helper, "and stay pins once written", inputPort(pick, "trueBlendTime") != null);

        var ir = AnimGraphFrontend.translate(blueprint(graph));
        IRNode blend = null;
        for (var node : ir.nodes()) {
            if ("anim.blend_bool".equals(node.typeId())) {
                blend = node;
            }
        }
        assertTrue(helper, "the blend list reached the IR", blend != null);
        assertEq(helper, "True Blend Time as written", 0.15f, blend.floatOption("trueBlendTime", -1f), 1e-6f);
        assertEq(helper, "False Blend Time as written", 0.3f, blend.floatOption("falseBlendTime", -1f), 1e-6f);
        helper.succeed();
    }

    /**
     * A Clip variable's getter drops into a pose graph and its pin matches the pinned port (design doc 39 §8). Both
     * halves: creating the node used to be refused outright, and once allowed its pin came up {@code STRING} (an asset
     * reference is a string underneath), which connects to every text box and not to the Sequence Player's clip port.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReferenceVariableGetsAGetterInAPoseGraph(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var clipHandle = EsAssetTypeHandles.of(ESAssetKinds.CLIP);
        var walk = blueprint.addVariable(clipHandle);
        blueprint.renameVariable(walk, "Walk");
        blueprint.refreshVariableTypedNodes();

        var getter = AbpVariableNodes.create(main.graphModel, walk, new Vector2f(0, 0), false);
        assertTrue(helper, "the drop made a getter rather than doing nothing", getter != null);

        TypeHandle out = null;
        for (var port : getter.getOutputPorts()) {
            if ("out".equals(port.getPortId())) {
                out = port.getDataTypeHandle();
            }
        }
        assertEq(helper, "and its pin is the Clip asset kind's, not a String", clipHandle, out);

        // the other end: a pinned Sequence Player's clip port, which must be the same handle or
        // nothing an author drags will ever connect
        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", new PinnableValue<>(true, ""));
        player.defineNode();
        var port = inputPort(player, "clip");
        assertTrue(helper, "the pinned player has a clip port", port != null);
        assertEq(helper, "and the two ends agree on the type", out, port.getDataTypeHandle());
        helper.succeed();
    }

    /**
     * A Clip variable wired into a pinned clip pin swaps the animation at runtime (design doc 39 §8). The port, typing
     * into it and wiring a getter to it were once all there while the compiled player still read the clip its setting
     * named: the graph compiled, nothing was reported and the old animation kept playing. Two clips told apart by the
     * joint they pose; binding the variable to the clip the setting already named would pass whichever one the runtime
     * read.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClipVariableDrivesThePlayerAtRuntime(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var walk = blueprint.addVariable(EsAssetTypeHandles.of(ESAssetKinds.CLIP));
        blueprint.renameVariable(walk, "Walk");
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", new PinnableValue<>(true, "never_played"));
        player.defineNode();
        var getter = AbpVariableNodes.create(main.graphModel, walk, new Vector2f(-200, 0), false);
        assertTrue(helper, "the Clip variable made a getter", getter != null);
        wire(main.graphModel, getter, "out", player, "clip");
        wire(main.graphModel, player, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        CompiledAnimGraph compiled = compile(helper, blueprint, "driven clip");
        AnimGraphInstance instance =
                instantiate(compiled, constX("a", "spine", 1f, 1f, true), constX("b", "spine", 7f, 1f, true));
        int lane = instance.refIndex("Walk");
        assertTrue(helper, "the Clip variable has a reference lane", lane >= 0);

        // nothing in the lane yet: the bind pose, not the setting's old clip
        assertEq(helper, "an unset Clip variable poses nothing", 0f, spineX(instance, 0f), EPS);
        instance.setRef(lane, "a");
        assertEq(helper, "pointing it at 'a' plays a", 1f, spineX(instance, 0f), EPS);
        instance.setRef(lane, "b");
        assertEq(helper, "and moving it to 'b' plays b", 7f, spineX(instance, 0f), EPS);
        instance.setRef(lane, "gone");
        assertEq(helper, "a name that resolves to nothing falls back to the bind pose", 0f, spineX(instance, 0f), EPS);
        helper.succeed();
    }

    /**
     * A wired numeric pin is read, and an unpinned setting still is. {@code startPosition} was promotable for a round
     * while the compiler still read {@code floatOption}, so a pinned, wired value was ignored without a word. The
     * unpinned half matters too: an ordinary value pin's fallback is the caller's literal, so routing a pinnable
     * setting through one carelessly makes every node that never touched the switch compile as if left at zero.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWiredStartPositionIsWhereThePlayheadStarts(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var startVar = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(startVar, "Start");
        // The default, not a value written afterwards: a start position is read when the player initialises, as
        // Unreal's is. 3 of the clip's 4 seconds, where the setting below holds 0.1, so the two cannot be confused.
        EsVariableDefaults.set(startVar, 3f);
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", "a");
        setOption(player, "startPosition", new PinnableValue<>(true, 0.1f));
        player.defineNode();
        NodeModel start = addNode(main.graphModel, GetVariableEditorNodes.GetFloat.class, new Vector2f(-200, 0));
        setOption(start, "var", "Start");
        wire(main.graphModel, start, "out", player, "startPosition");
        wire(main.graphModel, player, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        CompiledAnimGraph compiled = compile(helper, blueprint, "wired start position");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 4f, false));
        instance.update(0f);
        assertEq(
                helper,
                "the wire decided where the playhead came in",
                0.75f,
                playerOf(compiled).playbackRatio(instance),
                1e-3f);

        // and with nothing pinned, the Details row is still what counts
        AnimGraph plain = new AnimGraph(true);
        AnimationBlueprint plainBlueprint = blueprint(plain);
        var plainPlayer = addNode(plain.graphModel, SequencePlayerEditorNode.class);
        setOption(plainPlayer, "clip", "a");
        setOption(plainPlayer, "startPosition", 2f);
        wire(plain.graphModel, plainPlayer, "pose", findCustom(plain.graphModel, OutputPoseEditorNode.class), "result");
        CompiledAnimGraph unpinned = compile(helper, plainBlueprint, "unpinned start position");
        var plainInstance = instantiate(unpinned, constX("a", "spine", 1f, 4f, false));
        plainInstance.update(0f);
        assertEq(
                helper,
                "an unpinned setting is still honoured",
                0.5f,
                playerOf(unpinned).playbackRatio(plainInstance),
                1e-3f);
        helper.succeed();
    }

    /**
     * A skeletal control's setting can be pinned and wired — Unreal's {@code PinHiddenByDefault} on a bone controller
     * property, here Look At's {@code LookAtClamp}: the instance's settings read the variable while the compiled node
     * keeps its own. Unreal's {@code PinShownByDefault} ones (Orientation Warping's Target Time and Current Anim Asset)
     * are ports from the start.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSkeletalControlSettingCanBePinnedAndWired(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var clampVar = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(clampVar, "Clamp");
        EsVariableDefaults.set(clampVar, 30f);
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", "a");
        var look = addNode(main.graphModel, LookAtEditorNode.class, new Vector2f(200, 0));
        assertTrue(helper, "unpinned, the setting has no port", inputPort(look, "lookAtClamp") == null);
        setOption(look, "bone", BoneName.of("spine"));
        setOption(look, "lookAtClamp", new PinnableValue<>(true, 120f));
        look.defineNode();
        assertTrue(helper, "pinned, it is a float port", inputPort(look, "lookAtClamp") != null);
        NodeModel clamp = addNode(main.graphModel, GetVariableEditorNodes.GetFloat.class, new Vector2f(0, 200));
        setOption(clamp, "var", "Clamp");
        wire(main.graphModel, player, "pose", look, "source");
        wire(main.graphModel, clamp, "out", look, "lookAtClamp");
        wire(main.graphModel, look, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        CompiledAnimGraph compiled = compile(helper, blueprint, "wired look-at clamp");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 4f, false));
        instance.update(1f / 20f);
        LookAtNode[] found = new LookAtNode[1];
        compiled.mainRoot().visitSubtree(node -> {
            if (node instanceof LookAtNode lookAt) {
                found[0] = lookAt;
            }
        });
        assertTrue(helper, "the graph has its Look At", found[0] != null);
        var settings = (LookAtSettings) found[0].instanceSettings(instance);
        assertEq(helper, "the instance reads the variable, not the setting", 30f, settings.lookAtClamp, 1e-4f);
        assertEq(
                helper, "and the compiled node's own table is untouched", 120f, found[0].settings().lookAtClamp, 1e-4f);

        var warp = addNode(main.graphModel, OrientationWarpingEditorNode.class, new Vector2f(400, 0));
        assertTrue(
                helper, "Target Time is a pin from the start, as Unreal's is", inputPort(warp, "targetTime") != null);
        assertTrue(helper, "and so is the clip it looks ahead in", inputPort(warp, "currentClip") != null);
        assertTrue(helper, "a hidden-by-default one is not", inputPort(warp, "minRootMotionSpeedThreshold") == null);
        helper.succeed();
    }

    /**
     * A Rigid Body node's settings arrive, and a vector setting is a pin (doc 56 §18): External Force is a port from
     * the start, as Unreal's {@code PinShownByDefault} is, and wired to a vector variable the instance reads the
     * variable while the compiled node keeps its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigidBodyNodesSettingsArriveAndItsForceIsAVectorPin(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var windVar = blueprint.addVariable(VarType.VECTOR);
        blueprint.renameVariable(windVar, "Wind");
        EsVariableDefaults.write(windVar, VarType.VECTOR, new float[] {1f, 2f, 3f});
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", "a");
        var body = addNode(main.graphModel, RigidBodyEditorNode.class, new Vector2f(200, 0));
        assertTrue(helper, "External Force is a pin from the start", inputPort(body, "externalForce") != null);
        assertTrue(helper, "and World Alpha, hidden by default, is not", inputPort(body, "simSpaceWorldAlpha") == null);
        setOption(body, "simulationSpace", "WorldSpace");
        setOption(body, "simSpaceWorldAlpha", new PinnableValue<>(false, 0.5f));
        setOption(body, "baseBoneRef", BoneName.of("spine"));
        setOption(body, "allowCCD", true);
        setOption(body, "overridePhysicsAsset", new PinnableValue<>(false, "physics/braid.esphysics"));
        NodeModel wind = addNode(main.graphModel, GetVariableEditorNodes.GetVector.class, new Vector2f(0, 200));
        setOption(wind, "var", "Wind");
        wire(main.graphModel, player, "pose", body, "source");
        wire(main.graphModel, wind, "out", body, "externalForce");
        wire(main.graphModel, body, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        CompiledAnimGraph compiled = compile(helper, blueprint, "rigid body");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 4f, false));
        instance.update(1f / 20f);
        var nodes = instance.nodesOf(RigidBodyNode.class);
        assertTrue(helper, "the graph has its Rigid Body", nodes.size() == 1);
        var node = nodes.get(0);
        var settings = (RigidBodySettings) node.instanceSettings(instance);
        assertTrue(
                helper,
                "the instance reads the wind: " + settings.externalForce,
                settings.externalForce.equals(new Vector3f(1f, 2f, 3f), 1e-4f));
        assertTrue(
                helper,
                "and the compiled node's own force is untouched: " + node.settings().externalForce,
                node.settings().externalForce.length() < 1e-6f);
        assertTrue(
                helper,
                "the space arrived (an enum, by name)",
                settings.simulationSpace == RigidBodySimulationSpace.WorldSpace);
        assertEq(helper, "World Alpha arrived", 0.5f, settings.simSpaceWorldAlpha, 1e-4f);
        assertEq(helper, "the base bone arrived", "spine", settings.baseBoneRef.name());
        assertTrue(helper, "Allow CCD arrived", settings.allowCCD);
        assertEq(helper, "the override asset arrived", "physics/braid.esphysics", node.overrideAssetRef(instance));
        helper.succeed();
    }

    /**
     * Promoting a setting keeps the wires the node already had. Pinning re-defines the node, which rebuilds its whole
     * port list; a wire lost there leaves a node that looks connected and compiles to nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void promotingASettingKeepsTheNodesWires(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", "a");
        NodeModel output = findCustom(main.graphModel, OutputPoseEditorNode.class);
        wire(main.graphModel, player, "pose", output, "result");
        assertEq(
                helper,
                "one wire to start with",
                1,
                main.graphModel.getWireModels().size());

        for (boolean pinned : new boolean[] {true, false, true}) {
            setOption(player, "clip", new PinnableValue<>(pinned, "a"));
            player.defineNode();
            assertEq(
                    helper,
                    "the pose wire survived pin=" + pinned,
                    1,
                    main.graphModel.getWireModels().size());
        }
        var result = AnimGraphCompiler.compile(AnimGraphFrontend.translate(blueprint(main)));
        assertTrue(
                helper,
                "and the player is still reachable: " + result.report().messages(),
                result.report().messages().isEmpty());
        helper.succeed();
    }

    /**
     * A pinned Loop decides whether the clip wraps — Unreal's {@code bLoopAnimation}. The setting has three answers
     * and the pin two, so the two are read from different places in the IR: the one setting where promoting is not just
     * "the port instead of the row". Both directions from one variable, so a pin stuck either way fails.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPinnedLoopDecidesWhetherTheClipWraps(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.BOOL), "Repeat");
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", "once");
        setOption(player, "loop", new PinnableValue<>(true, "Once"));
        player.defineNode();
        NodeModel repeat = addNode(main.graphModel, GetVariableEditorNodes.GetBool.class, new Vector2f(-200, 0));
        setOption(repeat, "var", "Repeat");
        wire(main.graphModel, repeat, "out", player, "loop");
        wire(main.graphModel, player, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        CompiledAnimGraph compiled = compile(helper, blueprint, "pinned loop");
        SequencePlayerNode compiledPlayer = playerOf(compiled);
        var once = constX("once", "spine", 1f, 1f, false);

        // Two instances, not one flipped halfway: a non-looping playhead is clamped as it runs, so by the time the
        // wire changed its mind the 2.5 seconds would already be gone.
        var clamped = instantiate(compiled, once);
        clamped.setFloat(clamped.paramIndex("Repeat"), 0f);
        clamped.update(2.5f);
        assertEq(helper, "false runs to the end and stops", 1f, compiledPlayer.playbackRatio(clamped), 1e-3f);

        var wrapped = instantiate(compiled, once);
        wrapped.setFloat(wrapped.paramIndex("Repeat"), 1f);
        wrapped.update(2.5f);
        assertEq(
                helper,
                "true wraps, halfway through the third cycle",
                0.5f,
                compiledPlayer.playbackRatio(wrapped),
                1e-3f);
        helper.succeed();
    }

    /** The one Sequence Player in a compiled graph — for the playhead queries. */
    private static SequencePlayerNode playerOf(CompiledAnimGraph graph) {
        SequencePlayerNode[] found = new SequencePlayerNode[1];
        graph.mainRoot().visitSubtree(node -> {
            if (node instanceof SequencePlayerNode player) {
                found[0] = player;
            }
        });
        if (found[0] == null) {
            throw new IllegalStateException("no Sequence Player in this graph");
        }
        return found[0];
    }

    /**
     * The clip an author picks for a Clip variable is the clip the graph plays, with nothing writing the reference
     * lane by hand. {@code aClipVariableDrivesThePlayerAtRuntime} calls {@code instance.setRef} itself, which proves
     * the player reads the lane and nothing about filling it. Nothing did: {@code IRVariable} carried no default for a
     * reference, so an author set the variable, wired it in and got the bind pose, in the preview and in the world.
     * Here the authored path end to end, with no {@code setRef}: blackboard default → front end → IR → compile → bind
     * → a posed joint.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theClipAVariableWasDeclaredWithIsTheClipThatPlays(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var walk = blueprint.addVariable(EsAssetTypeHandles.of(ESAssetKinds.CLIP));
        blueprint.renameVariable(walk, "Walk");
        // exactly what the blackboard's asset picker writes — the declaration's own constant
        walk.getInitializationModel().setValue("b");
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", new PinnableValue<>(true, "never_played"));
        player.defineNode();
        var getter = AbpVariableNodes.create(main.graphModel, walk, new Vector2f(-200, 0), false);
        wire(main.graphModel, getter, "out", player, "clip");
        wire(main.graphModel, player, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        // Through the saved asset, not straight off the document: the world loads a baked IR segment, and a default
        // that lived only in the editor's model would pass here and fail there.
        var ir = AnimGraphIRCodec.read(AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint)));
        var result = AnimGraphCompiler.compile(ir);
        assertTrue(helper, "it compiles: " + result.report().errors(), result.success());
        // And quietly. The getter is reached through the asset pin, the one path that skips the expression compiler,
        // and it was once compiled correctly and then reported as an unreachable node, telling the author their wire
        // does nothing.
        assertTrue(
                helper,
                "and says nothing about the wire: " + result.report().messages(),
                result.report().messages().isEmpty());
        var instance =
                instantiate(result.graph(), constX("a", "spine", 1f, 1f, true), constX("b", "spine", 7f, 1f, true));
        assertEq(helper, "the declared clip is what poses the rig", 7f, spineX(instance, 0f), EPS);
        helper.succeed();
    }

    /** The same for a Blend Space Player's asset pin: the two pins are one mechanism and must both work. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlendSpaceVariableDrivesThePlayerAtRuntime(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "X");
        var which = blueprint.addVariable(EsAssetTypeHandles.of(ESAssetKinds.BLEND_SPACE));
        blueprint.renameVariable(which, "Which");
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, BlendSpacePlayerEditorNode.class);
        setOption(player, "blendSpace", new PinnableValue<>(true, "never_played"));
        player.defineNode();
        var getter = AbpVariableNodes.create(main.graphModel, which, new Vector2f(-200, 0), false);
        assertTrue(helper, "the Blend Space variable made a getter", getter != null);
        wire(main.graphModel, getter, "out", player, "blendSpace");
        NodeModel getX = addNode(main.graphModel, GetVariableEditorNodes.GetFloat.class, new Vector2f(-200, 120));
        setOption(getX, "var", "X");
        wire(main.graphModel, getX, "out", player, "x");
        wire(main.graphModel, player, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        CompiledAnimGraph compiled = compile(helper, blueprint, "driven blend space");
        BlendSpace other = new BlendSpace(
                "other",
                new BlendSpace.Axis("Speed", 0f, 100f),
                null,
                List.of(new BlendSpace.Sample("slow", 0f, 0f), new BlendSpace.Sample("fast", 100f, 0f)));
        var locomotion = locomotion();
        var instance = AnimGraphBinding.bind(
                        compiled,
                        skeleton3(),
                        resolver(
                                constX("slow", "spine", 1f, 1f, true),
                                constX("fast", "spine", 3f, 1f, true),
                                constX("still", "spine", 9f, 1f, true)),
                        name -> switch (name) {
                            case "locomotion" -> locomotion;
                            case "other" ->
                                new BlendSpace(
                                        "other",
                                        new BlendSpace.Axis("Speed", 0f, 100f),
                                        null,
                                        List.of(new BlendSpace.Sample("still", 0f, 0f)));
                            default -> null;
                        })
                .newInstance();
        int lane = instance.refIndex("Which");
        assertTrue(helper, "the Blend Space variable has a reference lane", lane >= 0);
        instance.setFloat(instance.paramIndex("X"), 0f);

        assertEq(helper, "an unset asset variable poses nothing", 0f, spineX(instance, 0f), EPS);
        instance.setRef(lane, "locomotion");
        assertEq(helper, "pointing it at locomotion plays its slow sample", 1f, spineX(instance, 0f), EPS);
        instance.setRef(lane, "other");
        assertEq(helper, "and moving it to another asset plays THAT one", 9f, spineX(instance, 0f), EPS);
        helper.succeed();
    }

    /**
     * Anything else wired into the clip pin is reported, not silently ignored. The limit is forced rather than chosen:
     * a pose graph's value pins compile to {@code ExprProgram}, a register machine over floats with no register that
     * can hold a clip, so a Clip variable's getter is the one shape whose value has somewhere to live. Reporting it
     * makes the limitation visible.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anythingElseWiredIntoTheClipPinIsReported(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var speed = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(speed, "Speed");
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", new PinnableValue<>(true, "walk"));
        player.defineNode();
        var getter = addNode(main.graphModel, GetVariableEditorNodes.GetFloat.class, new Vector2f(-200, 0));
        setOption(getter, "var", "Speed");
        wire(main.graphModel, getter, "out", player, "clip");
        wire(main.graphModel, player, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        var result = AnimGraphCompiler.compile(AnimGraphFrontend.translate(blueprint));
        assertTrue(
                helper,
                "a Float variable on the Clip pin is refused: "
                        + result.report().errors(),
                !result.report().errors().isEmpty());
        helper.succeed();
    }

    /**
     * Every anim node setting lives in the Details panel, never on the node (design doc 39 §8) — as in Unreal's anim
     * graph, where a node draws pins and a title and nothing else. A sweep over the registries rather than a list: the
     * flag has to be asked for per option, so the next node anyone adds gets it wrong by default and no hand-written
     * list would name it. A GameTest, not a uitest: option visibility is model state, so it can be asked of a node that
     * was never drawn. That the node element really draws no option rows is not under an automated test.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyAnimNodeSettingIsAnInspectorRow(GameTestHelper helper) {
        List<String> onTheNode = new ArrayList<>();
        int settings = 0;
        settings += collectNodeBodySettings(new AnimGraph(true), onTheNode);
        settings += collectNodeBodySettings(new AnimLayerGraph(true), onTheNode);
        settings += collectNodeBodySettings(new TransitionRuleGraph(true), onTheNode);
        settings += collectNodeBodySettings(new AnimStateMachineGraph(true), onTheNode);
        assertTrue(helper, "there are settings to check at all", settings > 20);
        assertTrue(helper, settings + " settings checked; drawn on the node body: " + onTheNode, onTheNode.isEmpty());
        helper.succeed();
    }

    /**
     * Every anim node setting has a pin decision on record (doc 39 §8): promotable to a pin, or named below with the
     * reason it is not. A new setting is neither, so it fails here until somebody decides. The reasons are of two
     * kinds: the value is consumed at compile time (it allocates a slot, names a table or decides the node's own
     * ports, so a per-frame wire has nothing to change), or Unreal does not expose it either and we have no case of
     * our own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyAnimNodeSettingHasAPinDecision(GameTestHelper helper) {
        // id -> why it is not pinnable. Keyed by option id, because the ids are shared on purpose
        // (blendProfile is one setting declared on transitions and on both blend lists).
        Map<String, String> notPinnable = Map.ofEntries(
                Map.entry(
                        "syncGroup",
                        "a sync group is an index allocated at compile time; Unreal does not pin it either"),
                Map.entry("syncRole", "decided per compiled player, like the group it belongs to"),
                Map.entry("count", "decides how many input ports the node HAS"),
                Map.entry("name", "names a pose-cache slot reserved at compile time"),
                Map.entry("var", "names a parameter slot resolved at compile time"),
                Map.entry("slotName", "names a montage slot index resolved at compile time"),
                Map.entry("fn", "decides the node's own ports, from the function's signature"),
                Map.entry("layer", "names a layer signature the node's ports are built from"),
                Map.entry("input", "names one of the layer's declared input poses, positionally"),
                Map.entry("filters", "expanded into a per-bone weight table at bind time"),
                Map.entry("masks", "the same, from named Blend Mask assets"),
                Map.entry("blendMode", "chooses which of those two tables is built"),
                Map.entry(
                        "curveBlendOption",
                        "baked into the compiled node; Unreal's CurveBlendOption has no pin metadata either"),
                Map.entry("meshSpace", "decides which compiled node is built"),
                Map.entry("duration", "a transition's own property, baked into the compiled transition"),
                Map.entry("hasExitTime", "the same"),
                Map.entry("exitTime", "the same"),
                Map.entry("priority", "the same — it orders transitions at compile time"),
                Map.entry("curve", "the same"),
                Map.entry("disabled", "the same: a disabled transition is not compiled at all"),
                Map.entry("minTimeBeforeReentry", "the same"),
                Map.entry("startNotify", "the same"),
                Map.entry("endNotify", "the same"),
                Map.entry("interruptNotify", "the same"),
                Map.entry("blendProfile", "names a per-bone table expanded at bind time"),
                Map.entry("blendProfileForFalse", "the same, for the fade into false"),
                Map.entry(
                        "useSeparateBlendProfileForFalse",
                        "decides which of those tables is built; Unreal folds it"
                                + " into the node rather than pinning it"),
                Map.entry("rootBone", "the chain is resolved against the skeleton at bind time"),
                Map.entry("tipBone", "the same"),
                Map.entry("bone", "a bone reference, resolved at bind time; Unreal never pins an FBoneReference"),
                Map.entry("ikBone", "the same"),
                Map.entry("lowerBone", "the same"),
                Map.entry("startBone", "the same"),
                Map.entry("endBone", "the same"),
                Map.entry("spineBones", "a list of bones, resolved at bind time; Unreal does not pin it either"),
                Map.entry("ikFootBones", "the same"),
                Map.entry("bodies", "a list, edited as rows; the solver reads it once"),
                Map.entry("sphericalLimits", "the same"),
                Map.entry("planarLimits", "the same"),
                Map.entry("legs", "the same"),
                Map.entry("feet", "the same"),
                // Unreal does pin these two (AngularOffsets, ControlPoints: PinHiddenByDefault), as arrays, and a
                // pin here is an ExprProgram over floats, which has no lane for a list
                Map.entry("limits", "a list; Unreal pins its AngularOffsets array, and a pin here cannot carry one"),
                Map.entry("controlPoints", "the same, for Unreal's ControlPoints"),
                // Unreal pins it (PinShownByDefault): a name, and a pin here is an ExprProgram over numbers
                Map.entry("snapshotName", "a name; Unreal pins the Pose Snapshot's, and a pin here cannot carry one"),
                Map.entry("rigPins", "decides which input ports a Control Rig node HAS"),
                Map.entry("curveInputs", "a list of names, found in the rig the node runs"),
                Map.entry("curveOutputs", "the same"),
                Map.entry("eventQueue", "a list of event names, handed to the rig when it is made"),
                // Copy Pose From Mesh: Unreal's are NeverAsPin, its Source Mesh alone a pin
                Map.entry("useAttachedParent", "Unreal's bUseAttachedParent is NeverAsPin"),
                Map.entry("copyCurves", "the same"),
                Map.entry("useMeshPose", "the same"),
                Map.entry("rootBoneToCopy", "the same; and a bone, resolved when the source is"),
                Map.entry("montagesFromMain", "decides which montage player the Slot reads, as its slot name does"),
                Map.entry("alwaysUpdateSourcePose", "Unreal's bAlwaysUpdateSourcePose has no pin metadata"),
                // Inertialization and Dead Blending: none of the four is a pin in Unreal either
                Map.entry("defaultBlendProfile", "names a per-bone table expanded at bind time"),
                Map.entry("filteredBones", "a list of bones, resolved at bind time"),
                Map.entry("filteredCurves", "a list of curve names, looked up when the node is built"),
                Map.entry("extrapolationFilteredCurves", "the same"));

        List<String> undecided = new ArrayList<>();
        int settings = 0;
        settings += collectUndecidedSettings(new AnimGraph(true), notPinnable, undecided);
        settings += collectUndecidedSettings(new AnimLayerGraph(true), notPinnable, undecided);
        settings += collectUndecidedSettings(new TransitionRuleGraph(true), notPinnable, undecided);
        settings += collectUndecidedSettings(new AnimStateMachineGraph(true), notPinnable, undecided);
        assertTrue(helper, "there are settings to check at all", settings > 20);
        assertTrue(
                helper,
                settings + " settings checked; no pin decision recorded for: " + undecided,
                undecided.isEmpty());
        helper.succeed();
    }

    /**
     * Records every setting that is neither promotable to a pin nor listed as deliberately not.
     *
     * <p>A setting generated from a settings table (Anim Dynamics, every skeletal control) carries its decision on the
     * table's field, as Unreal's property carries it in its metadata: a field marked {@code PinHiddenByDefault} /
     * {@code PinShownByDefault} must have come out pinnable, and one without either never can be (Unreal's
     * {@code AnimBlueprintNodeOptionalPinManager}). Naming each of them here would repeat one sentence.
     */
    private static int collectUndecidedSettings(Graph graph, Map<String, String> notPinnable, List<String> undecided) {
        int seen = 0;
        for (Class<? extends Node> nodeClass : graph.getSupportNodes()) {
            NodeModel model;
            try {
                model = addNode((CustomGraphModelImpl) graph.graphModel, nodeClass);
            } catch (RuntimeException e) {
                continue;
            }
            if (!(model instanceof ICustomNodeModel custom && custom.getNode() instanceof AnimEditorNode node)
                    || !(model instanceof InputOutputPortsNodeModel io)) {
                continue;
            }
            for (var option : io.getNodeOptions()) {
                seen++;
                boolean pinnable = option.getPortModel().getEmbeddedValue() != null
                        && option.getPortModel().getEmbeddedValue().getDefaultValue() instanceof PinnableValue<?>;
                if (pinnable || notPinnable.containsKey(option.id) || node.isUnpinnableTableOption(option.id)) {
                    continue;
                }
                undecided.add(nodeClass.getSimpleName() + "." + option.id);
            }
        }
        return seen;
    }

    /**
     * Adds one of every node the graph supports and records the settings that would be drawn on the
     * node's body. Returns how many settings it looked at, so an empty answer cannot pass for a
     * clean one.
     */
    private static int collectNodeBodySettings(Graph graph, List<String> onTheNode) {
        int seen = 0;
        for (Class<? extends Node> nodeClass : graph.getSupportNodes()) {
            NodeModel model;
            try {
                model = addNode((CustomGraphModelImpl) graph.graphModel, nodeClass);
            } catch (RuntimeException e) {
                // a node the graph lists but cannot place on its own (a fixed node already there)
                continue;
            }
            if (!(model instanceof InputOutputPortsNodeModel io)) {
                continue;
            }
            for (var option : io.getNodeOptions()) {
                seen++;
                if (option.getVisibility().showInNode()) {
                    onTheNode.add(nodeClass.getSimpleName() + "." + option.id);
                }
            }
        }
        return seen;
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

    // ---- registration & fixed nodes

    // No GameTest for "every palette node renders its description": a description panel is assembled from
    // translations (KilaGraph's NodeDescriptions asks LocalizationUtils.exist for every section), and a dedicated
    // server has no language file, so on the GameTest server every node is legitimately blank (an attempt reported all
    // of them so). The property is a client one; NodeDescriptionsTest checks what can be checked, from en_us.json.

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void nodeRegistriesArePopulated(GameTestHelper helper) {
        assertTrue(
                helper,
                "animgraph registry has Sequence Player",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(SequencePlayerEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Blend",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(BlendEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Blend Space Player",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(BlendSpacePlayerEditorNode.class));
        // doc 30 §3.3: both kinds, because a clip is authored as one or the other
        assertTrue(
                helper,
                "animgraph registry has Apply Additive",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(ApplyAdditiveEditorNodes.Local.class));
        assertTrue(
                helper,
                "animgraph registry has Apply Mesh Space Additive",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(ApplyAdditiveEditorNodes.MeshSpace.class));
        assertTrue(
                helper,
                "animgraph registry has Make Dynamic Additive",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(MakeDynamicAdditiveEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Aim Offset",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(AimOffsetEditorNode.class));
        // doc 36: the first skeletal control, and the tool the rest are tuned with
        assertTrue(
                helper,
                "animgraph registry has Observe Bone",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(ObserveBoneEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Modify Bone, Two Bone IK and Leg IK",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(ModifyBoneEditorNode.class)
                        && AnimGraph.NODE_REGISTRY.getNodeClasses().contains(TwoBoneIKEditorNode.class)
                        && AnimGraph.NODE_REGISTRY.getNodeClasses().contains(LegIKEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has FABRIK",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(FabrikEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has CCDIK",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(CcdIkEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Apply Limits",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(ApplyLimitsEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Spline IK",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(SplineIkEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Foot Placement",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(FootPlacementEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Look At",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(LookAtEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Stride Warping",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(StrideWarpingEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Orientation Warping",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(OrientationWarpingEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Inertialization and Dead Blending",
                AnimGraph.NODE_REGISTRY.getNodeClasses().contains(InertialBlendEditorNodes.Inertialization.class)
                        && AnimGraph.NODE_REGISTRY
                                .getNodeClasses()
                                .contains(InertialBlendEditorNodes.DeadBlending.class));
        assertTrue(
                helper,
                "rule registry has Result",
                TransitionRuleGraph.NODE_REGISTRY.getNodeClasses().contains(RuleResultEditorNode.class));
        assertTrue(
                helper,
                "rule registry has State Time",
                TransitionRuleGraph.NODE_REGISTRY.getNodeClasses().contains(RuleContextEditorNodes.StateTime.class));
        assertTrue(
                helper,
                "state machine registry has Entry",
                AnimStateMachineGraph.NODE_REGISTRY.getNodeClasses().contains(EntryEditorNode.class));
        // the Event Graph is a KilaGraph blueprint now: ES contributes the animation-shaped nodes
        // and KilaGraph's library comes in whole, so the assertion is that BOTH halves arrived
        var eventGraph = new EsEventGraph(true);
        var eventNodes = eventGraph.getSupportNodes();
        assertTrue(helper, "event graph has Set Variable", eventNodes.contains(EsEventNodes.SetVariable.class));
        assertTrue(helper, "event graph has Interp To", eventNodes.contains(EsEventNodes.InterpTo.class));
        assertTrue(helper, "event graph has the entry event", eventNodes.contains(EsEventNodes.Entry.class));
        assertTrue(helper, "event graph borrows KilaGraph's Branch", eventNodes.contains(BranchNode.class));
        assertTrue(helper, "event graph borrows KilaGraph's math", eventNodes.contains(LerpNode.class));
        // KilaGraph's own variable write is deliberately absent: it writes a Map nothing reads,
        // and offering it beside ES's Set would be two ways to do one thing, one of them broken
        assertTrue(helper, "KilaGraph's Set Var is filtered out", !eventNodes.contains(SetVarNode.class));
        // the entry event is fixed, like Output Pose: created with the graph, never spawnable
        assertTrue(
                helper,
                "entry event not spawnable",
                !eventGraph.getLibrarySupportNodes().contains(EsEventNodes.Entry.class));
        assertTrue(helper, "the graph came with its fixed entry", eventGraph.entryNode() != null);
        // and the pose vocabulary stays out of it: an Event Graph produces numbers, not poses
        assertTrue(
                helper, "event registry has no Sequence Player", !eventNodes.contains(SequencePlayerEditorNode.class));
        // fixed nodes stay out of the Add Node library
        assertTrue(
                helper,
                "Output Pose not spawnable",
                !new AnimGraph(true).getLibrarySupportNodes().contains(OutputPoseEditorNode.class));
        assertTrue(
                helper,
                "Result not spawnable",
                !new TransitionRuleGraph(true).getLibrarySupportNodes().contains(RuleResultEditorNode.class));
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void fixedNodesAreEnsured(GameTestHelper helper) {
        assertTrue(
                helper,
                "fresh animgraph has Output Pose",
                findCustom(new AnimGraph(true).graphModel, OutputPoseEditorNode.class) != null);
        assertTrue(
                helper,
                "fresh rule graph has Result",
                findCustom(new TransitionRuleGraph(true).graphModel, RuleResultEditorNode.class) != null);
        assertTrue(
                helper,
                "fresh state machine has Entry",
                findCustom(new AnimStateMachineGraph(true).graphModel, EntryEditorNode.class) != null);
        helper.succeed();
    }

    // ---- blend graph: edit graph → IR → compile → run

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void blendGraphFullPipeline(GameTestHelper helper) {
        AnimGraph graph = buildBlendGraph();
        CompiledAnimGraph compiled = compile(helper, blueprint(graph), "blend");
        var instance = instantiate(compiled, constX("a", "spine", 0f, 1f, true), constX("b", "spine", 10f, 1f, true));
        assertEq(helper, "alpha 0.5 blends to midpoint", 5f, spineX(instance, 0f), EPS);
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void blendGraphSurvivesNbtRoundTrip(GameTestHelper helper) {
        AnimGraph loaded = roundTrip(buildBlendGraph());
        CompiledAnimGraph compiled = compile(helper, blueprint(loaded), "blend round-trip");
        var instance = instantiate(compiled, constX("a", "spine", 0f, 1f, true), constX("b", "spine", 10f, 1f, true));
        assertEq(helper, "behavior preserved after round trip", 5f, spineX(instance, 0f), EPS);
        helper.succeed();
    }

    // ---- blend space: the node resolves a SHARED asset at bind time, not at compile time

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void blendSpaceGraphFullPipeline(GameTestHelper helper) {
        CompiledAnimGraph compiled = compile(helper, blendSpaceBlueprint(buildBlendSpaceGraph()), "blend space");

        // the blend space's own clips must NOT be baked into the graph's clip table: they belong to
        // the asset, which is resolved at bind time so editing it reaches every blueprint using it
        for (int i = 0; i < compiled.clipCount(); i++) {
            assertTrue(
                    helper,
                    "blend space clips stay out of the graph clip table",
                    !"slow".equals(compiled.clipName(i)) && !"fast".equals(compiled.clipName(i)));
        }

        var instance = bindWithSpace(compiled, locomotion());
        int x = instance.paramIndex("X");
        assertTrue(helper, "the X pin compiled to a parameter", x >= 0);

        instance.setFloat(x, 0f);
        assertEq(helper, "x=0 is the slow sample alone", 1f, spineX(instance, 0f), EPS);
        instance.setFloat(x, 100f);
        assertEq(helper, "x=100 is the fast sample alone", 3f, spineX(instance, 0f), EPS);
        instance.setFloat(x, 50f);
        assertEq(helper, "x=50 blends the two evenly", 2f, spineX(instance, 0f), EPS);
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void blendSpaceGraphSurvivesNbtRoundTrip(GameTestHelper helper) {
        AnimGraph loaded = roundTrip(buildBlendSpaceGraph());
        NodeModel node = findCustom(loaded.graphModel, BlendSpacePlayerEditorNode.class);
        assertTrue(helper, "blend space node survived", node != null);
        assertEq(helper, "asset reference survived", "locomotion", option(node, "blendSpace"));
        assertEq(helper, "sync group survived", "Locomotion", option(node, "syncGroup"));
        assertEq(helper, "sync role survived", SyncRole.ALWAYS_FOLLOWER.name(), option(node, "syncRole"));

        CompiledAnimGraph compiled = compile(helper, blendSpaceBlueprint(loaded), "blend space round-trip");
        var instance = bindWithSpace(compiled, locomotion());
        instance.setFloat(instance.paramIndex("X"), 50f);
        assertEq(helper, "behavior preserved after round trip", 2f, spineX(instance, 0f), EPS);
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void unresolvedBlendSpaceDegradesInsteadOfCrashing(GameTestHelper helper) {
        CompiledAnimGraph compiled = compile(helper, blendSpaceBlueprint(buildBlendSpaceGraph()), "missing space");
        // someone deleted the shared asset out from under a saved blueprint: it must still bind
        var binding = AnimGraphBinding.bind(compiled, skeleton3(), resolver(), name -> null);
        assertTrue(
                helper,
                "a missing blend space is reported",
                !binding.diagnostics().isEmpty());
        assertEq(helper, "and evaluates to the bind pose", 0f, spineX(binding.newInstance(), 0f), EPS);
        helper.succeed();
    }

    /**
     * The asset's own save/load path, through the Resource layer the editor actually uses — the
     * JUnit codec test covers the tags, this covers the registration-dependent wrapper around them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void blendSpaceAssetSurvivesResourceRoundTrip(GameTestHelper helper) {
        BlendSpace original = new BlendSpace(
                "locomotion",
                new BlendSpace.Axis(
                        "Speed",
                        0f,
                        600f,
                        6,
                        true,
                        false,
                        BlendSpace.Smoothing.of(0.25f, BlendSpace.SmoothingType.CUBIC)),
                new BlendSpace.Axis(
                        "Direction",
                        -180f,
                        180f,
                        8,
                        false,
                        true,
                        new BlendSpace.Smoothing(0.1f, BlendSpace.SmoothingType.SPRING_DAMPER, 0.7f, 90f)),
                List.of(new BlendSpace.Sample("idle", 0f, 0f), new BlendSpace.Sample("run", 600f, 90f)));

        var resource = BlendSpaceResource.INSTANCE;
        var registries = Platform.getFrozenRegistry();
        BlendSpace loaded = resource.deserializeResource(resource.serializeResource(original, registries), registries);

        assertEq(helper, "name survived", "locomotion", loaded.name());
        assertTrue(helper, "still two dimensional", loaded.isTwoDimensional());
        assertEq(helper, "grid divisions survived", 6, loaded.axisX().gridDivisions());
        assertTrue(helper, "snap survived", loaded.axisX().snapToGrid());
        assertTrue(helper, "the other axis kept snapping off", !loaded.axisY().snapToGrid());
        assertTrue(helper, "wrap input survived", loaded.axisY().wrapInput());
        assertTrue(helper, "and stayed off where it was off", !loaded.axisX().wrapInput());
        assertEq(
                helper,
                "a windowed smoothing survived whole",
                original.axisX().smoothing(),
                loaded.axisX().smoothing());
        assertEq(
                helper,
                "and a spring's, with its damping and speed limit",
                original.axisY().smoothing(),
                loaded.axisY().smoothing());
        assertEq(helper, "sample count", 2, loaded.sampleCount());
        assertEq(helper, "sample clip", "run", loaded.sample(1).clipName());
        assertEq(helper, "sample y", 90f, loaded.sample(1).y(), EPS);
        helper.succeed();
    }

    /**
     * Dropping an {@code es_blendspace} onto an AnimGraph must produce a node that actually runs —
     * the drag gesture, the node it builds, and the graph it produces, end to end.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void droppedBlendSpaceBuildsAWorkingNode(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel player = (NodeModel) AnimAssetNodes.createBlendSpacePlayer(model, "locomotion", new Vector2f());
        assertTrue(helper, "the drop created a node", player != null);
        assertTrue(
                helper,
                "and it is a Blend Space Player",
                player instanceof ICustomNodeModel custom && custom.getNode() instanceof BlendSpacePlayerEditorNode);
        assertEq(helper, "carrying the dropped asset's reference", "locomotion", option(player, "blendSpace"));
        wire(model, player, "pose", output, "result");

        CompiledAnimGraph compiled = compile(helper, blueprint(graph), "dropped blend space");
        var instance = bindWithSpace(compiled, locomotion());
        // x defaults to 0 on an unconnected pin, so it sits on the slow sample
        assertEq(helper, "and it evaluates", 1f, spineX(instance, 0f), EPS);
        helper.succeed();
    }

    // ---- state machine: full pipeline + the undo-snapshot path

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void stateMachineFullPipeline(GameTestHelper helper) {
        AnimGraph graph = buildStateMachineGraph(helper);
        CompiledAnimGraph compiled = compile(helper, blueprint(graph), "state machine");
        var instance =
                instantiate(compiled, constX("idle", "spine", 1f, 1f, true), constX("walk", "spine", 2f, 1f, true));
        assertEq(helper, "starts in Idle", 1f, spineX(instance, 0.2f), EPS); // state time 0.2
        assertEq(helper, "state_time>0.25 fires hard cut", 2f, spineX(instance, 0.2f), EPS); // 0.4
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void stateMachineSurvivesNbtRoundTrip(GameTestHelper helper) {
        AnimGraph loaded = roundTrip(buildStateMachineGraph(helper));

        // nested graphs survived: the SM node still resolves its subgraph, states their bodies,
        // and the wire → rule mapping still points at a live rule graph
        StateMachineNodeModel smNode = findModel(loaded.graphModel, StateMachineNodeModel.class);
        assertTrue(helper, "state machine node survived", smNode != null);
        GraphModel smModel = smNode.getSubgraphModel();
        assertTrue(helper, "state machine body survived", smModel instanceof AnimStateMachineGraphModel);
        int states = 0;
        for (var node : smModel.getNodeModels()) {
            if (node instanceof StateNodeModel state) {
                states++;
                assertTrue(helper, "state body survived", state.getSubgraphModel() != null);
            }
        }
        assertEq(helper, "both states survived", 2, states);
        var sm = (AnimStateMachineGraphModel) smModel;
        WireModel transition = findTransition(sm);
        assertTrue(helper, "transition wire survived", transition != null);
        assertTrue(helper, "rule graph mapping survived", sm.ruleGraphFor(transition.getUid()) != null);

        // and behavior is identical
        CompiledAnimGraph compiled = compile(helper, blueprint(loaded), "state machine round-trip");
        var instance =
                instantiate(compiled, constX("idle", "spine", 1f, 1f, true), constX("walk", "spine", 2f, 1f, true));
        assertEq(helper, "starts in Idle", 1f, spineX(instance, 0.2f), EPS);
        assertEq(helper, "transition still fires", 2f, spineX(instance, 0.2f), EPS);
        helper.succeed();
    }

    // ---- the ABP asset: variables + nested graphs + behavior through one round trip

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void blueprintRoundTrip(GameTestHelper helper) {
        AnimationBlueprint original = buildVariableDrivenBlueprint(helper);
        CompoundTag stored = AnimationBlueprintResource.INSTANCE.serializeBlueprint(original);
        // the variables are the Event Graph's blackboard and travel inside its model (design doc 39 §6): that they come
        // back (below) is satisfied through the event segment
        assertTrue(helper, "main segment present", stored.get(AnimationBlueprint.MAIN_TAG) instanceof CompoundTag);
        assertTrue(helper, "ir segment present", stored.get(AnimationBlueprintResource.IR_TAG) instanceof CompoundTag);

        AnimationBlueprint loaded = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(stored);

        // 1. the variable table survived, values and all
        assertEq(helper, "variable count", 2, loaded.variables().size());
        var alpha = loaded.variable("Alpha");
        assertTrue(helper, "Alpha survived", alpha != null);
        assertEq(helper, "Alpha type", VarType.FLOAT, AnimationBlueprint.typeOf(alpha));
        assertEq(helper, "Alpha default", 0.5f, EsVariableDefaults.read(alpha, VarType.FLOAT)[0], EPS);
        var armed = loaded.variable("Armed");
        assertTrue(helper, "Armed survived", armed != null);
        assertEq(helper, "Armed type", VarType.BOOL, AnimationBlueprint.typeOf(armed));

        // 2. the nested state machine (and its rule graph mapping) survived
        StateMachineNodeModel smNode = findModel(loaded.mainGraph().graphModel, StateMachineNodeModel.class);
        assertTrue(helper, "state machine node survived", smNode != null);
        GraphModel smModel = smNode.getSubgraphModel();
        assertTrue(helper, "state machine body survived", smModel instanceof AnimStateMachineGraphModel);
        WireModel transition = findTransition(smModel);
        assertTrue(helper, "transition wire survived", transition != null);
        assertTrue(
                helper,
                "rule graph mapping survived",
                ((AnimStateMachineGraphModel) smModel).ruleGraphFor(transition.getUid()) != null);

        // 3. behavior is identical — the getter reads Alpha's default straight out of the table,
        //    which is the whole point of the ABP owning variables
        CompiledAnimGraph compiled = compile(helper, loaded, "blueprint round-trip");
        var instance = instantiate(
                compiled,
                constX("a", "spine", 0f, 1f, true),
                constX("b", "spine", 10f, 1f, true),
                constX("idle", "spine", 1f, 1f, true),
                constX("walk", "spine", 2f, 1f, true));
        assertEq(helper, "variable-driven alpha blends to 0.5", 5f, spineX(instance, 0f), EPS);
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void blueprintVariableIsTheOnlyParameterSource(GameTestHelper helper) {
        AnimationBlueprint blueprint = buildVariableDrivenBlueprint(helper);
        var params = compile(helper, blueprint, "params").params();
        assertEq(helper, "parameter count follows the ABP table", 2, params.variableCount());
        assertTrue(helper, "Alpha is a parameter", params.slotOf("Alpha") >= 0);
        assertTrue(helper, "Armed is a parameter", params.slotOf("Armed") >= 0);

        // renaming in the document is enough to change the compiled parameter table
        blueprint.renameVariable(blueprint.variable("Armed"), "Ready");
        var renamed = compile(helper, blueprint, "params after rename").params();
        assertTrue(helper, "renamed parameter present", renamed.slotOf("Ready") >= 0);
        assertTrue(helper, "old name gone", renamed.slotOf("Armed") < 0);
        helper.succeed();
    }

    /**
     * Fixed nodes must stay delete-protected AFTER a load, at every nesting level. The trap this
     * guards: {@code deserializeAdditionalNBT} clears {@code nodeModels} and rebuilds every node,
     * so a protection check written against a model reference captured at construction time
     * compares against an orphan and silently allows the delete.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void fixedNodesStayProtectedAfterLoad(GameTestHelper helper) {
        AnimationBlueprint loaded = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(buildVariableDrivenBlueprint(helper)));

        AnimGraph main = loaded.mainGraph();
        assertTrue(
                helper,
                "main graph protects its Output Pose",
                !canDelete(main, findCustom(main.graphModel, OutputPoseEditorNode.class)));

        StateMachineNodeModel smNode = findModel(main.graphModel, StateMachineNodeModel.class);
        var smModel = (AnimStateMachineGraphModel) smNode.getSubgraphModel();
        AnimStateMachineGraph smGraph = (AnimStateMachineGraph) smModel.getGraph();
        assertTrue(
                helper,
                "state machine protects its Entry",
                !canDelete(smGraph, findCustom(smModel, EntryEditorNode.class)));

        // a state BODY is a nested AnimGraph — the level that was never re-ensured on load
        for (var node : smModel.getNodeModels()) {
            if (!(node instanceof StateNodeModel state)) {
                continue;
            }
            var body = state.getSubgraphModel();
            AnimGraph bodyGraph = (AnimGraph) ((CustomGraphModelImpl) body).getGraph();
            assertTrue(
                    helper,
                    "state body protects its Output Pose",
                    !canDelete(bodyGraph, findCustom(body, OutputPoseEditorNode.class)));
        }

        WireModel transition = findTransition(smModel);
        var ruleModel = (CustomGraphModelImpl) smModel.ruleGraphFor(transition.getUid());
        TransitionRuleGraph ruleGraph = (TransitionRuleGraph) ruleModel.getGraph();
        assertTrue(
                helper,
                "rule graph protects its Result",
                !canDelete(ruleGraph, findCustom(ruleModel, RuleResultEditorNode.class)));
        helper.succeed();
    }

    /**
     * A transition's rule graph is owned by the transition. Deleting the wire must release the
     * nested rule graph too, or every discarded transition stays in the asset forever —
     * re-serialized on each save and re-instantiated on each load.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void deletingATransitionReleasesItsRuleGraph(GameTestHelper helper) {
        AnimGraph root = buildStateMachineGraph(helper);
        StateMachineNodeModel smNode = findModel(root.graphModel, StateMachineNodeModel.class);
        var smModel = (AnimStateMachineGraphModel) smNode.getSubgraphModel();
        WireModel transition = findTransition(smModel);
        assertTrue(helper, "transition exists up front", transition != null);
        GraphModel rule = smModel.ruleGraphFor(transition.getUid());
        assertTrue(helper, "rule graph exists up front", rule != null);
        UUID ruleUid = rule.getUid();

        smModel.deleteElements(List.of(transition));

        assertTrue(helper, "wire → rule mapping released", smModel.ruleGraphFor(transition.getUid()) == null);
        assertTrue(
                helper, "rule subgraph released from localSubGraphs", smModel.findLocalSubgraphByUid(ruleUid) == null);
        helper.succeed();
    }

    /**
     * Every number an author types on a node survives editor → IR → solver. That trip once broke silently:
     * {@code exportedOptions()} copied options through {@code readStringOption}, which returns its fallback for
     * anything that is not a String, so a physics bone's whole settings block reached the IR as {@code ""} and the
     * compiler filled in its own defaults. The tail still swung, and no assertion looked at a value, only at motion.
     * So this asserts the values on the node the compiler built, for every type the route carries: floats, ints,
     * booleans, an enum by name, bones, three vectors and the three packed lists.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNodesOwnOptionsReachTheCompiledNode(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel seq = addNode(model, SequencePlayerEditorNode.class);
        setOption(seq, "clip", "a");
        NodeModel bone = addNode(model, AnimDynamicsEditorNode.class);
        // ---- Setup ----
        setOption(bone, "rootBone", BoneName.of("spine"));
        setOption(bone, "tipBone", BoneName.of("head"));
        setOption(bone, "chain", false);
        setOption(bone, "simulationSpace", "BoneRelative");
        setOption(bone, "relativeSpaceBone", BoneName.of("root"));
        // ---- Physics Parameters ----
        setOption(bone, "doUpdate", false);
        setOption(bone, "gravityScale", 0.25f);
        setOption(bone, "useGravityOverride", true);
        setOption(bone, "gravityOverride", new Vector3f(1f, -2f, 3f));
        setOption(bone, "gravityOverrideInSimSpace", true);
        setOption(bone, "linearSpringConstant", 7f);
        setOption(bone, "angularSpringConstant", 41f);
        setOption(bone, "angularBiasOverride", 0.45f);
        setOption(bone, "externalForce", new Vector3f(0f, 0f, 3f));
        // ---- Wind ----
        setOption(bone, "enableWind", true);
        setOption(bone, "windScale", 2.5f);
        setOption(bone, "componentLinearVelScale", 0.5f);
        setOption(bone, "externalAngularVelocity", new Vector3f(0f, 4f, 0f));
        setOption(bone, "maxAngularVelocity", 12f);
        setOption(bone, "maxAngularAcceleration", 34f);
        setOption(bone, "substepHz", 90);
        // ---- the lists ----
        var rootBody = new AnimPhysBodyDefinition();
        rootBody.boundBone = BoneName.of("spine");
        rootBody.coneAngle = 37f;
        rootBody.sphereCollisionRadius = 0.09f;
        var tipBody = new AnimPhysBodyDefinition();
        tipBody.boundBone = BoneName.of("head");
        tipBody.angularConstraintType = AnimPhysAngularConstraintType.Angular;
        tipBody.twistAxis = AnimPhysTwistAxis.AxisZ;
        tipBody.angularLimitsMin.set(-10f, -20f, -30f);
        tipBody.angularLimitsMax.set(10f, 20f, 30f);
        tipBody.linearYLimitType = AnimPhysLinearConstraintType.Free;
        tipBody.linearAxesMin.set(0f, 0f, -0.1f);
        tipBody.linearAxesMax.set(0f, 0f, 0.2f);
        tipBody.boxExtents.set(0.1f, 0.2f, 0.3f);
        tipBody.localJointOffset.set(0f, -0.15f, 0f);
        tipBody.collisionType = AnimPhysCollisionType.InnerSphere;
        setOption(bone, "bodies", AnimPhysBodyDefinition.write(rootBody) + ";" + AnimPhysBodyDefinition.write(tipBody));
        setOption(bone, "sphericalLimits", "spine|0,0.5,0|0.75|false");
        setOption(bone, "planarLimits", "spine|0,-0.3,0|0,1,0");
        // ---- Alpha and Performance, the categories every skeletal control has ----
        setOption(bone, "alphaInputType", "Curve");
        setOption(bone, "alphaCurveName", "CapeOn");
        setOption(bone, "alphaScaleBiasClamp/clampMin", 0.25f);
        setOption(bone, "lodThreshold", 3);
        wire(model, seq, "pose", bone, "source");
        wire(model, bone, "pose", output, "result");

        // Through NBT first, which is how every real graph arrives: an option typed as something the toolkit has no
        // built-in serializer for (the bone fields) comes back empty from disk unless its codec is wired in, and the
        // in-memory graph would never show it
        CompiledAnimGraph compiled = compile(helper, blueprint(roundTrip(graph)), "anim dynamics options");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
        assertTrue(
                helper,
                "the compiled graph has the anim dynamics node",
                !instance.animDynamicsNodes().isEmpty());
        var node = instance.animDynamicsNodes().get(0);
        var settings = node.settings();
        var defaults = new AnimDynamicsSettings();
        // ---- Setup ----
        assertEq(helper, "the root bone arrived", "spine", node.rootBone());
        assertEq(helper, "the tip bone arrived", "head", node.tipBone());
        assertTrue(helper, "bChain arrived (a boolean)", !settings.chain);
        assertTrue(
                helper,
                "the simulation space arrived (an enum, by name)",
                settings.simulationSpace == AnimPhysSimSpaceType.BoneRelative);
        assertEq(helper, "the relative space bone arrived", "root", settings.relativeSpaceBone.name());
        // ---- Physics Parameters ----
        assertTrue(helper, "bDoUpdate arrived", !settings.doUpdate);
        assertTrue(helper, "and bDoEval, untouched, keeps its default", settings.doEval == defaults.doEval);
        assertEq(helper, "gravity scale arrived", 0.25f, settings.gravityScale, EPS);
        assertTrue(helper, "bUseGravityOverride arrived", settings.useGravityOverride);
        assertEq(helper, "the gravity override arrived as a vector", -2f, settings.gravityOverride.y, EPS);
        assertTrue(helper, "bGravityOverrideInSimSpace arrived", settings.gravityOverrideInSimSpace);
        assertEq(helper, "the linear spring arrived", 7f, settings.linearSpringConstant, EPS);
        assertEq(helper, "stiffness arrived", 41f, settings.angularSpringConstant, EPS);
        assertEq(helper, "the angular bias override arrived", 0.45f, settings.angularBiasOverride, EPS);
        assertEq(
                helper,
                "and a number nobody touched keeps the solver's default",
                defaults.angularDamping,
                settings.angularDamping,
                EPS);
        assertEq(helper, "the external force arrived as a vector", 3f, settings.externalForce.z, EPS);
        // ---- Wind ----
        assertTrue(helper, "bEnableWind arrived", settings.enableWind);
        assertEq(helper, "the wind scale arrived", 2.5f, settings.windScale, EPS);
        assertEq(helper, "the velocity scale arrived", 0.5f, settings.componentLinearVelScale, EPS);
        assertEq(
                helper,
                "the external angular velocity arrived as a vector",
                4f,
                settings.externalAngularVelocity.y,
                EPS);
        assertEq(helper, "the max angular velocity arrived", 12f, settings.maxAngularVelocity, EPS);
        assertEq(helper, "the max angular acceleration arrived", 34f, settings.maxAngularAcceleration, EPS);
        assertEq(helper, "the substep rate arrived (an int)", 90, settings.substepHz);
        // ---- the lists ----
        assertEq(helper, "both body rows were parsed", 2, node.bodies().size());
        var root = node.bodies().get(0);
        var tip = node.bodies().get(1);
        assertEq(helper, "the root row keeps its bone", "spine", root.boundBone.name());
        assertEq(helper, "and its cone angle", 37f, root.coneAngle, EPS);
        assertEq(helper, "and its radius", 0.09f, root.sphereCollisionRadius, EPS);
        assertTrue(
                helper,
                "the tip row's angular type arrived",
                tip.angularConstraintType == AnimPhysAngularConstraintType.Angular);
        assertTrue(helper, "and its twist axis", tip.twistAxis == AnimPhysTwistAxis.AxisZ);
        assertEq(helper, "and its angular limits", -20f, tip.angularLimitsMin.y, EPS);
        assertEq(helper, "…both ends", 30f, tip.angularLimitsMax.z, EPS);
        assertTrue(helper, "and its free Y axis", tip.linearYLimitType == AnimPhysLinearConstraintType.Free);
        assertTrue(helper, "while X stays limited", tip.linearXLimitType == AnimPhysLinearConstraintType.Limited);
        assertEq(helper, "and its linear range", 0.2f, tip.linearAxesMax.z, EPS);
        assertEq(helper, "and its box", 0.3f, tip.boxExtents.z, EPS);
        assertEq(helper, "and its joint offset", -0.15f, tip.localJointOffset.y, EPS);
        assertTrue(helper, "and its collision type", tip.collisionType == AnimPhysCollisionType.InnerSphere);
        assertEq(helper, "the limit row was parsed", 1, node.sphericalLimits().size());
        assertEq(helper, "with its radius", 0.75f, node.sphericalLimits().get(0).radius, EPS);
        assertEq(helper, "the plane row was parsed", 1, node.planarLimits().size());
        assertEq(helper, "with its normal", 1f, node.planarLimits().get(0).normal.y, EPS);
        // ---- Alpha and Performance ----
        assertTrue(helper, "the alpha input type arrived", node.alpha().alphaInputType == AlphaInputType.Curve);
        assertEq(helper, "the alpha curve arrived", "CapeOn", node.alpha().alphaCurveName);
        assertEq(helper, "and its clamp", 0.25f, node.alpha().alphaScaleBiasClamp.clampMin, EPS);
        assertEq(helper, "the LOD threshold arrived (an int)", 3, node.alpha().lodThreshold);
        helper.succeed();
    }

    /**
     * Every Anim Dynamics property an author can set is somewhere they can find it, and says what it does. The node
     * was once reported unusable (array groups nobody could place, no tips on anything) while every other test was
     * green: a property can reach the solver (the test above) without being reachable, named or explained. So every
     * field of {@code AnimDynamicsSettings} is in exactly one Inspector category, every field of it and of
     * {@code AnimPhysBodyDefinition} carries a {@code name} and {@code tips} the lang file resolves, and so does every
     * category.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyAnimDynamicsPropertyIsInACategoryWithTips(GameTestHelper helper) {
        Set<String> named = langKeys(helper);
        assertTrue(helper, "the lang file was readable", named.size() > 100);
        List<String> inCategories = AnimDynamicsEditorNode.settingsFields();
        for (var field : AnimDynamicsSettings.class.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            assertEq(helper, "AnimDynamicsSettings." + field.getName() + " is in exactly one category", 1, (int)
                    inCategories.stream().filter(field.getName()::equals).count());
            assertNamedAndExplained(helper, named, "AnimDynamicsSettings." + field.getName(), field);
        }
        assertEq(helper, "and every category row is a property", inCategories.size(), (int)
                inCategories.stream().distinct().count());
        for (var field : AnimPhysBodyDefinition.class.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())
                    // the row's title, kept in step with the chain rather than typed — see BodyListConfigurator
                    || field.getName().equals("boundBone")) {
                continue;
            }
            assertNamedAndExplained(helper, named, "AnimPhysBodyDefinition." + field.getName(), field);
        }
        for (String category : AnimDynamicsEditorNode.categoryLabels()) {
            assertTrue(helper, "the category " + category + " has a name", named.contains(category));
            assertTrue(helper, "the category " + category + " says what it is for", named.contains(category + ".tips"));
        }
        helper.succeed();
    }

    /**
     * Every option a skeletal control declares survives editor → NBT → IR → compiled node, nested ids included
     * ({@code alphaScaleBiasClamp/clampMin}): the shared alpha table is read back by reflection on both sides
     * ({@code SettingsRows} / {@code SettingsOptions}), and a field the two walks disagree about would compile to its
     * default without a word — the silent failure the Anim Dynamics test above exists for.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObserveBonesOptionsReachTheCompiledNode(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel seq = addNode(model, SequencePlayerEditorNode.class);
        setOption(seq, "clip", "a");
        NodeModel observe = addNode(model, ObserveBoneEditorNode.class);
        // ---- the node's own ----
        setOption(observe, "bone", BoneName.of("spine"));
        setOption(observe, "displaySpace", "ParentBoneSpace");
        setOption(observe, "relativeToRefPose", true);
        // ---- the shared alpha table, one of every kind it holds ----
        setOption(observe, "alphaInputType", "Curve");
        setOption(observe, "alphaCurveName", "FootIK");
        setOption(observe, "alphaScaleBias/scale", 0.5f);
        setOption(observe, "alphaBoolBlend/blendOutTime", 0.35f);
        setOption(observe, "alphaBoolBlend/blendOption", "CUBIC_IN_OUT");
        var drawn = new RichCurve();
        drawn.addKey(0f, 0f);
        drawn.addKey(0.5f, 0.9f);
        drawn.addKey(1f, 1f);
        setOption(observe, "alphaBoolBlend/customCurve", RichCurveCodec.toText(drawn));
        setOption(observe, "alphaScaleBiasClamp/clampResult", true);
        setOption(observe, "alphaScaleBiasClamp/clampMin", 0.25f);
        setOption(observe, "alphaScaleBiasClamp/interpSpeedDecreasing", 3f);
        setOption(observe, "lodThreshold", 2);
        wire(model, seq, "pose", observe, "source");
        wire(model, observe, "pose", output, "result");

        CompiledAnimGraph compiled = compile(helper, blueprint(roundTrip(graph)), "observe bone options");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
        var nodes = instance.nodesOf(ObserveBoneNode.class);
        assertEq(helper, "the compiled graph has the observe bone node", 1, nodes.size());
        var node = nodes.getFirst();
        var alpha = node.alpha();
        var defaults = new SkeletalControlAlpha();
        assertEq(helper, "the bone arrived", "spine", node.bone());
        assertTrue(
                helper,
                "the display space arrived (an enum, by name)",
                node.displaySpace() == BoneControlSpace.ParentBoneSpace);
        assertTrue(helper, "the ref-pose switch arrived", node.relativeToRefPose());
        assertTrue(helper, "the alpha input type arrived", alpha.alphaInputType == AlphaInputType.Curve);
        assertEq(helper, "the curve name arrived (a String)", "FootIK", alpha.alphaCurveName);
        assertEq(helper, "a nested float arrived", 0.5f, alpha.alphaScaleBias.scale, EPS);
        assertEq(helper, "and one two tables over", 0.35f, alpha.alphaBoolBlend.blendOutTime, EPS);
        assertTrue(helper, "a nested enum arrived", alpha.alphaBoolBlend.blendOption == AlphaBlendOption.CUBIC_IN_OUT);
        assertTrue(helper, "a drawn curve arrived, key for key", alpha.alphaBoolBlend.customCurve.equals(drawn));
        assertTrue(helper, "a nested boolean arrived", alpha.alphaScaleBiasClamp.clampResult);
        assertEq(helper, "and the number beside it", 0.25f, alpha.alphaScaleBiasClamp.clampMin, EPS);
        assertEq(helper, "and a speed", 3f, alpha.alphaScaleBiasClamp.interpSpeedDecreasing, EPS);
        assertEq(
                helper,
                "a number nobody touched keeps its default",
                defaults.alphaScaleBiasClamp.interpSpeedIncreasing,
                alpha.alphaScaleBiasClamp.interpSpeedIncreasing,
                EPS);
        assertEq(helper, "the LOD threshold arrived (an int)", 2, alpha.lodThreshold);
        helper.succeed();
    }

    /**
     * The same guarantee the Anim Dynamics panel has, for every skeletal control: each field of
     * the shared alpha table and of the node's own settings — nested tables walked — is named and
     * explained in the lang file, every enum it offers has a translated choice, every category and
     * every readout row is titled and explained, and every option id the shared table produces is
     * an option the node actually declares.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everySkeletalControlPropertyIsNamedAndExplained(GameTestHelper helper) {
        Set<String> named = langKeys(helper);
        assertTrue(helper, "the lang file was readable", named.size() > 100);
        assertTableNamedAndExplained(helper, named, "SkeletalControlAlpha", SkeletalControlAlpha.class);
        assertTableNamedAndExplained(helper, named, "ObserveBoneSettings", ObserveBoneSettings.class);
        for (var type : AlphaInputType.values()) {
            assertTrue(
                    helper,
                    "alpha input type " + type + " has a translated choice",
                    named.contains("es.skeletal_control.alpha_input_type." + type.name()));
        }
        for (var space : BoneControlSpace.values()) {
            assertTrue(
                    helper,
                    "display space " + space + " has a translated choice",
                    named.contains("es.observe_bone.display_space." + space.name()));
        }
        for (String key : List.of(
                SkeletalControlEditorNode.ALPHA_CATEGORY,
                SkeletalControlEditorNode.PERFORMANCE_CATEGORY,
                ObserveBoneEditorNode.SKELETAL_CONTROL_CATEGORY,
                ObserveBoneEditorNode.OBSERVED_CATEGORY,
                "es.observe_bone.translation",
                "es.observe_bone.rotation",
                "es.observe_bone.scale")) {
            assertTrue(helper, key + " has a name", named.contains(key));
            assertTrue(helper, key + " says what it is for", named.contains(key + ".tips"));
        }
        for (String key : List.of(
                "es.node.observe_bone",
                "es.node.observe_bone.named",
                "es.node.port.enabled",
                "es.node.option.bone_to_observe",
                "es.observe_bone.bone_to_observe.tips",
                "es.gizmo.observe_bone",
                "es.rig.check.bone_missing")) {
            assertTrue(helper, key + " is in the lang file", named.contains(key));
        }
        // every shared option id is an option the node declares — the two reflective walks agree
        var shared = SkeletalControlEditorNode.sharedOptionIds();
        assertTrue(
                helper,
                "the shared table produces nested ids: " + shared,
                shared.contains("alphaScaleBiasClamp/clampMin") && shared.contains("alphaBoolBlend/customCurve"));
        AnimGraph graph = new AnimGraph(true);
        NodeModel observe = addNode(graph.graphModel, ObserveBoneEditorNode.class);
        var node = (AnimEditorNode) ((ICustomNodeModel) observe).getNode();
        for (String id : shared) {
            assertTrue(helper, "the node declares the option " + id, node.getNodeOptionById(id) != null);
        }
        for (String id : node.exportedOptions()) {
            assertTrue(helper, "every exported option is declared: " + id, node.getNodeOptionById(id) != null);
        }
        helper.succeed();
    }

    /**
     * The alpha pin follows the input type — Unreal's {@code CustomizePinData}: {@code Float}
     * shows {@code alpha}, {@code Bool} shows {@code enabled}, {@code Curve} shows neither (the curve
     * name is an option). Changing the type re-defines the node, which is what makes the pins move.
     * Tested on Modify Bone, the first control with an alpha at all; Observe Bone hides its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAlphaPinFollowsTheInputType(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel modify = addNode(graph.graphModel, ModifyBoneEditorNode.class);
        assertTrue(helper, "Float: an alpha pin", modify.getInputsById().containsKey("alpha"));
        assertTrue(helper, "and no enabled pin", !modify.getInputsById().containsKey("enabled"));
        AnimEditorNode.writeOption(modify, "alphaInputType", "Bool");
        assertTrue(helper, "Bool: an enabled pin", modify.getInputsById().containsKey("enabled"));
        assertTrue(helper, "and no alpha pin", !modify.getInputsById().containsKey("alpha"));
        AnimEditorNode.writeOption(modify, "alphaInputType", "Curve");
        assertTrue(
                helper,
                "Curve: neither",
                !modify.getInputsById().containsKey("alpha")
                        && !modify.getInputsById().containsKey("enabled"));
        AnimEditorNode.writeOption(modify, "alphaInputType", "Float");
        assertTrue(helper, "and back", modify.getInputsById().containsKey("alpha"));
        // the three vector pins are there whatever the type
        assertTrue(
                helper,
                "the vector pins",
                modify.getInputsById().containsKey("translation")
                        && modify.getInputsById().containsKey("rotation")
                        && modify.getInputsById().containsKey("scale"));
        NodeModel observe = addNode(graph.graphModel, ObserveBoneEditorNode.class);
        assertTrue(
                helper,
                "Observe Bone has no alpha pin of any kind",
                !observe.getInputsById().containsKey("alpha")
                        && !observe.getInputsById().containsKey("enabled"));
        helper.succeed();
    }

    /**
     * The three IK nodes' options survive editor → NBT → IR → compiled node, vector pin defaults included (they travel
     * as three floats and were once dropped by the pin-constant export). Bones typed as {@code BoneName} in a settings
     * table, a packed list of leg rows, and the shin-tail extension all ride the same path.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theIKNodesOptionsReachTheCompiledNodes(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel seq = addNode(model, SequencePlayerEditorNode.class);
        setOption(seq, "clip", "a");
        NodeModel modify = addNode(model, ModifyBoneEditorNode.class);
        setOption(modify, "bone", BoneName.of("arm"));
        setOption(modify, "translationMode", "Replace");
        setOption(modify, "translationSpace", "BoneSpace");
        setOption(modify, "scaleMode", "Additive");
        setInputConstant(modify, "translation", new Vector3f(0.1f, 0.2f, 0.3f));
        NodeModel ik = addNode(model, TwoBoneIKEditorNode.class);
        setOption(ik, "ikBone", BoneName.of("arm"));
        setOption(ik, "lowerBone", BoneName.of("spine"));
        setOption(ik, "effectorLocationSpace", "BoneSpace");
        setOption(ik, "effectorTarget", BoneName.of("root"));
        setOption(ik, "allowStretching", true);
        setOption(ik, "maxStretchScale", 1.5f);
        setOption(ik, "allowTwist", false);
        setOption(ik, "twistAxis", new Vector3f(0f, 0f, 1f));
        setInputConstant(ik, "effectorLocation", new Vector3f(0.3f, 0.2f, 0f));
        NodeModel legs = addNode(model, LegIKEditorNode.class);
        setOption(legs, "reachPrecision", 0.01f);
        setOption(legs, "softPercentLength", 0.97f);
        var left = new LegIKDefinition();
        left.ikFootBone = BoneName.of("ik_l");
        left.fkFootBone = BoneName.of("foot_l");
        left.hingeRotationAxis = BoneAxis.X;
        left.minRotationAngle = 20f;
        var right = new LegIKDefinition();
        right.ikFootBone = BoneName.of("ik_r");
        right.fkFootBone = BoneName.of("ik_r");
        right.lowerBone = BoneName.of("shin_r");
        right.enableKneeTwistCorrection = false;
        right.twistOffsetCurveName = "KneeTwist";
        ((LegIKEditorNode) ((ICustomNodeModel) legs).getNode()).setLegs(List.of(left, right));
        wire(model, seq, "pose", modify, "source");
        wire(model, modify, "pose", ik, "source");
        wire(model, ik, "pose", legs, "source");
        wire(model, legs, "pose", output, "result");

        CompiledAnimGraph compiled = compile(helper, blueprint(roundTrip(graph)), "ik node options");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
        instance.update(0.1f);

        var modifyNode = instance.nodesOf(ModifyBoneNode.class).getFirst();
        assertEq(helper, "the bone arrived", "arm", modifyNode.bone());
        assertTrue(
                helper,
                "the translation mode arrived",
                modifyNode.settings().translationMode == BoneModificationMode.Replace);
        assertTrue(
                helper,
                "the translation space arrived",
                modifyNode.settings().translationSpace == BoneControlSpace.BoneSpace);
        assertTrue(helper, "the scale mode arrived", modifyNode.settings().scaleMode == BoneModificationMode.Additive);
        var translation = modifyNode.lastTranslation(instance, new Vector3f());
        assertEq(helper, "the vector pin's default arrived: x", 0.1f, translation.x, EPS);
        assertEq(helper, "…y", 0.2f, translation.y, EPS);
        assertEq(helper, "…z", 0.3f, translation.z, EPS);

        var ikNode = instance.nodesOf(TwoBoneIKNode.class).getFirst();
        assertEq(helper, "the IK bone arrived", "arm", ikNode.ikBone());
        assertEq(helper, "the lower bone arrived", "spine", ikNode.lowerBone());
        assertTrue(
                helper,
                "the effector space arrived",
                ikNode.settings().effectorLocationSpace == BoneControlSpace.BoneSpace);
        assertEq(
                helper,
                "a BoneName in a settings table arrived",
                "root",
                ikNode.settings().effectorTarget.name());
        assertTrue(helper, "stretching arrived", ikNode.settings().allowStretching);
        assertEq(helper, "and its scale", 1.5f, ikNode.settings().maxStretchScale, EPS);
        assertTrue(helper, "allow twist arrived", !ikNode.settings().allowTwist);
        assertEq(helper, "a vector in a settings table arrived", 1f, ikNode.settings().twistAxis.z, EPS);

        var legNode = instance.nodesOf(LegIKNode.class).getFirst();
        assertEq(helper, "reach precision arrived", 0.01f, legNode.settings().reachPrecision, EPS);
        assertEq(helper, "soft percent arrived", 0.97f, legNode.settings().softPercentLength, EPS);
        assertEq(helper, "both legs arrived", 2, legNode.legs().size());
        assertEq(
                helper,
                "the left leg's goal",
                "ik_l",
                legNode.legs().get(0).ikFootBone.name());
        assertTrue(
                helper, "and its hinge axis (an enum in a row)", legNode.legs().get(0).hingeRotationAxis == BoneAxis.X);
        assertEq(helper, "and its angle", 20f, legNode.legs().get(0).minRotationAngle, EPS);
        assertEq(
                helper,
                "the right leg's shin",
                "shin_r",
                legNode.legs().get(1).lowerBone.name());
        assertTrue(
                helper, "and its switched-off twist correction", !legNode.legs().get(1).enableKneeTwistCorrection);
        assertEq(helper, "and its curve", "KneeTwist", legNode.legs().get(1).twistOffsetCurveName);
        assertEq(
                helper,
                "a number nobody touched keeps its default",
                2,
                legNode.legs().get(1).numBonesInLimb);
        helper.succeed();
    }

    /**
     * Each of these nodes lists its settings class's top-level fields by hand, while the compiler reads the same class
     * reflectively. The two drift silently: add a {@code @Configurable} field and forget the list, and there is no
     * Inspector row, the option is never persisted and the compiler reads the default forever, with no error anywhere.
     * Anim Dynamics has its own gate ({@code everyAnimDynamicsPropertyIsInACategoryWithTips}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everySkeletalControlSettingsFieldHasAHomeInTheInspector(GameTestHelper helper) {
        assertEveryFieldListed(
                helper, "ObserveBoneSettings", ObserveBoneSettings.class, ObserveBoneEditorNode.settingsFields());
        assertEveryFieldListed(
                helper, "ModifyBoneSettings", ModifyBoneSettings.class, ModifyBoneEditorNode.settingsFields());
        assertEveryFieldListed(
                helper, "TwoBoneIKSettings", TwoBoneIKSettings.class, TwoBoneIKEditorNode.settingsFields());
        assertEveryFieldListed(helper, "LegIKSettings", LegIKSettings.class, LegIKEditorNode.settingsFields());
        assertEveryFieldListed(helper, "FabrikSettings", FabrikSettings.class, FabrikEditorNode.settingsFields());
        assertEveryFieldListed(helper, "CcdIkSettings", CcdIkSettings.class, CcdIkEditorNode.settingsFields());
        assertEveryFieldListed(helper, "SplineIkSettings", SplineIkSettings.class, SplineIkEditorNode.settingsFields());
        assertEveryFieldListed(helper, "LookAtSettings", LookAtSettings.class, LookAtEditorNode.settingsFields());
        assertEveryFieldListed(
                helper, "FootPlacementSettings", FootPlacementSettings.class, FootPlacementEditorNode.settingsFields());
        assertEveryFieldListed(
                helper, "StrideWarpingSettings", StrideWarpingSettings.class, StrideWarpingEditorNode.settingsFields());
        assertEveryControlDiscovered(helper);
        helper.succeed();
    }

    /**
     * The same guarantee for every skeletal control in the registry, found rather than listed: the list above is what
     * its author remembered, and an eleventh control once shipped with no row check while the suite stayed green.
     *
     * <p>It relies on the convention all of them follow: a control with a settings table holds it in a
     * {@code static DEFAULTS} field and lists its fields from a {@code static settingsFields()}. A control with no
     * table (Apply Limits, nothing but a row list) has neither and is skipped; a control with one and not the other is
     * the mistake this catches.
     */
    private static void assertEveryControlDiscovered(GameTestHelper helper) {
        int checked = 0;
        for (Class<?> nodeClass : AnimGraph.NODE_REGISTRY.getNodeClasses()) {
            if (!SkeletalControlEditorNode.class.isAssignableFrom(nodeClass)) {
                continue;
            }
            java.lang.reflect.Field defaults = null;
            for (var field : nodeClass.getDeclaredFields()) {
                if ("DEFAULTS".equals(field.getName()) && java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    defaults = field;
                }
            }
            java.lang.reflect.Method fields = null;
            try {
                fields = nodeClass.getDeclaredMethod("settingsFields");
            } catch (NoSuchMethodException ignored) {
                // a control with no settings table — see the note above
            }
            if (defaults == null && fields == null) {
                continue;
            }
            assertTrue(
                    helper,
                    nodeClass.getSimpleName() + " has a DEFAULTS table and a settingsFields() listing it, or neither",
                    defaults != null && fields != null);
            try {
                @SuppressWarnings("unchecked")
                List<String> listed = (List<String>) fields.invoke(null);
                assertEveryFieldListed(helper, nodeClass.getSimpleName(), defaults.getType(), listed);
                checked++;
            } catch (ReflectiveOperationException e) {
                assertTrue(helper, nodeClass.getSimpleName() + " settingsFields() is readable: " + e, false);
            }
        }
        // A registry that answered with nothing would pass every assertion above.
        assertTrue(helper, "the registry actually held skeletal controls to check, found " + checked, checked >= 10);
    }

    /** Both directions: every field of the class is listed once, and every name listed is a field. */
    private static void assertEveryFieldListed(
            GameTestHelper helper, String label, Class<?> settings, List<String> listed) {
        Set<String> fields = new LinkedHashSet<>();
        for (var field : settings.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            fields.add(field.getName());
            assertEq(helper, label + "." + field.getName() + " has a row in exactly one category", 1, (int)
                    listed.stream().filter(field.getName()::equals).count());
        }
        assertTrue(helper, label + " has fields to check", !fields.isEmpty());
        for (String name : listed) {
            assertTrue(helper, label + " has no field called " + name, fields.contains(name));
        }
    }

    /** The same guarantee as for Observe Bone, for the three IK-line nodes' tables, categories and enums. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyIKPropertyIsNamedAndExplained(GameTestHelper helper) {
        Set<String> named = langKeys(helper);
        assertTableNamedAndExplained(helper, named, "ModifyBoneSettings", ModifyBoneSettings.class);
        assertTableNamedAndExplained(helper, named, "TwoBoneIKSettings", TwoBoneIKSettings.class);
        assertTableNamedAndExplained(helper, named, "LegIKSettings", LegIKSettings.class);
        assertTableNamedAndExplained(helper, named, "LegIKDefinition", LegIKDefinition.class);
        assertTableNamedAndExplained(helper, named, "FabrikSettings", FabrikSettings.class);
        assertTableNamedAndExplained(helper, named, "CcdIkSettings", CcdIkSettings.class);
        assertTableNamedAndExplained(helper, named, "SplineIkSettings", SplineIkSettings.class);
        // The two row types have no settings class of their own, so `assertEveryFieldListed` cannot reach them; this
        // is the only guard they get.
        assertTableNamedAndExplained(helper, named, "AngularRangeLimit", AngularRangeLimit.class);
        assertTableNamedAndExplained(helper, named, "SplineControlPoint", SplineControlPoint.class);
        assertTableNamedAndExplained(helper, named, "OrientationWarpingSettings", OrientationWarpingSettings.class);
        assertTableNamedAndExplained(helper, named, "WarpBoneRow", WarpBoneRow.class);
        for (String key : List.of(
                ModifyBoneEditorNode.TRANSLATION_CATEGORY,
                ModifyBoneEditorNode.ROTATION_CATEGORY,
                ModifyBoneEditorNode.SCALE_CATEGORY,
                TwoBoneIKEditorNode.IK_CATEGORY,
                TwoBoneIKEditorNode.EFFECTOR_CATEGORY,
                TwoBoneIKEditorNode.JOINT_TARGET_CATEGORY,
                LegIKEditorNode.SETTINGS_CATEGORY,
                LegIKEditorNode.LEGS_CATEGORY,
                FabrikEditorNode.EFFECTOR_CATEGORY,
                FabrikEditorNode.SOLVER_CATEGORY,
                CcdIkEditorNode.EFFECTOR_CATEGORY,
                CcdIkEditorNode.SOLVER_CATEGORY,
                ApplyLimitsEditorNode.LIMITS_CATEGORY,
                SplineIkEditorNode.CURVE_CATEGORY,
                SplineIkEditorNode.TWIST_CATEGORY,
                SplineIkEditorNode.POINTS_CATEGORY,
                "es.leg_ik.leg",
                // Row titles the list editor turns into a tooltip key at runtime (`RowListConfigurator` appends
                // ".tips"), which the lang coverage test's literal scan cannot see.
                "es.apply_limits.limit",
                "es.spline_ik.point",
                "es.orientation_warping.spine_bone",
                "es.orientation_warping.ik_foot_bone",
                OrientationWarpingEditorNode.SETTINGS_CATEGORY,
                OrientationWarpingEditorNode.SPINE_CATEGORY,
                OrientationWarpingEditorNode.FEET_CATEGORY,
                OrientationWarpingEditorNode.INTERP_CATEGORY,
                OrientationWarpingEditorNode.EXPERIMENTAL_CATEGORY)) {
            assertTrue(helper, key + " has a name", named.contains(key));
            assertTrue(helper, key + " says what it is for", named.contains(key + ".tips"));
        }
        for (String key : List.of(
                "es.node.modify_bone",
                "es.node.modify_bone.named",
                "es.node.two_bone_ik",
                "es.node.two_bone_ik.named",
                "es.node.leg_ik",
                "es.node.port.translation",
                "es.node.port.rotation",
                "es.node.port.scale",
                "es.node.port.effector_location",
                "es.node.port.joint_target_location",
                "es.node.option.bone_to_modify",
                "es.modify_bone.bone_to_modify.tips",
                "es.node.option.ik_bone",
                "es.two_bone_ik.ik_bone.tips",
                "es.node.option.lower_bone",
                "es.two_bone_ik.lower_bone.tips",
                "es.node.option.legs",
                "es.gizmo.two_bone_ik",
                "es.gizmo.leg_ik",
                "es.node.fabrik",
                "es.node.fabrik.named",
                "es.node.ccdik",
                "es.node.ccdik.named",
                "es.node.apply_limits",
                "es.node.apply_limits.named",
                "es.node.spline_ik",
                "es.node.spline_ik.named",
                "es.node.option.tip_bone",
                "es.node.option.root_bone",
                "es.node.option.start_bone",
                "es.node.option.end_bone",
                "es.node.option.limits",
                "es.node.option.control_points",
                "es.gizmo.fabrik",
                "es.gizmo.ccdik",
                "es.gizmo.spline_ik",
                // the group names, which LDLib2 translates straight off @NodeAttribute(group=…)
                "pose",
                "skeletal_control")) {
            assertTrue(helper, key + " is in the lang file", named.contains(key));
        }
        // every option a node exports is one it declares, and every declared table field is exported
        AnimGraph graph = new AnimGraph(true);
        for (Class<? extends Node> type : List.of(
                ModifyBoneEditorNode.class,
                TwoBoneIKEditorNode.class,
                LegIKEditorNode.class,
                FabrikEditorNode.class,
                CcdIkEditorNode.class,
                ApplyLimitsEditorNode.class,
                SplineIkEditorNode.class)) {
            var node = (AnimEditorNode) ((ICustomNodeModel) addNode(graph.graphModel, type)).getNode();
            for (String id : node.exportedOptions()) {
                assertTrue(
                        helper,
                        type.getSimpleName() + " declares the option it exports: " + id,
                        node.getNodeOptionById(id) != null);
            }
        }
        helper.succeed();
    }

    /**
     * Foot Placement's options — two bones on the body, an enum, four nested tables joined with
     * {@code /}, and a packed list of leg rows with an optional ball and a curve name — survive
     * editor → NBT → IR → compiled node.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theFootPlacementOptionsReachTheCompiledNode(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel seq = addNode(model, SequencePlayerEditorNode.class);
        setOption(seq, "clip", "a");
        NodeModel feet = addNode(model, FootPlacementEditorNode.class);
        setOption(feet, "pelvisBone", BoneName.of("spine"));
        setOption(feet, "ikFootRootBone", BoneName.of("root"));
        setOption(feet, "plantSpeedMode", "Graph");
        setOption(feet, "plantSettings/lockType", "LockRotation");
        setOption(feet, "plantSettings/unplantRadius", 0.5f);
        setOption(feet, "plantSettings/reconstructWorldPlantFromVelocity", true);
        setOption(feet, "interpolationSettings/floorLinearStiffness", 500f);
        setOption(feet, "interpolationSettings/enableFloorInterpolation", false);
        setOption(feet, "traceSettings/startOffset", -1.25f);
        setOption(feet, "traceSettings/enabled", false);
        setOption(feet, "pelvisSettings/actorMovementCompensationMode", "WorldSpace");
        setOption(feet, "pelvisSettings/disablePelvisCurveName", "NoPelvis");
        var left = new FootPlacementLegDefinition();
        left.fkFootBone = BoneName.of("foot_l");
        left.ikFootBone = BoneName.of("ik_l");
        left.ballBone = BoneName.of("ball_l");
        left.speedCurveName = "FootSpeed_L";
        var right = new FootPlacementLegDefinition();
        right.fkFootBone = BoneName.of("ik_r");
        right.ikFootBone = BoneName.of("ik_r");
        right.lowerBone = BoneName.of("shin_r");
        right.numBonesInLimb = 3;
        right.disableLegCurveName = "NoLeg_R";
        ((FootPlacementEditorNode) ((ICustomNodeModel) feet).getNode()).setLegs(List.of(left, right));
        wire(model, seq, "pose", feet, "source");
        wire(model, feet, "pose", output, "result");

        CompiledAnimGraph compiled = compile(helper, blueprint(roundTrip(graph)), "foot placement options");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
        instance.update(0.1f);

        var node = instance.nodesOf(FootPlacementNode.class).getFirst();
        var settings = node.settings();
        assertEq(helper, "the pelvis arrived", "spine", settings.pelvisBone.name());
        assertEq(helper, "the IK root arrived", "root", settings.ikFootRootBone.name());
        assertTrue(helper, "the speed mode arrived", settings.plantSpeedMode == WarpingEvaluationMode.Graph);
        assertTrue(
                helper,
                "an enum in a nested table arrived",
                settings.plantSettings.lockType == FootPlacementLockType.LockRotation);
        assertEq(helper, "a number in a nested table arrived", 0.5f, settings.plantSettings.unplantRadius, EPS);
        assertTrue(
                helper, "a flag in a nested table arrived", settings.plantSettings.reconstructWorldPlantFromVelocity);
        assertEq(helper, "the second table's number", 500f, settings.interpolationSettings.floorLinearStiffness, EPS);
        assertTrue(helper, "and its flag", !settings.interpolationSettings.enableFloorInterpolation);
        assertEq(helper, "the trace's start offset", -1.25f, settings.traceSettings.startOffset, EPS);
        assertTrue(helper, "and its switch", !settings.traceSettings.enabled);
        assertTrue(
                helper,
                "the pelvis table's enum",
                settings.pelvisSettings.actorMovementCompensationMode == ActorMovementCompensationMode.WorldSpace);
        assertEq(helper, "and its curve", "NoPelvis", settings.pelvisSettings.disablePelvisCurveName);
        assertEq(
                helper,
                "a number nobody touched keeps its default",
                0.35f,
                settings.plantSettings.replantRadiusRatio,
                EPS);
        assertEq(helper, "both legs arrived", 2, node.legs().size());
        assertEq(
                helper,
                "the left leg's ball",
                "ball_l",
                node.legs().get(0).ballBone.name());
        assertEq(helper, "and its speed curve", "FootSpeed_L", node.legs().get(0).speedCurveName);
        assertEq(
                helper,
                "the right leg's shin",
                "shin_r",
                node.legs().get(1).lowerBone.name());
        assertEq(helper, "and its bone count", 3, node.legs().get(1).numBonesInLimb);
        assertEq(helper, "and its curve", "NoLeg_R", node.legs().get(1).disableLegCurveName);
        assertEq(
                helper,
                "the right leg's blank ball stays blank",
                "",
                node.legs().get(1).ballBone.name());
        helper.succeed();
    }

    /** The same guarantee for Foot Placement's tables — nested ones walked — its categories and its enums. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyFootPlacementPropertyIsNamedAndExplained(GameTestHelper helper) {
        Set<String> named = langKeys(helper);
        assertTableNamedAndExplained(helper, named, "FootPlacementSettings", FootPlacementSettings.class);
        assertTableNamedAndExplained(helper, named, "FootPlacementLegDefinition", FootPlacementLegDefinition.class);
        for (String key : List.of(
                FootPlacementEditorNode.SETTINGS_CATEGORY,
                FootPlacementEditorNode.LEGS_CATEGORY,
                FootPlacementEditorNode.PLANT_CATEGORY,
                FootPlacementEditorNode.INTERPOLATION_CATEGORY,
                FootPlacementEditorNode.TRACE_CATEGORY,
                FootPlacementEditorNode.PELVIS_CATEGORY,
                "es.foot_placement.leg")) {
            assertTrue(helper, key + " has a name", named.contains(key));
            assertTrue(helper, key + " says what it is for", named.contains(key + ".tips"));
        }
        for (String key : List.of("es.node.foot_placement", "es.gizmo.foot_placement")) {
            assertTrue(helper, key + " is in the lang file", named.contains(key));
        }
        AnimGraph graph = new AnimGraph(true);
        var node = (AnimEditorNode)
                ((ICustomNodeModel) addNode(graph.graphModel, FootPlacementEditorNode.class)).getNode();
        for (String id : node.exportedOptions()) {
            assertTrue(
                    helper, "Foot Placement declares the option it exports: " + id, node.getNodeOptionById(id) != null);
        }
        assertTrue(
                helper,
                "a nested table's option is exported under its path",
                node.exportedOptions().contains("plantSettings/lockType"));
        helper.succeed();
    }

    /** Look At's options — the bone, a target bone, a nested axis (a vector and a flag), an enum and the location pin — survive the round trip. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theLookAtOptionsReachTheCompiledNode(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel seq = addNode(model, SequencePlayerEditorNode.class);
        setOption(seq, "clip", "a");
        NodeModel look = addNode(model, LookAtEditorNode.class);
        setOption(look, "bone", BoneName.of("arm"));
        setOption(look, "lookAtTarget", BoneName.of("root"));
        setOption(look, "lookAtAxis/axis", new Vector3f(0f, 0f, 1f));
        setOption(look, "lookAtAxis/inLocalSpace", false);
        setOption(look, "useLookUpAxis", true);
        setOption(look, "interpolationType", "Sinusoidal");
        setOption(look, "lookAtClamp", 30f);
        setOption(look, "interpolationTime", 0.25f);
        setInputConstant(look, "lookAtLocation", new Vector3f(0.5f, 0.25f, 0f));
        wire(model, seq, "pose", look, "source");
        wire(model, look, "pose", output, "result");

        CompiledAnimGraph compiled = compile(helper, blueprint(roundTrip(graph)), "look at options");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
        instance.update(0.1f);

        var node = instance.nodesOf(LookAtNode.class).getFirst();
        assertEq(helper, "the bone arrived", "arm", node.boneToModify());
        assertEq(
                helper,
                "the target arrived",
                "root",
                node.settings().lookAtTarget.name());
        assertEq(helper, "a vector in a nested table arrived", 1f, node.settings().lookAtAxis.axis.z, EPS);
        assertTrue(helper, "and its flag", !node.settings().lookAtAxis.inLocalSpace);
        assertTrue(helper, "the other axis keeps its default", node.settings().lookUpAxis.inLocalSpace);
        assertTrue(helper, "the look-up switch", node.settings().useLookUpAxis);
        assertTrue(helper, "the easing arrived", node.settings().interpolationType == InterpolationBlend.Sinusoidal);
        assertEq(helper, "the clamp", 30f, node.settings().lookAtClamp, EPS);
        assertEq(helper, "the time", 0.25f, node.settings().interpolationTime, EPS);
        var location = node.lastLocation(instance, new Vector3f());
        assertEq(helper, "the pin's default arrived: x", 0.5f, location.x, EPS);
        assertEq(helper, "…y", 0.25f, location.y, EPS);
        helper.succeed();
    }

    /** The same guarantee for Look At's table — its nested axes walked — its categories, enum and gizmo. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyLookAtPropertyIsNamedAndExplained(GameTestHelper helper) {
        Set<String> named = langKeys(helper);
        assertTableNamedAndExplained(helper, named, "LookAtSettings", LookAtSettings.class);
        for (String key : List.of(LookAtEditorNode.TARGET_CATEGORY, LookAtEditorNode.CONTROL_CATEGORY)) {
            assertTrue(helper, key + " has a name", named.contains(key));
            assertTrue(helper, key + " says what it is for", named.contains(key + ".tips"));
        }
        for (String key : List.of(
                "es.node.look_at",
                "es.node.look_at.named",
                "es.node.port.look_at_location",
                "es.gizmo.look_at",
                "es.look_at.bone_to_modify.tips")) {
            assertTrue(helper, key + " is in the lang file", named.contains(key));
        }
        AnimGraph graph = new AnimGraph(true);
        var node = (AnimEditorNode) ((ICustomNodeModel) addNode(graph.graphModel, LookAtEditorNode.class)).getNode();
        for (String id : node.exportedOptions()) {
            assertTrue(helper, "Look At declares the option it exports: " + id, node.getNodeOptionById(id) != null);
        }
        assertTrue(
                helper,
                "the nested axis is exported under its path",
                node.exportedOptions().contains("lookAtAxis/axis"));
        helper.succeed();
    }

    /**
     * The blend lists' panel, held to the same guarantee: every field of {@code BlendListSettings} named and
     * explained with its choices translated, both categories and every row the panel draws by hand titled and
     * explained, and every option either node exports one it declares.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyBlendListPropertyIsNamedAndExplained(GameTestHelper helper) {
        Set<String> named = langKeys(helper);
        assertTrue(helper, "the lang file was readable", named.size() > 100);
        assertTableNamedAndExplained(helper, named, "BlendListSettings", BlendListSettings.class);
        // and the two-way Blend's: the alpha recipe it shares with the skeletal controls, and its Option two
        assertTableNamedAndExplained(helper, named, "TwoWayBlendSettings", TwoWayBlendSettings.class);
        for (String key : List.of(
                BlendByEditorNodes.BLEND_TYPE_CATEGORY,
                BlendByEditorNodes.OPTION_CATEGORY,
                BlendEditorNode.SETTINGS_CATEGORY,
                "es.blend_list.blend_profile",
                "es.blend_list.separate_false_profile",
                "es.blend_list.false_blend_profile")) {
            assertTrue(helper, key + " has a name", named.contains(key));
            assertTrue(helper, key + " says what it is for", named.contains(key + ".tips"));
        }
        AnimGraph graph = new AnimGraph(true);
        for (Class<? extends Node> type : List.<Class<? extends Node>>of(
                BlendByEditorNodes.ByBool.class, BlendByEditorNodes.ByInt.class, BlendEditorNode.class)) {
            var node = (AnimEditorNode) ((ICustomNodeModel) addNode(graph.graphModel, type)).getNode();
            for (String id : node.exportedOptions()) {
                assertTrue(
                        helper,
                        type.getSimpleName() + " declares the option it exports: " + id,
                        node.getNodeOptionById(id) != null);
            }
        }
        helper.succeed();
    }

    // ---- the transition nodes and the layered blend's settings (design doc 92)

    /**
     * Inertialization, Dead Blending and Layered Blend Per Bone's settings: every field named and explained, every
     * field given a row (a field the editor forgets compiles to its default without a word), every category and list
     * titled and explained, and the animation blueprint's layer fade rows too.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyTransitionPropertyIsNamedAndExplained(GameTestHelper helper) {
        Set<String> named = langKeys(helper);
        assertTrue(helper, "the lang file was readable", named.size() > 100);
        assertTableNamedAndExplained(helper, named, "InertializationSettings", InertializationSettings.class);
        assertTableNamedAndExplained(helper, named, "DeadBlendingSettings", DeadBlendingSettings.class);
        assertTableNamedAndExplained(helper, named, "LayeredBlendSettings", LayeredBlendSettings.class);
        assertTableNamedAndExplained(helper, named, "CurveNameRow", CurveNameRow.class);
        assertEveryFieldHasARow(
                helper, InertializationSettings.class, InertialBlendEditorNodes.Inertialization.settingsFields());
        assertEveryFieldHasARow(
                helper, DeadBlendingSettings.class, InertialBlendEditorNodes.DeadBlending.settingsFields());
        assertEveryFieldHasARow(helper, LayeredBlendSettings.class, LayeredBlendPerBoneEditorNode.settingsFields());
        for (String key : List.of(
                InertialBlendEditorNodes.Inertialization.PROFILE_CATEGORY,
                InertialBlendEditorNodes.Inertialization.FILTER_CATEGORY,
                InertialBlendEditorNodes.Inertialization.BLENDING_CATEGORY,
                InertialBlendEditorNodes.DeadBlending.BLENDING_CATEGORY,
                InertialBlendEditorNodes.DeadBlending.FILTER_CATEGORY,
                InertialBlendEditorNodes.DeadBlending.EXTRAPOLATION_CATEGORY,
                LayeredBlendPerBoneEditorNode.SETTINGS_CATEGORY,
                "es.inertial_blend.default_blend_profile",
                "es.inertial_blend.filtered_bones",
                "es.inertial_blend.filtered_bone",
                "es.inertial_blend.filtered_curves",
                "es.inertial_blend.filtered_curve",
                "es.inertial_blend.extrapolation_filtered_curves",
                "es.abp.layer.blend",
                "es.abp.layer.blend_in_time",
                "es.abp.layer.blend_out_time",
                "es.abp.layer.blend_in_profile",
                "es.abp.layer.blend_out_profile",
                "es.abp.layer.blend_set")) {
            assertTrue(helper, key + " is named", named.contains(key));
            assertTrue(helper, key + " is explained", named.contains(key + ".tips"));
        }
        assertTrue(helper, "the follow label is named", named.contains("es.abp.layer.blend_follow"));
        for (String node : List.of("es.node.inertialization", "es.node.dead_blending")) {
            assertTrue(helper, node + " is named", named.contains(node));
            assertTrue(helper, node + " has a summary", named.contains("kg.node." + node + ".tooltip"));
            assertTrue(helper, node + " says what its pin is", named.contains("kg.node." + node + ".in.source"));
        }
        helper.succeed();
    }

    /** The editor node's row list is the settings table's fields, no more and no fewer. */
    private static void assertEveryFieldHasARow(GameTestHelper helper, Class<?> table, List<String> rows) {
        Set<String> fields = new LinkedHashSet<>();
        for (var field : table.getFields()) {
            if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())
                    && field.getAnnotation(Configurable.class) != null) {
                fields.add(field.getName());
            }
        }
        assertEq(helper, table.getSimpleName() + " has a row per field", fields, new LinkedHashSet<>(rows));
    }

    /**
     * Inertialization's and Dead Blending's options survive editor → NBT → IR → compiled node: the filter lists as
     * rows, the profile by name, and the settings table (checked by what the compiled node does with a request).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void transitionNodeOptionsReachTheCompiledNode(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel seq = addNode(model, SequencePlayerEditorNode.class);
        setOption(seq, "clip", "a");
        NodeModel inertialization = addNode(model, InertialBlendEditorNodes.Inertialization.class);
        setOption(inertialization, "resetOnBecomingRelevant", true);
        setOption(inertialization, InertialBlendEditorNodes.DEFAULT_PROFILE, "fastArm");
        WarpBoneRow arm = new WarpBoneRow();
        arm.bone = BoneName.of("arm");
        setOption(inertialization, InertialBlendEditorNodes.FILTERED_BONES, WarpBoneRow.write(arm));
        NodeModel dead = addNode(model, InertialBlendEditorNodes.DeadBlending.class);
        setOption(dead, "blendTimeMultiplier", 2f);
        setOption(dead, "defaultBlendMode", "LINEAR");
        setOption(dead, "extrapolationHalfLife", 0.5f);
        CurveNameRow curve = new CurveNameRow();
        curve.curve = "Grip";
        setOption(dead, InertialBlendEditorNodes.EXTRAPOLATION_FILTERED_CURVES, CurveNameRow.write(curve));
        wire(model, seq, "pose", inertialization, "source");
        wire(model, inertialization, "pose", dead, "source");
        wire(model, dead, "pose", output, "result");

        var ir = AnimGraphFrontend.translate(blueprint(roundTrip(graph)));
        IRNode inertia = null;
        IRNode deadIr = null;
        for (IRNode node : ir.nodes()) {
            if (node.typeId().equals(NodeTypeIds.INERTIALIZATION)) {
                inertia = node;
            } else if (node.typeId().equals(NodeTypeIds.DEAD_BLENDING)) {
                deadIr = node;
            }
        }
        assertTrue(helper, "both nodes exported", inertia != null && deadIr != null);
        assertTrue(helper, "the boolean arrived", inertia.boolOption("resetOnBecomingRelevant", false));
        assertEq(helper, "the profile arrived by name", "fastArm", inertia.stringOption("defaultBlendProfile", ""));
        assertEq(
                helper,
                "the bone row arrived",
                List.of("arm"),
                WarpBoneRow.names(inertia.stringOption("filteredBones", "")));
        assertEq(
                helper,
                "the curve row arrived",
                List.of("Grip"),
                CurveNameRow.names(deadIr.stringOption("extrapolationFilteredCurves", "")));
        assertEq(helper, "the multiplier arrived", 2f, deadIr.floatOption("blendTimeMultiplier", 1f), EPS);
        assertEq(helper, "the enum arrived by name", "LINEAR", deadIr.stringOption("defaultBlendMode", ""));

        CompiledAnimGraph compiled = AnimGraphCompiler.compile(ir).graph();
        assertTrue(helper, "it compiles", compiled != null);
        var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
        var deadNodes = instance.nodesOf(DeadBlendingNode.class);
        assertEq(helper, "one Dead Blending node", 1, deadNodes.size());
        assertEq(
                helper,
                "one Inertialization node",
                1,
                instance.nodesOf(InertializationNode.class).size());
        LocalPose pose = new LocalPose(3);
        instance.update(0.1f);
        instance.evaluate(pose);
        deadNodes.getFirst().requestInertialization(instance, new InertializationRequest(0.3f, null, null));
        instance.update(0.05f);
        instance.evaluate(pose);
        assertEq(
                helper,
                "the multiplier is applied to a request",
                0.6f,
                deadNodes.getFirst().duration(instance),
                EPS);
        helper.succeed();
    }

    /** Layered Blend Per Bone's settings survive the same path to the compiled node; a fresh node has the defaults. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void layeredBlendSettingsReachTheCompiledNode(GameTestHelper helper) {
        for (boolean set : new boolean[] {false, true}) {
            AnimGraph graph = new AnimGraph(true);
            var model = graph.graphModel;
            NodeModel output = findCustom(model, OutputPoseEditorNode.class);
            NodeModel base = addNode(model, SequencePlayerEditorNode.class);
            setOption(base, "clip", "a");
            NodeModel layer = addNode(model, SequencePlayerEditorNode.class);
            setOption(layer, "clip", "a");
            NodeModel layered = addNode(model, LayeredBlendPerBoneEditorNode.class);
            if (set) {
                setOption(layered, "meshSpaceRotationBlend", true);
                setOption(layered, "rootSpaceRotationBlend", true);
                setOption(layered, "meshSpaceScaleBlend", true);
                setOption(layered, "blendRootMotionBasedOnRootBone", true);
                setOption(layered, "updateBasePoseFirst", false);
                setOption(layered, "lodThreshold", 2);
            }
            wire(model, base, "pose", layered, "base");
            wire(model, layer, "pose", layered, "blend0");
            wire(model, layered, "pose", output, "result");
            CompiledAnimGraph compiled = compile(helper, blueprint(roundTrip(graph)), "layered blend settings");
            var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
            var nodes = instance.nodesOf(LayeredBlendPerBoneNode.class);
            assertEq(helper, "one layered blend", 1, nodes.size());
            LayeredBlendSettings settings = nodes.getFirst().settings();
            if (set) {
                assertTrue(helper, "mesh space rotation arrived", settings.meshSpaceRotationBlend);
                assertTrue(helper, "root space rotation arrived", settings.rootSpaceRotationBlend);
                assertTrue(helper, "mesh space scale arrived", settings.meshSpaceScaleBlend);
                assertTrue(helper, "root motion by the root bone arrived", settings.blendRootMotionBasedOnRootBone);
                assertTrue(helper, "the update order arrived", !settings.updateBasePoseFirst);
                assertEq(helper, "the LOD threshold arrived (an int)", 2, settings.lodThreshold);
            } else {
                assertTrue(helper, "a fresh node plays as the node always did", settings.isDefault());
            }
        }
        helper.succeed();
    }

    /** Every {@code @Configurable} field of a settings table, nested tables walked, is named and explained. */
    private static void assertTableNamedAndExplained(
            GameTestHelper helper, Set<String> named, String what, Class<?> table) {
        for (var field : table.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            assertNamedAndExplained(helper, named, what + "." + field.getName(), field);
            if (SettingsOptions.isNested(field.getType())) {
                assertTableNamedAndExplained(helper, named, what + "." + field.getName(), field.getType());
            }
            // an enum field's dropdown shows translated names: one key per constant, under the field's own or else
            // the enum's — EnumLabels' two places, in its order. Spelled out rather than asked of EnumAccessor, which
            // answers with the bare name when the key is not loaded, and on a server none is
            if (field.getType().isEnum() && field.getType() != AlphaBlendOption.class) {
                var configurable = field.getAnnotation(Configurable.class);
                for (Object constant : field.getType().getEnumConstants()) {
                    String name = ((Enum<?>) constant).name();
                    assertTrue(
                            helper,
                            what + "." + field.getName() + " has a translated choice for " + constant,
                            named.contains(configurable.name() + "." + name)
                                    || named.contains(field.getType().getName() + "." + name));
                }
            }
        }
    }

    /** A property has a label and a tooltip, and the lang file has both of them. */
    private static void assertNamedAndExplained(
            GameTestHelper helper, Set<String> named, String what, java.lang.reflect.Field field) {
        var configurable = field.getAnnotation(Configurable.class);
        assertTrue(helper, what + " has a @Configurable", configurable != null);
        assertTrue(
                helper,
                what + " has a name the lang file knows: '" + configurable.name() + "'",
                named.contains(configurable.name()));
        assertTrue(helper, what + " says what it does", configurable.tips().length > 0);
        for (String tip : configurable.tips()) {
            assertTrue(helper, what + " has a tooltip the lang file knows: '" + tip + "'", named.contains(tip));
        }
    }

    /**
     * The keys our lang file defines, read off the classpath — the same way {@code LangCoverageTest}
     * does, and the reason this can assert about text on a server that draws none.
     */
    static Set<String> langKeys(GameTestHelper helper) {
        try (var stream = AnimGraphGameTest.class.getResourceAsStream("/assets/es/lang/en_us.json")) {
            if (stream == null) {
                helper.fail("the lang file is not on the classpath");
                return Set.of();
            }
            try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject().keySet();
            }
        } catch (IOException e) {
            helper.fail("the lang file could not be read: " + e);
            return Set.of();
        }
    }

    /**
     * Unreal's {@code bDoEval}: off, the node is a pass-through — the graph reaches it and it hands the source pose on
     * without running the simulation. The one switch that turns a chain off from the asset rather than from a pin,
     * and the node's own gate rather than the solver's ({@code bDoUpdate} freezes a chain that is still written; this
     * never writes).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void doEvalOffPassesThePoseThroughUnsimulated(GameTestHelper helper) {
        int off = posesAppliedAfterThreeFrames(helper, false);
        int on = posesAppliedAfterThreeFrames(helper, true);
        assertEq(helper, "with Do Eval off the simulation never runs", 0, off);
        assertTrue(helper, "and on, it runs every frame: " + on, on >= 3);
        helper.succeed();
    }

    private static int posesAppliedAfterThreeFrames(GameTestHelper helper, boolean doEval) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel seq = addNode(model, SequencePlayerEditorNode.class);
        setOption(seq, "clip", "a");
        NodeModel bone = addNode(model, AnimDynamicsEditorNode.class);
        setOption(bone, "rootBone", BoneName.of("spine"));
        setOption(bone, "doEval", doEval);
        wire(model, seq, "pose", bone, "source");
        wire(model, bone, "pose", output, "result");
        CompiledAnimGraph compiled = compile(helper, blueprint(graph), "do eval " + doEval);
        var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
        var node = instance.animDynamicsNodes().get(0);
        for (int i = 0; i < 3; i++) {
            spineX(instance, 0.05f);
        }
        return node.sim(instance).posesApplied();
    }

    private static boolean canDelete(Graph graph, NodeModel node) {
        return graph.canExecuteCommand(new GraphCommands.DeleteElementsCommand(List.of(node)));
    }

    // ---- builders

    /** Root graph -> Blend Space Player (asset "locomotion", X pin exposed) -> Output Pose. */
    private static AnimGraph buildBlendSpaceGraph() {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel player = addNode(model, BlendSpacePlayerEditorNode.class);
        setOption(player, "blendSpace", "locomotion");
        setOption(player, "syncGroup", "Locomotion");
        setOption(player, "syncRole", SyncRole.ALWAYS_FOLLOWER.name());
        NodeModel getX = addNode(model, GetVariableEditorNodes.GetFloat.class);
        setOption(getX, "var", "X");
        wire(model, getX, "out", player, "x");
        wire(model, player, "pose", output, "result");
        return graph;
    }

    /** The blend space graph drives X from a blueprint variable, so the table has to declare it. */
    private static AnimationBlueprint blendSpaceBlueprint(AnimGraph graph) {
        AnimationBlueprint blueprint = new AnimationBlueprint(graph);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "X");
        return blueprint;
    }

    /** Two samples one axis apart, so a weight shows up directly as the spine's x. */
    private static BlendSpace locomotion() {
        return new BlendSpace(
                "locomotion",
                new BlendSpace.Axis("Speed", 0f, 100f),
                null,
                List.of(new BlendSpace.Sample("slow", 0f, 0f), new BlendSpace.Sample("fast", 100f, 0f)));
    }

    private static AnimGraphInstance bindWithSpace(CompiledAnimGraph compiled, BlendSpace space) {
        return AnimGraphBinding.bind(
                        compiled,
                        skeleton3(),
                        resolver(constX("slow", "spine", 1f, 1f, true), constX("fast", "spine", 3f, 1f, true)),
                        name -> space.name().equals(name) ? space : null)
                .newInstance();
    }

    /** seq(a) + seq(b) → blend(alpha=0.5) → Output Pose. */
    private static AnimGraph buildBlendGraph() {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel blend = addNode(model, BlendEditorNode.class);
        NodeModel seqA = addNode(model, SequencePlayerEditorNode.class);
        NodeModel seqB = addNode(model, SequencePlayerEditorNode.class);
        setOption(seqA, "clip", "a");
        setOption(seqB, "clip", "b");
        setInputConstant(blend, "alpha", 0.5f);
        wire(model, seqA, "pose", blend, "a");
        wire(model, seqB, "pose", blend, "b");
        wire(model, blend, "pose", output, "result");
        return graph;
    }

    /**
     * Root graph → State Machine node → { Entry → Idle(idle clip), Idle → Walk(walk clip)
     * with rule state_time > 0.25 and duration 0 }.
     */
    private static AnimGraph buildStateMachineGraph(GameTestHelper helper) {
        AnimGraph root = new AnimGraph(true);
        var rootModel = root.graphModel;
        NodeModel smNode = addStateMachineNode(helper, root, "idle", "walk");
        wire(rootModel, smNode, "pose", findCustom(rootModel, OutputPoseEditorNode.class), "result");
        return root;
    }

    /**
     * A State Machine node in {@code root} whose body is { Entry → Idle(idleClip), Idle → Walk(walkClip) once
     * {@code state_time > 0.25}, cutting over with no crossfade }. Left unwired: callers hook its pose output wherever
     * the test needs it. Built by {@link ESGameTestHelpers}, since that is the path from an author's click to the IR
     * and more than one suite needs it.
     */
    private static NodeModel addStateMachineNode(
            GameTestHelper helper, AnimGraph root, String idleClip, String walkClip) {
        return ESGameTestHelpers.addStateMachineNode(helper, root, idleClip, walkClip, (ruleImpl, result) -> {
            NodeModel stateTime = addNode(ruleImpl, RuleContextEditorNodes.StateTime.class);
            NodeModel gt = addNode(ruleImpl, ExprEditorNodes.Gt.class);
            setInputConstant(gt, "b", 0.25f);
            wire(ruleImpl, stateTime, "out", gt, "a");
            wire(ruleImpl, gt, "out", result, "in");
            setOption(result, "duration", 0f);
        });
    }

    // ---- lookups

    /** An option's stored value, read the way the front-end reads it. */
    private static String option(NodeModel model, String optionId) {
        return model instanceof ICustomNodeModel custom && custom.getNode() instanceof AnimEditorNode node
                ? node.readStringOption(optionId, null)
                : null;
    }

    private static AnimationBlueprint buildVariableDrivenBlueprint(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        var model = main.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel blend = addNode(model, BlendEditorNode.class);
        NodeModel seqB = addNode(model, SequencePlayerEditorNode.class);
        setOption(seqB, "clip", "b");
        NodeModel getAlpha = addNode(model, GetVariableEditorNodes.GetFloat.class);
        setOption(getAlpha, "var", "Alpha");

        NodeModel smNode = addStateMachineNode(helper, main, "a", "walk");
        wire(model, smNode, "pose", blend, "a");
        wire(model, seqB, "pose", blend, "b");
        wire(model, getAlpha, "out", blend, "alpha");
        wire(model, blend, "pose", output, "result");

        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Alpha");
        EsVariableDefaults.set(blueprint.variable("Alpha"), 0.5f);
        blueprint.renameVariable(blueprint.addVariable(VarType.BOOL), "Armed");
        return blueprint;
    }

    private static AnimGraph roundTrip(AnimGraph graph) {
        CompoundTag tag = graph.graphModel.serializeNBT(Platform.getFrozenRegistry());
        AnimGraph loaded = new AnimGraph(false);
        loaded.graphModel.deserializeNBT(Platform.getFrozenRegistry(), tag);
        loaded.restoreFixedNodesAfterDeserialize();
        return loaded;
    }
}
