package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution;
import com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * A named curve on a clip, read from the Event Graph by {@code Get Curve Value}.
 *
 * <p>The blend arithmetic has unit tests; what needs a GameTest is the <b>node</b>, because building
 * one requires the KilaGraph registry. And the thing most worth pinning is the shape of the read:
 * Unreal does <b>not</b> bind a curve to a same-named variable, and neither do we — a curve called
 * {@code FootIK} does nothing at all until an author asks for it by name
 * ({@code AnimInstance.h:1239-1265}). That is a decision, not an omission, so it gets an assertion.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CurveValueGameTest {

    private static final float EPS = 1e-3f;

    private CurveValueGameTest() {}

    /** The whole chain: a clip's curve → the player's accumulation → the node → a variable. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCurveOnAClipReachesTheEventGraph(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        wireCurveToSpeed(blueprint, "FootIK");

        AnimGraphInstance instance = running(
                helper,
                blueprint,
                "curve read",
                clipWithCurve("a", "FootIK", 0.25f),
                clipWithCurve("b", "FootIK", 0.75f));

        // alpha 0 -> all of clip "a"
        instance.setFloat(instance.paramIndex("Mix"), 0f);
        instance.update(1f / 20f);
        instance.update(1f / 20f); // curves are produced by the pose walk, so the read is one behind
        assertEq(helper, "the node read clip a's curve", 0.25f, instance.getParam(instance.paramIndex("Speed")), EPS);

        // and mid-blend it is the weighted sum, not either end
        instance.setFloat(instance.paramIndex("Mix"), 0.5f);
        instance.update(1f / 20f);
        instance.update(1f / 20f);
        assertEq(
                helper, "and mid-blend, the blended value", 0.5f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ A curve does <b>not</b> write the variable of the same name.
     *
     * <p>This project has already shipped the other arrangement once and taken it out again:
     * {@code AnimContext}'s derived bits overwrote same-named variables every frame, so an author's
     * own wire into their own variable did nothing, with nothing to say so (design doc README §6).
     * A curve named exactly like a variable has to leave it alone.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCurveDoesNotQuietlyWriteASameNamedVariable(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        // no Get Curve Value node at all: nothing reads the curve
        AnimGraphInstance instance = running(
                helper, blueprint, "no auto-binding", clipWithCurve("a", "Speed", 9f), clipWithCurve("b", "Speed", 9f));

        instance.setFloat(instance.paramIndex("Speed"), 2f);
        for (int i = 0; i < 5; i++) {
            instance.update(1f / 20f);
        }
        assertEq(
                helper,
                "the variable is what the author set it to, not what the curve says",
                2f,
                instance.getParam(instance.paramIndex("Speed")),
                EPS);
        assertEq(
                helper,
                "and the curve itself is being produced, so this is not a broken fixture",
                9f,
                instance.curveValue("Speed"),
                EPS);
        helper.succeed();
    }

    /** A name no clip carries reads 0 — the node has to tolerate a typo, not throw. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnknownCurveNameReadsZero(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        wireCurveToSpeed(blueprint, "NoSuchCurve");
        AnimGraphInstance instance = running(
                helper, blueprint, "unknown curve", clipWithCurve("a", "FootIK", 1f), clipWithCurve("b", "FootIK", 1f));
        instance.setFloat(instance.paramIndex("Speed"), 5f);
        instance.update(1f / 20f);
        instance.update(1f / 20f);
        assertEq(
                helper,
                "reads 0 rather than throwing or holding the old value",
                0f,
                instance.getParam(instance.paramIndex("Speed")),
                EPS);
        helper.succeed();
    }

    /** The saved-asset path, frozen executor and all — how a world entity runs one. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSavedCurveReadRunsUnderAFrozenExecutor(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        wireCurveToSpeed(blueprint, "FootIK");

        CompoundTag asset = AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
        CompoundTag eventTag = asset.get(AnimationBlueprint.EVENT_TAG) instanceof CompoundTag tag ? tag : null;
        assertTrue(helper, "the asset carries an event segment", eventTag != null);

        CompiledAnimGraph compiled = compile(helper, blueprint, "saved curve read");
        AnimGraphInstance instance =
                instantiate(compiled, clipWithCurve("a", "FootIK", 0.25f), clipWithCurve("b", "FootIK", 0.75f));
        EsEventGraph graph = SharedEventGraphs.get("test:curve", eventTag, compiled.params());
        assertTrue(helper, "the saved graph deserialized", graph != null);
        String curveRef = com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers.ref(
                com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun.class, "getCurveValue");
        assertTrue(
                helper,
                "and the Get Curve Value node came back with it",
                graph.graphModel.getNodeModels().stream()
                        .anyMatch(model -> model instanceof ICustomNodeModel custom
                                && custom.getNode()
                                        instanceof
                                        com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.CallFunction call
                                && curveRef.equals(call.memberRef())
                                && call.member() != null));
        instance.setEventGraph(EventGraphExecution.create(graph, true));

        instance.setFloat(instance.paramIndex("Mix"), 0f);
        instance.update(1f / 20f);
        instance.update(1f / 20f);
        assertEq(
                helper,
                "a frozen executor off the saved asset read the curve",
                0.25f,
                instance.getParam(instance.paramIndex("Speed")),
                EPS);
        helper.succeed();
    }

    // ---- fixtures

    private static Clip clipWithCurve(String name, String curveName, float value) {
        Track track =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0, 0, 0, 0, 0, 0
                });
        return new Clip(
                name,
                1f,
                true,
                new Track[] {track},
                Clip.NO_NOTIFIES,
                new ClipCurve[] {
                    new ClipCurve(curveName, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {value, value})
                },
                null);
    }

    /** {@code Blend(a, b, alpha = Mix)}, with Speed free for the Event Graph to write. */
    private static AnimationBlueprint blendBlueprint() {
        AnimGraph main = new AnimGraph(true);
        var model = main.graphModel;
        NodeModel output = null;
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof OutputPoseEditorNode) {
                output = nodeModel;
            }
        }
        NodeModel blend = addNode(model, BlendEditorNode.class);
        NodeModel seqA = addNode(model, SequencePlayerEditorNode.class);
        NodeModel seqB = addNode(model, SequencePlayerEditorNode.class);
        setOption(seqA, "clip", "a");
        setOption(seqB, "clip", "b");
        wire(model, seqA, "pose", blend, "a");
        wire(model, seqB, "pose", blend, "b");
        wire(model, blend, "pose", output, "result");

        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Speed");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Mix");

        NodeModel alpha = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(-400, 200));
        com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode.writeOption(alpha, "var", "Mix");
        wire(model, alpha, "out", blend, "alpha");
        return blueprint;
    }

    /** {@code Speed = GetCurveValue(name)} — one statement off the entry. */
    private static void wireCurveToSpeed(AnimationBlueprint blueprint, String curveName) {
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();
        NodeModel read = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction(
                event,
                com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun.class,
                "getCurveValue",
                new Vector2f(-600, 0));
        setInputConstant(read, "curveName", curveName);
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-200, 0));
        setOption(set, "var", "Speed");
        wire(event, read, com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.RESULT, set, "value");
        wire(event, entry, "next", set, "trigger");
    }

    private static AnimGraphInstance running(
            GameTestHelper helper, AnimationBlueprint blueprint, String label, Clip... clips) {
        CompiledAnimGraph compiled = compile(helper, blueprint, label);
        AnimGraphInstance instance = instantiate(compiled, clips);
        CompoundTag eventTag =
                blueprint.eventGraph().graphModel.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
        instance.setEventGraph(
                EventGraphExecution.create(SharedEventGraphs.deserializeStandalone(eventTag, compiled.params()), true));
        assertTrue(helper, label + ": a runner was installed", instance.hasEventGraph());
        return instance;
    }
}
