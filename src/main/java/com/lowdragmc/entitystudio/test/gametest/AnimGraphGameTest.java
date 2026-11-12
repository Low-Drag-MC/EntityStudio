package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SyncRole;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimAssetNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraphModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.TransitionRuleGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleContextEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.List;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * GameTests for the animation graph editor stack — everything JUnit cannot reach because node
 * registration goes through the ModList annotation scan: node registries, fixed-node
 * guarantees, edit-graph → IR → compile → run behavior, and (critically) NBT round-trips of
 * the edit model. The round-trip tests exercise the exact path an undo snapshot restore
 * takes, which is where nested local subgraphs historically got dropped
 * (the acceptsSubgraphGraph gate).
 */
@GameTestHolder(EntityStudio.MODID)
public final class AnimGraphGameTest {

    private static final float EPS = 1e-3f;

    private AnimGraphGameTest() {}

    /**
     * <b>A setting an author pins becomes an input port of that setting's type</b> — Unreal's
     * {@code Pin} dropdown (design doc 39 §8).
     *
     * <p>⚠️⚠️ The port's type is the ASSET KIND's, not the String the option is stored as. That is
     * the whole point of pinning this one: a Clip variable's getter has to be connectable to it, and
     * a String pin would accept any text box in the graph and reject the variable.
     *
     * <p>⚠️ Both directions. A pin switch that only ever added a port would pass the first half and
     * leave the node with a port the author had just turned off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void pinningASettingGivesTheNodeAPortOfItsType(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var player = addNode(graph.graphModel, SequencePlayerEditorNode.class);

        assertTrue(helper, "unpinned, the clip is a setting and nothing else", inputPort(player, "clip") == null);

        setOption(player, "clip", new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(true, ""));
        player.defineNode();

        var port = inputPort(player, "clip");
        assertTrue(helper, "pinned, the node grew a clip port", port != null);
        assertEq(
                helper,
                "and it carries the Clip asset kind's own type",
                com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                        com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.CLIP),
                port.getDataTypeHandle());

        setOption(player, "clip", new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(false, ""));
        player.defineNode();
        assertTrue(helper, "and turning it off takes the port away again", inputPort(player, "clip") == null);
        helper.succeed();
    }

    /**
     * <b>A pinned setting's PORT value is what compiles</b> — design doc 39 §8.
     *
     * <p>⚠️⚠️ This is the half that makes pinning more than a picture. Once the setting is a port,
     * the Details row is gone and the port's default is the only place an author can type — so if
     * the translation kept reading the option, the value they typed would go nowhere and the node
     * would play whatever it played before, silently.
     *
     * <p>⚠️ The two values are deliberately DIFFERENT. Seeding the port from the option is correct
     * behaviour (see PinnableOptions), so a test that left them equal would pass whichever one the
     * translation actually read.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPinnedSettingCompilesFromItsPort(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var player = addNode(graph.graphModel, SequencePlayerEditorNode.class);
        setOption(
                player, "clip", new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(true, "from_the_option"));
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
     * <b>A setting pinned from the start, written through the authoring API, compiles the value written</b> — a blend
     * list's blend times are pins by default (Unreal's {@code PinShownByDefault}), and the pin keeps the constant it
     * was made with across the redefine a write does. The sword example wrote 0.15 s and played 0.1 until the write
     * reached the pin as well.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSettingPinnedFromTheStartCompilesTheValueWritten(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var pick = addNode(
                graph.graphModel,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes.ByBool.class);
        assertTrue(helper, "the blend times start as pins", inputPort(pick, "trueBlendTime") != null);
        setOption(pick, "trueBlendTime", 0.15f);
        setOption(pick, "falseBlendTime", 0.3f);
        assertTrue(helper, "and stay pins once written", inputPort(pick, "trueBlendTime") != null);

        var ir = AnimGraphFrontend.translate(blueprint(graph));
        com.lowdragmc.entitystudio.core.animgraph.ir.IRNode blend = null;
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
     * <b>A Clip variable's getter drops into a POSE graph and its pin matches the pinned port</b>
     * — design doc 39 §8, and the three bug reports that were all this one gap.
     *
     * <p>⚠️⚠️⚠️ Both halves, because either alone is a trap. Creating the node was refused outright
     * ("I dragged a Clip variable onto the graph and nothing happened"); and when it was allowed,
     * the pin came up {@code STRING} — an asset reference IS a string underneath — which connects
     * to every text box in the graph and to the Sequence Player's clip port not at all.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReferenceVariableGetsAGetterInAPoseGraph(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var clipHandle = com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.CLIP);
        var walk = blueprint.addVariable(clipHandle);
        blueprint.renameVariable(walk, "Walk");
        blueprint.refreshVariableTypedNodes();

        var getter = com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes.create(
                main.graphModel, walk, new Vector2f(0, 0), false);
        assertTrue(helper, "the drop made a getter rather than doing nothing", getter != null);

        com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle out = null;
        for (var port : getter.getOutputPorts()) {
            if ("out".equals(port.getPortId())) {
                out = port.getDataTypeHandle();
            }
        }
        assertEq(helper, "and its pin is the Clip asset kind's, not a String", clipHandle, out);

        // the other end: a pinned Sequence Player's clip port, which must be the same handle or
        // nothing an author drags will ever connect
        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(true, ""));
        player.defineNode();
        var port = inputPort(player, "clip");
        assertTrue(helper, "the pinned player has a clip port", port != null);
        assertEq(helper, "and the two ends agree on the type", out, port.getDataTypeHandle());
        helper.succeed();
    }

    /**
     * <b>A Clip variable wired into a pinned clip pin actually swaps the animation</b> — design doc
     * 39 §8, and the whole point of the pin.
     *
     * <p>⚠️⚠️⚠️ <b>The half that makes this a feature rather than a picture.</b> Adding the port,
     * typing a clip into it and connecting a Clip variable's getter to it were all done and all
     * visible, while the compiled player still read the clip its <i>setting</i> used to name —
     * so the wire was drawn, the graph compiled, nothing was reported and the character kept
     * playing the old animation. A wire that does nothing is worse than a pin that does not exist.
     *
     * <p>⚠️ Two different clips, told apart by the joint they pose. Binding the variable to the
     * clip the setting already named would pass whichever one the runtime read.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClipVariableDrivesThePlayerAtRuntime(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var walk = blueprint.addVariable(com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.CLIP));
        blueprint.renameVariable(walk, "Walk");
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(true, "never_played"));
        player.defineNode();
        var getter = com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes.create(
                main.graphModel, walk, new Vector2f(-200, 0), false);
        assertTrue(helper, "the Clip variable made a getter", getter != null);
        wire(main.graphModel, getter, "out", player, "clip");
        wire(main.graphModel, player, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        CompiledAnimGraph compiled = compile(helper, blueprint, "driven clip");
        com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance instance =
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
     * <b>A wired numeric pin is read, and an unpinned setting still is</b> — both halves, because
     * this is exactly where the clip pin went wrong.
     *
     * <p>⚠️⚠️ A setting that can be promoted to a pin has to be <b>read</b> as one. {@code
     * startPosition} was promotable for a whole round while the compiler still read
     * {@code floatOption}, so an author who pinned it and connected a variable got the number the
     * Details row used to hold and no indication that the wire did nothing.
     *
     * <p>⚠️ The unpinned half is not padding: the fallback of an ordinary value pin is the caller's
     * literal, so routing a pinnable setting through one carelessly makes every node that never
     * touched the switch compile as if the author had left it at zero.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWiredStartPositionIsWhereThePlayheadStarts(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var startVar = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(startVar, "Start");
        // ⚠️ The DEFAULT, not a value written afterwards: a start position is read when the player
        // initialises, exactly as Unreal's is, so a number set after the instance exists cannot
        // move a playhead that has already come in. 3 of the clip's 4 seconds, and the setting
        // below holds 0.1 — the two cannot be confused for one another.
        EsVariableDefaults.set(startVar, 3f);
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", "a");
        setOption(player, "startPosition", new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(true, 0.1f));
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
     * <b>A skeletal control's settings row can be pinned and wired</b> — Unreal's
     * {@code PinHiddenByDefault} on a bone controller's property, here Look At's {@code LookAtClamp}.
     *
     * <p>From the editor node down: the setting starts unpinned with no port; pinned, the node grows
     * one; wired to a variable, the compiled node reads the variable into the instance's settings —
     * 30 from the variable where the setting itself holds 120. And Unreal's {@code PinShownByDefault}
     * ones (Orientation Warping's Target Time and Current Anim Asset) are ports from the start.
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
        var look = addNode(
                main.graphModel,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LookAtEditorNode.class,
                new Vector2f(200, 0));
        assertTrue(helper, "unpinned, the setting has no port", inputPort(look, "lookAtClamp") == null);
        setOption(look, "bone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine"));
        setOption(look, "lookAtClamp", new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(true, 120f));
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
        com.lowdragmc.entitystudio.core.animgraph.nodes.LookAtNode[] found =
                new com.lowdragmc.entitystudio.core.animgraph.nodes.LookAtNode[1];
        compiled.mainRoot().visitSubtree(node -> {
            if (node instanceof com.lowdragmc.entitystudio.core.animgraph.nodes.LookAtNode lookAt) {
                found[0] = lookAt;
            }
        });
        assertTrue(helper, "the graph has its Look At", found[0] != null);
        var settings =
                (com.lowdragmc.entitystudio.core.animgraph.control.LookAtSettings) found[0].instanceSettings(instance);
        assertEq(helper, "the instance reads the variable, not the setting", 30f, settings.lookAtClamp, 1e-4f);
        assertEq(
                helper, "and the compiled node's own table is untouched", 120f, found[0].settings().lookAtClamp, 1e-4f);

        var warp = addNode(
                main.graphModel,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OrientationWarpingEditorNode.class,
                new Vector2f(400, 0));
        assertTrue(
                helper, "Target Time is a pin from the start, as Unreal's is", inputPort(warp, "targetTime") != null);
        assertTrue(helper, "and so is the clip it looks ahead in", inputPort(warp, "currentClip") != null);
        assertTrue(helper, "a hidden-by-default one is not", inputPort(warp, "minRootMotionSpeedThreshold") == null);
        helper.succeed();
    }

    /**
     * <b>A Rigid Body node's settings arrive, and a vector setting is a pin</b> (doc 56 §18) — its External Force is a port
     * from the start, as Unreal's {@code PinShownByDefault} is, and wired to a vector variable the instance reads the
     * variable while the compiled node keeps its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigidBodyNodesSettingsArriveAndItsForceIsAVectorPin(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var windVar = blueprint.addVariable(VarType.VECTOR);
        blueprint.renameVariable(windVar, "Wind");
        com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults.write(
                windVar, VarType.VECTOR, new float[] {1f, 2f, 3f});
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", "a");
        var body = addNode(
                main.graphModel,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RigidBodyEditorNode.class,
                new Vector2f(200, 0));
        assertTrue(helper, "External Force is a pin from the start", inputPort(body, "externalForce") != null);
        assertTrue(helper, "and World Alpha, hidden by default, is not", inputPort(body, "simSpaceWorldAlpha") == null);
        setOption(body, "simulationSpace", "WorldSpace");
        setOption(
                body, "simSpaceWorldAlpha", new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(false, 0.5f));
        setOption(body, "baseBoneRef", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine"));
        setOption(body, "allowCCD", true);
        setOption(
                body,
                "overridePhysicsAsset",
                new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(false, "physics/braid.esphysics"));
        NodeModel wind = addNode(main.graphModel, GetVariableEditorNodes.GetVector.class, new Vector2f(0, 200));
        setOption(wind, "var", "Wind");
        wire(main.graphModel, player, "pose", body, "source");
        wire(main.graphModel, wind, "out", body, "externalForce");
        wire(main.graphModel, body, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        CompiledAnimGraph compiled = compile(helper, blueprint, "rigid body");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 4f, false));
        instance.update(1f / 20f);
        var nodes = instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode.class);
        assertTrue(helper, "the graph has its Rigid Body", nodes.size() == 1);
        var node = nodes.get(0);
        var settings =
                (com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySettings) node.instanceSettings(instance);
        assertTrue(
                helper,
                "the instance reads the wind: " + settings.externalForce,
                settings.externalForce.equals(new org.joml.Vector3f(1f, 2f, 3f), 1e-4f));
        assertTrue(
                helper,
                "and the compiled node's own force is untouched: " + node.settings().externalForce,
                node.settings().externalForce.length() < 1e-6f);
        assertTrue(
                helper,
                "the space arrived (an enum, by name)",
                settings.simulationSpace
                        == com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySimulationSpace.WorldSpace);
        assertEq(helper, "World Alpha arrived", 0.5f, settings.simSpaceWorldAlpha, 1e-4f);
        assertEq(helper, "the base bone arrived", "spine", settings.baseBoneRef.name());
        assertTrue(helper, "Allow CCD arrived", settings.allowCCD);
        assertEq(helper, "the override asset arrived", "physics/braid.esphysics", node.overrideAssetRef(instance));
        helper.succeed();
    }

    /**
     * <b>Promoting a setting keeps the wires the node already had</b>.
     *
     * <p>⚠️⚠️ Pinning re-defines the node, and a re-define rebuilds its whole port list. A wire that
     * did not survive that is a graph silently coming apart under an author who only clicked a
     * switch — and the node it left behind compiles to nothing while looking perfectly connected.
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
            setOption(player, "clip", new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(pinned, "a"));
            player.defineNode();
            assertEq(
                    helper,
                    "the pose wire survived pin=" + pinned,
                    1,
                    main.graphModel.getWireModels().size());
        }
        var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler.compile(
                AnimGraphFrontend.translate(blueprint(main)));
        assertTrue(
                helper,
                "and the player is still reachable: " + result.report().messages(),
                result.report().messages().isEmpty());
        helper.succeed();
    }

    /**
     * <b>A pinned Loop decides whether the clip wraps</b> — Unreal's {@code bLoopAnimation}.
     *
     * <p>⚠️ The setting has three answers and the pin has two, so the two are read from different
     * places in the IR — the one case where promoting a setting is not just "the port instead of
     * the row". Both directions, from one variable, so a pin that were stuck either way fails.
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
        setOption(player, "loop", new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(true, "Once"));
        player.defineNode();
        NodeModel repeat = addNode(main.graphModel, GetVariableEditorNodes.GetBool.class, new Vector2f(-200, 0));
        setOption(repeat, "var", "Repeat");
        wire(main.graphModel, repeat, "out", player, "loop");
        wire(main.graphModel, player, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        CompiledAnimGraph compiled = compile(helper, blueprint, "pinned loop");
        SequencePlayerNode compiledPlayer = playerOf(compiled);
        var once = constX("once", "spine", 1f, 1f, false);

        // ⚠️ Two instances, not one flipped halfway: a non-looping playhead is CLAMPED as it runs,
        // so by the time the wire changed its mind the 2.5 seconds would already be gone.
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
     * <b>The clip an author picks for a Clip variable is the clip the graph plays</b> — with
     * nothing writing the reference lane by hand.
     *
     * <p>⚠️⚠️⚠️ <b>This is the test the previous round did not have, and the bug it did not
     * catch.</b> {@code aClipVariableDrivesThePlayerAtRuntime} calls {@code instance.setRef} itself,
     * which proves the player reads the lane and says nothing whatsoever about anything <i>filling</i>
     * it. Nothing did: {@code IRVariable} carried no default for a reference, on a rule written when
     * the only references were {@code Entity} and {@code Level}. So an author set the variable,
     * wired it in, and got the bind pose — in the preview and in the world. Reported as "完全不工作".
     *
     * <p>The path here is the authored one end to end: blackboard default → front-end → IR →
     * compile → bind → a posed joint. No {@code setRef} anywhere.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theClipAVariableWasDeclaredWithIsTheClipThatPlays(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        var walk = blueprint.addVariable(com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.CLIP));
        blueprint.renameVariable(walk, "Walk");
        // exactly what the blackboard's asset picker writes — the declaration's own constant
        walk.getInitializationModel().setValue("b");
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, SequencePlayerEditorNode.class);
        setOption(player, "clip", new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(true, "never_played"));
        player.defineNode();
        var getter = com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes.create(
                main.graphModel, walk, new Vector2f(-200, 0), false);
        wire(main.graphModel, getter, "out", player, "clip");
        wire(main.graphModel, player, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        // ⚠️ Through the SAVED asset, not straight off the document: the world loads a baked ir
        // segment, and a default that lived only in the editor's model would pass here and fail
        // there — which is half of what was reported ("保存后，在世界中 mount prefab 也没动画").
        var ir = com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec.read(
                com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec.write(
                        AnimGraphFrontend.translate(blueprint)));
        var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler.compile(ir);
        assertTrue(helper, "it compiles: " + result.report().errors(), result.success());
        // ⚠️⚠️ And QUIETLY. The getter is reached through the asset pin, which is the one path that
        // does not go through the expression compiler — so it was compiled correctly and then
        // reported as an unreachable node, which tells an author their wire does nothing.
        assertTrue(
                helper,
                "and says nothing about the wire: " + result.report().messages(),
                result.report().messages().isEmpty());
        var instance =
                instantiate(result.graph(), constX("a", "spine", 1f, 1f, true), constX("b", "spine", 7f, 1f, true));
        assertEq(helper, "the declared clip is what poses the rig", 7f, spineX(instance, 0f), EPS);
        helper.succeed();
    }

    /**
     * <b>The same for a Blend Space Player's asset pin</b> — the two pins are one mechanism, and a
     * feature that only worked on one of them would be the half-done kind.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlendSpaceVariableDrivesThePlayerAtRuntime(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = blueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "X");
        var which = blueprint.addVariable(com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.BLEND_SPACE));
        blueprint.renameVariable(which, "Which");
        blueprint.refreshVariableTypedNodes();

        var player = addNode(main.graphModel, BlendSpacePlayerEditorNode.class);
        setOption(
                player,
                "blendSpace",
                new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(true, "never_played"));
        player.defineNode();
        var getter = com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes.create(
                main.graphModel, which, new Vector2f(-200, 0), false);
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
        var instance = com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding.bind(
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
     * <b>Anything else wired into the clip pin is reported, not silently ignored</b>.
     *
     * <p>⚠️ Forced rather than chosen: a pose graph's value pins compile to {@code ExprProgram}, a
     * register machine over floats, and there is no register that can hold a clip. A Clip
     * variable's getter is the one shape whose value has somewhere to live. Saying so is the whole
     * difference between a limitation and a mystery.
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
        setOption(player, "clip", new com.lowdragmc.entitystudio.runtime.script.PinnableValue<>(true, "walk"));
        player.defineNode();
        var getter = addNode(main.graphModel, GetVariableEditorNodes.GetFloat.class, new Vector2f(-200, 0));
        setOption(getter, "var", "Speed");
        wire(main.graphModel, getter, "out", player, "clip");
        wire(main.graphModel, player, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");

        var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler.compile(
                AnimGraphFrontend.translate(blueprint));
        assertTrue(
                helper,
                "a Float variable on the Clip pin is refused: "
                        + result.report().errors(),
                !result.report().errors().isEmpty());
        helper.succeed();
    }

    /**
     * <b>Every anim node setting lives in the Details panel, never on the node</b> — design doc 39
     * §8, and Unreal's anim graph, where a node draws pins and a title and nothing else.
     *
     * <p>⚠️⚠️ Written as a sweep over the registries rather than as a list, because a list is the
     * thing that goes stale: the flag has to be asked for per option, so the next node anyone adds
     * gets it wrong by default and no hand-written test would have named it. This names them all,
     * for as long as they exist.
     *
     * <p>⚠️ A GameTest and not a uitest on purpose — option visibility is model state, so it can be
     * asked of a node that was never drawn, and every node class can be instantiated here. That the
     * node element really draws no option rows is not under an automated test.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyAnimNodeSettingIsAnInspectorRow(GameTestHelper helper) {
        List<String> onTheNode = new java.util.ArrayList<>();
        int settings = 0;
        settings += collectNodeBodySettings(new AnimGraph(true), onTheNode);
        settings += collectNodeBodySettings(
                new com.lowdragmc.entitystudio.gui.editor.animgraph.AnimLayerGraph(true), onTheNode);
        settings += collectNodeBodySettings(new TransitionRuleGraph(true), onTheNode);
        settings += collectNodeBodySettings(new AnimStateMachineGraph(true), onTheNode);
        assertTrue(helper, "there are settings to check at all", settings > 20);
        assertTrue(helper, settings + " settings checked; drawn on the node body: " + onTheNode, onTheNode.isEmpty());
        helper.succeed();
    }

    /**
     * <b>Every anim node setting has a pin decision on record</b> — the other half of doc 39 §8.
     *
     * <p>⚠️⚠️ A setting is either promotable to a pin or named below with the reason it is not.
     * A new setting is neither, so it fails here until somebody decides — which is the only way
     * "we went through every node" stays true after the round that said it.
     *
     * <p>The reasons are all one of two kinds: the value is consumed at <b>compile time</b> (it
     * allocates a slot, names a table, or decides the node's own ports, so there is nothing for a
     * per-frame wire to change), or Unreal does not expose it either and we have no case of our own.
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
                // ⚠️ Unreal does pin these two (AngularOffsets, ControlPoints: PinHiddenByDefault) —
                // as arrays, and a pin here is an ExprProgram over floats, which has no lane for a list
                Map.entry("limits", "a list; Unreal pins its AngularOffsets array, and a pin here cannot carry one"),
                Map.entry("controlPoints", "the same, for Unreal's ControlPoints"),
                // ⚠️ Unreal pins it (PinShownByDefault): a name, and a pin here is an ExprProgram over numbers
                Map.entry("snapshotName", "a name; Unreal pins the Pose Snapshot's, and a pin here cannot carry one"));

        List<String> undecided = new java.util.ArrayList<>();
        int settings = 0;
        settings += collectUndecidedSettings(new AnimGraph(true), notPinnable, undecided);
        settings += collectUndecidedSettings(
                new com.lowdragmc.entitystudio.gui.editor.animgraph.AnimLayerGraph(true), notPinnable, undecided);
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
     * <p>A setting generated from a settings table (Anim Dynamics, every skeletal control) carries
     * its decision on the table's field, the way Unreal's property carries it in its metadata: a
     * field marked {@code PinHiddenByDefault}/{@code PinShownByDefault} must have come out pinnable,
     * and one without either never can be ({@code AnimBlueprintNodeOptionalPinManager.cpp:34-44}).
     * Naming three hundred of them here would be a list of the same sentence.
     */
    private static int collectUndecidedSettings(
            com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph graph,
            Map<String, String> notPinnable,
            List<String> undecided) {
        int seen = 0;
        for (Class<? extends Node> nodeClass : graph.getSupportNodes()) {
            NodeModel model;
            try {
                model = addNode((CustomGraphModelImpl) graph.graphModel, nodeClass);
            } catch (RuntimeException e) {
                continue;
            }
            if (!(model instanceof ICustomNodeModel custom && custom.getNode() instanceof AnimEditorNode node)
                    || !(model
                            instanceof
                            com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.InputOutputPortsNodeModel io)) {
                continue;
            }
            for (var option : io.getNodeOptions()) {
                seen++;
                boolean pinnable = option.getPortModel().getEmbeddedValue() != null
                        && option.getPortModel().getEmbeddedValue().getDefaultValue()
                                instanceof com.lowdragmc.entitystudio.runtime.script.PinnableValue<?>;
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
    private static int collectNodeBodySettings(
            com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph graph, List<String> onTheNode) {
        int seen = 0;
        for (Class<? extends Node> nodeClass : graph.getSupportNodes()) {
            NodeModel model;
            try {
                model = addNode((CustomGraphModelImpl) graph.graphModel, nodeClass);
            } catch (RuntimeException e) {
                // a node the graph lists but cannot place on its own (a fixed node already there)
                continue;
            }
            if (!(model instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.InputOutputPortsNodeModel io)) {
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

    @org.jetbrains.annotations.Nullable
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel inputPort(NodeModel node, String id) {
        for (var port : node.getInputPorts()) {
            if (id.equals(port.getPortId())) {
                return port;
            }
        }
        return null;
    }

    // ---- registration & fixed nodes

    // ⚠️⚠️⚠️ There is no GameTest here for "every palette node renders its description", and the
    // attempt is worth recording: it reported all 127 nodes as blank, correctly. A description
    // panel is assembled from TRANSLATIONS (NodeDescriptions asks LocalizationUtils.exist for every
    // section), and a dedicated server has no language file — so on GameTestServer every node has
    // no content and the panel is legitimately null. The property is a client one; the two halves
    // that CAN be checked are NodeDescriptionsTest, which reads en_us.json directly.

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
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(
                                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ApplyAdditiveEditorNodes.Local
                                        .class));
        assertTrue(
                helper,
                "animgraph registry has Apply Mesh Space Additive",
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(
                                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ApplyAdditiveEditorNodes.MeshSpace
                                        .class));
        assertTrue(
                helper,
                "animgraph registry has Make Dynamic Additive",
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(
                                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.MakeDynamicAdditiveEditorNode
                                        .class));
        assertTrue(
                helper,
                "animgraph registry has Aim Offset",
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AimOffsetEditorNode.class));
        // doc 36: the first skeletal control, and the tool the rest are tuned with
        assertTrue(
                helper,
                "animgraph registry has Observe Bone",
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ObserveBoneEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Modify Bone, Two Bone IK and Leg IK",
                AnimGraph.NODE_REGISTRY
                                .getNodeClasses()
                                .contains(
                                        com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ModifyBoneEditorNode
                                                .class)
                        && AnimGraph.NODE_REGISTRY
                                .getNodeClasses()
                                .contains(
                                        com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.TwoBoneIKEditorNode.class)
                        && AnimGraph.NODE_REGISTRY
                                .getNodeClasses()
                                .contains(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has FABRIK",
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FabrikEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has CCDIK",
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.CcdIkEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Apply Limits",
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ApplyLimitsEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Spline IK",
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SplineIkEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Foot Placement",
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Look At",
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LookAtEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Stride Warping",
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.StrideWarpingEditorNode.class));
        assertTrue(
                helper,
                "animgraph registry has Orientation Warping",
                AnimGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(
                                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OrientationWarpingEditorNode
                                        .class));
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
        var eventGraph = new com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph(true);
        var eventNodes = eventGraph.getSupportNodes();
        assertTrue(
                helper,
                "event graph has Set Variable",
                eventNodes.contains(com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes.SetVariable.class));
        assertTrue(
                helper,
                "event graph has Interp To",
                eventNodes.contains(com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes.InterpTo.class));
        assertTrue(
                helper,
                "event graph has the entry event",
                eventNodes.contains(com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes.Entry.class));
        assertTrue(
                helper,
                "event graph borrows KilaGraph's Branch",
                eventNodes.contains(com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class));
        assertTrue(
                helper,
                "event graph borrows KilaGraph's math",
                eventNodes.contains(com.lowdragmc.kilagraph.blueprint.nodes.math.LerpNode.class));
        // KilaGraph's own variable write is deliberately absent: it writes a Map nothing reads,
        // and offering it beside ES's Set would be two ways to do one thing, one of them broken
        assertTrue(
                helper,
                "KilaGraph's Set Var is filtered out",
                !eventNodes.contains(com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode.class));
        // the entry event is fixed, like Output Pose: created with the graph, never spawnable
        assertTrue(
                helper,
                "entry event not spawnable",
                !eventGraph
                        .getLibrarySupportNodes()
                        .contains(com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes.Entry.class));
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
        var binding = com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding.bind(
                compiled, skeleton3(), resolver(), name -> null);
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

        var resource = com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource.INSTANCE;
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

    /**
     * <b>A blueprint saved before the variables moved still opens with its variables</b> — design
     * doc 39 §6.1.
     *
     * <p>The old asset carried a {@code variables} list of {@code {name, type, default}}. Nothing
     * writes it now, so this is the only thing keeping every already-shipped blueprint alive, and
     * it is one-way: the next save writes declarations and the list is gone for good.
     *
     * <p>⚠️ {@code "VECTOR"} and {@code "movement"} are here because they are the two spellings that
     * do <b>not</b> survive a plain lookup — the first is an enum constant name from before types
     * had ids, the second is a name of ours for a type that is derived from {@code MovementView}
     * now. A migration that quietly dropped them would take a variable off the table and leave every
     * node reading it dangling, which is the failure this exists to prevent.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAssetWrittenBeforeTheMoveStillOpensWithItsVariables(GameTestHelper helper) {
        CompoundTag stored =
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(new AnimationBlueprint(new AnimGraph(true)));
        ListTag old = new ListTag();
        old.add(variableTag("Alpha", "float", 0.5f));
        old.add(variableTag("Armed", "BOOL", 0f)); // the pre-id enum spelling
        CompoundTag facing = variableTag("Facing", "VECTOR", 0f);
        facing.putFloat("default1", 0f);
        facing.putFloat("default2", 1f);
        old.add(facing);
        CompoundTag mover = variableTag("Mover", "movement", 0f);
        mover.putInt("width", 0); // a reference: no slot, and it must stay so
        old.add(mover);
        stored.put(AnimationBlueprint.VARIABLES_TAG, old);

        AnimationBlueprint loaded = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(stored);
        assertEq(helper, "every variable was migrated", 4, loaded.variables().size());
        assertEq(helper, "Alpha kept its type", VarType.FLOAT, AnimationBlueprint.typeOf(loaded.variable("Alpha")));
        assertEq(
                helper,
                "and its default",
                0.5f,
                EsVariableDefaults.read(loaded.variable("Alpha"), VarType.FLOAT)[0],
                EPS);
        assertEq(
                helper,
                "the enum spelling still resolves",
                VarType.BOOL,
                AnimationBlueprint.typeOf(loaded.variable("Armed")));
        assertEq(
                helper,
                "so does the old vector spelling",
                VarType.VECTOR,
                AnimationBlueprint.typeOf(loaded.variable("Facing")));
        assertEq(
                helper,
                "with every component, not just the first",
                1f,
                EsVariableDefaults.read(loaded.variable("Facing"), VarType.VECTOR)[2],
                EPS);
        assertTrue(
                helper,
                "and the mover is still a reference, taking no float slot",
                AnimationBlueprint.typeOf(loaded.variable("Mover")).isReference());

        // one way: the next save has declarations and no list
        CompoundTag resaved = AnimationBlueprintResource.INSTANCE.serializeBlueprint(loaded);
        assertTrue(helper, "the list is not written back", resaved.get(AnimationBlueprint.VARIABLES_TAG) == null);
        assertEq(
                helper,
                "and re-reading does not duplicate them",
                4,
                AnimationBlueprintResource.INSTANCE
                        .deserializeBlueprint(resaved)
                        .variables()
                        .size());
        helper.succeed();
    }

    private static CompoundTag variableTag(String name, String type, float defaultValue) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", name);
        tag.putString("type", type);
        tag.putFloat("default", defaultValue);
        return tag;
    }

    // ---- the ABP asset: variables + nested graphs + behavior through one round trip

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void blueprintRoundTrip(GameTestHelper helper) {
        AnimationBlueprint original = buildVariableDrivenBlueprint(helper);
        CompoundTag stored = AnimationBlueprintResource.INSTANCE.serializeBlueprint(original);
        // ⚠️ NO variables segment: the variables are the Event Graph's blackboard now and travel
        // inside its model (design doc 39 §6). Writing the old list beside them would be a second
        // table, and it would be the stale one. The assertion below — that they come back — is the
        // one that matters, and it is satisfied through the event segment.
        assertTrue(
                helper,
                "the retired variables segment is not written",
                stored.get(AnimationBlueprint.VARIABLES_TAG) == null);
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
        java.util.UUID ruleUid = rule.getUid();

        smModel.deleteElements(java.util.List.of(transition));

        assertTrue(helper, "wire → rule mapping released", smModel.ruleGraphFor(transition.getUid()) == null);
        assertTrue(
                helper, "rule subgraph released from localSubGraphs", smModel.findLocalSubgraphByUid(ruleUid) == null);
        helper.succeed();
    }

    /**
     * ⚠️ Every number an author types on a node has to survive the trip editor → IR → solver, and
     * that trip broke silently once: {@code exportedOptions()} copied options through
     * {@code readStringOption}, which returns its fallback for anything that is not a String, so a
     * physics bone's whole settings block reached the IR as {@code ""} and the compiler filled in
     * its own defaults. The tail still swung — just never the way it was authored to — and no
     * assertion anywhere was looking at a value, only at motion.
     *
     * <p>So this asserts the values, on the node the compiler actually built, for <b>every option
     * the node declares</b> and every type the route carries: floats, ints, booleans, an enum by
     * name, two bones, three vectors and the three packed lists — Unreal's whole property table.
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
        setOption(bone, "rootBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine"));
        setOption(bone, "tipBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("head"));
        setOption(bone, "chain", false);
        setOption(bone, "simulationSpace", "BoneRelative");
        setOption(bone, "relativeSpaceBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("root"));
        // ---- Physics Parameters ----
        setOption(bone, "doUpdate", false);
        setOption(bone, "gravityScale", 0.25f);
        setOption(bone, "useGravityOverride", true);
        setOption(bone, "gravityOverride", new org.joml.Vector3f(1f, -2f, 3f));
        setOption(bone, "gravityOverrideInSimSpace", true);
        setOption(bone, "linearSpringConstant", 7f);
        setOption(bone, "angularSpringConstant", 41f);
        setOption(bone, "angularBiasOverride", 0.45f);
        setOption(bone, "externalForce", new org.joml.Vector3f(0f, 0f, 3f));
        setOption(bone, "componentLinearVelScale", 0.5f);
        setOption(bone, "externalAngularVelocity", new org.joml.Vector3f(0f, 4f, 0f));
        setOption(bone, "maxAngularVelocity", 12f);
        setOption(bone, "maxAngularAcceleration", 34f);
        setOption(bone, "substepHz", 90);
        // ---- the lists ----
        var rootBody = new com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition();
        rootBody.boundBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine");
        rootBody.coneAngle = 37f;
        rootBody.sphereCollisionRadius = 0.09f;
        var tipBody = new com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition();
        tipBody.boundBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("head");
        tipBody.angularConstraintType =
                com.lowdragmc.entitystudio.core.animdynamics.AnimPhysAngularConstraintType.Angular;
        tipBody.twistAxis = com.lowdragmc.entitystudio.core.animdynamics.AnimPhysTwistAxis.AxisZ;
        tipBody.angularLimitsMin.set(-10f, -20f, -30f);
        tipBody.angularLimitsMax.set(10f, 20f, 30f);
        tipBody.linearYLimitType = com.lowdragmc.entitystudio.core.animdynamics.AnimPhysLinearConstraintType.Free;
        tipBody.linearAxesMin.set(0f, 0f, -0.1f);
        tipBody.linearAxesMax.set(0f, 0f, 0.2f);
        tipBody.boxExtents.set(0.1f, 0.2f, 0.3f);
        tipBody.localJointOffset.set(0f, -0.15f, 0f);
        tipBody.collisionType = com.lowdragmc.entitystudio.core.animdynamics.AnimPhysCollisionType.InnerSphere;
        setOption(
                bone,
                "bodies",
                com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition.write(rootBody) + ";"
                        + com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition.write(tipBody));
        setOption(bone, "sphericalLimits", "spine|0,0.5,0|0.75|false");
        setOption(bone, "planarLimits", "spine|0,-0.3,0|0,1,0");
        wire(model, seq, "pose", bone, "source");
        wire(model, bone, "pose", output, "result");

        // ⚠️ Through NBT first, which is how every real graph arrives: an option typed as something
        // the toolkit has no built-in serializer for (the bone fields) comes back EMPTY from disk
        // unless its codec is wired in, and the in-memory graph would never show it
        CompiledAnimGraph compiled = compile(helper, blueprint(roundTrip(graph)), "anim dynamics options");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
        assertTrue(
                helper,
                "the compiled graph has the anim dynamics node",
                !instance.animDynamicsNodes().isEmpty());
        var node = instance.animDynamicsNodes().get(0);
        var settings = node.settings();
        var defaults = new com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSettings();
        // ---- Setup ----
        assertEq(helper, "the root bone arrived", "spine", node.rootBone());
        assertEq(helper, "the tip bone arrived", "head", node.tipBone());
        assertTrue(helper, "bChain arrived (a boolean)", !settings.chain);
        assertTrue(
                helper,
                "the simulation space arrived (an enum, by name)",
                settings.simulationSpace
                        == com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSimSpaceType.BoneRelative);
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
                tip.angularConstraintType
                        == com.lowdragmc.entitystudio.core.animdynamics.AnimPhysAngularConstraintType.Angular);
        assertTrue(
                helper,
                "and its twist axis",
                tip.twistAxis == com.lowdragmc.entitystudio.core.animdynamics.AnimPhysTwistAxis.AxisZ);
        assertEq(helper, "and its angular limits", -20f, tip.angularLimitsMin.y, EPS);
        assertEq(helper, "…both ends", 30f, tip.angularLimitsMax.z, EPS);
        assertTrue(
                helper,
                "and its free Y axis",
                tip.linearYLimitType == com.lowdragmc.entitystudio.core.animdynamics.AnimPhysLinearConstraintType.Free);
        assertTrue(
                helper,
                "while X stays limited",
                tip.linearXLimitType
                        == com.lowdragmc.entitystudio.core.animdynamics.AnimPhysLinearConstraintType.Limited);
        assertEq(helper, "and its linear range", 0.2f, tip.linearAxesMax.z, EPS);
        assertEq(helper, "and its box", 0.3f, tip.boxExtents.z, EPS);
        assertEq(helper, "and its joint offset", -0.15f, tip.localJointOffset.y, EPS);
        assertTrue(
                helper,
                "and its collision type",
                tip.collisionType == com.lowdragmc.entitystudio.core.animdynamics.AnimPhysCollisionType.InnerSphere);
        assertEq(helper, "the limit row was parsed", 1, node.sphericalLimits().size());
        assertEq(helper, "with its radius", 0.75f, node.sphericalLimits().get(0).radius, EPS);
        assertEq(helper, "the plane row was parsed", 1, node.planarLimits().size());
        assertEq(helper, "with its normal", 1f, node.planarLimits().get(0).normal.y, EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>Every property an author can set is somewhere they can find it, and says what it
     * does.</b>
     *
     * <p>The node was reported unusable — "three array groups and no idea what they are for, no tips
     * on anything, no idea what any of it does" — and every part of that was true while every other
     * test was green: a property reaches the solver (the test above proves it) without ever being
     * reachable, or named, or explained.
     *
     * <p>So: every field of {@code AnimDynamicsSettings} is in exactly one of the Inspector's
     * categories, every field of it and of {@code AnimPhysBodyDefinition} carries a {@code name} and
     * a {@code tips} that the lang file resolves, and so does every category. Adding a property
     * without a home or a sentence about it fails here.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyAnimDynamicsPropertyIsInACategoryWithTips(GameTestHelper helper) {
        java.util.Set<String> named = langKeys(helper);
        assertTrue(helper, "the lang file was readable", named.size() > 100);
        java.util.List<String> inCategories = AnimDynamicsEditorNode.settingsFields();
        for (var field : com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSettings.class.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            assertEq(helper, "AnimDynamicsSettings." + field.getName() + " is in exactly one category", 1, (int)
                    inCategories.stream().filter(field.getName()::equals).count());
            assertNamedAndExplained(helper, named, "AnimDynamicsSettings." + field.getName(), field);
        }
        assertEq(helper, "and every category row is a property", inCategories.size(), (int)
                inCategories.stream().distinct().count());
        for (var field : com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition.class.getFields()) {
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
     * ⚠️ Every option a skeletal control declares survives editor → NBT → IR → compiled node,
     * <b>nested ids included</b> ({@code alphaScaleBiasClamp/clampMin}): the shared alpha table is
     * read back by reflection on both sides ({@code SettingsRows} / {@code SettingsOptions}), and
     * a field the two walks disagree about would compile to its default without a word — the same
     * silent failure the Anim Dynamics test above exists for.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObserveBonesOptionsReachTheCompiledNode(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel seq = addNode(model, SequencePlayerEditorNode.class);
        setOption(seq, "clip", "a");
        NodeModel observe =
                addNode(model, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ObserveBoneEditorNode.class);
        // ---- the node's own ----
        setOption(observe, "bone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine"));
        setOption(observe, "displaySpace", "ParentBoneSpace");
        setOption(observe, "relativeToRefPose", true);
        // ---- the shared alpha table, one of every kind it holds ----
        setOption(observe, "alphaInputType", "Curve");
        setOption(observe, "alphaCurveName", "FootIK");
        setOption(observe, "alphaScaleBias/scale", 0.5f);
        setOption(observe, "alphaBoolBlend/blendOutTime", 0.35f);
        setOption(observe, "alphaBoolBlend/blendOption", "CUBIC_IN_OUT");
        var drawn = new com.lowdragmc.entitystudio.core.curve.RichCurve();
        drawn.addKey(0f, 0f);
        drawn.addKey(0.5f, 0.9f);
        drawn.addKey(1f, 1f);
        setOption(
                observe,
                "alphaBoolBlend/customCurve",
                com.lowdragmc.entitystudio.core.curve.RichCurveCodec.toText(drawn));
        setOption(observe, "alphaScaleBiasClamp/clampResult", true);
        setOption(observe, "alphaScaleBiasClamp/clampMin", 0.25f);
        setOption(observe, "alphaScaleBiasClamp/interpSpeedDecreasing", 3f);
        setOption(observe, "lodThreshold", 2);
        wire(model, seq, "pose", observe, "source");
        wire(model, observe, "pose", output, "result");

        CompiledAnimGraph compiled = compile(helper, blueprint(roundTrip(graph)), "observe bone options");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
        var nodes = instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.ObserveBoneNode.class);
        assertEq(helper, "the compiled graph has the observe bone node", 1, nodes.size());
        var node = nodes.getFirst();
        var alpha = node.alpha();
        var defaults = new com.lowdragmc.entitystudio.core.animgraph.control.SkeletalControlAlpha();
        assertEq(helper, "the bone arrived", "spine", node.bone());
        assertTrue(
                helper,
                "the display space arrived (an enum, by name)",
                node.displaySpace()
                        == com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace.ParentBoneSpace);
        assertTrue(helper, "the ref-pose switch arrived", node.relativeToRefPose());
        assertTrue(
                helper,
                "the alpha input type arrived",
                alpha.alphaInputType == com.lowdragmc.entitystudio.core.animgraph.control.AlphaInputType.Curve);
        assertEq(helper, "the curve name arrived (a String)", "FootIK", alpha.alphaCurveName);
        assertEq(helper, "a nested float arrived", 0.5f, alpha.alphaScaleBias.scale, EPS);
        assertEq(helper, "and one two tables over", 0.35f, alpha.alphaBoolBlend.blendOutTime, EPS);
        assertTrue(
                helper,
                "a nested enum arrived",
                alpha.alphaBoolBlend.blendOption
                        == com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.CUBIC_IN_OUT);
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
     * ⚠️⚠️ The same guarantee the Anim Dynamics panel has, for every skeletal control: each field of
     * the shared alpha table and of the node's own settings — nested tables walked — is named and
     * explained in the lang file, every enum it offers has a translated choice, every category and
     * every readout row is titled and explained, and every option id the shared table produces is
     * an option the node actually declares.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everySkeletalControlPropertyIsNamedAndExplained(GameTestHelper helper) {
        java.util.Set<String> named = langKeys(helper);
        assertTrue(helper, "the lang file was readable", named.size() > 100);
        assertTableNamedAndExplained(
                helper,
                named,
                "SkeletalControlAlpha",
                com.lowdragmc.entitystudio.core.animgraph.control.SkeletalControlAlpha.class);
        assertTableNamedAndExplained(
                helper,
                named,
                "ObserveBoneSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.ObserveBoneSettings.class);
        for (var type : com.lowdragmc.entitystudio.core.animgraph.control.AlphaInputType.values()) {
            assertTrue(
                    helper,
                    "alpha input type " + type + " has a translated choice",
                    named.contains("es.skeletal_control.alpha_input_type." + type.name()));
        }
        for (var space : com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace.values()) {
            assertTrue(
                    helper,
                    "display space " + space + " has a translated choice",
                    named.contains("es.observe_bone.display_space." + space.name()));
        }
        for (String key : List.of(
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SkeletalControlEditorNode.ALPHA_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SkeletalControlEditorNode.PERFORMANCE_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ObserveBoneEditorNode.SKELETAL_CONTROL_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ObserveBoneEditorNode.OBSERVED_CATEGORY,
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
        var shared = com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SkeletalControlEditorNode.sharedOptionIds();
        assertTrue(
                helper,
                "the shared table produces nested ids: " + shared,
                shared.contains("alphaScaleBiasClamp/clampMin") && shared.contains("alphaBoolBlend/customCurve"));
        AnimGraph graph = new AnimGraph(true);
        NodeModel observe = addNode(
                graph.graphModel, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ObserveBoneEditorNode.class);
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
     * ⚠️ <b>The alpha pin follows the input type</b> — Unreal's {@code CustomizePinData}: {@code Float}
     * shows {@code alpha}, {@code Bool} shows {@code enabled}, {@code Curve} shows neither (the curve
     * name is an option). Changing the type re-defines the node, which is what makes the pins move.
     * Tested on Modify Bone, the first control with an alpha at all; Observe Bone hides its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAlphaPinFollowsTheInputType(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        NodeModel modify = addNode(
                graph.graphModel, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ModifyBoneEditorNode.class);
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
        NodeModel observe = addNode(
                graph.graphModel, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ObserveBoneEditorNode.class);
        assertTrue(
                helper,
                "Observe Bone has no alpha pin of any kind",
                !observe.getInputsById().containsKey("alpha")
                        && !observe.getInputsById().containsKey("enabled"));
        helper.succeed();
    }

    /**
     * ⚠️ The three IK-line nodes' options — vector pin defaults included, which travel as three
     * floats and were once dropped on the floor by the pin-constant export — survive editor → NBT →
     * IR → compiled node. Bones typed as {@code BoneName} in a settings table, a packed list of
     * leg rows, and the shin-tail extension all ride the same path.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theIKNodesOptionsReachTheCompiledNodes(GameTestHelper helper) {
        AnimGraph graph = new AnimGraph(true);
        var model = graph.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel seq = addNode(model, SequencePlayerEditorNode.class);
        setOption(seq, "clip", "a");
        NodeModel modify =
                addNode(model, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ModifyBoneEditorNode.class);
        setOption(modify, "bone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("arm"));
        setOption(modify, "translationMode", "Replace");
        setOption(modify, "translationSpace", "BoneSpace");
        setOption(modify, "scaleMode", "Additive");
        setInputConstant(modify, "translation", new org.joml.Vector3f(0.1f, 0.2f, 0.3f));
        NodeModel ik = addNode(model, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.TwoBoneIKEditorNode.class);
        setOption(ik, "ikBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("arm"));
        setOption(ik, "lowerBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine"));
        setOption(ik, "effectorLocationSpace", "BoneSpace");
        setOption(ik, "effectorTarget", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("root"));
        setOption(ik, "allowStretching", true);
        setOption(ik, "maxStretchScale", 1.5f);
        setOption(ik, "allowTwist", false);
        setOption(ik, "twistAxis", new org.joml.Vector3f(0f, 0f, 1f));
        setInputConstant(ik, "effectorLocation", new org.joml.Vector3f(0.3f, 0.2f, 0f));
        NodeModel legs = addNode(model, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode.class);
        setOption(legs, "reachPrecision", 0.01f);
        setOption(legs, "softPercentLength", 0.97f);
        var left = new com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition();
        left.ikFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("ik_l");
        left.fkFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("foot_l");
        left.hingeRotationAxis = com.lowdragmc.entitystudio.core.animgraph.control.BoneAxis.X;
        left.minRotationAngle = 20f;
        var right = new com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition();
        right.ikFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("ik_r");
        right.fkFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("ik_r");
        right.lowerBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("shin_r");
        right.enableKneeTwistCorrection = false;
        right.twistOffsetCurveName = "KneeTwist";
        ((com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode) ((ICustomNodeModel) legs).getNode())
                .setLegs(List.of(left, right));
        wire(model, seq, "pose", modify, "source");
        wire(model, modify, "pose", ik, "source");
        wire(model, ik, "pose", legs, "source");
        wire(model, legs, "pose", output, "result");

        CompiledAnimGraph compiled = compile(helper, blueprint(roundTrip(graph)), "ik node options");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
        instance.update(0.1f);

        var modifyNode = instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.ModifyBoneNode.class)
                .getFirst();
        assertEq(helper, "the bone arrived", "arm", modifyNode.bone());
        assertTrue(
                helper,
                "the translation mode arrived",
                modifyNode.settings().translationMode
                        == com.lowdragmc.entitystudio.core.animgraph.control.BoneModificationMode.Replace);
        assertTrue(
                helper,
                "the translation space arrived",
                modifyNode.settings().translationSpace
                        == com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace.BoneSpace);
        assertTrue(
                helper,
                "the scale mode arrived",
                modifyNode.settings().scaleMode
                        == com.lowdragmc.entitystudio.core.animgraph.control.BoneModificationMode.Additive);
        var translation = modifyNode.lastTranslation(instance, new org.joml.Vector3f());
        assertEq(helper, "the vector pin's default arrived: x", 0.1f, translation.x, EPS);
        assertEq(helper, "…y", 0.2f, translation.y, EPS);
        assertEq(helper, "…z", 0.3f, translation.z, EPS);

        var ikNode = instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.TwoBoneIKNode.class)
                .getFirst();
        assertEq(helper, "the IK bone arrived", "arm", ikNode.ikBone());
        assertEq(helper, "the lower bone arrived", "spine", ikNode.lowerBone());
        assertTrue(
                helper,
                "the effector space arrived",
                ikNode.settings().effectorLocationSpace
                        == com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace.BoneSpace);
        assertEq(
                helper,
                "a BoneName in a settings table arrived",
                "root",
                ikNode.settings().effectorTarget.name());
        assertTrue(helper, "stretching arrived", ikNode.settings().allowStretching);
        assertEq(helper, "and its scale", 1.5f, ikNode.settings().maxStretchScale, EPS);
        assertTrue(helper, "allow twist arrived", !ikNode.settings().allowTwist);
        assertEq(helper, "a vector in a settings table arrived", 1f, ikNode.settings().twistAxis.z, EPS);

        var legNode = instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.LegIKNode.class)
                .getFirst();
        assertEq(helper, "reach precision arrived", 0.01f, legNode.settings().reachPrecision, EPS);
        assertEq(helper, "soft percent arrived", 0.97f, legNode.settings().softPercentLength, EPS);
        assertEq(helper, "both legs arrived", 2, legNode.legs().size());
        assertEq(
                helper,
                "the left leg's goal",
                "ik_l",
                legNode.legs().get(0).ikFootBone.name());
        assertTrue(
                helper,
                "and its hinge axis (an enum in a row)",
                legNode.legs().get(0).hingeRotationAxis
                        == com.lowdragmc.entitystudio.core.animgraph.control.BoneAxis.X);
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
     * ⚠️ Each of these nodes lists its settings class's top-level fields <b>by hand</b>, while the
     * compiler reads the same class <b>reflectively</b>. The two drift silently: add a
     * {@code @Configurable} field and forget the list, and there is no Inspector row, the option is
     * never persisted, and the compiler reads the default for ever — no error anywhere. Anim
     * Dynamics has had this gate since its own round ({@code everyAnimDynamicsPropertyIsInACategoryWithTips});
     * the six skeletal control nodes had none, and three of them carried a javadoc promising a guard
     * test that did not exist.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everySkeletalControlSettingsFieldHasAHomeInTheInspector(GameTestHelper helper) {
        assertEveryFieldListed(
                helper,
                "ObserveBoneSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.ObserveBoneSettings.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ObserveBoneEditorNode.settingsFields());
        assertEveryFieldListed(
                helper,
                "ModifyBoneSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.ModifyBoneSettings.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ModifyBoneEditorNode.settingsFields());
        assertEveryFieldListed(
                helper,
                "TwoBoneIKSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.TwoBoneIKSettings.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.TwoBoneIKEditorNode.settingsFields());
        assertEveryFieldListed(
                helper,
                "LegIKSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.LegIKSettings.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode.settingsFields());
        assertEveryFieldListed(
                helper,
                "FabrikSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.FabrikSettings.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FabrikEditorNode.settingsFields());
        assertEveryFieldListed(
                helper,
                "CcdIkSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.CcdIkSettings.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.CcdIkEditorNode.settingsFields());
        assertEveryFieldListed(
                helper,
                "SplineIkSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.SplineIkSettings.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SplineIkEditorNode.settingsFields());
        assertEveryFieldListed(
                helper,
                "LookAtSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.LookAtSettings.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LookAtEditorNode.settingsFields());
        assertEveryFieldListed(
                helper,
                "FootPlacementSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementSettings.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode.settingsFields());
        assertEveryFieldListed(
                helper,
                "StrideWarpingSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.StrideWarpingSettings.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.StrideWarpingEditorNode.settingsFields());
        assertEveryControlDiscovered(helper);
        helper.succeed();
    }

    /**
     * The same guarantee for <b>every</b> skeletal control in the registry, found rather than listed.
     *
     * <p>⚠️⚠️⚠️ The block above is a hand-written list of ten, and a list is what its author
     * remembered. The eleventh control shipped with no row check at all and the suite stayed green —
     * the same shape as the check that asked the two nodes I had wired whether they were wired
     * (doc 36 §9.14). This walks the node registry instead, so a control cannot be added without
     * being checked.
     *
     * <p>The convention it relies on is the one all of them already follow: a control with a
     * settings table holds it in a {@code static DEFAULTS} field and lists its fields from a
     * {@code static settingsFields()}. A control with no table (Apply Limits, which is nothing but
     * a row list) has neither and is skipped — but a control with one and not the other is the
     * mistake this is here to catch.
     */
    private static void assertEveryControlDiscovered(GameTestHelper helper) {
        int checked = 0;
        for (Class<?> nodeClass :
                com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph.NODE_REGISTRY.getNodeClasses()) {
            if (!com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SkeletalControlEditorNode.class.isAssignableFrom(
                    nodeClass)) {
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
        // ⚠️ The gate: a registry that answered with nothing would pass every assertion above.
        assertTrue(helper, "the registry actually held skeletal controls to check, found " + checked, checked >= 10);
    }

    /** Both directions: every field of the class is listed once, and every name listed is a field. */
    private static void assertEveryFieldListed(
            GameTestHelper helper, String label, Class<?> settings, List<String> listed) {
        java.util.Set<String> fields = new java.util.LinkedHashSet<>();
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
        java.util.Set<String> named = langKeys(helper);
        assertTableNamedAndExplained(
                helper,
                named,
                "ModifyBoneSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.ModifyBoneSettings.class);
        assertTableNamedAndExplained(
                helper,
                named,
                "TwoBoneIKSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.TwoBoneIKSettings.class);
        assertTableNamedAndExplained(
                helper, named, "LegIKSettings", com.lowdragmc.entitystudio.core.animgraph.control.LegIKSettings.class);
        assertTableNamedAndExplained(
                helper,
                named,
                "LegIKDefinition",
                com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition.class);
        assertTableNamedAndExplained(
                helper,
                named,
                "FabrikSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.FabrikSettings.class);
        assertTableNamedAndExplained(
                helper, named, "CcdIkSettings", com.lowdragmc.entitystudio.core.animgraph.control.CcdIkSettings.class);
        assertTableNamedAndExplained(
                helper,
                named,
                "SplineIkSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.SplineIkSettings.class);
        // ⚠️ The two row types have no settings class of their own, so `assertEveryFieldListed`
        // cannot reach them — this is the only guard they get.
        assertTableNamedAndExplained(
                helper,
                named,
                "AngularRangeLimit",
                com.lowdragmc.entitystudio.core.animgraph.control.AngularRangeLimit.class);
        assertTableNamedAndExplained(
                helper,
                named,
                "SplineControlPoint",
                com.lowdragmc.entitystudio.core.animgraph.control.SplineControlPoint.class);
        assertTableNamedAndExplained(
                helper,
                named,
                "OrientationWarpingSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.OrientationWarpingSettings.class);
        assertTableNamedAndExplained(
                helper, named, "WarpBoneRow", com.lowdragmc.entitystudio.core.animgraph.control.WarpBoneRow.class);
        for (String key : List.of(
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ModifyBoneEditorNode.TRANSLATION_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ModifyBoneEditorNode.ROTATION_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ModifyBoneEditorNode.SCALE_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.TwoBoneIKEditorNode.IK_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.TwoBoneIKEditorNode.EFFECTOR_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.TwoBoneIKEditorNode.JOINT_TARGET_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode.SETTINGS_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode.LEGS_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FabrikEditorNode.EFFECTOR_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FabrikEditorNode.SOLVER_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.CcdIkEditorNode.EFFECTOR_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.CcdIkEditorNode.SOLVER_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ApplyLimitsEditorNode.LIMITS_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SplineIkEditorNode.CURVE_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SplineIkEditorNode.TWIST_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SplineIkEditorNode.POINTS_CATEGORY,
                "es.leg_ik.leg",
                // ⚠️ These two are the row titles the list editor turns into a tooltip key at
                // RUNTIME (`RowListConfigurator` appends ".tips"), which the lang coverage test's
                // literal scan cannot see. Both were missing until this guard was extended.
                "es.apply_limits.limit",
                "es.spline_ik.point",
                "es.orientation_warping.spine_bone",
                "es.orientation_warping.ik_foot_bone",
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OrientationWarpingEditorNode.SETTINGS_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OrientationWarpingEditorNode.SPINE_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OrientationWarpingEditorNode.FEET_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OrientationWarpingEditorNode.INTERP_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OrientationWarpingEditorNode
                        .EXPERIMENTAL_CATEGORY)) {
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
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ModifyBoneEditorNode.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.TwoBoneIKEditorNode.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FabrikEditorNode.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.CcdIkEditorNode.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ApplyLimitsEditorNode.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SplineIkEditorNode.class)) {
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
        NodeModel feet =
                addNode(model, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode.class);
        setOption(feet, "pelvisBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine"));
        setOption(feet, "ikFootRootBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("root"));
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
        var left = new com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition();
        left.fkFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("foot_l");
        left.ikFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("ik_l");
        left.ballBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("ball_l");
        left.speedCurveName = "FootSpeed_L";
        var right = new com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition();
        right.fkFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("ik_r");
        right.ikFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("ik_r");
        right.lowerBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of("shin_r");
        right.numBonesInLimb = 3;
        right.disableLegCurveName = "NoLeg_R";
        ((com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode)
                        ((ICustomNodeModel) feet).getNode())
                .setLegs(List.of(left, right));
        wire(model, seq, "pose", feet, "source");
        wire(model, feet, "pose", output, "result");

        CompiledAnimGraph compiled = compile(helper, blueprint(roundTrip(graph)), "foot placement options");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
        instance.update(0.1f);

        var node = instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.FootPlacementNode.class)
                .getFirst();
        var settings = node.settings();
        assertEq(helper, "the pelvis arrived", "spine", settings.pelvisBone.name());
        assertEq(helper, "the IK root arrived", "root", settings.ikFootRootBone.name());
        assertTrue(
                helper,
                "the speed mode arrived",
                settings.plantSpeedMode
                        == com.lowdragmc.entitystudio.core.animgraph.control.WarpingEvaluationMode.Graph);
        assertTrue(
                helper,
                "an enum in a nested table arrived",
                settings.plantSettings.lockType
                        == com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLockType.LockRotation);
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
                settings.pelvisSettings.actorMovementCompensationMode
                        == com.lowdragmc.entitystudio.core.animgraph.control.ActorMovementCompensationMode.WorldSpace);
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
        java.util.Set<String> named = langKeys(helper);
        assertTableNamedAndExplained(
                helper,
                named,
                "FootPlacementSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementSettings.class);
        assertTableNamedAndExplained(
                helper,
                named,
                "FootPlacementLegDefinition",
                com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition.class);
        for (String key : List.of(
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode.SETTINGS_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode.LEGS_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode.PLANT_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode.INTERPOLATION_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode.TRACE_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode.PELVIS_CATEGORY,
                "es.foot_placement.leg")) {
            assertTrue(helper, key + " has a name", named.contains(key));
            assertTrue(helper, key + " says what it is for", named.contains(key + ".tips"));
        }
        for (String key : List.of("es.node.foot_placement", "es.gizmo.foot_placement")) {
            assertTrue(helper, key + " is in the lang file", named.contains(key));
        }
        AnimGraph graph = new AnimGraph(true);
        var node = (AnimEditorNode) ((ICustomNodeModel) addNode(
                        graph.graphModel,
                        com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode.class))
                .getNode();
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
        NodeModel look = addNode(model, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LookAtEditorNode.class);
        setOption(look, "bone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("arm"));
        setOption(look, "lookAtTarget", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("root"));
        setOption(look, "lookAtAxis/axis", new org.joml.Vector3f(0f, 0f, 1f));
        setOption(look, "lookAtAxis/inLocalSpace", false);
        setOption(look, "useLookUpAxis", true);
        setOption(look, "interpolationType", "Sinusoidal");
        setOption(look, "lookAtClamp", 30f);
        setOption(look, "interpolationTime", 0.25f);
        setInputConstant(look, "lookAtLocation", new org.joml.Vector3f(0.5f, 0.25f, 0f));
        wire(model, seq, "pose", look, "source");
        wire(model, look, "pose", output, "result");

        CompiledAnimGraph compiled = compile(helper, blueprint(roundTrip(graph)), "look at options");
        var instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true));
        instance.update(0.1f);

        var node = instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.LookAtNode.class)
                .getFirst();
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
        assertTrue(
                helper,
                "the easing arrived",
                node.settings().interpolationType
                        == com.lowdragmc.entitystudio.core.animgraph.control.InterpolationBlend.Sinusoidal);
        assertEq(helper, "the clamp", 30f, node.settings().lookAtClamp, EPS);
        assertEq(helper, "the time", 0.25f, node.settings().interpolationTime, EPS);
        var location = node.lastLocation(instance, new org.joml.Vector3f());
        assertEq(helper, "the pin's default arrived: x", 0.5f, location.x, EPS);
        assertEq(helper, "…y", 0.25f, location.y, EPS);
        helper.succeed();
    }

    /** The same guarantee for Look At's table — its nested axes walked — its categories, enum and gizmo. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyLookAtPropertyIsNamedAndExplained(GameTestHelper helper) {
        java.util.Set<String> named = langKeys(helper);
        assertTableNamedAndExplained(
                helper,
                named,
                "LookAtSettings",
                com.lowdragmc.entitystudio.core.animgraph.control.LookAtSettings.class);
        for (String key : List.of(
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LookAtEditorNode.TARGET_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LookAtEditorNode.CONTROL_CATEGORY)) {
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
        var node = (AnimEditorNode) ((ICustomNodeModel) addNode(
                        graph.graphModel, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LookAtEditorNode.class))
                .getNode();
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
        java.util.Set<String> named = langKeys(helper);
        assertTrue(helper, "the lang file was readable", named.size() > 100);
        assertTableNamedAndExplained(
                helper, named, "BlendListSettings", com.lowdragmc.entitystudio.core.animgraph.BlendListSettings.class);
        // and the two-way Blend's: the alpha recipe it shares with the skeletal controls, and its Option two
        assertTableNamedAndExplained(
                helper,
                named,
                "TwoWayBlendSettings",
                com.lowdragmc.entitystudio.core.animgraph.TwoWayBlendSettings.class);
        for (String key : List.of(
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes.BLEND_TYPE_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes.OPTION_CATEGORY,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendEditorNode.SETTINGS_CATEGORY,
                "es.blend_list.blend_profile",
                "es.blend_list.separate_false_profile",
                "es.blend_list.false_blend_profile")) {
            assertTrue(helper, key + " has a name", named.contains(key));
            assertTrue(helper, key + " says what it is for", named.contains(key + ".tips"));
        }
        AnimGraph graph = new AnimGraph(true);
        for (Class<? extends Node> type : List.<Class<? extends Node>>of(
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes.ByBool.class,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes.ByInt.class,
                BlendEditorNode.class)) {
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

    /** Every {@code @Configurable} field of a settings table, nested tables walked, is named and explained. */
    private static void assertTableNamedAndExplained(
            GameTestHelper helper, java.util.Set<String> named, String what, Class<?> table) {
        for (var field : table.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            assertNamedAndExplained(helper, named, what + "." + field.getName(), field);
            if (com.lowdragmc.entitystudio.core.animgraph.compile.SettingsOptions.isNested(field.getType())) {
                assertTableNamedAndExplained(helper, named, what + "." + field.getName(), field.getType());
            }
            // an enum field's dropdown shows translated names: one key per constant, under the field's own or else
            // the enum's — EnumLabels' two places, in its order. ⚠️ The enum's spelled out rather than asked of
            // EnumAccessor, which answers with the bare name when the key is not loaded — and on a server none is
            if (field.getType().isEnum()
                    && field.getType() != com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.class) {
                var configurable =
                        field.getAnnotation(com.lowdragmc.lowdraglib2.configurator.annotation.Configurable.class);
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
            GameTestHelper helper, java.util.Set<String> named, String what, java.lang.reflect.Field field) {
        var configurable = field.getAnnotation(com.lowdragmc.lowdraglib2.configurator.annotation.Configurable.class);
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
    static java.util.Set<String> langKeys(GameTestHelper helper) {
        try (var stream = AnimGraphGameTest.class.getResourceAsStream("/assets/entitystudio/lang/en_us.json")) {
            if (stream == null) {
                helper.fail("the lang file is not on the classpath");
                return java.util.Set.of();
            }
            try (var reader = new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)) {
                return com.google.gson.JsonParser.parseReader(reader)
                        .getAsJsonObject()
                        .keySet();
            }
        } catch (java.io.IOException e) {
            helper.fail("the lang file could not be read: " + e);
            return java.util.Set.of();
        }
    }

    /**
     * ⚠️ Unreal's {@code bDoEval}: off, the node is a pass-through — the graph reaches it and it
     * hands the source pose on without ever running the simulation. The one switch that turns a
     * chain off from the ASSET rather than from a pin, and the node's own gate rather than the
     * solver's ({@code bDoUpdate} freezes a chain that is still written; this never writes).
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
        setOption(bone, "rootBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of("spine"));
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

    private static boolean canDelete(com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph graph, NodeModel node) {
        return graph.canExecuteCommand(new GraphCommands.DeleteElementsCommand(java.util.List.of(node)));
    }

    // ---- builders

    /** seq(a) + seq(b) → blend(alpha=0.5) → Output Pose. */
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

    private static com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance bindWithSpace(
            CompiledAnimGraph compiled, BlendSpace space) {
        return com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding.bind(
                        compiled,
                        skeleton3(),
                        resolver(constX("slow", "spine", 1f, 1f, true), constX("fast", "spine", 3f, 1f, true)),
                        name -> space.name().equals(name) ? space : null)
                .newInstance();
    }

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
     * A State Machine node in {@code root} whose body is { Entry → Idle(idleClip),
     * Idle → Walk(walkClip) with rule state_time &gt; 0.25 and duration 0 }. Left unwired —
     * callers hook its pose output wherever the test needs it.
     */
    /**
     * The state machine every test here shares: Idle -> Walk once {@code state_time > 0.25}, cutting
     * over with no crossfade. The construction itself now lives in {@link ESGameTestHelpers}, since
     * it is the only path from an author's click to the IR and more than one suite needs it.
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
