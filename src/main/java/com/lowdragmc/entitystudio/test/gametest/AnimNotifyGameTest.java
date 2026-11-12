package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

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
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.notify.StateNotify;
import com.lowdragmc.entitystudio.core.notify.UnknownNotify;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleContextEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.asset.NotifyCodec;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution;
import com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredInstantNotify;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredStateNotify;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotify;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotifyState;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.ContainsNode;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * A notify an author places in the clip editor, all the way to a node in the Event Graph — and,
 * for a notify of a type of its own, to that type's code and <i>not</i> the graph.
 *
 * <p><b>Why this needed writing.</b> Clip notifies were collected by the players and the state
 * machine and read by <i>nothing</i> outside unit tests. The feature looked finished from every
 * angle — the data model existed, the codec round-tripped it, the collection windows had their own
 * assertions — and an author placing a footstep got silence. That is the failure this file exists
 * to make impossible to reintroduce.
 *
 * <p><b>Two steps, not one.</b> An update <i>collects</i> what the playhead crossed;
 * {@link AnimGraphInstance#dispatchNotifies} <i>delivers</i> it. Most tests here drive the two by
 * hand through {@code frame}, in that order, because that is the order the frame driver calls them
 * in — and a notify that ran from inside the update would be running on whatever thread the update
 * was on. {@link #onAnEntityTheFramesJoinIsWhatDelivers} instead lets the real driver do it, which
 * is what proves the pair is actually wired to a frame and not only to this file.
 *
 * <p>GameTests rather than JUnit for the same reason as {@link EventGraphGameTest}: building a
 * KilaGraph blueprint needs the node registry, which comes from the ModList annotation scan.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AnimNotifyGameTest {

    private static final float EPS = 1e-3f;

    private AnimNotifyGameTest() {}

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

        AnimGraphInstance instance =
                running(helper, blueprint, "notify entry", clipWithNotifies(named(1, 0.5f, "footstep")));

        frame(instance, 0.25f);
        assertEq(
                helper, "nothing has crossed the notify yet", 0f, instance.getParam(instance.paramIndex("Speed")), EPS);

        frame(instance, 0.5f); // now past 0.5s
        assertEq(
                helper,
                "the notify entered the Event Graph and the handler ran",
                42f,
                instance.getParam(instance.paramIndex("Speed")),
                EPS);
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
        RecordingNotify recorder = new RecordingNotify();
        recorder.tag = "e";
        RecordingNotify.CALLS.clear();

        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        // both routes out of one delivery: a named notify into the Event Graph, a typed notify's own code
        var component = giveBlueprint(
                pig,
                blueprint,
                clipLibrary(ref ->
                        clipWithNotifies(named(1, 0.5f, "footstep"), NotifyEvent.instant(2, 0.5f, 1, recorder))));
        // every frame is an update: the rate optimisation would otherwise decide, from how far
        // the pig is from a viewer this test does not have, which frames count
        component.setUpdateRateOptimization(false);
        AnimGraphInstance instance = component.instance();
        assertTrue(helper, "the blueprint resolved on the entity", instance != null);

        for (int i = 0; i < 20; i++) {
            frameThenTick(pig); // 20 frames of 1/60 s: a third of a second, short of the notify
        }
        assertTrue(helper, "nothing crossed yet: " + RecordingNotify.CALLS, RecordingNotify.CALLS.isEmpty());
        assertEq(
                helper,
                "and the Event Graph has not been entered",
                0f,
                instance.getParam(instance.paramIndex("Speed")),
                EPS);

        int frames = 20;
        while (RecordingNotify.CALLS.isEmpty() && frames < 40) {
            frameThenTick(pig); // on to 0.5 s and past it
            frames++;
        }
        // the notify records the thread it ran on: the frame's join is on the game thread —
        // the server's, here — and never a worker's
        assertTrue(
                helper,
                "the typed notify ran from the entity's frame join, on the game thread: " + RecordingNotify.CALLS,
                RecordingNotify.CALLS.size() == 1
                        && RecordingNotify.CALLS.get(0).startsWith("e:POINT:es_test:recorder:Server thread"));
        assertEq(
                helper,
                "and the Event Graph entry ran on the same delivery, with no hand-made dispatch anywhere",
                42f,
                instance.getParam(instance.paramIndex("Speed")),
                EPS);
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

        AnimGraphInstance instance =
                running(helper, blueprint, "collect then dispatch", clipWithNotifies(named(1, 0.5f, "footstep")));

        instance.update(0.75f);
        assertEq(
                helper,
                "crossed, queued, and NOT delivered from inside the update",
                0f,
                instance.getParam(instance.paramIndex("Speed")),
                EPS);
        assertEq(helper, "it is in the queue", 1, instance.notifyQueue().size());

        instance.dispatchNotifies(0.75f);
        assertEq(helper, "delivery is what runs the entry", 7f, instance.getParam(instance.paramIndex("Speed")), EPS);
        assertEq(
                helper,
                "and the queue is drained by it",
                0,
                instance.notifyQueue().size());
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

        AnimGraphInstance instance = running(
                helper,
                blueprint,
                "notify filter",
                clipWithNotifies(named(1, 0.25f, "footstep_l"), named(2, 0.75f, "footstep_r")));

        frame(instance, 0.4f);
        assertEq(helper, "the left handler ran", 1f, instance.getParam(instance.paramIndex("Speed")), EPS);
        frame(instance, 0.4f);
        assertEq(helper, "and only then the right one", 2f, instance.getParam(instance.paramIndex("Speed")), EPS);

        // a name no handler listens for changes nothing
        AnimGraphInstance other =
                running(helper, blueprint, "unmatched notify", clipWithNotifies(named(1, 0.25f, "footstep_x")));
        frame(other, 0.4f);
        assertEq(helper, "an unmatched notify runs no handler", 0f, other.getParam(other.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * Two notifies in one update each report their <b>own</b> name on the handler's pins.
     *
     * <p>This is the one that catches a memoisation bug. A pure node sitting between the handler and
     * its consumer — here a {@code Contains} — kept for the whole update would hand out the first
     * notify's answer for the second one, with a wire that still looks connected and no error
     * anywhere; it is read fresh because a pure node is worked out again for each exec node that reads
     * it. The handler's own outputs alone would not show it: the {@code Contains} is what is read.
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

        AnimGraphInstance instance = running(
                helper,
                blueprint,
                "two notifies one frame",
                clipWithNotifies(named(1, 0.2f, "left"), named(2, 0.6f, "right")));

        // ONE update crossing both, in that order
        frame(instance, 0.8f);
        assertEq(
                helper,
                "the second notify was read as itself, not as the first",
                2f,
                instance.getParam(instance.paramIndex("Speed")),
                EPS);

        // and the reverse order, so the assertion cannot be passing on "the last write happens to win"
        AnimGraphInstance reversed = running(
                helper,
                blueprint,
                "two notifies reversed",
                clipWithNotifies(named(1, 0.2f, "right"), named(2, 0.6f, "left")));
        frame(reversed, 0.8f);
        assertEq(
                helper,
                "and in the other order the other arm ran last",
                1f,
                reversed.getParam(reversed.paramIndex("Speed")),
                EPS);
        helper.succeed();
    }

    /**
     * A notify is not another run: a node that remembers — Previous Value — answers a notify delivered after an
     * update from what that update left, rather than stepping a second time in one frame. Stepped again, it would
     * hand the notify this frame's value as "the one before", and an edge built on it would never fire.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNotifyReadsAMemoryWithoutSteppingIt(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        for (String name : List.of("Target", "InUpdate", "Seen")) {
            blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), name);
        }
        var event = blueprint.eventGraph().graphModel;
        NodeModel target = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-900, 0));
        setOption(target, "var", "Target");
        NodeModel previous = addNode(event, EsEventNodes.PreviousValue.class, new Vector2f(-650, 0));
        wire(event, target, "out", previous, "value");
        NodeModel inUpdate = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-400, -100));
        setOption(inUpdate, "var", "InUpdate");
        wire(event, previous, "out", inUpdate, "value");
        wire(event, blueprint.eventGraph().entryNode(), "next", inUpdate, "trigger");
        NodeModel handler = addNode(event, EsEventNodes.OnAnimNotify.class, new Vector2f(-650, 300));
        setOption(handler, "notify", "late");
        NodeModel seen = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-400, 300));
        setOption(seen, "var", "Seen");
        wire(event, previous, "out", seen, "value");
        wire(event, handler, "next", seen, "trigger");

        AnimGraphInstance instance =
                running(helper, blueprint, "a notify reads a memory", clipWithNotifies(named(1, 0.6f, "late")));
        instance.setFloat(instance.paramIndex("Target"), 3f);
        frame(instance, 0.4f);
        instance.setFloat(instance.paramIndex("Target"), 7f);
        frame(instance, 0.4f); // crosses the notify
        assertEq(
                helper,
                "the update read the frame before's",
                3f,
                instance.getParam(instance.paramIndex("InUpdate")),
                EPS);
        assertEq(
                helper,
                "and so did the notify delivered after it — the same frame, not a later one",
                3f,
                instance.getParam(instance.paramIndex("Seen")),
                EPS);
        helper.succeed();
    }

    /**
     * Two notifies at one instant fire in <b>track</b> order — Unreal's {@code TrackIndex} is a
     * sort priority at runtime, not only a row in the editor.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void notifiesAtOneInstantFireInLaneOrder(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        setSpeed(blueprint, addHandler(blueprint, "first"), 1f);
        setSpeed(blueprint, addHandler(blueprint, "second"), 2f);

        // declared second-track-first, so the order cannot be the declaration order by accident
        AnimGraphInstance instance = running(
                helper,
                blueprint,
                "track order",
                clipWithNotifies(
                        named(1, 0.5f, "second").withTrack(1),
                        named(2, 0.5f, "first").withTrack(0)));
        frame(instance, 0.75f);
        assertEq(
                helper,
                "track 0 fired first, track 1 last — the last write is track 1's",
                2f,
                instance.getParam(instance.paramIndex("Speed")),
                EPS);

        AnimGraphInstance swapped = running(
                helper,
                blueprint,
                "track order swapped",
                clipWithNotifies(
                        named(1, 0.5f, "second").withTrack(0),
                        named(2, 0.5f, "first").withTrack(1)));
        frame(swapped, 0.75f);
        assertEq(
                helper,
                "and with the tracks swapped the other one is last",
                1f,
                swapped.getParam(swapped.paramIndex("Speed")),
                EPS);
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
        AnimGraphInstance instance = instantiate(compiled, clipWithNotifies(named(1, 0.5f, "footstep")));
        EsEventGraph graph = SharedEventGraphs.get("test:notify", eventTag, compiled.params());
        assertTrue(helper, "the saved graph deserialized", graph != null);
        assertTrue(
                helper,
                "and the handler came back with it",
                graph.graphModel.getNodeModels().stream()
                        .anyMatch(model -> model instanceof ICustomNodeModel custom
                                && custom.getNode() instanceof EsEventNodes.OnAnimNotify));
        instance.setEventGraph(EventGraphExecution.create(graph, true));

        frame(instance, 0.75f);
        assertEq(
                helper,
                "a frozen executor off the saved asset handled the notify",
                9f,
                instance.getParam(instance.paramIndex("Speed")),
                EPS);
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
        assertEq(
                helper,
                "a clip with no notifies never entered the handler",
                0f,
                instance.getParam(instance.paramIndex("Speed")),
                EPS);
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
        AnimGraphInstance instance =
                running(helper, blueprint, "state notify", clipWithNotifies(namedState(1, 0.3f, 0.2f, "window")));
        int speed = instance.paramIndex("Speed");
        int ticks = instance.paramIndex("Ticks");

        frame(instance, 0.2f); // 0.2: before the window
        assertEq(helper, "nothing yet", 0f, instance.getParam(speed), EPS);

        frame(instance, 0.2f); // 0.4: inside — begin, then a tick
        assertEq(helper, "begin ran", 1f, instance.getParam(speed), EPS);
        assertEq(helper, "and the first tick", 1f, instance.getParam(ticks), EPS);

        frame(instance, 0.2f); // 0.6: the playhead passed the end this step, the window is still reported
        assertEq(
                helper,
                "still inside as far as this frame is concerned: ticked again",
                2f,
                instance.getParam(ticks),
                EPS);
        assertEq(helper, "and begin did not run twice", 1f, instance.getParam(speed), EPS);

        frame(instance, 0.2f); // 0.8: gone — end
        assertEq(helper, "end ran", 3f, instance.getParam(speed), EPS);
        assertEq(helper, "and nothing ticked after it", 2f, instance.getParam(ticks), EPS);

        frame(instance, 0.2f); // 1.0: the clip loops; nothing new until 0.3 comes round again
        assertEq(helper, "quiet", 3f, instance.getParam(speed), EPS);
        assertEq(helper, "quiet", 2f, instance.getParam(ticks), EPS);
        helper.succeed();
    }

    /**
     * A point entry does not run for a window, and a window's entries do not run for a point —
     * the four entries are four different moments, not four spellings of one. And which of the
     * two a placed notify is, is its <b>type's</b> word: the same name as an instant and as a
     * window are two different types.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void pointAndStateEntriesDoNotHearEachOther(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        setSpeed(blueprint, addHandler(blueprint, "thing"), 1f); // point entry
        setSpeed(blueprint, addStateHandler(blueprint, EsEventNodes.OnAnimNotifyStateBegin.class, "thing"), 2f);

        AnimGraphInstance windowed =
                running(helper, blueprint, "window only", clipWithNotifies(namedState(1, 0.3f, 0.2f, "thing")));
        frame(windowed, 0.4f);
        assertEq(
                helper,
                "a window ran the state entry, not the point one",
                2f,
                windowed.getParam(windowed.paramIndex("Speed")),
                EPS);

        AnimGraphInstance pointed = running(helper, blueprint, "point only", clipWithNotifies(named(1, 0.3f, "thing")));
        frame(pointed, 0.4f);
        assertEq(
                helper,
                "a point ran the point entry, not the state one",
                1f,
                pointed.getParam(pointed.paramIndex("Speed")),
                EPS);
        helper.succeed();
    }

    // ---- types of their own ---------------------------------------------------------------------

    /** Records what it was called with — a third-party instant type, exercised as one. */
    public static final class RecordingNotify extends ConfiguredInstantNotify {
        static final List<String> CALLS = new ArrayList<>();
        public static final NotifyType<RecordingNotify> TYPE =
                NotifyTypes.register(NotifyType.builder("es_test:recorder", NotifyKind.INSTANT, RecordingNotify::new)
                        .build());

        @Configurable(name = "es.notify.name") // any existing key: the lang guard scans this file too
        public String tag = "";

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public void notify(NotifyContext ctx) {
            CALLS.add(tag + ":" + ctx.phase() + ":" + ctx.name() + ":"
                    + Thread.currentThread().getName());
        }
    }

    /**
     * A third-party window type. What {@link #begin} returns comes back to tick and end — the
     * per-window state Unreal has to search a component tag for.
     */
    public static final class RecordingState extends ConfiguredStateNotify<int[]> {
        static final List<String> CALLS = new ArrayList<>();
        public static final NotifyType<RecordingState> TYPE =
                NotifyTypes.register(NotifyType.builder("es_test:recorder_state", NotifyKind.STATE, RecordingState::new)
                        .build());

        @Configurable(name = "es.notify.name")
        public String tag = "";

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public int[] begin(NotifyContext ctx) {
            CALLS.add(tag + ":" + ctx.phase() + ":" + ctx.name() + ":" + ctx.totalDuration());
            return new int[] {0};
        }

        @Override
        public void tick(NotifyContext ctx, @Nullable int[] state) {
            if (state != null) {
                state[0]++;
            }
            CALLS.add(tag + ":" + ctx.phase() + ":" + ctx.name() + ":" + ctx.frameDelta());
        }

        @Override
        public void end(NotifyContext ctx, @Nullable int[] state) {
            CALLS.add(tag + ":" + ctx.phase() + ":" + ctx.name() + ":" + ctx.reachedEnd() + ":ticks="
                    + (state == null ? "none" : state[0]));
        }
    }

    /**
     * A notify of a type of its own runs that type and <b>not</b> the Event Graph — a named notify
     * is one type among others, as in {@code TriggerSingleAnimNotify} — and the type is called on
     * the thread that dispatched, with the author's settings on it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTypeOfItsOwnRunsInsteadOfTheGraph(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        setSpeed(blueprint, addHandler(blueprint, "es_test:recorder"), 1f); // an entry listening for its label

        RecordingNotify recorder = new RecordingNotify();
        recorder.tag = "sword";
        RecordingNotify.CALLS.clear();
        AnimGraphInstance instance =
                running(helper, blueprint, "own type", clipWithNotifies(NotifyEvent.instant(1, 0.5f, 0, recorder)));

        frame(instance, 0.75f);
        assertEq(
                helper,
                "the graph's entry for the same label did NOT run",
                0f,
                instance.getParam(instance.paramIndex("Speed")),
                EPS);
        assertEq(helper, "the type ran once", 1, RecordingNotify.CALLS.size());
        String call = RecordingNotify.CALLS.get(0);
        assertTrue(
                helper,
                "with its own settings and the notify's label: " + call,
                call.startsWith("sword:POINT:es_test:recorder:"));
        // named from the SERVER, not from Thread.currentThread(): the old form said no more than
        // "the notify ran on whatever thread this assertion is on", which is true of any thread the
        // harness might decide to run a test body on. Asking the server which thread is its own
        // makes it a claim about where the delivery happened.
        String serverThread = helper.getLevel().getServer().getRunningThread().getName();
        assertTrue(
                helper,
                "on the server thread, not a worker: " + call + " vs " + serverThread,
                call.endsWith(":" + serverThread));
        helper.succeed();
    }

    /** A window type gets begin, tick and end, with the numbers each phase carries — and its own state back. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowTypeGetsAllThreePhasesAndItsState(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        RecordingState recorder = new RecordingState();
        recorder.tag = "w";
        RecordingState.CALLS.clear();
        AnimGraphInstance instance = running(
                helper, blueprint, "window type", clipWithNotifies(NotifyEvent.state(1, 0.3f, 0.2f, 0, recorder)));

        frame(instance, 0.4f); // inside
        frame(instance, 0.4f); // past: reported once more with reachedEnd
        frame(instance, 0.4f); // gone
        assertEq(helper, "begin, tick, tick, end: " + RecordingState.CALLS, 4, RecordingState.CALLS.size());
        assertEq(helper, "begin carries the length", "w:BEGIN:es_test:recorder_state:0.2", RecordingState.CALLS.get(0));
        assertEq(helper, "tick carries the step", "w:TICK:es_test:recorder_state:0.4", RecordingState.CALLS.get(1));
        assertEq(helper, "the last tick", "w:TICK:es_test:recorder_state:0.4", RecordingState.CALLS.get(2));
        assertEq(
                helper,
                "end says the window played through, and got begin's state back with two ticks in it",
                "w:END:es_test:recorder_state:true:ticks=2",
                RecordingState.CALLS.get(3));
        helper.succeed();
    }

    /** Ending the states early — a stop, a reset — closes a window as cut short. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void resettingTheInstanceCutsAnOpenWindowShort(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        RecordingState recorder = new RecordingState();
        recorder.tag = "w";
        RecordingState.CALLS.clear();
        AnimGraphInstance instance = running(
                helper, blueprint, "cut short", clipWithNotifies(NotifyEvent.state(1, 0.3f, 0.5f, 0, recorder)));

        frame(instance, 0.4f); // inside
        instance.resetToInitial();
        assertEq(
                helper,
                "begin, tick, then an end that says it did not play through: " + RecordingState.CALLS,
                "w:END:es_test:recorder_state:false:ticks=1",
                RecordingState.CALLS.get(RecordingState.CALLS.size() - 1));
        helper.succeed();
    }

    /**
     * A type that throws is logged once and <b>keeps being called</b>: the window whose begin
     * threw still gets its end, and the notify after it is not silenced. The previous design muted
     * the kind for the instance's lifetime, which turned one bad footstep into a damage window
     * that never closed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aThrowingTypeIsLoggedOnceAndStillGetsItsEnd(GameTestHelper helper) {
        AnimationBlueprint blueprint = playerBlueprint();
        ThrowingState thrower = new ThrowingState();
        ThrowingState.CALLS.clear();
        AnimGraphInstance instance = running(
                helper, blueprint, "throwing type", clipWithNotifies(NotifyEvent.state(1, 0.3f, 0.2f, 0, thrower)));

        frame(instance, 0.4f); // 0.4: begin throws, and the open window ticks the same update (UE too)
        frame(instance, 0.4f); // 0.8: the step crossed the end, so the queue still names it: a tick
        frame(instance, 0.4f); // 1.2: not named any more: end
        assertEq(
                helper,
                "begin, tick and end were all attempted: " + ThrowingState.CALLS,
                List.of("BEGIN", "TICK", "TICK", "END"),
                ThrowingState.CALLS);
        helper.succeed();
    }

    /**
     * ⚠️ The client/server split (doc 27 §6-5): Play Sound is a client class the client registers
     * alone. This server never learns its id, so a clip carrying one loads it as an unknown notify —
     * kept byte for byte, never fired — and nothing on this side goes looking for a sound engine.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientOnlyTypeIsUnknownToTheServerAndNeverFires(GameTestHelper helper) {
        for (String clientOnly : List.of("es:play_sound", "es:play_photon_fx", "es:timed_photon_fx")) {
            assertTrue(helper, "the server does not register " + clientOnly, !NotifyTypes.has(clientOnly));
        }
        CompoundTag tag = new CompoundTag();
        tag.putInt("id", 7);
        tag.putFloat("time", 0.5f);
        tag.putString("type", "es:play_sound");
        CompoundTag data = new CompoundTag();
        data.putString("sound", "minecraft:entity.player.attack.sweep");
        data.putFloat("volume", 0.5f);
        tag.put("data", data);
        // ⚠️ the expectation is taken before the read: an unknown notify keeps the tag it was given,
        // so comparing against `tag` afterwards compared the survivor with itself
        CompoundTag asAuthored = tag.copy();
        NotifyEvent event = NotifyCodec.read(tag, NotifySource.CLIP);
        assertTrue(helper, "it loads as an unknown notify", event.instance() instanceof UnknownNotify);
        assertEq(helper, "and writes back byte for byte", asAuthored, NotifyCodec.write(event));

        List<String> heard = new ArrayList<>();
        AnimGraphInstance instance = running(helper, playerBlueprint(), "unknown type", clipWithNotifies(event));
        instance.addNotifyListener(fire -> heard.add(fire.phase() + ":" + fire.name()));
        frame(instance, 0.6f);
        assertEq(
                helper,
                "the crossing is seen by the listener, and nothing was called or thrown",
                List.of("POINT:es:play_sound"),
                heard);
        helper.succeed();
    }

    /**
     * A <b>transition's</b> Start and End notify, all the way to an Event Graph entry — Unreal's
     * {@code TransitionStart} / {@code TransitionEnd} ({@code AnimStateTransitionNode.h:81-92}).
     *
     * <p>⚠️ <b>The half no unit test can reach.</b> {@code core} cannot name {@code NamedNotify},
     * so the compiler asks the notify <i>registry</i> for it — and an unregistered type and an
     * author who typed no name are the same silence. A JUnit test bootstraps that registry by hand;
     * only here is it the one a running game builds. The rest is what an author actually sees: a
     * name typed on a transition, an {@code On Anim Notify} entry listening for it.
     *
     * <p>The two are timed differently on purpose — Start when the transition is taken, End when
     * its crossfade finishes — so a single assertion that "a notify arrived" cannot pass for both.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTransitionsNotifiesReachTheEventGraph(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        NodeModel smNode = ESGameTestHelpers.addStateMachineNode(helper, main, "a", "b", (ruleImpl, result) -> {
            NodeModel stateTime = addNode(ruleImpl, RuleContextEditorNodes.StateTime.class);
            NodeModel gt = addNode(ruleImpl, ExprEditorNodes.Gt.class);
            setInputConstant(gt, "b", 0.25f);
            wire(ruleImpl, stateTime, "out", gt, "a");
            wire(ruleImpl, gt, "out", result, "in");
            setOption(result, "duration", 0.5f);
            setOption(result, "startNotify", "Departed");
            setOption(result, "endNotify", "Arrived");
        });
        wire(main.graphModel, smNode, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");
        AnimationBlueprint blueprint = withFloatVariable(new AnimationBlueprint(main), "Speed");
        setSpeed(blueprint, addHandler(blueprint, "Departed"), 11f);
        setSpeed(blueprint, addHandler(blueprint, "Arrived"), 22f);

        AnimGraphInstance instance = running(
                helper,
                blueprint,
                "transition notifies",
                constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        int speed = instance.paramIndex("Speed");

        frame(instance, 0.1f);
        assertEq(helper, "the rule is still false, so nothing has been taken", 0f, instance.getParam(speed), EPS);

        frame(instance, 0.2f); // state_time 0.3 > 0.25: the transition is taken
        assertEq(helper, "the Start notify reached its Event Graph entry", 11f, instance.getParam(speed), EPS);

        frame(instance, 0.2f); // 0.2 of a 0.5 crossfade
        assertEq(helper, "and End has not fired half way through the blend", 11f, instance.getParam(speed), EPS);

        frame(instance, 0.4f); // past 0.5: the crossfade completes
        assertEq(
                helper,
                "the End notify reached its own entry when the blend finished",
                22f,
                instance.getParam(speed),
                EPS);
        helper.succeed();
    }

    /**
     * A <b>state's</b> Entered, Left and Fully Blended notifies — Unreal's {@code StateEntered} / {@code StateLeft} /
     * {@code StateFullyBlended}, in its order beside the transition's: the start state entered on the first update
     * ({@code AnimNode_StateMachine.cpp:451}); taking the transition, the state left, then the one entered, then the
     * transition's Start ({@code :1305-1306}, {@code :1406}); the crossfade completing, its End, then the state fully
     * blended ({@code :555-556}) — and the start state never "fully blended", having had no crossfade into it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStatesNotifiesFireInUnrealsOrder(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        NodeModel smNode = ESGameTestHelpers.addStateMachineNode(helper, main, "a", "b", (ruleImpl, result) -> {
            NodeModel stateTime = addNode(ruleImpl, RuleContextEditorNodes.StateTime.class);
            NodeModel gt = addNode(ruleImpl, ExprEditorNodes.Gt.class);
            setInputConstant(gt, "b", 0.25f);
            wire(ruleImpl, stateTime, "out", gt, "a");
            wire(ruleImpl, gt, "out", result, "in");
            setOption(result, "duration", 0.5f);
            setOption(result, "startNotify", "Go");
            setOption(result, "endNotify", "Got");
        });
        wire(main.graphModel, smNode, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");
        for (var node : ((SubgraphNodeModel) smNode).getSubgraphModel().getNodeModels()) {
            if (node instanceof StateNodeModel state) {
                String name = state.getTitle().getString();
                state.setEnteredNotify(name + "In");
                state.setLeftNotify(name + "Out");
                state.setFullyBlendedNotify(name + "Full");
            }
        }
        AnimationBlueprint authored = withFloatVariable(new AnimationBlueprint(main), "Speed");
        // and one heard where an author hears it
        setSpeed(authored, addHandler(authored, "BFull"), 33f);
        // saved and opened again: the names are the state's own, not the session's
        AnimationBlueprint blueprint = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(authored));

        AnimGraphInstance instance = running(
                helper,
                blueprint,
                "state notifies",
                constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        List<String> heard = new ArrayList<>();
        instance.addNotifyListener(fire -> heard.add(fire.name()));

        frame(instance, 0.1f);
        assertEq(helper, "the start state entered on the first update, and only that", List.of("AIn"), heard);
        frame(instance, 0.2f); // state_time 0.3 > 0.25: the transition is taken
        assertEq(helper, "left, entered, then the transition's Start", List.of("AIn", "AOut", "BIn", "Go"), heard);
        frame(instance, 0.2f); // 0.2 of a 0.5 crossfade
        assertEq(helper, "nothing half way through the blend", 4, heard.size());
        frame(instance, 0.4f); // past 0.5: the crossfade completes
        assertEq(
                helper,
                "the transition's End, then the state fully blended",
                List.of("AIn", "AOut", "BIn", "Go", "Got", "BFull"),
                heard);
        assertEq(helper, "which reached its On Anim Notify", 33f, instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * The same on a <b>hard cut</b> — a transition of 0 seconds, which Unreal builds and completes on the one update:
     * left, entered, the transition's Start, its End, and fully blended, all at once and in that order.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHardCutFiresEveryStateNotifyAtOnce(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        NodeModel smNode = ESGameTestHelpers.addStateMachineNode(helper, main, "a", "b", (ruleImpl, result) -> {
            NodeModel stateTime = addNode(ruleImpl, RuleContextEditorNodes.StateTime.class);
            NodeModel gt = addNode(ruleImpl, ExprEditorNodes.Gt.class);
            setInputConstant(gt, "b", 0.25f);
            wire(ruleImpl, stateTime, "out", gt, "a");
            wire(ruleImpl, gt, "out", result, "in");
            setOption(result, "duration", 0f);
            setOption(result, "startNotify", "Go");
            setOption(result, "endNotify", "Got");
        });
        wire(main.graphModel, smNode, "pose", findCustom(main.graphModel, OutputPoseEditorNode.class), "result");
        for (var node : ((SubgraphNodeModel) smNode).getSubgraphModel().getNodeModels()) {
            if (node instanceof StateNodeModel state) {
                String name = state.getTitle().getString();
                state.setEnteredNotify(name + "In");
                state.setLeftNotify(name + "Out");
                state.setFullyBlendedNotify(name + "Full");
            }
        }
        AnimationBlueprint blueprint = withFloatVariable(new AnimationBlueprint(main), "Speed");
        AnimGraphInstance instance = running(
                helper,
                blueprint,
                "state notifies, hard cut",
                constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 3f, 1f, true));
        List<String> heard = new ArrayList<>();
        instance.addNotifyListener(fire -> heard.add(fire.name()));

        frame(instance, 0.1f);
        frame(instance, 0.2f); // taken, and complete on the same update
        assertEq(
                helper,
                "every one of them, at once and in Unreal's order",
                List.of("AIn", "AOut", "BIn", "Go", "Got", "BFull"),
                heard);
        frame(instance, 0.2f);
        assertEq(helper, "and nothing after", 6, heard.size());
        helper.succeed();
    }

    /** Throws from every phase, and records that it was asked. */
    public static final class ThrowingState extends StateNotify<Void> {
        static final List<String> CALLS = new ArrayList<>();
        public static final NotifyType<ThrowingState> TYPE =
                NotifyTypes.register(NotifyType.builder("es_test:thrower", NotifyKind.STATE, ThrowingState::new)
                        .build());

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public Void begin(NotifyContext ctx) {
            CALLS.add("BEGIN");
            throw new IllegalStateException("begin");
        }

        @Override
        public void tick(NotifyContext ctx, @Nullable Void state) {
            CALLS.add("TICK");
            throw new IllegalStateException("tick");
        }

        @Override
        public void end(NotifyContext ctx, @Nullable Void state) {
            CALLS.add("END");
            throw new IllegalStateException("end");
        }

        @Override
        public CompoundTag save() {
            return new CompoundTag();
        }

        @Override
        public void load(CompoundTag tag) {}
    }

    // ---- fixtures

    /** A named instant notify — Unreal's skeleton notify. */
    private static NotifyEvent named(int id, float time, String name) {
        return NotifyEvent.instant(id, time, 0, new NamedNotify(name));
    }

    /** A named window. */
    private static NotifyEvent namedState(int id, float time, float duration, String name) {
        return NotifyEvent.state(id, time, duration, 0, new NamedNotifyState(name));
    }

    /** One-second looping clip on the spine, carrying whatever notifies the test wants. */
    private static Clip clipWithNotifies(NotifyEvent... notifies) {
        Track track =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0, 0, 0, 0, 0, 0
                });
        return new Clip("walk", 1f, true, new Track[] {track}, notifies, null);
    }

    /** A blueprint that plays {@code walk} and declares the one variable these tests observe. */
    private static AnimationBlueprint playerBlueprint() {
        return withFloatVariable(clipBlueprint("walk"), "Speed");
    }

    /** An {@code On Anim Notify} listening for one name. */
    private static NodeModel addHandler(AnimationBlueprint blueprint, String notify) {
        NodeModel handler = addNode(
                blueprint.eventGraph().graphModel,
                EsEventNodes.OnAnimNotify.class,
                new Vector2f(-900, 200 + notify.hashCode() % 200));
        setOption(handler, "notify", notify);
        return handler;
    }

    /** One of the three state entries, listening for one name. */
    private static NodeModel addStateHandler(
            AnimationBlueprint blueprint,
            Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> entry,
            String notify) {
        NodeModel handler = addNode(
                blueprint.eventGraph().graphModel,
                entry,
                new Vector2f(-900, 200 + (notify.hashCode() + entry.hashCode()) % 400));
        setOption(handler, "notify", notify);
        return handler;
    }

    /** Hangs {@code Speed = value} off a handler's exec pin. */
    private static void setSpeed(AnimationBlueprint blueprint, NodeModel handler, float value) {
        var event = blueprint.eventGraph().graphModel;
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-500, 200 + (int) value * 40));
        setOption(set, "var", "Speed");
        setInputConstant(set, "value", value);
        wire(event, handler, "next", set, "trigger");
    }

    /** Hangs {@code Ticks = Ticks + 1} off a handler's exec pin. */
    private static void countTicks(AnimationBlueprint blueprint, NodeModel handler) {
        var event = blueprint.eventGraph().graphModel;
        NodeModel get = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-700, 600));
        setOption(get, "var", "Ticks");
        NodeModel add =
                addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode.class, new Vector2f(-500, 600));
        wire(event, get, "out", add, com.lowdragmc.kilagraph.graph.core.PortIds.in(1));
        setInputConstant(add, com.lowdragmc.kilagraph.graph.core.PortIds.in(2), 1f);
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-300, 600));
        setOption(set, "var", "Ticks");
        wire(event, add, "out", set, "value");
        wire(event, handler, "next", set, "trigger");
    }

    /** A compiled, instantiated graph with its Event Graph installed frozen, the way an entity gets it. */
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
