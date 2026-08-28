package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipEvent;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution;
import com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtGetNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtValueType;
import com.lowdragmc.kilagraph.blueprint.nodes.string.ContainsNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * A notify an author places in the clip editor, all the way to a node in the Event Graph.
 *
 * <p><b>Why this needed writing.</b> Clip events were collected by the players and the state
 * machine and read by <i>nothing</i> outside unit tests. The feature looked finished from every
 * angle — the data model existed, the codec round-tripped it, the collection windows had their own
 * assertions — and an author placing a footstep got silence. That is the failure this file exists
 * to make impossible to reintroduce.
 *
 * <p>GameTests rather than JUnit for the same reason as {@link EventGraphGameTest}: building a
 * KilaGraph blueprint needs the node registry, which comes from the ModList annotation scan.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AnimNotifyGameTest {

    private static final float EPS = 1e-3f;

    private AnimNotifyGameTest() {
    }

    /**
     * The whole chain: a clip carrying a notify → the player's collection window → the instance's
     * dispatch → an {@code On Anim Notify} entry → a variable an author can see.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNotifyOnAClipRunsItsEventGraphEntry(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        NodeModel handler = addHandler(blueprint, "footstep");
        setSpeed(blueprint, handler, 42f);

        AnimGraphInstance instance = running(helper, blueprint, "notify entry",
                clipWithNotifies(new ClipEvent(0.5f, "footstep")));

        instance.update(0.25f);
        assertEq(helper, "nothing has crossed the notify yet",
                0f, instance.getParam(instance.paramIndex("Speed")), EPS);

        instance.update(0.5f);   // now past 0.5s
        assertEq(helper, "the notify entered the Event Graph and the handler ran",
                42f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * A handler runs for its own notify and no other.
     *
     * <p>The filter is compared exactly — no prefixes, no case folding. A notify firing for a name
     * the author did not write is worse than one that never fires, because the second gets reported
     * and the first gets blamed on the animation.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHandlerOnlyRunsForItsOwnNotify(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        setSpeed(blueprint, addHandler(blueprint, "footstep_l"), 1f);
        setSpeed(blueprint, addHandler(blueprint, "footstep_r"), 2f);

        AnimGraphInstance instance = running(helper, blueprint, "notify filter",
                clipWithNotifies(new ClipEvent(0.25f, "footstep_l"),
                        new ClipEvent(0.75f, "footstep_r")));

        instance.update(0.4f);
        assertEq(helper, "the left handler ran", 1f,
                instance.getParam(instance.paramIndex("Speed")), EPS);
        instance.update(0.4f);
        assertEq(helper, "and only then the right one", 2f,
                instance.getParam(instance.paramIndex("Speed")), EPS);

        // a name no handler listens for changes nothing
        AnimGraphInstance other = running(helper, blueprint, "unmatched notify",
                clipWithNotifies(new ClipEvent(0.25f, "footstep_x")));
        other.update(0.4f);
        assertEq(helper, "an unmatched notify runs no handler", 0f,
                other.getParam(other.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * Two notifies in one update each report their <b>own</b> id on the handler's pins.
     *
     * <p>This is the one that catches a memoisation bug. A pulled port keeps its value for the whole
     * generation, so a pure node sitting between the handler and its consumer — here a
     * {@code Contains} — would hand out the first notify's answer for the second one, with a wire
     * that still looks connected and no error anywhere. Dropping the handler's own outputs is not
     * enough on its own: the {@code Contains} is what is actually read.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoNotifiesInOneUpdateEachReportTheirOwnName(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        var event = blueprint.eventGraph().graphModel;

        // one handler, no filter: it runs for every notify, which is what makes the pins matter
        NodeModel handler = addNode(event, EsEventNodes.OnAnimNotify.class, new Vector2f(-900, 400));
        setOption(handler, "notify", "");

        NodeModel contains = addNode(event, ContainsNode.class, new Vector2f(-650, 400));
        wire(event, handler, "name", contains, "in");
        setInputConstant(contains, "needle", "right");

        NodeModel branch = addNode(event, BranchNode.class, new Vector2f(-400, 400));
        wire(event, contains, "out", branch, "cond");
        wire(event, handler, "next", branch, "in");

        NodeModel onRight = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-150, 340));
        setOption(onRight, "var", "Speed");
        setInputConstant(onRight, "value", 2f);
        wire(event, branch, "trueExec", onRight, "trigger");

        NodeModel onLeft = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-150, 480));
        setOption(onLeft, "var", "Speed");
        setInputConstant(onLeft, "value", 1f);
        wire(event, branch, "falseExec", onLeft, "trigger");

        AnimGraphInstance instance = running(helper, blueprint, "two notifies one frame",
                clipWithNotifies(new ClipEvent(0.2f, "left"), new ClipEvent(0.6f, "right")));

        // ONE update crossing both, in that order
        instance.update(0.8f);
        assertEq(helper, "the second notify was read as itself, not as the first",
                2f, instance.getParam(instance.paramIndex("Speed")), EPS);

        // and the reverse order, so the assertion cannot be passing on "the last write happens to win"
        AnimGraphInstance reversed = running(helper, blueprint, "two notifies reversed",
                clipWithNotifies(new ClipEvent(0.2f, "right"), new ClipEvent(0.6f, "left")));
        reversed.update(0.8f);
        assertEq(helper, "and in the other order the other arm ran last",
                1f, reversed.getParam(reversed.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * A handler survives the asset round trip, frozen executor and all.
     *
     * <p>The path a world entity takes: saved tag → shared graph → {@code setGraphFrozen(true)}. A
     * node that only works off the live editor document is a feature that works while you are
     * looking at it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSavedNotifyHandlerRunsUnderAFrozenExecutor(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        setSpeed(blueprint, addHandler(blueprint, "footstep"), 9f);

        CompoundTag asset = AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
        CompoundTag eventTag = asset.get(AnimationBlueprint.EVENT_TAG) instanceof CompoundTag tag ? tag : null;
        assertTrue(helper, "the asset carries an event segment", eventTag != null);

        CompiledAnimGraph compiled = compile(helper, blueprint, "saved notify handler");
        AnimGraphInstance instance = instantiate(compiled,
                clipWithNotifies(new ClipEvent(0.5f, "footstep")));
        EsEventGraph graph = SharedEventGraphs.get("test:notify", eventTag, compiled.params());
        assertTrue(helper, "the saved graph deserialized", graph != null);
        assertTrue(helper, "and the handler came back with it",
                graph.graphModel.getNodeModels().stream().anyMatch(model -> model instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof EsEventNodes.OnAnimNotify));
        instance.setEventGraph(EventGraphExecution.create(graph, true));

        instance.update(0.75f);
        assertEq(helper, "a frozen executor off the saved asset handled the notify",
                9f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * The handler is entered from the event, <b>not</b> from the update.
     *
     * <p>Otherwise it would be indistinguishable from an ordinary statement that happens to run
     * every frame — which is exactly what a wrongly-wired dispatch would look like from the outside.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHandlerDoesNotRunOnAnUpdateWithNoNotify(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        setSpeed(blueprint, addHandler(blueprint, "footstep"), 5f);

        AnimGraphInstance instance = running(helper, blueprint, "no notify", clipWithNotifies());
        for (int i = 0; i < 20; i++) {
            instance.update(1f / 20f);
        }
        assertEq(helper, "a clip with no notifies never entered the handler",
                0f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * The author's arguments reach a node, not just the dispatcher.
     *
     * <p>⚠️ <b>This is the pin nothing was proving.</b> {@code args} became a {@link CompoundTag} so
     * a footstep could say which surface and how loud, and every assertion about it stopped at a
     * boundary: a fake {@code EventGraphRunner} in the unit tests, the codec in the round-trip
     * tests, the document in the editor tests. None of them run a KilaGraph executor, so
     * {@code OnAnimNotify.execute}'s {@code setOutput("args", ...)} could have been writing into a
     * pin no wire could ever attach to — a missing {@code TypeHandle} for {@code CompoundTag} would
     * look exactly like this, with the whole suite green.
     *
     * <p>So it is read the way an author would read it: through {@code mc/nbt}'s Get, which is the
     * reason for choosing a compound over a string in the first place. If that node cannot be wired
     * to this pin, the feature does not exist however well the tag round-trips.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNotifysArgumentsCanBeReadByANodeInTheGraph(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        NodeModel handler = addHandler(blueprint, "footstep");
        var event = blueprint.eventGraph().graphModel;

        // Get(args, "volume") as a float -> Speed
        NodeModel get = addNode(event, NbtGetNode.class, new Vector2f(-700, 200));
        setOption(get, "valueType", NbtValueType.FLOAT);
        setInputConstant(get, "key", "volume");
        wire(event, handler, "args", get, "tag");

        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-500, 200));
        setOption(set, "var", "Speed");
        wire(event, get, "out", set, "value");
        wire(event, handler, "next", set, "trigger");

        CompoundTag args = new CompoundTag();
        args.putString("surface", "stone");
        args.putFloat("volume", 7f);
        AnimGraphInstance instance = running(helper, blueprint, "notify args",
                clipWithNotifies(new ClipEvent(0.5f, "footstep", args)));

        instance.update(0.75f);
        assertEq(helper, "the handler read the author's own argument out of the compound",
                7f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * A notify carrying no arguments hands the node an empty compound, not null.
     *
     * <p>The pin's declared default. Without it the first author to place a bare footstep would get
     * whatever a null tag does inside somebody else's node, which for {@code NbtGetNode} is the type
     * default and for the next node might not be.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNotifyWithNoArgumentsReadsAsTheTypeDefault(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        NodeModel handler = addHandler(blueprint, "footstep");
        var event = blueprint.eventGraph().graphModel;

        NodeModel get = addNode(event, NbtGetNode.class, new Vector2f(-700, 200));
        setOption(get, "valueType", NbtValueType.FLOAT);
        setInputConstant(get, "key", "volume");
        wire(event, handler, "args", get, "tag");

        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-500, 200));
        setOption(set, "var", "Speed");
        wire(event, get, "out", set, "value");
        wire(event, handler, "next", set, "trigger");

        // the (time, id) constructor — an author who typed no arguments at all
        AnimGraphInstance instance = running(helper, blueprint, "notify without args",
                clipWithNotifies(new ClipEvent(0.5f, "footstep")));

        // ⚠️ Seeded to a sentinel first. The value being asserted is the FLOAT default, which is
        // also 0 — the same number this variable would hold if the handler had never run, if the
        // wire had never been made, or if the notify had never fired. Without something else in
        // there beforehand this test passes for four different reasons and distinguishes none.
        instance.setFloat(instance.paramIndex("Speed"), 99f);

        instance.update(0.75f);
        assertEq(helper, "the handler ran, and reading a key that is not there gave 0 rather than throwing",
                0f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    // ---- fixtures

    /** One-second clip on the spine, carrying whatever notifies the test wants. */
    private static Clip clipWithNotifies(ClipEvent... events) {
        Track track = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0, 0, 0, 0, 0, 0});
        return new Clip("walk", 1f, true, new Track[]{track}, events, null);
    }

    /** A blueprint that plays {@code walk} and declares the one variable these tests observe. */
    private static AnimationBlueprint playerBlueprint() {
        AnimGraph main = new AnimGraph(true);
        var model = main.graphModel;
        NodeModel output = null;
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof OutputPoseEditorNode) {
                output = nodeModel;
            }
        }
        NodeModel player = addNode(model, SequencePlayerEditorNode.class);
        setOption(player, "clip", "walk");
        wire(model, player, "pose", output, "result");

        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Speed");
        return blueprint;
    }

    /** An {@code On Anim Notify} listening for one id. */
    private static NodeModel addHandler(AnimationBlueprint blueprint, String notify) {
        NodeModel handler = addNode(blueprint.eventGraph().graphModel, EsEventNodes.OnAnimNotify.class,
                new Vector2f(-900, 200 + notify.hashCode() % 200));
        setOption(handler, "notify", notify);
        return handler;
    }

    /** Hangs {@code Speed = value} off a handler's exec pin. */
    private static void setSpeed(AnimationBlueprint blueprint, NodeModel handler, float value) {
        var event = blueprint.eventGraph().graphModel;
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(-500, 200 + (int) value * 40));
        setOption(set, "var", "Speed");
        setInputConstant(set, "value", value);
        wire(event, handler, "next", set, "trigger");
    }

    /** Compile, bind to the clips, and install the blueprint's own Event Graph. */
    private static AnimGraphInstance running(GameTestHelper helper, AnimationBlueprint blueprint,
                                             String label, Clip... clips) {
        CompiledAnimGraph compiled = compile(helper, blueprint, label);
        AnimGraphInstance instance = instantiate(compiled, clips);
        CompoundTag eventTag = blueprint.eventGraph().graphModel.serializeNBT(
                com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
        instance.setEventGraph(EventGraphExecution.create(
                SharedEventGraphs.deserializeStandalone(eventTag, compiled.params()), true));
        assertTrue(helper, label + ": a runner was installed", instance.hasEventGraph());
        return instance;
    }
}
