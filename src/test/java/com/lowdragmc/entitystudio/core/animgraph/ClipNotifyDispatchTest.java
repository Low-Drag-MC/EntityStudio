package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The far end of a clip notify on an {@link AnimGraphInstance}: an update collects what the
 * players crossed into the queue; {@link AnimGraphInstance#dispatchNotifies} delivers it —
 * a named notify to the {@link EventGraphRunner}, a typed one to its own code.
 *
 * <p>Worth its own file because the hole this closes was silence, not a wrong answer: the players and
 * state machine once wrote into an event buffer that, outside tests, nothing read. An author could place a
 * footstep, watch the playhead cross it, and get nothing — no exception, no log line, a passing suite.
 */
public class ClipNotifyDispatchTest {

    /** Records what it was handed, and how many times {@code run} was called. */
    private static final class RecordingRunner implements EventGraphRunner {
        final List<NotifyFire> fires = new ArrayList<>();
        int runs;

        @Override
        public void run(AnimGraphInstance instance, float deltaSeconds) {
            runs++;
        }

        @Override
        public void onNotify(AnimGraphInstance instance, NotifyFire fire) {
            fires.add(fire);
        }

        List<String> names() {
            return fires.stream().map(NotifyFire::name).toList();
        }
    }

    private static AnimGraphInstance instanceWith(Clip... clips) {
        Skeleton skeleton = skeleton3();
        CompiledAnimGraph graph = compileOk(clipBody("walk"));
        AnimGraphBinding binding = AnimGraphBinding.bind(graph, skeleton, resolver(clips));
        return binding.newInstance();
    }

    private static Clip footsteps() {
        return withNotifies(
                "walk",
                "spine",
                1f,
                true,
                TestNotifies.point(0.25f, "footstep_l"),
                TestNotifies.point(0.75f, "footstep_r"));
    }

    private static void frame(AnimGraphInstance inst, float dt) {
        inst.update(dt);
        inst.dispatchNotifies(dt);
    }

    @Test
    void anUpdateQueuesAndADispatchHandsToTheEventGraph() {
        AnimGraphInstance inst = instanceWith(footsteps());
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);

        inst.update(0.5f); // crosses 0.25 only
        assertEquals(1, inst.notifyQueue().size(), "queued by the update");
        assertTrue(runner.fires.isEmpty(), "and NOT delivered by it");

        inst.dispatchNotifies(0.5f);
        assertEquals(List.of("footstep_l"), runner.names(), "delivered by the dispatch");
        assertEquals(NotifyPhase.POINT, runner.fires.get(0).phase());
        assertEquals(0, inst.notifyQueue().size(), "which drained the queue");

        frame(inst, 0.5f); // crosses 0.75
        assertEquals(List.of("footstep_l", "footstep_r"), runner.names());
    }

    /** A graph with no notifies at all must not start paying for the dispatch that handles them. */
    @Test
    void aQuietFrameDispatchesNothing() {
        AnimGraphInstance inst = instanceWith(linearX("walk", "spine", 0, 10, 1f, true));
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);

        frame(inst, 0.5f);

        assertTrue(runner.fires.isEmpty());
        assertEquals(1, runner.runs, "the update half still ran");
    }

    /** What the previous update queued and nobody dispatched is dropped by the next update, not carried. */
    @Test
    void anUndispatchedUpdateIsForgottenByTheNext() {
        AnimGraphInstance inst = instanceWith(footsteps());
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);

        inst.update(0.5f); // footstep_l queued, never dispatched
        frame(inst, 0.5f); // footstep_r
        assertEquals(List.of("footstep_r"), runner.names());
    }

    /**
     * Unreal's weight gate ({@code FAnimNotifyQueue::AddAnimNotifiesToDest}): an animation contributing nothing to
     * the pose does not fire its notifies.
     *
     * <p>Driven by calling the player directly, because every parent in the graph already prunes a
     * branch below the same epsilon — which is exactly why the invariant belongs on the queue
     * rather than on the parents. This is the only way to ask the node the question.
     */
    @Test
    void aPlayerWithNoShareOfThePoseFiresNothing() {
        AnimGraphInstance inst = instanceWith(footsteps());
        AnimNode player = inst.binding().graph().mainRoot();

        player.update(inst, 0f, 0.5f);

        assertTrue(inst.notifyQueue().isEmpty(), "weight 0 crossed 0.25s and queued nothing");
    }

    /** The other half of the gate: with a real share, the same crossing does fire. */
    @Test
    void aPlayerCarryingThePoseFires() {
        AnimGraphInstance inst = instanceWith(footsteps());
        AnimNode player = inst.binding().graph().mainRoot();

        player.update(inst, 1f, 0.5f);

        assertEquals(1, inst.notifyQueue().size());
        assertEquals("footstep_l", inst.notifyQueue().refs().get(0).event().label());
        assertEquals(1f, inst.notifyQueue().refs().get(0).weight(), 1e-6f, "and the share travels with it");
        assertEquals("walk", inst.notifyQueue().refs().get(0).sourceName(), "and which asset it came from");
    }

    /**
     * A linked layer's notify belongs to the layer's own blueprint, and is fired once.
     *
     * <p>This is the one decision in the dispatch that could go wrong invisibly. Unreal settles it
     * the same way: {@code USkeletalMeshComponent::ConditionallyDispatchQueuedAnimEvents} calls
     * {@code DispatchQueuedAnimEvents} on each linked instance and then on the main one, each with
     * its own queue.
     */
    @Test
    void aLayersNotifyFiresInItsOwnBlueprintExactlyOnce() {
        Skeleton skeleton = skeleton3();
        Clip base = linearX("base", "spine", 0, 10, 1f, true);
        Clip swing = withNotifies("swing", "spine", 1f, true, TestNotifies.point(0.25f, "hit"));

        AnimGraphInstance caller = AnimGraphBinding.bind(compileOk(callerGraph()), skeleton, resolver(base, swing))
                .newInstance();
        AnimGraphInstance overlay = AnimGraphBinding.bind(compileOk(overlayGraph()), skeleton, resolver(base, swing))
                .newInstance();
        assertEquals(1, caller.linkLayers(overlay), "the overlay implements the layer the base calls");

        RecordingRunner callerRunner = new RecordingRunner();
        RecordingRunner overlayRunner = new RecordingRunner();
        caller.setEventGraph(callerRunner);
        overlay.setEventGraph(overlayRunner);

        frame(caller, 0.5f); // the caller's dispatch recurses into its layers

        assertEquals(List.of("hit"), overlayRunner.names(), "the overlay's own Event Graph handled it");
        assertTrue(callerRunner.fires.isEmpty(), "and the base did NOT fire it");
        assertTrue(overlay.notifyQueue().isEmpty(), "the layer's queue was drained by the caller's dispatch");
    }

    /**
     * A linked layer's notify is delivered where the main one's are: its client, its bones, its services. An effect
     * on a clip a weapon's layer plays asks whether this is a client and where its bone is; once only the main
     * instance knew, so the effect never spawned in a world, and in a preview, told so by its own flag, it did.
     * Unreal's linked instances share it by being the same mesh component's.
     */
    @Test
    void aLayersNotifyIsDeliveredWhereTheMainOnesAre() {
        Skeleton skeleton = skeleton3();
        Clip base = linearX("base", "spine", 0, 10, 1f, true);
        TestNotifies.Recording recorder = new TestNotifies.Recording("trail");
        Clip swing = withNotifies("swing", "spine", 1f, true, TestNotifies.point(0.25f, recorder));
        AnimGraphInstance caller = AnimGraphBinding.bind(compileOk(callerGraph()), skeleton, resolver(base, swing))
                .newInstance();
        AnimGraphInstance overlay = AnimGraphBinding.bind(compileOk(overlayGraph()), skeleton, resolver(base, swing))
                .newInstance();
        // one before the link and one after: the host learns them in either order
        caller.notifyEnvironment().setClientSide(true);
        assertEquals(1, caller.linkLayers(overlay));
        BoneLocator bones = (bone, dest) -> true;
        caller.notifyEnvironment().setBones(bones);
        caller.notifyEnvironment().putService(String.class, "preview");

        frame(caller, 0.5f);

        assertEquals(List.of("POINT:trail"), recorder.calls);
        NotifyContext ctx = recorder.contexts.get(0);
        assertTrue(ctx.env().clientSide(), "on the main instance's client");
        assertSame(bones, ctx.bones(), "with its bones");
        assertEquals("preview", ctx.env().service(String.class), "and its services");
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
     * A runner that only derives variables is still a complete runner — {@code onNotify} defaults to
     * doing nothing, and the interface stays functional so a lambda is still a runner.
     *
     * <p>And the delivery still happens: a notify nobody handles is not a notify nobody
     * dispatched, or an editor's timeline would stop lighting the moment an author's blueprint had
     * no {@code On Anim Notify} for it.
     */
    @Test
    void aRunnerThatIgnoresNotifiesIsStillValid() {
        AnimGraphInstance inst = instanceWith(footsteps());
        int[] runs = {0};
        List<String> seen = new ArrayList<>();
        inst.addNotifyListener(fire -> seen.add(fire.name()));
        inst.setEventGraph((instance, dt) -> runs[0]++);

        assertDoesNotThrow(() -> frame(inst, 0.5f));
        assertEquals(1, runs[0]);
        assertEquals(List.of("footstep_l"), seen, "the crossing was dispatched, just not handled");
    }

    // ---- states, through the instance --------------------------------------------------------

    @Test
    void aWindowOnAClipBeginsTicksAndEndsThroughTheInstance() {
        Clip clip = withNotifies("walk", "spine", 1f, true, TestNotifies.state(0.3f, 0.2f, "window"));
        AnimGraphInstance inst = instanceWith(clip);
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);

        frame(inst, 0.2f); // 0.2
        frame(inst, 0.2f); // 0.4: begin + tick
        frame(inst, 0.2f); // 0.6: tick (reached end)
        frame(inst, 0.2f); // 0.8: end
        List<String> phases = runner.fires.stream().map(f -> f.phase().name()).toList();
        assertEquals(List.of("BEGIN", "TICK", "TICK", "END"), phases);
        assertTrue(runner.fires.get(3).reachedEnd(), "it played through");
        assertEquals(0.2f, runner.fires.get(0).totalDuration(), 1e-6f);
        assertEquals(0.2f, runner.fires.get(1).frameDelta(), 1e-6f);
    }

    /** Resetting the instance — the transport's Stop — closes an open window as cut short. */
    @Test
    void resettingCutsAnOpenWindowShort() {
        Clip clip = withNotifies("walk", "spine", 1f, true, TestNotifies.state(0.3f, 0.5f, "window"));
        AnimGraphInstance inst = instanceWith(clip);
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);

        frame(inst, 0.4f);
        inst.resetToInitial();
        NotifyFire last = runner.fires.get(runner.fires.size() - 1);
        assertEquals(NotifyPhase.END, last.phase());
        assertFalse(last.reachedEnd());
        assertEquals(0, inst.notifyDispatcher().activeCount());
    }

    // ---- types of their own --------------------------------------------------------------------

    /** A typed notify runs its own code, and the Event Graph does not hear it. */
    @Test
    void aTypedNotifyRunsInsteadOfTheEventGraph() {
        TestNotifies.Recording recorder = new TestNotifies.Recording("hit");
        Clip clip = withNotifies("walk", "spine", 1f, true, TestNotifies.point(0.25f, recorder));
        AnimGraphInstance inst = instanceWith(clip);
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);
        Object host = new Object();
        inst.setHost(host);

        frame(inst, 0.5f);

        assertEquals(List.of("POINT:hit"), recorder.calls);
        assertTrue(runner.fires.isEmpty(), "exclusive: the graph did not get it");
        assertSame(host, recorder.lastHost, "and the notify was told what it is playing on");
        assertSame(inst, recorder.contexts.get(0).namedTarget(), "and where a named one would have gone");
    }

    /**
     * A type that throws is logged once and survived: it keeps being called — a window
     * whose begin threw still gets its end — and the notify after it is not silenced. The previous
     * design muted the kind for the instance's lifetime, which turned one bad footstep into a
     * damage window that never closed.
     */
    @Test
    void aThrowingTypeIsSurvivedAndStillHearsItsEnd() {
        TestNotifies.Bomb bomb = new TestNotifies.Bomb();
        TestNotifies.InstantBomb instant = new TestNotifies.InstantBomb();
        TestNotifies.Recording calm = new TestNotifies.Recording("calm");
        TestNotifies.RecordingState calmWindow = new TestNotifies.RecordingState("cw");
        Clip clip = withNotifies(
                "walk",
                "spine",
                1f,
                true,
                TestNotifies.state(0.1f, 0.3f, bomb),
                TestNotifies.point(0.2f, instant),
                TestNotifies.point(0.6f, instant),
                TestNotifies.state(0.75f, 0.15f, calmWindow),
                TestNotifies.point(0.8f, calm));
        AnimGraphInstance inst = instanceWith(clip);
        List<String> seen = new ArrayList<>();
        inst.addNotifyListener(fire -> seen.add(fire.name() + ":" + fire.phase()));

        assertDoesNotThrow(() -> {
            frame(inst, 0.15f); // 0.15: w begins (throws) and ticks (throws)
            frame(inst, 0.15f); // 0.30: the instant throws
            frame(inst, 0.2f); // 0.50: w still open, ticks (throws)
            frame(inst, 0.2f); // 0.70: w's window is behind the playhead (end throws), the instant again
            frame(inst, 0.2f); // 0.90: cw begins, "calm" fires
            frame(inst, 0.05f); // 0.95: cw's window is behind the playhead
        });

        assertEquals(
                List.of(
                        "BEGIN:es_test:bomb",
                        "TICK:es_test:bomb",
                        "TICK:es_test:bomb",
                        "TICK:es_test:bomb",
                        "END:es_test:bomb:true"),
                bomb.calls,
                "every phase was attempted, throw or no throw");
        assertEquals(2, instant.calls, "a throwing instant is still called the next time it is crossed");
        assertEquals(List.of("POINT:calm"), calm.calls, "a type that behaves is untouched");
        assertEquals(List.of("BEGIN:cw:0.15", "TICK:cw:0.2", "END:cw:true:ticks=1"), calmWindow.calls);
        assertTrue(seen.contains("es_test:bomb:END"), "and the listeners saw the end: " + seen);
    }

    /** The editor preview honours an event's Fire In Editor; the world ignores the flag. */
    @Test
    void aPreviewSkipsAnEventThatSaysNotInTheEditor() {
        TestNotifies.Recording shy = new TestNotifies.Recording("a");
        Clip clip = withNotifies(
                "walk", "spine", 1f, true, TestNotifies.point(0.25f, shy).withFireInEditor(false));
        AnimGraphInstance preview = instanceWith(clip);
        preview.setNotifyEnvironment(true, false);
        frame(preview, 0.5f);
        assertTrue(shy.calls.isEmpty(), "not in a preview");

        AnimGraphInstance world = instanceWith(clip);
        frame(world, 0.5f);
        assertEquals(List.of("POINT:a"), shy.calls, "in the world");
    }

    /** A listener sees every delivery, after whoever handled it. */
    @Test
    void aListenerObservesEveryDelivery() {
        AnimGraphInstance inst = instanceWith(footsteps());
        List<String> seen = new ArrayList<>();
        inst.addNotifyListener(fire -> seen.add(fire.name()));
        frame(inst, 1f);
        assertEquals(List.of("footstep_l", "footstep_r"), seen);
    }
}
