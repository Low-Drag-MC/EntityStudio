package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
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
import com.lowdragmc.kilagraph.blueprint.BlueprintGraph;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.AssertNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.PrintNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.action.RunCommandNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.block.MiningNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtGetNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.world.FindStructureNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.world.GetBlockNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * The Event Graph <b>running</b> — a KilaGraph blueprint driving an EntityStudio animation.
 *
 * <p>These are GameTests rather than JUnit because building one needs the node registry, which
 * comes from the ModList annotation scan and does not exist under a plain JUnit run — the same
 * reason KilaGraph excludes its own executor tests from {@code test}.
 *
 * <p><b>What these cover that the UI scenario does not.</b> {@code es_event_graph} drives the
 * <i>editor preview</i>, which runs an unfrozen private copy off the open document. A world entity
 * takes a different path in every respect that can break: the graph comes out of the saved asset,
 * it is shared across the crowd, and its executor is frozen. That path had no coverage at all, and
 * its failure mode is the worst kind — the entity simply does not run its Event Graph, with nothing
 * logged and nothing to see. So the first test here walks the asset path end to end.
 */
@GameTestHolder(EntityStudio.MODID)
public final class EventGraphGameTest {

    private static final float EPS = 1e-3f;

    private EventGraphGameTest() {
    }

    /**
     * Editor document → saved asset → the {@code event} segment → shared graph → frozen executor →
     * a value in the parameter block. Every hop a world entity makes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSavedEventGraphDrivesTheParameterBlock(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        NodeModel entry = wireLength(blueprint);
        assertTrue(helper, "the fixture wired an entry", entry != null);

        CompoundTag asset = AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
        CompoundTag eventTag = asset.get(AnimationBlueprint.EVENT_TAG) instanceof CompoundTag tag ? tag : null;
        assertTrue(helper, "the asset carries an event segment", eventTag != null);

        CompiledAnimGraph compiled = compile(helper, blueprint, "saved event graph");
        AnimGraphInstance instance = instantiate(compiled,
                constX("a", "spine", 1f, 1f, true), constX("b", "spine", 3f, 1f, true));

        EsEventGraph graph = SharedEventGraphs.get("test:saved", eventTag, compiled.params());
        assertTrue(helper, "the saved graph deserialized", graph != null);
        // frozen: exactly how a world entity runs one
        instance.setEventGraph(EventGraphExecution.create(graph, true));
        assertTrue(helper, "a runner was installed", instance.hasEventGraph());

        int velocity = instance.paramIndex("Velocity");
        instance.setFloat(velocity, 3f);
        instance.setFloat(velocity + 1, 0f);
        instance.setFloat(velocity + 2, 4f);
        instance.update(1f / 20f);

        assertEq(helper, "a frozen executor off the saved asset computed length(3,0,4)",
                5f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * The value the Event Graph derives reaches the pose in the <b>same</b> update.
     *
     * <p>This is the ordering the whole design hangs on: the Event Graph runs first, inside
     * {@code update}, so a blend weight it computes is the weight this frame's pose is blended
     * with. A host that ran it itself — or a hook placed after the tree walk — would be one frame
     * late on everything derived, and every assertion about the <i>value</i> would still pass.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatTheEventGraphDerivesDrivesThisFramesPose(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        wireLength(blueprint);
        CompiledAnimGraph compiled = compile(helper, blueprint, "pose driven by event graph");
        AnimGraphInstance instance = instantiate(compiled,
                constX("a", "spine", 1f, 1f, true), constX("b", "spine", 3f, 1f, true));
        instance.setEventGraph(EventGraphExecution.create(
                SharedEventGraphs.deserializeStandalone(serializedEvent(blueprint), compiled.params()), true));

        // Speed is the blend alpha. length(1,0,0) = 1 → all of clip "b" (spine x = 3).
        int velocity = instance.paramIndex("Velocity");
        instance.setFloat(velocity, 1f);
        instance.setFloat(velocity + 1, 0f);
        instance.setFloat(velocity + 2, 0f);
        assertEq(helper, "alpha 1 blends fully to b", 3f, spineX(instance, 1f / 20f), EPS);

        // and the very next update, with a different velocity, must move the pose too — not lag
        instance.setFloat(velocity, 0f);
        assertEq(helper, "alpha 0 blends fully back to a, in the same update",
                1f, spineX(instance, 1f / 20f), EPS);
        helper.succeed();
    }

    /**
     * One graph, two entities, two memories.
     *
     * <p>The prepared structure is shared — that is the whole reason a crowd is affordable — but
     * {@code Interp To}'s memory lives on the executor. Sharing a runner would make a thousand
     * characters agree on one smoothed value, which looks like a physics bug, not a wiring bug.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoInstancesShareAGraphButNotItsMemory(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        wireInterp(blueprint);
        CompiledAnimGraph compiled = compile(helper, blueprint, "shared graph");
        CompoundTag eventTag = serializedEvent(blueprint);

        EsEventGraph shared = SharedEventGraphs.get("test:shared", eventTag, compiled.params());
        EsEventGraph again = SharedEventGraphs.get("test:shared", eventTag, compiled.params());
        assertTrue(helper, "the same asset yields the same graph object", shared == again);

        AnimGraphInstance one = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        AnimGraphInstance two = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        one.setEventGraph(EventGraphExecution.create(shared, true));
        two.setEventGraph(EventGraphExecution.create(shared, true));

        one.setFloat(one.paramIndex("Rate"), 5f);
        two.setFloat(two.paramIndex("Rate"), 5f);
        one.setFloat(one.paramIndex("Target"), 10f);
        two.setFloat(two.paramIndex("Target"), 0f);
        for (int i = 0; i < 20; i++) {
            one.update(1f / 20f);
            two.update(1f / 20f);
        }
        float a = one.getParam(one.paramIndex("Speed"));
        float b = two.getParam(two.paramIndex("Speed"));
        assertTrue(helper, "the first eased towards 10 (was " + a + ")", a > 5f);
        assertTrue(helper, "the second stayed near 0 (was " + b + ")", b < 1f);
        helper.succeed();
    }

    /**
     * A statement sees what the statement before it wrote.
     *
     * <p>A pure node is worked out again for each statement that reads it (KilaGraph, as Unreal), so a
     * {@code Get} pulled before the {@code Set} is read afresh after it — and everything pure downstream
     * of it with it. The old compiled Event Graph guaranteed statement order, so losing it here would be
     * a silent behavioural regression: an author would find that order matters except when it doesn't.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStatementSeesWhatTheStatementBeforeItWrote(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        declare(blueprint, VarType.FLOAT, "Echo");
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();

        // ONE Get node, used on both sides of the write. Two separate Get nodes would prove
        // nothing: each is worked out for its own reader either way — which is exactly how the
        // first version of this test managed to pass with the fix removed.
        NodeModel getEcho = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-600, 0));
        setOption(getEcho, "var", "Echo");

        // statement 1: park the pre-write value somewhere — this pulls BOTH the Get and the Add
        // downstream of it
        NodeModel echoPlusEcho = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode.class,
                new Vector2f(-450, -60));
        wire(event, getEcho, "out", echoPlusEcho, "in1");
        wire(event, getEcho, "out", echoPlusEcho, "in2");
        NodeModel before = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-300, -120));
        setOption(before, "var", "Target");
        wire(event, echoPlusEcho, "out", before, "value");
        wire(event, entry, "next", before, "trigger");

        // statement 2: write Echo
        NodeModel writeEcho = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-300, 40));
        setOption(writeEcho, "var", "Echo");
        setInputConstant(writeEcho, "value", 7f);
        wire(event, before, "next", writeEcho, "trigger");

        // statement 3: read it again — through the same Get, but THROUGH A PURE NODE: the Add was
        // already pulled for statement 1, so what it answers now says whether a read goes stale
        // between statements, all the way down, rather than only at the Get.
        NodeModel copy = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(120, 0));
        setOption(copy, "var", "Speed");
        wire(event, echoPlusEcho, "out", copy, "value");
        wire(event, writeEcho, "next", copy, "trigger");

        CompiledAnimGraph compiled = compile(helper, blueprint, "ordered statements");
        AnimGraphInstance instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        instance.setEventGraph(EventGraphExecution.create(
                SharedEventGraphs.deserializeStandalone(serializedEvent(blueprint), compiled.params()), true));

        instance.update(1f / 20f);
        assertEq(helper, "the statement before the write saw the OLD value",
                0f, instance.getParam(instance.paramIndex("Target")), EPS);
        // 7 + 7, read back through the SAME Add that statement 1 already pulled
        assertEq(helper, "a pure node downstream of the Get also saw the new value",
                14f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * A non-finite value must not latch into a damped node's memory.
     *
     * <p>{@code Interp To} computes each frame from the value it kept last frame, so one infinity
     * or NaN arriving once poisons that entity for as long as it lives — and it is one divide-by-zero
     * upstream away, using a stock KilaGraph node. Holding the last good value degrades to "stopped
     * easing"; latching degrades to "this character is broken until it despawns".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNonFiniteValueDoesNotPoisonTheDampedNode(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();

        // 10^40 through KilaGraph's own Pow. Divide would have been the obvious source, but it
        // guards against a zero denominator and returns 0 — a detail worth knowing, because it
        // means the first version of this test could not fail. Pow has no such guard and float
        // overflows to infinity.
        NodeModel pow = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.math.PowNode.class,
                new Vector2f(-800, 0));
        setInputConstant(pow, "base", 10f);
        setInputConstant(pow, "exp", 40f);
        NodeModel interp = addNode(event, EsEventNodes.InterpTo.class, new Vector2f(-500, 0));
        wire(event, pow, "out", interp, "target");
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-200, 0));
        setOption(set, "var", "Speed");
        wire(event, interp, "out", set, "value");
        wire(event, entry, "next", set, "trigger");

        CompiledAnimGraph compiled = compile(helper, blueprint, "non-finite");
        AnimGraphInstance instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        instance.setEventGraph(EventGraphExecution.create(
                SharedEventGraphs.deserializeStandalone(serializedEvent(blueprint), compiled.params()), true));

        for (int i = 0; i < 5; i++) {
            instance.update(1f / 20f);
        }
        float speed = instance.getParam(instance.paramIndex("Speed"));
        assertTrue(helper, "the damped value stayed finite, it was " + speed, Float.isFinite(speed));
        helper.succeed();
    }

    /**
     * KilaGraph's own nodes compute inside an EntityStudio graph.
     *
     * <p>The node registry assertion elsewhere only proves they are <i>offered</i>. This proves an
     * {@code Add} and a {@code Branch} authored beside ES's own nodes actually run and pick the arm
     * they should — which is the entire point of the Event Graph being a blueprint.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void kilaGraphsOwnNodesRunInsideAnEventGraph(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        declare(blueprint, VarType.BOOL, "Grounded");
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();

        // fed by wires, not embedded constants: AddNode's inputs are dynamic ports, and what is
        // being proved here is that a KilaGraph node computes on values ES handed it
        NodeModel addA = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-850, -60));
        setOption(addA, "var", "Target");
        NodeModel addB = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-850, 20));
        setOption(addB, "var", "Target");
        NodeModel add = addNode(event, AddNode.class, new Vector2f(-600, 0));
        wire(event, addA, "out", add, "in1");
        wire(event, addB, "out", add, "in2");

        NodeModel getGrounded = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-600, 200));
        setOption(getGrounded, "var", "Grounded");
        NodeModel branch = addNode(event, BranchNode.class, new Vector2f(-350, 120));
        wire(event, getGrounded, "out", branch, "cond");
        wire(event, entry, "next", branch, "in");

        NodeModel onTrue = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(0, 60));
        setOption(onTrue, "var", "Speed");
        wire(event, add, "out", onTrue, "value");
        wire(event, branch, "trueExec", onTrue, "trigger");

        NodeModel onFalse = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(0, 220));
        setOption(onFalse, "var", "Speed");
        setInputConstant(onFalse, "value", -1f);
        wire(event, branch, "falseExec", onFalse, "trigger");

        CompiledAnimGraph compiled = compile(helper, blueprint, "kilagraph nodes");
        AnimGraphInstance instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        instance.setEventGraph(EventGraphExecution.create(
                SharedEventGraphs.deserializeStandalone(serializedEvent(blueprint), compiled.params()), true));

        instance.setFloat(instance.paramIndex("Target"), 2.5f);
        instance.setBool(instance.paramIndex("Grounded"), true);
        instance.update(1f / 20f);
        assertEq(helper, "the true arm ran KilaGraph's Add on two ES-supplied values", 5f,
                instance.getParam(instance.paramIndex("Speed")), EPS);

        instance.setBool(instance.paramIndex("Grounded"), false);
        instance.update(1f / 20f);
        assertEq(helper, "the false arm ran instead", -1f,
                instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * Update Rate Optimization: running a sixth as often settles on the same value.
     *
     * <p>Only true because the delta is <b>accumulated, not dropped</b> — {@code Interp To} eases by
     * {@code clamp(rate × dt)}, so six frames' worth of time in one call walks the same curve. A
     * design that hard-coded a per-frame step could not do this without changing how a character
     * feels, and this is the assertion that keeps that property honest.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSlowerUpdateRateSettlesOnTheSameValue(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        wireInterp(blueprint);
        CompiledAnimGraph compiled = compile(helper, blueprint, "update rate");
        CompoundTag eventTag = serializedEvent(blueprint);

        // Sampled MID-FLIGHT, on purpose. Sampled after both have converged, the two agree no
        // matter what — dropping the skipped frames' time only makes the slower one arrive later,
        // and "later" is invisible once both have arrived. The first version of this test did
        // exactly that and stayed green with the accumulation removed.
        float every = settle(compiled, eventTag, 1, 10);
        float sixth = settle(compiled, eventTag, 6, 10);
        assertTrue(helper, "the sample is mid-flight, or this proves nothing (every=" + every + ")",
                every > 1f && every < 9f);
        assertEq(helper, "one update in six walks the same curve as every update", every, sixth, 0.3f);
        helper.succeed();
    }

    /**
     * An enum {@code @Option} on a KilaGraph node survives being saved inside an EntityStudio asset.
     *
     * <p>Written because a bench fixture once set this option to the enum's <b>name string</b>
     * instead of the constant, and the mismatch only surfaced at save time as
     * "Failed to serialize constant value" — with the node then reloading as its default, so a Cos
     * came back as a Sin and every number downstream was quietly wrong. The mistake was ours;
     * LDLib2 serialises enums fine ({@code EnumAccessor}). What was missing was anything that would
     * say so: KilaGraph's blueprint tests build and execute graphs but never round-trip one through
     * NBT — only the render-type graph does, and that line has no enum options. So this test lives
     * here, on the consumer side, where the round trip actually happens.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEnumOptionOnAKilaGraphNodeSurvivesTheAssetRoundTrip(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();

        NodeModel trig = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.math.TrigNode.class,
                new Vector2f(-600, 0));
        // the CONSTANT, not its name — that is the whole point of this test
        setOption(trig, "op", com.lowdragmc.kilagraph.blueprint.nodes.math.TrigNode.Op.COS);
        setInputConstant(trig, "in", 0f);
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-100, 0));
        setOption(set, "var", "Speed");
        wire(event, trig, "out", set, "value");
        wire(event, entry, "next", set, "trigger");

        CompiledAnimGraph compiled = compile(helper, blueprint, "enum option");
        // through the asset, not the live document: serialising is where the value is lost
        CompoundTag asset = AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
        CompoundTag eventTag = asset.get(AnimationBlueprint.EVENT_TAG) instanceof CompoundTag tag ? tag : null;
        assertTrue(helper, "the asset carries an event segment", eventTag != null);

        AnimGraphInstance instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        instance.setEventGraph(EventGraphExecution.create(
                SharedEventGraphs.deserializeStandalone(eventTag, compiled.params()), true));
        instance.update(1f / 20f);

        // cos(0) = 1. A Sin that lost its option would give 0 — a plausible-looking wrong answer.
        assertEq(helper, "the reloaded node is still a Cos", 1f,
                instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * Re-saving a blueprint invalidates the shared binding, not just the Event Graph.
     *
     * <p>Saving rewrites the whole asset tag, so both segments change identity together. A check
     * that returned as soon as it noticed the event segment had moved therefore skipped the IR
     * branch every time — and with it the only production call to
     * {@code SharedBindings.invalidateIfChanged}. A crowd would visibly restart (a fresh animator
     * resets every playhead) while still holding the binding compiled from the previous save, so it
     * looked like the edit landed. This pins the invalidation itself rather than the control flow
     * around it, because the control flow is what was wrong.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void reSavingABlueprintDropsTheSharedBinding(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        wireLength(blueprint);
        CompiledAnimGraph compiled = compile(helper, blueprint, "first save");

        CompoundTag first = AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
        assertTrue(helper, "the first save is seen as a change",
                com.lowdragmc.entitystudio.runtime.animation.SharedBindings
                        .invalidateIfChanged("test:resave", "fox", first));
        assertTrue(helper, "and the same tag is not",
                !com.lowdragmc.entitystudio.runtime.animation.SharedBindings
                        .invalidateIfChanged("test:resave", "fox", first));

        // an edit and a re-save: a NEW tag, which is what identity comparison keys on
        declare(blueprint, VarType.FLOAT, "Added");
        CompoundTag second = AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
        assertTrue(helper, "a re-save produces a different tag", first != second);
        assertTrue(helper, "and the shared binding is dropped for it",
                com.lowdragmc.entitystudio.runtime.animation.SharedBindings
                        .invalidateIfChanged("test:resave", "fox", second));

        // the event graph cache keys the same way, and must also hand back a fresh graph
        EsEventGraph before = SharedEventGraphs.get("test:resave", eventOf(helper, first), compiled.params());
        EsEventGraph after = SharedEventGraphs.get("test:resave", eventOf(helper, second), compiled.params());
        assertTrue(helper, "a re-save yields a different Event Graph object", before != after);
        helper.succeed();
    }

    private static CompoundTag eventOf(GameTestHelper helper, CompoundTag asset) {
        CompoundTag event = asset.get(AnimationBlueprint.EVENT_TAG) instanceof CompoundTag tag ? tag : null;
        assertTrue(helper, "the asset carries an event segment", event != null);
        return event;
    }

    /**
     * A damped node keeps tracking on the frames its branch is not taken.
     *
     * <p>Evaluation is pull-based, so a node hanging off an arm that never runs never advances. For
     * {@code Interp To} that means "eases towards the target" quietly becomes "eases on the frames
     * this arm happens to run", and for {@code Previous Value} it means "the value last frame"
     * becomes "the value the last time this arm ran" — which is the opposite of what an edge
     * detector is for. Two seconds airborne and the landing frame compares against two seconds ago.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDampedNodeKeepsTrackingWhileItsBranchIsNotTaken(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        declare(blueprint, VarType.BOOL, "Taken");
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();

        NodeModel getTarget = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-900, 0));
        setOption(getTarget, "var", "Target");
        NodeModel interp = addNode(event, EsEventNodes.InterpTo.class, new Vector2f(-650, 0));
        wire(event, getTarget, "out", interp, "target");

        NodeModel getTaken = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-650, 200));
        setOption(getTaken, "var", "Taken");
        NodeModel branch = addNode(event, BranchNode.class, new Vector2f(-400, 160));
        wire(event, getTaken, "out", branch, "cond");
        wire(event, entry, "next", branch, "in");

        // the Set is on the TRUE arm only, so while Taken is false nothing pulls the Interp To
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-150, 120));
        setOption(set, "var", "Speed");
        wire(event, interp, "out", set, "value");
        wire(event, branch, "trueExec", set, "trigger");

        CompiledAnimGraph compiled = compile(helper, blueprint, "damped under a branch");
        AnimGraphInstance instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        instance.setEventGraph(EventGraphExecution.create(
                SharedEventGraphs.deserializeStandalone(serializedEvent(blueprint), compiled.params()), true));

        instance.setFloat(instance.paramIndex("Target"), 10f);
        instance.setBool(instance.paramIndex("Taken"), false);
        for (int i = 0; i < 30; i++) {
            instance.update(1f / 20f);
        }
        assertEq(helper, "the arm was not taken, so nothing was written yet",
                0f, instance.getParam(instance.paramIndex("Speed")), EPS);

        // now take it once: a node that had been tracking is already at the target, one that was
        // frozen starts from zero and lands near 5
        instance.setBool(instance.paramIndex("Taken"), true);
        instance.update(1f / 20f);
        float speed = instance.getParam(instance.paramIndex("Speed"));
        assertTrue(helper, "it had been tracking all along, it was " + speed, speed > 9.5f);
        helper.succeed();
    }

    /**
     * A {@code Get} inside a subgraph still reads the entity's parameter block.
     *
     * <p>A subgraph is a function: a named piece of derivation an author reuses. The executor gives
     * one its own variable store — that is what makes its locals local — and used to build a bare
     * environment around it, so anything the host had hung there was gone one level down. Every ES
     * node inside a function would have read zero, silently, and the only honest options were to
     * forbid subgraphs or ship a feature that quietly does nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSubgraphStillSeesTheEntityItRunsFor(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        var outer = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();

        var inner = outer.createLocalSubgraphInstance();
        assertTrue(helper, "a local subgraph could be created", inner != null);
        outer.addLocalSubgraph(inner);

        // inner: Get(Target) -> the subgraph's OUTPUT variable. Target is a FLOAT so the pin type
        // is the same either way — what is being tested is whether the host reaches this far, not
        // how the pin was typed.
        var vOut = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase)
                inner.createVariable("vOut", float.class, 0f,
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.OUTPUT);
        var vOutNode = inner.createVariableNode(vOut, new Vector2f(400, 0), null, null);
        // NOT ofOrphan: an orphan node is not in the model's node list, so it works in memory and
        // vanishes on save — which is exactly the shape this test exists to catch.
        var innerData = new com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary
                .GraphNodeCreationData(inner, new Vector2f(0, 0),
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags.DEFAULT, null);
        var innerGet = (NodeModel) com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph
                .CustomGraphModelImpl.createNodeFromData(innerData, EsEventNodes.GetVariable.class);
        com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode
                .writeOption(innerGet, "var", "Target");
        inner.createWire(vOutNode.getInputPort(), innerGet.getOutputsById().get("out"));

        // outer: the subgraph node, its mirrored output into Set(Speed)
        var subNode = outer.createNodeWithType(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel.class, "sub",
                new Vector2f(-300, 0), null, n -> n.setLocalSubgraph(inner),
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags.DEFAULT);
        subNode.defineNode();
        var mirrored = subNode.getOutputsById().get(vOut.getUid().toString());
        assertTrue(helper, "the subgraph node mirrored its output variable", mirrored != null);

        NodeModel set = addNode(outer, EsEventNodes.SetVariable.class, new Vector2f(100, 0));
        setOption(set, "var", "Speed");
        outer.createWire(set.getInputsById().get("value"), mirrored);
        wire(outer, entry, "next", set, "trigger");

        assertEq(helper, "the live outer model owns the subgraph", 1,
                outer.getLocalSubGraphs() == null ? 0 : outer.getLocalSubGraphs().size());

        CompiledAnimGraph compiled = compile(helper, blueprint, "subgraph");

        // Checked twice on purpose. The live document proves the host context reaches a node one
        // level down; the round trip proves the subgraph itself survives being saved. They fail for
        // completely different reasons, and a single assertion could not say which.
        AnimGraphInstance live = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        live.setEventGraph(EventGraphExecution.create(blueprint.eventGraph(), false));
        live.setFloat(live.paramIndex("Target"), 7f);
        live.update(1f / 20f);
        assertEq(helper, "live: the Get inside the function read the entity's Target",
                7f, live.getParam(live.paramIndex("Speed")), EPS);

        // Structure first, value second. "The number is zero" cannot say whether the subgraph was
        // dropped, came back unbound, or came back fine and read the wrong thing.
        CompoundTag saved = serializedEvent(blueprint);
        // LDLib2 puts a model's own extras under "_additional", not at the root — a graph's local
        // subgraphs are part of that section, not a top-level key.
        CompoundTag extras = saved.getCompound("_additional");
        assertTrue(helper, "the saved tag carries local subgraphs, keys were " + saved.getAllKeys(),
                extras.contains("localSubGraphs"));
        EsEventGraph reloaded = SharedEventGraphs.deserializeStandalone(saved, compiled.params());
        assertTrue(helper, "it deserialized", reloaded != null);
        assertEq(helper, "one local subgraph came back", 1,
                reloaded.graphModel.getLocalSubGraphs() == null ? 0
                        : reloaded.graphModel.getLocalSubGraphs().size());
        com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel reloadedSub = null;
        for (var model : reloaded.graphModel.getNodeModels()) {
            if (model instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel sub) {
                reloadedSub = sub;
            }
        }
        assertTrue(helper, "the subgraph node came back", reloadedSub != null);
        assertTrue(helper, "and it is still bound to its subgraph",
                reloadedSub.isReferencingLocalSubgraph());
        assertEq(helper, "and it still mirrors one output", 1, reloadedSub.getOutputsById().size());
        var innerBack = reloaded.graphModel.getLocalSubGraphs().get(0);
        StringBuilder shape = new StringBuilder();
        for (var m : innerBack.getNodeModels()) {
            shape.append(m.getClass().getSimpleName());
            if (m instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel c) {
                shape.append('<').append(c.getNode() == null ? "NULL" : c.getNode().getClass().getSimpleName())
                        .append('>');
            }
            shape.append(' ');
        }
        assertTrue(helper, "inner nodes=[" + shape + "] wires=" + innerBack.getWireModels().size(),
                innerBack.getWireModels().size() >= 1);
        // A subgraph is entered from its parent and has no start of its own. LDLib2 instantiates one
        // through the no-arg constructor, so a constructor that injects the fixed entry puts a
        // stray, undeletable Entry inside every function an author writes.
        boolean strayEntry = false;
        for (var m : innerBack.getNodeModels()) {
            if (m instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel c
                    && c.getNode() instanceof EsEventNodes.Entry) {
                strayEntry = true;
            }
        }
        assertTrue(helper, "the subgraph has no entry node of its own, nodes=[" + shape + "]",
                !strayEntry);

        AnimGraphInstance loaded = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        loaded.setEventGraph(EventGraphExecution.create(reloaded, true));
        loaded.setFloat(loaded.paramIndex("Target"), 7f);
        loaded.update(1f / 20f);
        assertEq(helper, "saved: the subgraph survived the asset round trip",
                7f, loaded.getParam(loaded.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * What an Event Graph offers out of KilaGraph's library, and what it does not.
     *
     * <p>The removals are the point: an Event Graph runs <b>every frame, per entity, on a worker
     * thread</b>, so a node that writes the world or reaches for a UI tree is wrong there on three
     * separate counts. {@code getSupportNodes} is also the deserialisation whitelist, so this is
     * what decides whether such a node can be in a graph at all, not merely whether it is offered.
     *
     * <p>⚠️ <b>The count assertion is not decoration.</b> Every "is absent" check below passes
     * vacuously if KilaGraph's registry is empty — which is exactly what a plain JUnit run would
     * see, and what any future change to when the annotation scan happens would produce. Asserting
     * that a substantial number were actually removed is the second gate: without it this test
     * stays green while reporting nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEventGraphOffersTheQueryHalfOfKilaGraphAndNotTheActingHalf(GameTestHelper helper) {
        var offered = blendBlueprint().eventGraph().getSupportNodes();
        int registry = BlueprintGraph.NODE_REGISTRY.getNodeClasses().size();
        assertTrue(helper, "the node registry is populated (registry=" + registry + ")", registry > 100);

        int removed = 0;
        int leaks = 0;
        StringBuilder leaked = new StringBuilder();
        for (Class<? extends Node> node : BlueprintGraph.NODE_REGISTRY.getNodeClasses()) {
            if (!offered.contains(node)) {
                removed++;
                continue;
            }
            NodeAttribute attribute = node.getAnnotation(NodeAttribute.class);
            String group = attribute == null ? "" : attribute.group();
            if (group.equals("ui") || group.startsWith("ui/")
                    || group.equals("mc/action") || group.equals("mc/container")
                    || group.equals("mc/recipe") || group.equals("mc/redstone")
                    || group.equals("mc/loot")) {
                // ⚠️ First few only. A GameTest failure message is written onto the lectern that
                // marks the failed test, and an ItemStack component caps at 1024 characters — so
                // naming all 149 of them turns a legible red test into a BlockEntity write crash
                // that buries what actually failed. (Found by mutating the filter off, which is
                // also the only reason we know this test can go red at all.)
                if (leaks < 5) {
                    leaked.append(node.getSimpleName()).append('(').append(group).append(") ");
                }
                leaks++;
            }
        }
        assertTrue(helper, "no blocked group leaked through: " + leaks + " leaked, e.g. [" + leaked + "]",
                leaks == 0);
        // ~149 by the audit; a floor well under it catches "the filter stopped running" without
        // turning every upstream node addition into a failing test.
        assertTrue(helper, "the blocklist actually removed a library's worth (removed=" + removed + ")",
                removed > 100);

        assertTrue(helper, "Run Command is not an Event Graph node",
                !offered.contains(RunCommandNode.class));
        assertTrue(helper, "nor is Print — once a frame, per entity, off-thread",
                !offered.contains(PrintNode.class));
        assertTrue(helper, "nor Assert, which throws out of pose evaluation",
                !offered.contains(AssertNode.class));
        assertTrue(helper, "nor Find Structure, which can generate chunks",
                !offered.contains(FindStructureNode.class));

        // The two I had wrong in the audit before reading them, pinned so nobody re-reasons from
        // the file names: NBT hands back a fresh tag so its writers touch no live state, and
        // MiningNodes are lookups ("how fast does this tool break this block"), not mining.
        assertTrue(helper, "NBT stays — its sources copy, so the writers mutate nothing live",
                offered.contains(NbtGetNode.class));
        assertTrue(helper, "MiningNodes stay — DestroySpeed is a lookup, not an action",
                offered.contains(MiningNodes.DestroySpeed.class));
        // mc/world keeps everything but the one named exclusion: blocking a whole group here would
        // take "what block am I standing on" with it, which is the query animation most wants.
        assertTrue(helper, "and the read-only world queries stay", offered.contains(GetBlockNode.class));
        assertTrue(helper, "ES's own nodes are unaffected", offered.contains(EsEventNodes.Entry.class));
        helper.succeed();
    }

    /**
     * One node saying it may not leave the game thread keeps the whole graph on it.
     *
     * <p>Unreal's shape ({@code AnimBlueprintCompiler.cpp:1053-1157}): the threading decision is
     * <b>derived</b> from what the graph contains, and an unsafe node downgrades the graph to serial
     * rather than stopping it from running.
     *
     * <p><b>The control half is the test.</b> {@code readyForWorker()} answers false for several
     * ordinary reasons — the graph has not warmed up, its node set grew, the host switch is off — so
     * without proving that this very graph reaches a worker <i>before</i> the node is added, the
     * assertion below passes for a graph that was never going on a worker anyway.
     *
     * <p><b>The node is left unwired on purpose.</b> "Contains" is the test, not "executes": which
     * nodes a frame reaches depends on its branches, so a scan that only counted reachable ones
     * would call a graph safe until the frame a condition flipped. Unreal's check is static over the
     * compiled statements for the same reason.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneUnsafeNodeKeepsTheWholeEventGraphOnTheGameThread(GameTestHelper helper) {
        EventGraphExecution.setWorkerExecutionAllowed(true);   // independent of test order

        AnimationBlueprint control = blendBlueprint();
        wireLength(control);
        CompiledAnimGraph controlCompiled = compile(helper, control, "worker control");
        AnimGraphInstance controlInstance = instantiate(controlCompiled,
                constX("a", "spine", 1f, 1f, true), constX("b", "spine", 3f, 1f, true));
        EventGraphExecution controlRunner = EventGraphExecution.create(control.eventGraph(), true);
        assertTrue(helper, "control: a runner was built", controlRunner != null);
        controlInstance.setEventGraph(controlRunner);
        assertTrue(helper, "control: nothing in it declares itself unsafe",
                control.eventGraph().unsafeNodeName() == null);
        controlInstance.update(1f / 20f);   // warm up: there is nothing to seal until it has run
        assertTrue(helper, "control: and it is allowed onto a worker", controlRunner.readyForWorker());

        AnimationBlueprint dirty = blendBlueprint();
        wireLength(dirty);
        var dirtyModel = dirty.eventGraph().graphModel;
        addNode(dirtyModel, RunCommandNode.class, new Vector2f(200, 200));
        CompiledAnimGraph dirtyCompiled = compile(helper, dirty, "worker downgrade");
        AnimGraphInstance dirtyInstance = instantiate(dirtyCompiled,
                constX("a", "spine", 1f, 1f, true), constX("b", "spine", 3f, 1f, true));
        EventGraphExecution dirtyRunner = EventGraphExecution.create(dirty.eventGraph(), true);
        assertTrue(helper, "a runner was built for the graph with an action node", dirtyRunner != null);
        dirtyInstance.setEventGraph(dirtyRunner);

        // Named, not merely refused: the warning has to say which node cost the blueprint a worker,
        // or an author is left with "it got slower" and nowhere to look.
        assertEq(helper, "the scan names the node", "mc_run_command", dirty.eventGraph().unsafeNodeName());
        dirtyInstance.update(1f / 20f);
        assertTrue(helper, "and the graph stays on the game thread", !dirtyRunner.readyForWorker());

        // Downgraded, not disabled — the whole point of preferring this over refusing to run.
        dirtyInstance.setFloat(dirtyInstance.paramIndex("Velocity"), 3f);
        dirtyInstance.setFloat(dirtyInstance.paramIndex("Velocity") + 1, 0f);
        dirtyInstance.setFloat(dirtyInstance.paramIndex("Velocity") + 2, 4f);
        dirtyInstance.update(1f / 20f);
        assertEq(helper, "and it still runs, serially", 5f,
                dirtyInstance.getParam(dirtyInstance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * {@code invalidate()} rebuilds on the preview path too.
     *
     * <p>{@code resolve()} dispatches to the live path before it reads anything {@code invalidate()}
     * writes, and the live path only compares document content. So anything baked into the
     * <b>binding</b> rather than into the document — In Place root motion, a live blend-space
     * resolver — marked the component dirty and then changed nothing: the button lit up and the
     * character carried on exactly as before. Nothing about the document changes here, which is the
     * whole point: only the explicit invalidation can cause the rebuild.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void invalidateRebuildsOnThePreviewPathToo(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        wireLength(blueprint);
        CompoundTag irTag = com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec.write(
                com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend.translate(blueprint));
        CompoundTag eventTag = serializedEvent(blueprint);

        {
            var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject();
            // the library travels with the tree, so the host has to be set before anything resolves.
            // A root with no context resolves nothing at all, which is the honest answer for a tree
            // nobody has placed — this test used to lean on a global resolver for it.
            com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance.in(fixedAssets())
                    .editor(true).adopt(root);
            var component = new com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent();
            component.setSkeletonRef("s");
            component.setLiveIr(() -> irTag);
            component.setLiveEventGraph(() -> eventTag);
            root.addComponent(component);

            component.resolveNow();
            component.advance(0f);
            AnimGraphInstance first = component.instance();
            assertTrue(helper, "the preview built an instance", first != null);

            // nothing about the document moved, so this must be the only reason to rebuild
            component.resolveNow();
            component.advance(0f);
            assertTrue(helper, "an unchanged document does not rebuild", component.instance() == first);

            component.invalidate();
            component.resolveNow();
            component.advance(0f);
            assertTrue(helper, "invalidate() rebuilt it", component.instance() != first);
            assertTrue(helper, "and the rebuild produced a working instance", component.instance() != null);
        }
        helper.succeed();
    }

    /**
     * A vector read inside a subgraph stays a vector.
     *
     * <p>Only the root graph is pointed at the variable table; a local subgraph is its own
     * {@code EsEventGraph} that LDLib2 builds reflectively. A {@code declaredTypeOf} that looked
     * one level up found no table there and typed every pin Float — so a Vector3 read inside a
     * function arrived as one component, over a wire that still looked connected. The previous
     * subgraph test used a FLOAT variable, where Float is the right answer, so it could not see
     * this.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVectorReadInsideASubgraphStaysAVector(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        var outer = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();

        var inner = outer.createLocalSubgraphInstance();
        assertTrue(helper, "a local subgraph could be created", inner != null);
        outer.addLocalSubgraph(inner);

        // The subgraph's OUTPUT is a VECTOR, so the vector itself crosses the boundary
        var vOut = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase)
                inner.createVariable("outVec", org.joml.Vector3f.class, new org.joml.Vector3f(),
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.OUTPUT);
        var vOutNode = inner.createVariableNode(vOut, new Vector2f(600, 0), null, null);

        // Get(Velocity) inside the function. Velocity is a VECTOR: if the pin types as Float only
        // x survives, and the length downstream is 3 instead of 5 — a plausible-looking wrong number.
        var innerGet = (NodeModel) com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph
                .CustomGraphModelImpl.createNodeFromData(
                        new com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary
                                .GraphNodeCreationData(inner, new Vector2f(0, 0),
                                com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags.DEFAULT, null),
                        EsEventNodes.GetVariable.class);
        com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode
                .writeOption(innerGet, "var", "Velocity");
        assertTrue(helper, "the Get inside the function got a vector pin, not Float",
                innerGet.getOutputsById().get("out").getDataTypeHandle()
                        == com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles.VECTOR);
        inner.createWire(vOutNode.getInputPort(), innerGet.getOutputsById().get("out"));

        var subNode = outer.createNodeWithType(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel.class, "sub",
                new Vector2f(-300, 0), null, n -> n.setLocalSubgraph(inner),
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags.DEFAULT);
        subNode.defineNode();

        // outer: length of whatever the function returned
        NodeModel length = addNode(outer, com.lowdragmc.kilagraph.blueprint.nodes.vector
                .VectorNodes.Length.class, new Vector2f(-50, 0));
        outer.createWire(length.getInputsById().get("in"),
                subNode.getOutputsById().get(vOut.getUid().toString()));
        NodeModel set = addNode(outer, EsEventNodes.SetVariable.class, new Vector2f(200, 0));
        setOption(set, "var", "Speed");
        outer.createWire(set.getInputsById().get("value"), length.getOutputsById().get("out"));
        wire(outer, entry, "next", set, "trigger");

        CompiledAnimGraph compiled = compile(helper, blueprint, "vector in subgraph");
        AnimGraphInstance instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        instance.setEventGraph(EventGraphExecution.create(
                SharedEventGraphs.deserializeStandalone(serializedEvent(blueprint), compiled.params()), true));

        int velocity = instance.paramIndex("Velocity");
        instance.setFloat(velocity, 3f);
        instance.setFloat(velocity + 1, 0f);
        instance.setFloat(velocity + 2, 4f);
        instance.update(1f / 20f);
        StringBuilder shape = new StringBuilder();
        for (var m : inner.getNodeModels()) {
            shape.append(m instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel c
                    ? (c.getNode() == null ? "NULL" : c.getNode().getClass().getSimpleName())
                    : m.getClass().getSimpleName()).append(' ');
        }
        // 5, not 3: a Float pin would have carried only x
        assertEq(helper, "all three components crossed the function boundary [inner=" + shape
                        + "wires=" + inner.getWireModels().size() + "]",
                5f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * A damped value that reads and writes the same variable keeps its memory.
     *
     * <p>The most natural self-smoothing graph an author writes: {@code Set(X, InterpTo(Get(X)))}.
     * The statement after a write reads the new value, because a pure node is worked out again for
     * each exec node that reads it — and the Interp To is read by more than one: its statement, and
     * the end-of-run sweep. Losing its <b>memory</b> to any of that resets it to zero every frame, so it
     * outputs {@code target x alpha} forever and never converges, with nothing logged.
     *
     * <p>Also pins the other half: a node that remembers steps <b>once</b> per update. Stepping it on
     * every read would step it twice a frame here, which converges to the right value along the wrong
     * curve — the kind of difference only a mid-flight sample sees.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDampedValueThatFeedsItselfKeepsItsMemory(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        declare(blueprint, VarType.FLOAT, "Rate");
        declare(blueprint, VarType.FLOAT, "Smoothed");
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();

        // statement 1: Speed = Target  (a plain write)
        NodeModel getTarget = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-900, -150));
        setOption(getTarget, "var", "Target");
        NodeModel setSpeed = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-600, -150));
        setOption(setSpeed, "var", "Speed");
        wire(event, getTarget, "out", setSpeed, "value");
        wire(event, entry, "next", setSpeed, "trigger");

        // statement 2: Smoothed = InterpTo(Speed). The Interp To is DOWNSTREAM of Get(Speed), so it
        // reads statement 1's write — which is the whole point.
        NodeModel getSpeed = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-900, 60));
        setOption(getSpeed, "var", "Speed");
        NodeModel getRate = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-900, 210));
        setOption(getRate, "var", "Rate");
        NodeModel interp = addNode(event, EsEventNodes.InterpTo.class, new Vector2f(-600, 60));
        wire(event, getSpeed, "out", interp, "target");
        wire(event, getRate, "out", interp, "rate");
        NodeModel setSmoothed = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-300, 60));
        setOption(setSmoothed, "var", "Smoothed");
        wire(event, interp, "out", setSmoothed, "value");
        wire(event, setSpeed, "next", setSmoothed, "trigger");

        // statement 3: write Speed AGAIN, after the damped node has already been pulled. This is the
        // ordering that makes a second step observable: the end-of-run sweep reads the Interp To again
        // after a statement it did not belong to, and a node that stepped on every read would step twice.
        NodeModel setSpeedAgain = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(0, -150));
        setOption(setSpeedAgain, "var", "Speed");
        wire(event, getTarget, "out", setSpeedAgain, "value");
        wire(event, setSmoothed, "next", setSpeedAgain, "trigger");

        CompiledAnimGraph compiled = compile(helper, blueprint, "damped reader of a written variable");
        AnimGraphInstance instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        instance.setEventGraph(EventGraphExecution.create(
                SharedEventGraphs.deserializeStandalone(serializedEvent(blueprint), compiled.params()), true));

        instance.setFloat(instance.paramIndex("Target"), 10f);
        instance.setFloat(instance.paramIndex("Rate"), 2f);   // alpha = 2 * 0.05 = 0.1 per step
        for (int i = 0; i < 10; i++) {
            instance.update(1f / 20f);
        }
        float smoothed = instance.getParam(instance.paramIndex("Smoothed"));
        // Sampled MID-FLIGHT, and against the analytic curve, because three different defects all
        // end somewhere plausible: memory wiped every frame parks it at target*alpha = 1.0; stepping
        // twice a frame (stepped again by the sweep's read) reaches about 8.7; stepping once
        // reaches 10*(1-0.9^10) = 6.51. Only the exact curve tells them apart.
        assertEq(helper, "it stepped exactly once per update", 6.513f, smoothed, 0.05f);
        helper.succeed();
    }

    /**
     * Previous Value read by two statements in one update hands both the value from the update before.
     *
     * <p>A second read in the same run is not a later run. A node that stepped on every read would hand
     * the second statement this update's value — it had just remembered it — and every "did it just
     * change" test built on the second read would never see a change.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void previousValueReadTwiceInOneUpdateIsTheUpdateBefores(GameTestHelper helper) {
        AnimationBlueprint blueprint = blendBlueprint();
        declare(blueprint, VarType.FLOAT, "First");
        declare(blueprint, VarType.FLOAT, "Second");
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();

        NodeModel getTarget = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-900, 0));
        setOption(getTarget, "var", "Target");
        NodeModel previous = addNode(event, EsEventNodes.PreviousValue.class, new Vector2f(-600, 0));
        wire(event, getTarget, "out", previous, "value");
        NodeModel setFirst = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-300, -100));
        setOption(setFirst, "var", "First");
        wire(event, previous, "out", setFirst, "value");
        wire(event, entry, "next", setFirst, "trigger");
        NodeModel setSecond = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-300, 100));
        setOption(setSecond, "var", "Second");
        wire(event, previous, "out", setSecond, "value");
        wire(event, setFirst, "next", setSecond, "trigger");

        CompiledAnimGraph compiled = compile(helper, blueprint, "previous value read twice");
        AnimGraphInstance instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        instance.setEventGraph(EventGraphExecution.create(
                SharedEventGraphs.deserializeStandalone(serializedEvent(blueprint), compiled.params()), true));

        instance.setFloat(instance.paramIndex("Target"), 3f);
        instance.update(1f / 20f);
        instance.setFloat(instance.paramIndex("Target"), 7f);
        instance.update(1f / 20f);
        assertEq(helper, "the first statement reads the update before's value", 3f,
                instance.getParam(instance.paramIndex("First")), EPS);
        assertEq(helper, "and so does the second, in the same update", 3f,
                instance.getParam(instance.paramIndex("Second")), EPS);
        // ...and the next update moves on by one — a memory that never stepped again after its first read would
        // still be answering 3
        instance.setFloat(instance.paramIndex("Target"), 11f);
        instance.update(1f / 20f);
        assertEq(helper, "the next update reads this one's", 7f, instance.getParam(instance.paramIndex("First")), EPS);
        assertEq(helper, "both of its statements", 7f, instance.getParam(instance.paramIndex("Second")), EPS);
        helper.succeed();
    }

    /** A library with the two clips and the skeleton these tests use, and nothing else. */
    private static com.lowdragmc.entitystudio.runtime.prefab.ESAssets fixedAssets() {
        return ESGameTestHelpers.clipLibrary();
    }

    // ---- fixtures

    /** Runs a graph at the given update interval for {@code updates} frames and returns the eased value. */
    private static float settle(CompiledAnimGraph compiled, CompoundTag eventTag, int interval, int updates) {
        AnimGraphInstance instance = instantiate(compiled, constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        instance.setEventGraph(EventGraphExecution.create(
                SharedEventGraphs.deserializeStandalone(eventTag, compiled.params()), true));
        instance.setEventUpdateInterval(interval);
        instance.setFloat(instance.paramIndex("Target"), 10f);
        instance.setFloat(instance.paramIndex("Rate"), 2f);
        for (int i = 0; i < updates; i++) {
            instance.update(1f / 20f);
        }
        return instance.getParam(instance.paramIndex("Speed"));
    }

    private static CompoundTag serializedEvent(AnimationBlueprint blueprint) {
        return blueprint.eventGraph().graphModel.serializeNBT(
                com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
    }

    /** A blueprint whose pose is {@code Blend(a, b, alpha = Speed)} — so Speed is visible in the pose. */
    private static AnimationBlueprint blendBlueprint() {
        AnimGraph main = new AnimGraph(true);
        var model = main.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel blend = addNode(model, BlendEditorNode.class);
        NodeModel seqA = addNode(model, SequencePlayerEditorNode.class);
        NodeModel seqB = addNode(model, SequencePlayerEditorNode.class);
        setOption(seqA, "clip", "a");
        setOption(seqB, "clip", "b");
        wire(model, seqA, "pose", blend, "a");
        wire(model, seqB, "pose", blend, "b");
        wire(model, blend, "pose", output, "result");

        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        declare(blueprint, VarType.FLOAT, "Speed");
        declare(blueprint, VarType.FLOAT, "Target");
        declare(blueprint, VarType.FLOAT, "Rate");
        declare(blueprint, VarType.VECTOR, "Velocity");

        NodeModel alpha = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(-400, 200));
        com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode
                .writeOption(alpha, "var", "Speed");
        wire(model, alpha, "out", blend, "alpha");
        return blueprint;
    }

    /** Speed = length(Velocity) — one statement off the entry. */
    private static NodeModel wireLength(AnimationBlueprint blueprint) {
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();
        NodeModel get = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-600, 0));
        setOption(get, "var", "Velocity");
        NodeModel length = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Length.class, new Vector2f(-350, 0));
        wire(event, get, "out", length, "in");
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-100, 0));
        setOption(set, "var", "Speed");
        wire(event, length, "out", set, "value");
        wire(event, entry, "next", set, "trigger");
        return entry;
    }

    /** Speed eases towards Target, so the value carries memory between updates. */
    private static void wireInterp(AnimationBlueprint blueprint) {
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();
        NodeModel get = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-600, 0));
        setOption(get, "var", "Target");
        NodeModel interp = addNode(event, EsEventNodes.InterpTo.class, new Vector2f(-350, 0));
        wire(event, get, "out", interp, "target");
        // Gentle on purpose, and fed by a wire so the value is unmistakably in effect: at the
        // default rate ten updates have already reached the target, and a converged value cannot
        // show whether skipped time was carried or thrown away. rate x 6dt must stay under 1, or
        // the slower cadence snaps and the two curves agree for the wrong reason.
        NodeModel getRate = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-600, 160));
        setOption(getRate, "var", "Rate");
        wire(event, getRate, "out", interp, "rate");
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-100, 0));
        setOption(set, "var", "Speed");
        wire(event, interp, "out", set, "value");
        wire(event, entry, "next", set, "trigger");
    }

    private static void declare(AnimationBlueprint blueprint, VarType type, String name) {
        blueprint.renameVariable(blueprint.addVariable(type), name);
    }

    private static NodeModel findCustom(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel model,
            Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> nodeClass) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())) {
                return nodeModel;
            }
        }
        return null;
    }
}
