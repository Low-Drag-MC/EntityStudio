package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlerType;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlers;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution;
import com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredNotifyHandler;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtGetNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtValueType;
import com.lowdragmc.kilagraph.blueprint.nodes.string.ContainsNode;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * A notify an author places in the clip editor, all the way to a node in the Event Graph — and,
 * for a notify with a handler of its own, to that handler and <i>not</i> the graph.
 *
 * <p><b>Why this needed writing.</b> Clip notifies were collected by the players and the state
 * machine and read by <i>nothing</i> outside unit tests. The feature looked finished from every
 * angle — the data model existed, the codec round-tripped it, the collection windows had their own
 * assertions — and an author placing a footstep got silence. That is the failure this file exists
 * to make impossible to reintroduce.
 *
 * <p><b>Two steps, not one.</b> An update <i>collects</i> what the playhead crossed;
 * {@link AnimGraphInstance#dispatchNotifies} <i>delivers</i> it. Every test here calls both, in
 * that order, because that is the order the frame driver calls them in — and a handler that ran
 * from inside the update would be running on whatever thread the update was on.
 *
 * <p>GameTests rather than JUnit for the same reason as {@link EventGraphGameTest}: building a
 * KilaGraph blueprint needs the node registry, which comes from the ModList annotation scan.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AnimNotifyGameTest {

    private static final float EPS = 1e-3f;

    private AnimNotifyGameTest() {
    }

    /** One update then its delivery — the frame, as the driver runs it. */
    private static void frame(AnimGraphInstance instance, float dt) {
        instance.update(dt);
        instance.dispatchNotifies(dt);
    }

    /**
     * The whole chain: a clip carrying a notify → the player's collection window → the queue → the
     * dispatcher → an {@code On Anim Notify} entry → a variable an author can see.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNotifyOnAClipRunsItsEventGraphEntry(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        NodeModel handler = addHandler(blueprint, "footstep");
        setSpeed(blueprint, handler, 42f);

        AnimGraphInstance instance = running(helper, blueprint, "notify entry",
                clipWithNotifies(NotifyEvent.point(0.5f, "footstep")));

        frame(instance, 0.25f);
        assertEq(helper, "nothing has crossed the notify yet",
                0f, instance.getParam(instance.paramIndex("Speed")), EPS);

        frame(instance, 0.5f);   // now past 0.5s
        assertEq(helper, "the notify entered the Event Graph and the handler ran",
                42f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>On an entity, nobody calls {@code dispatchNotifies} by hand.</b> The frame pass collects
     * on the worker, and the component's {@code afterFrame} — reached from
     * {@code ESEntityRuntime.afterFrame} after the frame's join — is what delivers. Every other test
     * here drives an {@code AnimGraphInstance} directly, which is exactly the object a user never
     * touches: with the component's afterFrame emptied out, all of them still passed. This one
     * walks the chain the world walks, and is the only thing that pins that half.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onAnEntityTheFramesJoinIsWhatDelivers(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        setSpeed(blueprint, addHandler(blueprint, "footstep"), 42f);
        RecordingHandler handler = new RecordingHandler();
        handler.tag = "e";
        RecordingHandler.CALLS.clear();

        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        // both routes out of one delivery: a named notify into the Event Graph, a Java handler
        var component = giveBlueprint(pig, blueprint, clipLibrary(ref -> clipWithNotifies(
                NotifyEvent.point(0.5f, "footstep"),
                NotifyEvent.point(0.5f, "hit").withTrack(1).withHandler(handler))));
        // every frame is an update: the rate optimisation would otherwise decide, from how far
        // the pig is from a viewer this test does not have, which frames count
        component.setUpdateRateOptimization(false);
        AnimGraphInstance instance = component.instance();
        assertTrue(helper, "the blueprint resolved on the entity", instance != null);

        for (int i = 0; i < 20; i++) {
            frameThenTick(pig);   // 20 frames of 1/60 s: a third of a second, short of the notify
        }
        assertTrue(helper, "nothing crossed yet: " + RecordingHandler.CALLS, RecordingHandler.CALLS.isEmpty());
        assertEq(helper, "and the Event Graph has not been entered",
                0f, instance.getParam(instance.paramIndex("Speed")), EPS);

        int frames = 20;
        while (RecordingHandler.CALLS.isEmpty() && frames < 40) {
            frameThenTick(pig);   // on to 0.5 s and past it
            frames++;
        }
        // the handler records the thread it ran on: the frame's join is on the game thread —
        // the server's, here — and never a worker's
        assertTrue(helper, "the Java handler ran from the entity's frame join, on the game thread: "
                        + RecordingHandler.CALLS,
                RecordingHandler.CALLS.size() == 1
                        && RecordingHandler.CALLS.get(0).startsWith("e:POINT:hit:Server thread"));
        assertEq(helper, "and the Event Graph entry ran on the same delivery, with no hand-made dispatch anywhere",
                42f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * Collection and delivery are two steps, and the graph is only entered by the second.
     *
     * <p>This is the assertion that pins the thread: an update may run on a worker, and if the
     * entry ran from inside it, author-written nodes would too. Nothing about the pose changes
     * either way, so this is the only thing standing between the two arrangements.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUpdateCollectsAndOnlyDispatchDelivers(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        setSpeed(blueprint, addHandler(blueprint, "footstep"), 7f);

        AnimGraphInstance instance = running(helper, blueprint, "collect then dispatch",
                clipWithNotifies(NotifyEvent.point(0.5f, "footstep")));

        instance.update(0.75f);
        assertEq(helper, "crossed, queued, and NOT delivered from inside the update",
                0f, instance.getParam(instance.paramIndex("Speed")), EPS);
        assertEq(helper, "it is in the queue", 1, instance.notifyQueue().size());

        instance.dispatchNotifies(0.75f);
        assertEq(helper, "delivery is what runs the entry",
                7f, instance.getParam(instance.paramIndex("Speed")), EPS);
        assertEq(helper, "and the queue is drained by it", 0, instance.notifyQueue().size());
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
                clipWithNotifies(NotifyEvent.point(0.25f, "footstep_l"),
                        NotifyEvent.point(0.75f, "footstep_r")));

        frame(instance, 0.4f);
        assertEq(helper, "the left handler ran", 1f,
                instance.getParam(instance.paramIndex("Speed")), EPS);
        frame(instance, 0.4f);
        assertEq(helper, "and only then the right one", 2f,
                instance.getParam(instance.paramIndex("Speed")), EPS);

        // a name no handler listens for changes nothing
        AnimGraphInstance other = running(helper, blueprint, "unmatched notify",
                clipWithNotifies(NotifyEvent.point(0.25f, "footstep_x")));
        frame(other, 0.4f);
        assertEq(helper, "an unmatched notify runs no handler", 0f,
                other.getParam(other.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * Two notifies in one update each report their <b>own</b> name on the handler's pins.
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
                clipWithNotifies(NotifyEvent.point(0.2f, "left"), NotifyEvent.point(0.6f, "right")));

        // ONE update crossing both, in that order
        frame(instance, 0.8f);
        assertEq(helper, "the second notify was read as itself, not as the first",
                2f, instance.getParam(instance.paramIndex("Speed")), EPS);

        // and the reverse order, so the assertion cannot be passing on "the last write happens to win"
        AnimGraphInstance reversed = running(helper, blueprint, "two notifies reversed",
                clipWithNotifies(NotifyEvent.point(0.2f, "right"), NotifyEvent.point(0.6f, "left")));
        frame(reversed, 0.8f);
        assertEq(helper, "and in the other order the other arm ran last",
                1f, reversed.getParam(reversed.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * Two notifies at one instant fire in <b>lane</b> order — Unreal's {@code TrackIndex} is a
     * sort priority at runtime, not only a row in the editor.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void notifiesAtOneInstantFireInLaneOrder(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        setSpeed(blueprint, addHandler(blueprint, "first"), 1f);
        setSpeed(blueprint, addHandler(blueprint, "second"), 2f);

        // declared second-lane-first, so the order cannot be the declaration order by accident
        AnimGraphInstance instance = running(helper, blueprint, "lane order",
                clipWithNotifies(NotifyEvent.point(0.5f, "second").withTrack(1),
                        NotifyEvent.point(0.5f, "first").withTrack(0)));
        frame(instance, 0.75f);
        assertEq(helper, "lane 0 fired first, lane 1 last — the last write is lane 1's",
                2f, instance.getParam(instance.paramIndex("Speed")), EPS);

        AnimGraphInstance swapped = running(helper, blueprint, "lane order swapped",
                clipWithNotifies(NotifyEvent.point(0.5f, "second").withTrack(0),
                        NotifyEvent.point(0.5f, "first").withTrack(1)));
        frame(swapped, 0.75f);
        assertEq(helper, "and with the lanes swapped the other one is last",
                1f, swapped.getParam(swapped.paramIndex("Speed")), EPS);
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
                clipWithNotifies(NotifyEvent.point(0.5f, "footstep")));
        EsEventGraph graph = SharedEventGraphs.get("test:notify", eventTag, compiled.params());
        assertTrue(helper, "the saved graph deserialized", graph != null);
        assertTrue(helper, "and the handler came back with it",
                graph.graphModel.getNodeModels().stream().anyMatch(model -> model instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof EsEventNodes.OnAnimNotify));
        instance.setEventGraph(EventGraphExecution.create(graph, true));

        frame(instance, 0.75f);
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
            frame(instance, 1f / 20f);
        }
        assertEq(helper, "a clip with no notifies never entered the handler",
                0f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * The author's arguments reach a node, not just the dispatcher.
     *
     * <p>⚠️ <b>This is the pin nothing was proving.</b> {@code args} is a {@link CompoundTag} so
     * a footstep can say which surface and how loud, and every assertion about it stopped at a
     * boundary: a fake runner in the unit tests, the codec in the round-trip tests, the document in
     * the editor tests. None of them run a KilaGraph executor, so {@code OnAnimNotify.execute}'s
     * {@code setOutput("args", ...)} could have been writing into a pin no wire could ever attach
     * to — a missing {@code TypeHandle} for {@code CompoundTag} would look exactly like this, with
     * the whole suite green.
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
                clipWithNotifies(NotifyEvent.point(0.5f, "footstep").withArgs(args)));

        frame(instance, 0.75f);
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

        // an author who typed no arguments at all
        AnimGraphInstance instance = running(helper, blueprint, "notify without args",
                clipWithNotifies(NotifyEvent.point(0.5f, "footstep")));

        // ⚠️ Seeded to a sentinel first. The value being asserted is the FLOAT default, which is
        // also 0 — the same number this variable would hold if the handler had never run, if the
        // wire had never been made, or if the notify had never fired. Without something else in
        // there beforehand this test passes for four different reasons and distinguishes none.
        instance.setFloat(instance.paramIndex("Speed"), 99f);

        frame(instance, 0.75f);
        assertEq(helper, "the handler ran, and reading a key that is not there gave 0 rather than throwing",
                0f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    // ---- state notifies ---------------------------------------------------------------------------

    /**
     * A window on a clip enters the graph three ways: <b>begin</b> as the playhead reaches it,
     * <b>tick</b> every frame it is inside, <b>end</b> once it has left — with {@code reachedEnd}
     * true, because it played through.
     *
     * <p>Three entries write three different values into one variable, so the value is a record of
     * which one ran last — and a counter says how many ticks there were.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStateNotifyBeginsTicksAndEnds(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Ticks");
        setSpeed(blueprint, addStateHandler(blueprint, EsEventNodes.OnAnimNotifyStateBegin.class, "window"), 1f);
        setSpeed(blueprint, addStateHandler(blueprint, EsEventNodes.OnAnimNotifyStateEnd.class, "window"), 3f);
        countTicks(blueprint, addStateHandler(blueprint, EsEventNodes.OnAnimNotifyStateTick.class, "window"));

        // a 0.3s → 0.5s window on a 1s clip, stepped by 0.2s
        AnimGraphInstance instance = running(helper, blueprint, "state notify",
                clipWithNotifies(NotifyEvent.state(0.3f, 0.2f, "window")));
        int speed = instance.paramIndex("Speed");
        int ticks = instance.paramIndex("Ticks");

        frame(instance, 0.2f);   // 0.2: before the window
        assertEq(helper, "nothing yet", 0f, instance.getParam(speed), EPS);

        frame(instance, 0.2f);   // 0.4: inside — begin, then a tick
        assertEq(helper, "begin ran", 1f, instance.getParam(speed), EPS);
        assertEq(helper, "and the first tick", 1f, instance.getParam(ticks), EPS);

        frame(instance, 0.2f);   // 0.6: the playhead passed the end this step, the window is still reported
        assertEq(helper, "still inside as far as this frame is concerned: ticked again", 2f,
                instance.getParam(ticks), EPS);
        assertEq(helper, "and begin did not run twice", 1f, instance.getParam(speed), EPS);

        frame(instance, 0.2f);   // 0.8: gone — end
        assertEq(helper, "end ran", 3f, instance.getParam(speed), EPS);
        assertEq(helper, "and nothing ticked after it", 2f, instance.getParam(ticks), EPS);

        frame(instance, 0.2f);   // 1.0: the clip loops; nothing new until 0.3 comes round again
        assertEq(helper, "quiet", 3f, instance.getParam(speed), EPS);
        assertEq(helper, "quiet", 2f, instance.getParam(ticks), EPS);
        helper.succeed();
    }

    /**
     * A point entry does not run for a window, and a window's entries do not run for a point —
     * the four entries are four different moments, not four spellings of one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void pointAndStateEntriesDoNotHearEachOther(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        setSpeed(blueprint, addHandler(blueprint, "thing"), 1f);                                       // point entry
        setSpeed(blueprint, addStateHandler(blueprint, EsEventNodes.OnAnimNotifyStateBegin.class, "thing"), 2f);

        AnimGraphInstance windowed = running(helper, blueprint, "window only",
                clipWithNotifies(NotifyEvent.state(0.3f, 0.2f, "thing")));
        frame(windowed, 0.4f);
        assertEq(helper, "a window ran the state entry, not the point one",
                2f, windowed.getParam(windowed.paramIndex("Speed")), EPS);

        AnimGraphInstance pointed = running(helper, blueprint, "point only",
                clipWithNotifies(NotifyEvent.point(0.3f, "thing")));
        frame(pointed, 0.4f);
        assertEq(helper, "a point ran the point entry, not the state one",
                1f, pointed.getParam(pointed.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    // ---- handlers of their own ------------------------------------------------------------------

    /** Records what it was called with — the third-party handler kind, exercised as one. */
    public static final class RecordingHandler extends ConfiguredNotifyHandler {
        static final List<String> CALLS = new ArrayList<>();
        static final NotifyHandlerType<RecordingHandler> TYPE =
                NotifyHandlers.register("es_test:recorder", RecordingHandler::new);

        @Configurable(name = "es.clip.notify.name")   // any existing key: the lang guard scans this file too
        public String tag = "";

        @Override
        public NotifyHandlerType<?> type() {
            return TYPE;
        }

        @Override
        public void notify(NotifyContext ctx) {
            CALLS.add(tag + ":" + ctx.phase() + ":" + ctx.name() + ":" + Thread.currentThread().getName());
        }

        @Override
        public void begin(NotifyContext ctx) {
            CALLS.add(tag + ":" + ctx.phase() + ":" + ctx.name() + ":" + ctx.totalDuration());
        }

        @Override
        public void tick(NotifyContext ctx) {
            CALLS.add(tag + ":" + ctx.phase() + ":" + ctx.name() + ":" + ctx.frameDelta());
        }

        @Override
        public void end(NotifyContext ctx) {
            CALLS.add(tag + ":" + ctx.phase() + ":" + ctx.name() + ":" + ctx.reachedEnd());
        }
    }

    /**
     * A notify with a handler runs the handler and <b>not</b> the Event Graph — the two are
     * exclusive, as in {@code TriggerSingleAnimNotify} — and the handler is called on the thread
     * that dispatched, with the author's settings on it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHandlerOfItsOwnRunsInsteadOfTheGraph(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        setSpeed(blueprint, addHandler(blueprint, "hit"), 1f);

        RecordingHandler handler = new RecordingHandler();
        handler.tag = "sword";
        RecordingHandler.CALLS.clear();
        AnimGraphInstance instance = running(helper, blueprint, "own handler",
                clipWithNotifies(NotifyEvent.point(0.5f, "hit").withHandler(handler)));

        frame(instance, 0.75f);
        assertEq(helper, "the graph's entry for the same name did NOT run",
                0f, instance.getParam(instance.paramIndex("Speed")), EPS);
        assertEq(helper, "the handler ran once", 1, RecordingHandler.CALLS.size());
        String call = RecordingHandler.CALLS.get(0);
        assertTrue(helper, "with its own settings and the notify's name: " + call,
                call.startsWith("sword:POINT:hit:"));
        assertTrue(helper, "on the dispatching thread: " + call,
                call.endsWith(Thread.currentThread().getName()));
        helper.succeed();
    }

    /** A handler on a window gets begin, tick and end, with the numbers each phase carries. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHandlerOnAWindowGetsAllThreePhases(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        RecordingHandler handler = new RecordingHandler();
        handler.tag = "w";
        RecordingHandler.CALLS.clear();
        AnimGraphInstance instance = running(helper, blueprint, "window handler",
                clipWithNotifies(NotifyEvent.state(0.3f, 0.2f, "window").withHandler(handler)));

        frame(instance, 0.4f);   // inside
        frame(instance, 0.4f);   // past: reported once more with reachedEnd
        frame(instance, 0.4f);   // gone
        assertEq(helper, "begin, tick, tick, end: " + RecordingHandler.CALLS, 4, RecordingHandler.CALLS.size());
        assertEq(helper, "begin carries the length", "w:BEGIN:window:0.2", RecordingHandler.CALLS.get(0));
        assertEq(helper, "tick carries the step", "w:TICK:window:0.4", RecordingHandler.CALLS.get(1));
        assertEq(helper, "the last tick", "w:TICK:window:0.4", RecordingHandler.CALLS.get(2));
        assertEq(helper, "end says the window played through", "w:END:window:true",
                RecordingHandler.CALLS.get(3));
        helper.succeed();
    }

    /** Ending the states early — a stop, a reset — closes a window as cut short. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void resettingTheInstanceCutsAnOpenWindowShort(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        RecordingHandler handler = new RecordingHandler();
        handler.tag = "w";
        RecordingHandler.CALLS.clear();
        AnimGraphInstance instance = running(helper, blueprint, "cut short",
                clipWithNotifies(NotifyEvent.state(0.3f, 0.5f, "window").withHandler(handler)));

        frame(instance, 0.4f);   // inside
        instance.resetToInitial();
        assertEq(helper, "begin, tick, then an end that says it did not play through: " + RecordingHandler.CALLS,
                "w:END:window:false", RecordingHandler.CALLS.get(RecordingHandler.CALLS.size() - 1));
        helper.succeed();
    }

    // ---- fixtures

    /** One-second looping clip on the spine, carrying whatever notifies the test wants. */
    private static Clip clipWithNotifies(NotifyEvent... notifies) {
        Track track = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0, 0, 0, 0, 0, 0});
        return new Clip("walk", 1f, true, new Track[]{track}, notifies, null);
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

    /** An {@code On Anim Notify} listening for one name. */
    private static NodeModel addHandler(AnimationBlueprint blueprint, String notify) {
        NodeModel handler = addNode(blueprint.eventGraph().graphModel, EsEventNodes.OnAnimNotify.class,
                new Vector2f(-900, 200 + notify.hashCode() % 200));
        setOption(handler, "notify", notify);
        return handler;
    }

    /** One of the three state entries, listening for one name. */
    private static NodeModel addStateHandler(AnimationBlueprint blueprint,
                                             Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> entry,
                                             String notify) {
        NodeModel handler = addNode(blueprint.eventGraph().graphModel, entry,
                new Vector2f(-900, 200 + (notify.hashCode() + entry.hashCode()) % 400));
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

    /** Hangs {@code Ticks = Ticks + 1} off a handler's exec pin. */
    private static void countTicks(AnimationBlueprint blueprint, NodeModel handler) {
        var event = blueprint.eventGraph().graphModel;
        NodeModel get = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-700, 600));
        setOption(get, "var", "Ticks");
        NodeModel add = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode.class,
                new Vector2f(-500, 600));
        wire(event, get, "out", add, com.lowdragmc.kilagraph.graph.core.PortIds.in(1));
        setInputConstant(add, com.lowdragmc.kilagraph.graph.core.PortIds.in(2), 1f);
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-300, 600));
        setOption(set, "var", "Ticks");
        wire(event, add, "out", set, "value");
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
