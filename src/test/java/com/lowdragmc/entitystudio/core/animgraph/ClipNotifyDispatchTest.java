package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipEvent;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.nbt.CompoundTag;

/**
 * The far end of a clip notify: {@link AnimGraphInstance} hands what an update produced to the
 * {@link EventGraphRunner}, which is what an {@code On Anim Notify} entry hangs off.
 *
 * <p>Worth its own file because the hole this closes was <b>silence</b>, not a wrong answer: two
 * players and a state machine wrote into the event buffer and, outside these tests, nothing read
 * it. An author could place a footstep, watch the playhead cross it, and get nothing — with no
 * exception, no log line, and a passing test suite.
 */
public class ClipNotifyDispatchTest {

    /** Records what it was handed, and how many times {@code run} was called. */
    private static final class RecordingRunner implements EventGraphRunner {
        final List<GraphEvent> events = new ArrayList<>();
        int runs;

        @Override
        public void run(AnimGraphInstance instance, float deltaSeconds) {
            runs++;
        }

        @Override
        public void onEvent(AnimGraphInstance instance, GraphEvent event) {
            events.add(event);
        }
    }

    private static AnimGraphInstance instanceWithEvents(Clip... clips) {
        Skeleton skeleton = skeleton3();
        CompiledAnimGraph graph = compileOk(clipBody("walk"));
        AnimGraphBinding binding = AnimGraphBinding.bind(graph, skeleton, resolver(clips));
        return binding.newInstance();
    }

    private static Clip footsteps() {
        return withEvents("walk", "spine", 1f, true,
                new ClipEvent(0.25f, "footstep_l", args("foot", "left")),
                new ClipEvent(0.75f, "footstep_r", args("foot", "right")));
    }

    @Test
    void anUpdateHandsItsNotifiesToTheEventGraph() {
        AnimGraphInstance inst = instanceWithEvents(footsteps());
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);

        inst.update(0.5f);   // crosses 0.25 only

        assertEquals(1, runner.events.size(), "one notify crossed, one dispatched");
        assertEquals(GraphEvent.Kind.CLIP_EVENT, runner.events.get(0).kind());
        assertEquals("footstep_l", runner.events.get(0).name());
        assertEquals("left", runner.events.get(0).args().getString("foot"),
                "the author's args travel with it, as a compound rather than a string");

        inst.update(0.5f);   // crosses 0.75
        assertEquals(2, runner.events.size());
        assertEquals("footstep_r", runner.events.get(1).name());
    }

    /**
     * Dispatch is not consumption. {@code drainEvents} is how the editor's preview and these tests
     * watch a frame; wiring the Event Graph in by draining would have taken that away, and the
     * symptom would have been an editor that stopped showing notifies the day one was handled.
     */
    @Test
    void dispatchingDoesNotConsumeTheBuffer() {
        AnimGraphInstance inst = instanceWithEvents(footsteps());
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);

        inst.update(0.5f);

        List<GraphEvent> drained = new ArrayList<>();
        inst.drainEvents(drained::add);
        assertEquals(1, drained.size(), "the host can still observe what was dispatched");
        assertEquals("footstep_l", drained.get(0).name());
        assertEquals(1, runner.events.size(), "and it was dispatched exactly once");
    }

    /** A graph with no notifies at all must not start paying for the dispatch that handles them. */
    @Test
    void aQuietFrameDispatchesNothing() {
        AnimGraphInstance inst = instanceWithEvents(linearX("walk", "spine", 0, 10, 1f, true));
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);

        inst.update(0.5f);

        assertTrue(runner.events.isEmpty());
        assertEquals(1, runner.runs, "the update half still ran");
    }

    /**
     * Unreal's weight gate ({@code AnimNotifyQueue.cpp:62-64}): an animation contributing nothing to
     * the pose does not fire its notifies.
     *
     * <p>Driven by calling the player directly, because every parent in the graph already prunes a
     * branch below the same epsilon — which is exactly why the invariant belongs on the player
     * rather than on the parents. This is the only way to ask the node the question.
     */
    @Test
    void aPlayerWithNoShareOfThePoseFiresNothing() {
        AnimGraphInstance inst = instanceWithEvents(footsteps());
        AnimNode player = inst.binding().graph().mainRoot();

        player.update(inst, 0f, 0.5f);

        List<GraphEvent> drained = new ArrayList<>();
        inst.drainEvents(drained::add);
        assertTrue(drained.isEmpty(), "weight 0 crossed 0.25s and fired nothing");
    }

    /** The other half of the gate: with a real share, the same crossing does fire. */
    @Test
    void aPlayerCarryingThePoseFires() {
        AnimGraphInstance inst = instanceWithEvents(footsteps());
        AnimNode player = inst.binding().graph().mainRoot();

        player.update(inst, 1f, 0.5f);

        List<GraphEvent> drained = new ArrayList<>();
        inst.drainEvents(drained::add);
        assertEquals(1, drained.size());
        assertEquals("footstep_l", drained.get(0).name());
    }

    /**
     * A linked layer's notify belongs to the layer's <b>own</b> blueprint, and is fired once.
     *
     * <p>This is the one decision in the dispatch that could go wrong invisibly. A layer hands its
     * events up to the graph that linked it (so a host draining the top instance sees everything),
     * which means the parent is holding them by the time its own frame closes — dispatch it there
     * too and every footstep in a weapon overlay fires twice, in the wrong blueprint, with nothing
     * to say so. Unreal settles it the same way:
     * {@code USkeletalMeshComponent::ConditionallyDispatchQueuedAnimEvents} calls
     * {@code DispatchQueuedAnimEvents} on each linked instance and then on the main one, each with
     * its own queue.
     */
    @Test
    void aLayersNotifyFiresInItsOwnBlueprintExactlyOnce() {
        Skeleton skeleton = skeleton3();
        Clip base = linearX("base", "spine", 0, 10, 1f, true);
        Clip swing = withEvents("swing", "spine", 1f, true, new ClipEvent(0.25f, "hit"));

        AnimGraphInstance caller = AnimGraphBinding
                .bind(compileOk(callerGraph()), skeleton, resolver(base, swing)).newInstance();
        AnimGraphInstance overlay = AnimGraphBinding
                .bind(compileOk(overlayGraph()), skeleton, resolver(base, swing)).newInstance();
        assertEquals(1, caller.linkLayers(overlay), "the overlay implements the layer the base calls");

        RecordingRunner callerRunner = new RecordingRunner();
        RecordingRunner overlayRunner = new RecordingRunner();
        caller.setEventGraph(callerRunner);
        overlay.setEventGraph(overlayRunner);

        caller.update(0.5f);

        assertEquals(1, overlayRunner.events.size(), "the overlay's own Event Graph handled it");
        assertEquals("hit", overlayRunner.events.get(0).name());
        assertTrue(callerRunner.events.isEmpty(),
                "and the base did NOT fire it a second time after the hoist");

        List<GraphEvent> drained = new ArrayList<>();
        caller.drainEvents(drained::add);
        assertEquals(1, drained.size(), "a host draining the top instance still sees it");
        assertEquals("hit", drained.get(0).name());
    }

    /**
     * Main: {@code base → Linked Anim Layer("UpperBody") → Output}, with its own implementation of
     * that layer — a pass-through, so anything that fires while the overlay is linked came from the
     * overlay and nowhere else.
     */
    private static IRGraph callerGraph() {
        GB body = new GB(IRGraph.LAYER);
        IRNode bodyOut = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode bodyIn = body.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        body.wire(bodyIn, "pose", bodyOut, "result");

        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode call = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "base"));
        g.wire(player, "pose", call, "in0");
        g.wire(call, "pose", out, "result");
        g.layer("UpperBody", body.build(), "Base");
        return g.build();
    }

    /** A blueprint that exists only to implement {@code UpperBody} — the weapon overlay shape. */
    private static IRGraph overlayGraph() {
        GB body = new GB(IRGraph.LAYER);
        IRNode bodyOut = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode bodyPlayer = body.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "swing"));
        body.wire(bodyPlayer, "pose", bodyOut, "result");

        GB g = new GB(IRGraph.ANIMGRAPH);
        g.add(NodeTypeIds.OUTPUT_POSE);
        g.layer("UpperBody", body.build(), "Base");
        return g.build();
    }

    /**
     * A runner that only derives variables is still a complete runner — {@code onEvent} defaults to
     * doing nothing, and the interface stays functional so a lambda is still a runner.
     */
    @Test
    void aRunnerThatIgnoresEventsIsStillValid() {
        AnimGraphInstance inst = instanceWithEvents(footsteps());
        int[] runs = {0};
        inst.setEventGraph((instance, dt) -> runs[0]++);

        assertDoesNotThrow(() -> inst.update(0.5f));
        assertEquals(1, runs[0]);
    }

    // ---- the half a host takes with runEventGraphs -------------------------------------------

    /**
     * A host that runs the Event Graph itself owns its notify handlers too.
     *
     * <p><b>Why this is not a nicety.</b> {@code runEventGraphs} exists so the half of an update
     * that touches structure shared between entities can stay on the render thread while the pose
     * walk goes to a worker. A notify handler is an entry into the <i>same</i> Event Graph — same
     * executor, same shared KilaGraph prepared structure, same author-written nodes that may play a
     * sound. Firing it from {@code update} would leave exactly that on the worker, and a host only
     * hoists {@code run} when the graph has said it is <b>not</b> ready to be shared — so the
     * structure it would be running over is the unsealed one.
     *
     * <p>Nothing about the pose changes either way, and no exception is thrown, so this assertion is
     * the only thing standing between the two arrangements.
     */
    @Test
    void aHostThatRunsTheEventGraphItselfDispatchesTheNotifiesItself() {
        AnimGraphInstance inst = instanceWithEvents(footsteps());
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);

        inst.runEventGraphs(0.5f);
        inst.update(0.5f);

        assertEquals(1, runner.runs, "the host ran the derive half, and update did not run it again");
        assertTrue(runner.events.isEmpty(),
                "the notify crossed on this update and was NOT fired from inside it");
        List<GraphEvent> drained = new ArrayList<>();
        inst.drainEvents(drained::add);
        assertEquals(1, drained.size(), "it is in the buffer, waiting");

        inst.dispatchDeferredEvents();

        assertEquals(1, runner.events.size(), "and the host's call is what fires it");
        assertEquals("footstep_l", runner.events.get(0).name());
        assertEquals("left", runner.events.get(0).args().getString("foot"),
                "with the author's args intact after the wait");
    }

    /** The pairing: a caller that never hoists the derive half keeps dispatch inline, as always. */
    @Test
    void aHostThatDoesNotHoistTheEventGraphStillGetsDispatchInline() {
        AnimGraphInstance inst = instanceWithEvents(footsteps());
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);

        inst.update(0.5f);

        assertEquals(1, runner.events.size(), "fired from inside the update, where it always was");
        inst.dispatchDeferredEvents();
        assertEquals(1, runner.events.size(), "and the host's call finds nothing left to do");
    }

    /**
     * Held-back events are cleared as they are dispatched, and again as they are recorded.
     *
     * <p>Two separate ways the same list could grow without bound: a host that dispatches twice, and
     * a host that defers frame after frame and never dispatches at all. The second is the one worth
     * a test — losing a frame's notifies is a bug an author can see, and a list that grows all
     * session is one nobody sees until the profile is taken.
     */
    @Test
    void heldEventsAreFiredOnceAndOnlyTheLastUpdatesSurvive() {
        AnimGraphInstance inst = instanceWithEvents(footsteps());
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);

        inst.runEventGraphs(0.5f);
        inst.update(0.5f);            // crosses 0.25 — footstep_l, held
        inst.runEventGraphs(0.5f);
        inst.update(0.5f);            // crosses 0.75 — footstep_r, held; the first is gone
        inst.dispatchDeferredEvents();

        assertEquals(1, runner.events.size(),
                "a frame nobody dispatched is dropped, not carried forward");
        assertEquals("footstep_r", runner.events.get(0).name());

        inst.dispatchDeferredEvents();
        assertEquals(1, runner.events.size(), "and dispatching again fires nothing a second time");
    }

    /**
     * A layer's held-back notify still fires in the layer's own blueprint.
     *
     * <p>⚠️ The reason the held events are a <b>separate list</b> rather than a count of how many of
     * {@code events} were this graph's own: a layer's events are <i>moved</i> into its parent as its
     * frame closes, so a moment later the layer's own buffer is empty and the parent's holds them.
     * A count into {@code events} would therefore make the parent fire the layer's footstep — the
     * exact double-dispatch in the wrong blueprint that
     * {@link #aLayersNotifyFiresInItsOwnBlueprintExactlyOnce} pins for the inline path, reappearing
     * on the deferred one where nothing else would catch it.
     */
    @Test
    void aLayersHeldNotifyStillFiresInItsOwnBlueprintExactlyOnce() {
        Skeleton skeleton = skeleton3();
        Clip base = linearX("base", "spine", 0, 10, 1f, true);
        Clip swing = withEvents("swing", "spine", 1f, true, new ClipEvent(0.25f, "hit"));

        AnimGraphInstance caller = AnimGraphBinding
                .bind(compileOk(callerGraph()), skeleton, resolver(base, swing)).newInstance();
        AnimGraphInstance overlay = AnimGraphBinding
                .bind(compileOk(overlayGraph()), skeleton, resolver(base, swing)).newInstance();
        assertEquals(1, caller.linkLayers(overlay), "the overlay implements the layer the base calls");

        RecordingRunner callerRunner = new RecordingRunner();
        RecordingRunner overlayRunner = new RecordingRunner();
        caller.setEventGraph(callerRunner);
        overlay.setEventGraph(overlayRunner);

        caller.runEventGraphs(0.5f);   // recurses into the overlay, as the host's half does
        caller.update(0.5f);

        assertTrue(overlayRunner.events.isEmpty(), "held, not fired from inside the walk");
        assertEquals(1, callerRunner.runs, "and both derive halves ran on the host's call");
        assertEquals(1, overlayRunner.runs);

        caller.dispatchDeferredEvents();

        assertEquals(1, overlayRunner.events.size(), "the overlay's own Event Graph handled it");
        assertEquals("hit", overlayRunner.events.get(0).name());
        assertTrue(callerRunner.events.isEmpty(),
                "and the base did NOT fire it, though it is holding the hoisted copy");
    }

    /** A one-key argument compound, so a fixture can say what it is carrying. */
    private static CompoundTag args(String key, String value) {
        CompoundTag tag = new CompoundTag();
        tag.putString(key, value);
        return tag;
    }

}
