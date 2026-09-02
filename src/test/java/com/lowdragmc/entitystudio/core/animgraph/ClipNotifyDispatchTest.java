package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyHandler;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlerType;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlers;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The far end of a clip notify on an {@link AnimGraphInstance}: an update <b>collects</b> what the
 * players crossed into the queue; {@link AnimGraphInstance#dispatchNotifies} <b>delivers</b> it —
 * to the {@link EventGraphRunner} for a named notify, to the handler for one that has its own.
 *
 * <p>Worth its own file because the hole this closes was <b>silence</b>, not a wrong answer: two
 * players and a state machine wrote into an event buffer and, outside these tests, nothing read
 * it. An author could place a footstep, watch the playhead cross it, and get nothing — with no
 * exception, no log line, and a passing test suite.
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
        return withNotifies("walk", "spine", 1f, true,
                NotifyEvent.point(0.25f, "footstep_l").withArgs(args("foot", "left")),
                NotifyEvent.point(0.75f, "footstep_r").withArgs(args("foot", "right")));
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

        inst.update(0.5f);   // crosses 0.25 only
        assertEquals(1, inst.notifyQueue().size(), "queued by the update");
        assertTrue(runner.fires.isEmpty(), "and NOT delivered by it");

        inst.dispatchNotifies(0.5f);
        assertEquals(List.of("footstep_l"), runner.names(), "delivered by the dispatch");
        assertEquals(NotifyPhase.POINT, runner.fires.get(0).phase());
        assertEquals("left", runner.fires.get(0).event().args().getString("foot"),
                "the author's args travel with it, as a compound rather than a string");
        assertEquals(0, inst.notifyQueue().size(), "which drained the queue");

        frame(inst, 0.5f);   // crosses 0.75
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

        inst.update(0.5f);   // footstep_l queued, never dispatched
        frame(inst, 0.5f);   // footstep_r
        assertEquals(List.of("footstep_r"), runner.names());
    }

    /**
     * Unreal's weight gate ({@code AnimNotifyQueue.cpp:64}): an animation contributing nothing to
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
        assertEquals("footstep_l", inst.notifyQueue().refs().get(0).event().name());
        assertEquals(1f, inst.notifyQueue().refs().get(0).weight(), 1e-6f, "and the share travels with it");
    }

    /**
     * A linked layer's notify belongs to the layer's <b>own</b> blueprint, and is fired once.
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
        Clip swing = withNotifies("swing", "spine", 1f, true, NotifyEvent.point(0.25f, "hit"));

        AnimGraphInstance caller = AnimGraphBinding
                .bind(compileOk(callerGraph()), skeleton, resolver(base, swing)).newInstance();
        AnimGraphInstance overlay = AnimGraphBinding
                .bind(compileOk(overlayGraph()), skeleton, resolver(base, swing)).newInstance();
        assertEquals(1, caller.linkLayers(overlay), "the overlay implements the layer the base calls");

        RecordingRunner callerRunner = new RecordingRunner();
        RecordingRunner overlayRunner = new RecordingRunner();
        caller.setEventGraph(callerRunner);
        overlay.setEventGraph(overlayRunner);

        frame(caller, 0.5f);   // the caller's dispatch recurses into its layers

        assertEquals(List.of("hit"), overlayRunner.names(), "the overlay's own Event Graph handled it");
        assertTrue(callerRunner.fires.isEmpty(), "and the base did NOT fire it");
        assertTrue(overlay.notifyQueue().isEmpty(), "the layer's queue was drained by the caller's dispatch");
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
     */
    @Test
    void aRunnerThatIgnoresNotifiesIsStillValid() {
        AnimGraphInstance inst = instanceWith(footsteps());
        int[] runs = {0};
        inst.setEventGraph((instance, dt) -> runs[0]++);

        assertDoesNotThrow(() -> frame(inst, 0.5f));
        assertEquals(1, runs[0]);
    }

    // ---- states, through the instance --------------------------------------------------------

    @Test
    void aWindowOnAClipBeginsTicksAndEndsThroughTheInstance() {
        Clip clip = withNotifies("walk", "spine", 1f, true, NotifyEvent.state(0.3f, 0.2f, "window"));
        AnimGraphInstance inst = instanceWith(clip);
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);

        frame(inst, 0.2f);   // 0.2
        frame(inst, 0.2f);   // 0.4: begin + tick
        frame(inst, 0.2f);   // 0.6: tick (reached end)
        frame(inst, 0.2f);   // 0.8: end
        List<String> phases = runner.fires.stream().map(f -> f.phase().name()).toList();
        assertEquals(List.of("BEGIN", "TICK", "TICK", "END"), phases);
        assertTrue(runner.fires.get(3).reachedEnd(), "it played through");
        assertEquals(0.2f, runner.fires.get(0).totalDuration(), 1e-6f);
        assertEquals(0.2f, runner.fires.get(1).frameDelta(), 1e-6f);
    }

    /** Resetting the instance — the transport's Stop — closes an open window as cut short. */
    @Test
    void resettingCutsAnOpenWindowShort() {
        Clip clip = withNotifies("walk", "spine", 1f, true, NotifyEvent.state(0.3f, 0.5f, "window"));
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

    // ---- handlers of their own -----------------------------------------------------------------

    /** A third-party kind, registered the way one would be. Static because a kind is a static fact. */
    static final class Recorder implements NotifyHandler {
        static final NotifyHandlerType<Recorder> TYPE = NotifyHandlers.register("es_test:junit_recorder", Recorder::new);
        final List<String> calls = new ArrayList<>();
        Object lastHost;

        @Override
        public NotifyHandlerType<?> type() {
            return TYPE;
        }

        @Override
        public void notify(NotifyContext ctx) {
            calls.add("POINT:" + ctx.name());
            lastHost = ctx.host();
        }

        @Override
        public void begin(NotifyContext ctx) {
            calls.add("BEGIN:" + ctx.name());
        }

        @Override
        public void end(NotifyContext ctx) {
            calls.add("END:" + ctx.name() + ":" + ctx.reachedEnd());
        }

        @Override
        public CompoundTag save() {
            return new CompoundTag();
        }

        @Override
        public void load(CompoundTag tag) {
        }
    }

    /** A handler on the event runs, and the Event Graph does <b>not</b> hear the same notify. */
    @Test
    void aHandlerRunsInsteadOfTheEventGraph() {
        Recorder recorder = new Recorder();
        Clip clip = withNotifies("walk", "spine", 1f, true, NotifyEvent.point(0.25f, "hit").withHandler(recorder));
        AnimGraphInstance inst = instanceWith(clip);
        RecordingRunner runner = new RecordingRunner();
        inst.setEventGraph(runner);
        Object host = new Object();
        inst.setHost(host);

        frame(inst, 0.5f);

        assertEquals(List.of("POINT:hit"), recorder.calls);
        assertTrue(runner.fires.isEmpty(), "exclusive: the graph did not get it");
        assertSame(host, recorder.lastHost, "and the handler was told what it is playing on");
    }

    /** A handler that throws is disabled for the instance and does not take the frame down. */
    @Test
    void aThrowingHandlerIsDisabledNotFatal() {
        NotifyHandler bomb = new NotifyHandler() {
            int calls;

            @Override
            public NotifyHandlerType<?> type() {
                return NotifyHandlers.register("es_test:bomb", () -> this);
            }

            @Override
            public void notify(NotifyContext ctx) {
                calls++;
                throw new IllegalStateException("boom " + calls);
            }

            @Override
            public CompoundTag save() {
                return new CompoundTag();
            }

            @Override
            public void load(CompoundTag tag) {
            }
        };
        Clip clip = withNotifies("walk", "spine", 1f, true, NotifyEvent.point(0.25f, "a").withHandler(bomb),
                NotifyEvent.point(0.75f, "b").withHandler(bomb));
        AnimGraphInstance inst = instanceWith(clip);
        List<String> seen = new ArrayList<>();
        inst.addNotifyListener(fire -> seen.add(fire.name()));

        assertDoesNotThrow(() -> frame(inst, 1f));
        assertEquals(List.of("a", "b"), seen, "both deliveries still reached the listener");
    }

    /** The editor preview honours a handler's "not in the editor"; a named notify ignores the flag. */
    @Test
    void aPreviewSkipsAHandlerThatSaysNotInTheEditor() {
        NotifyHandler shy = new NotifyHandler() {
            int calls;

            @Override
            public NotifyHandlerType<?> type() {
                return NotifyHandlers.register("es_test:shy", () -> this);
            }

            @Override
            public boolean shouldFireInEditor() {
                return false;
            }

            @Override
            public void notify(NotifyContext ctx) {
                calls++;
            }

            @Override
            public CompoundTag save() {
                return new CompoundTag();
            }

            @Override
            public void load(CompoundTag tag) {
            }

            @Override
            public String toString() {
                return "calls=" + calls;
            }
        };
        Clip clip = withNotifies("walk", "spine", 1f, true, NotifyEvent.point(0.25f, "a").withHandler(shy));
        AnimGraphInstance preview = instanceWith(clip);
        preview.setNotifyEnvironment(true, false);
        frame(preview, 0.5f);
        assertEquals("calls=0", shy.toString(), "not in a preview");

        AnimGraphInstance world = instanceWith(clip);
        frame(world, 0.5f);
        assertEquals("calls=1", shy.toString(), "in the world");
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

    /** A one-key argument compound, so a fixture can say what it is carrying. */
    private static CompoundTag args(String key, String value) {
        CompoundTag tag = new CompoundTag();
        tag.putString(key, value);
        return tag;
    }
}
