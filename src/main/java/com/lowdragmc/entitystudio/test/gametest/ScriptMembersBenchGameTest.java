package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.test.gametest.ScriptMembersGameTest.Fixture;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.NoopNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MultiplyNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>What a script member node costs</b> (doc 47 §8.2) — per call, against a node that does nothing, so what is
 * left is the member machinery: the target, the arguments, the call, the result; and per load, against the
 * hand-written nodes members replace, since every graph a spawning entity carries is loaded node by node.
 *
 * <p>Each custom event runs a chain of {@value #CHAIN} nodes of one kind, and every figure is per node after the
 * same chain of {@code Noop}s is taken off — the run's own cost is the same for all of them. Measured the way
 * KilaGraph's {@code KGBench} measures: warm first, the fastest of five timed passes, allocation in a pass of its
 * own through the per-thread counter — everything warmed together and timed in turns ({@link #inTurns}).
 *
 * <p>⚠️ Wall-clock time is logged, never asserted: it is noise on a busy machine. Allocation is asserted — a member
 * call allocates nothing beyond what a node that does nothing allocates. A load allocates by nature, so it is
 * logged only. Its own batch, so nothing runs beside it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ScriptMembersBenchGameTest {

    private static final int CHAIN = 40;
    private static final int WARMUP_RUNS = 4000;
    private static final int TIMED_RUNS = 2000;
    private static final int TIMED_PASSES = 5;
    private static final int ALLOC_RUNS = 500;

    private static final int LOAD_NODES = 100;
    private static final int LOAD_WARMUP = 40;
    private static final int LOAD_RUNS = 20;

    private ScriptMembersBenchGameTest() {}

    /** One chain's cost, or one graph's load: nanoseconds and bytes per run of the whole of it. */
    record Result(String label, double nsPerRun, double bytesPerRun) {}

    /** The chains, by their custom event: the Noop one first, which every other is measured against. */
    private static final String[] EVENTS = {
        "noop", "multiply", "bump", "nudge", "twice", "getCounter", "setCounter", "bodyEnabled", "timeSinceCreation"
    };

    @GameTest(template = "empty", batch = "script_members_bench")
    @PrefixGameTestTemplate(false)
    public static void reportsWhatAMemberCallCosts(GameTestHelper helper) {
        ScriptMembersGameTest.Run run = ScriptMembersGameTest.run(helper, script());
        // ⚠️ every chain really calls what it names before anything is measured: a call dropped for want of a target
        // allocates nothing either, and would pass the check below for the wrong reason
        for (String event : EVENTS) {
            assertTrue(helper, event + " runs", run.script().callCustomScriptEvent(event, (Map<String, Object>) null));
        }
        assertTrue(helper, "Twice answered", sinkAfter(run, "twice") instanceof Number n && n.floatValue() == 5f);
        assertTrue(
                helper,
                "Get Actor Enable Collision found the body",
                Boolean.TRUE.equals(sinkAfter(run, "bodyEnabled")));
        assertTrue(
                helper,
                "Get Time Since Creation found the tree's clock",
                sinkAfter(run, "timeSinceCreation") instanceof Number n && n.floatValue() > 0f);

        Result[] results = measureCalls(run.script());
        Result noop = results[0];
        assertTrue(
                helper,
                "this JVM counts what a thread allocates, which is what the check below reads",
                noop.bytesPerRun() >= 0);

        EntityStudio.LOGGER.info("[es bench] ===== script members, per node, a Noop's cost taken off =====");
        StringBuilder allocating = new StringBuilder();
        for (int i = 1; i < results.length; i++) {
            Result result = results[i];
            EntityStudio.LOGGER.info("[es bench] {}", row(result, noop));
            double bytesPerNode = (result.bytesPerRun() - noop.bytesPerRun()) / CHAIN;
            if (bytesPerNode > 0.5) {
                allocating.append(' ').append(result.label()).append(String.format("=%.1fB", bytesPerNode));
            }
        }
        assertTrue(helper, "no member call allocates beyond what a Noop does:" + allocating, allocating.isEmpty());
        assertTrue(helper, "and the chains really ran", run.own().calls > 0 && run.own().counter == 3);

        Result[] loads = measureLoads(helper);
        Result empty = loads[0];
        EntityStudio.LOGGER.info("[es bench] ===== loading a graph, per node, an empty graph's cost taken off =====");
        for (int i = 1; i < loads.length; i++) {
            Result load = loads[i];
            EntityStudio.LOGGER.info(
                    "[es bench] {}",
                    String.format(
                            "%-18s %7.2f us/node  %7.2f KB/node",
                            load.label(),
                            (load.nsPerRun() - empty.nsPerRun()) / LOAD_NODES / 1000.0,
                            (load.bytesPerRun() - empty.bytesPerRun()) / LOAD_NODES / 1024.0));
        }

        // last, since a wait left pending keeps the run's outputs for as long as it is (KilaGraph CONVENTIONS §10)
        java.util.List<com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel> waits =
                run.runner().graph().entriesOf(MemberNodes.CallLatent.class);
        java.util.List<Object> started = new java.util.ArrayList<>();
        Result[] latent = measureLatent(run.script(), waits, started);
        EntityStudio.LOGGER.info(
                "[es bench] ===== a latent call reached while it waits, one Noop's cost taken off =====");
        for (int i = 1; i < latent.length; i++) {
            EntityStudio.LOGGER.info(
                    "[es bench] {}",
                    String.format(
                            "%-18s %7.1f ns/call  %7.1f B/call",
                            latent[i].label(),
                            latent[i].nsPerRun() - latent[0].nsPerRun(),
                            latent[i].bytesPerRun() - latent[0].bytesPerRun()));
        }
        assertEq(helper, "two waits were started", 2, started.size());
        for (int i = 0; i < waits.size(); i++) {
            assertTrue(
                    helper,
                    "each is still the one its first call started, reached all the while it waited",
                    started.get(i) != null
                            && run.script().latentAction(waits.get(i).getUid()) == started.get(i));
        }
        assertTrue(
                helper,
                "a Delay reached while it waits — one fed from Tick — allocates nothing beyond a Noop: "
                        + (latent[1].bytesPerRun() - latent[0].bytesPerRun()) + " B",
                latent[1].bytesPerRun() - latent[0].bytesPerRun() <= 0.5);
        helper.succeed();
    }

    /**
     * A {@code Delay} and a {@code Retriggerable Delay} each reached while they wait — what one fed from {@code Tick}
     * costs every tick — against one {@code Noop}. The Delay lets its wait run on; the Retriggerable one sets its
     * timer again, which is a timer's worth of allocation, as it was as a node of its own.
     */
    private static Result[] measureLatent(
            ScriptComponent script,
            java.util.List<com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel> waits,
            java.util.List<Object> started) {
        String[] events = {"noopOnce", "delayPending", "retriggerPending"};
        Runnable[] bodies = new Runnable[events.length];
        for (int i = 0; i < events.length; i++) {
            String event = events[i];
            script.callCustomScriptEvent(event, (Map<String, Object>) null);
            bodies[i] = () -> script.callCustomScriptEvent(event, (Map<String, Object>) null);
        }
        for (var wait : waits) {
            started.add(script.latentAction(wait.getUid()));
        }
        return inTurns(events, bodies, WARMUP_RUNS, TIMED_RUNS, ALLOC_RUNS);
    }

    /** What the last Set Var of a pulled chain wrote, after running it. */
    private static Object sinkAfter(ScriptMembersGameTest.Run run, String event) {
        run.script().callCustomScriptEvent(event, (Map<String, Object>) null);
        return run.read("sink");
    }

    private static String row(Result result, Result noop) {
        return String.format(
                "%-18s %7.1f ns/node  %7.1f B/node   (chain: %.0f ns, %.0f B per run)",
                result.label(),
                (result.nsPerRun() - noop.nsPerRun()) / CHAIN,
                (result.bytesPerRun() - noop.bytesPerRun()) / CHAIN,
                result.nsPerRun(),
                result.bytesPerRun());
    }

    /** Every chain's cost, in {@link #EVENTS}' order. */
    private static Result[] measureCalls(ScriptComponent script) {
        Runnable[] bodies = new Runnable[EVENTS.length];
        for (int i = 0; i < EVENTS.length; i++) {
            String event = EVENTS[i];
            bodies[i] = () -> script.callCustomScriptEvent(event, (Map<String, Object>) null);
        }
        return inTurns(EVENTS, bodies, WARMUP_RUNS, TIMED_RUNS, ALLOC_RUNS);
    }

    /**
     * Loading a saved graph into a runner, the way a prefab's script component does when its entity spawns: an empty
     * graph first, which every other is measured against; then a hand-written node; then member nodes.
     */
    private static Result[] measureLoads(GameTestHelper helper) {
        String[] labels = {"empty", "multiply", "findObject", "twice", "bump", "setDrawSize", "setCounter"};
        CompoundTag[] graphs = {
            graph(0, model -> null),
            graph(LOAD_NODES, model -> {
                NodeModel node = GraphAuthoring.addNode(model, MultiplyNode.class, new Vector2f());
                GraphAuthoring.setInputConstant(node, PortIds.in(1), 2.5f);
                return node;
            }),
            graph(LOAD_NODES, model -> {
                NodeModel node = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f());
                GraphAuthoring.setInputConstant(node, "path", "arm");
                return node;
            }),
            graph(LOAD_NODES, model -> {
                NodeModel node = GraphAuthoring.addFunction(model, Fixture.class, "twice", new Vector2f());
                GraphAuthoring.setInputConstant(node, "x", 2.5f);
                return node;
            }),
            graph(LOAD_NODES, model -> GraphAuthoring.addFunction(model, Fixture.class, "bump", new Vector2f())),
            graph(
                    LOAD_NODES,
                    model -> GraphAuthoring.addFunction(model, WorldUIComponent.class, "setDrawSize", new Vector2f())),
            graph(LOAD_NODES, model -> GraphAuthoring.addSetter(model, Fixture.class, "counter", new Vector2f()))
        };
        Runnable[] bodies = new Runnable[graphs.length];
        for (int i = 0; i < graphs.length; i++) {
            CompoundTag saved = graphs[i];
            assertTrue(helper, labels[i] + "'s graph loads", EsScriptRunner.of(saved) != null);
            bodies[i] = () -> EsScriptRunner.of(saved);
        }
        return inTurns(labels, bodies, LOAD_WARMUP, LOAD_RUNS, LOAD_RUNS);
    }

    /**
     * Each body's cost, in order. ⚠️ Warmed all together and timed in turns — each pass times every body once — so
     * none is timed while the path they share is still being compiled: timed alone and first, the Noop chain came
     * out slower than a chain of member calls on top of it.
     */
    static Result[] inTurns(String[] labels, Runnable[] bodies, int warmup, int runs, int allocRuns) {
        for (int run = 0; run < warmup; run++) {
            for (Runnable body : bodies) {
                body.run();
            }
        }
        long[] best = new long[bodies.length];
        Arrays.fill(best, Long.MAX_VALUE);
        for (int pass = 0; pass < TIMED_PASSES; pass++) {
            for (int i = 0; i < bodies.length; i++) {
                long started = System.nanoTime();
                for (int run = 0; run < runs; run++) {
                    bodies[i].run();
                }
                best[i] = Math.min(best[i], System.nanoTime() - started);
            }
        }
        Result[] results = new Result[bodies.length];
        for (int i = 0; i < bodies.length; i++) {
            results[i] = new Result(labels[i], (double) best[i] / runs, allocatedPerRun(bodies[i], allocRuns));
        }
        return results;
    }

    /** Bytes this thread allocates per run, or -1 where the JVM keeps no per-thread count. */
    private static double allocatedPerRun(Runnable body, int runs) {
        if (!(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean counter)
                || !counter.isThreadAllocatedMemorySupported()) {
            return -1;
        }
        counter.setThreadAllocatedMemoryEnabled(true);
        long thread = Thread.currentThread().threadId();
        // the first read allocates itself
        counter.getThreadAllocatedBytes(thread);
        body.run();
        long before = counter.getThreadAllocatedBytes(thread);
        for (int i = 0; i < runs; i++) {
            body.run();
        }
        return (double) (counter.getThreadAllocatedBytes(thread) - before) / runs;
    }

    /** A saved graph of {@code count} nodes {@code make} places, unwired — what loading it costs is the nodes'. */
    private static CompoundTag graph(int count, Function<CustomGraphModelImpl, NodeModel> make) {
        EsScriptGraph graph = new EsScriptGraph();
        for (int i = 0; i < count; i++) {
            make.apply(graph.graphModel);
        }
        return graph.graphModel.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the script: one custom event per chain ----

    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        float[] y = {0f};
        chain(model, "noop", y, m -> GraphAuthoring.addNode(m, NoopNode.class, new Vector2f()));
        pulled(
                model,
                "multiply",
                y,
                m -> {
                    NodeModel multiply = GraphAuthoring.addNode(m, MultiplyNode.class, new Vector2f());
                    GraphAuthoring.setInputConstant(multiply, PortIds.in(1), 2.5f);
                    GraphAuthoring.setInputConstant(multiply, PortIds.in(2), 2f);
                    return multiply;
                },
                "out");
        chain(model, "bump", y, m -> GraphAuthoring.addFunction(m, Fixture.class, "bump", new Vector2f()));
        chain(model, "nudge", y, m -> {
            NodeModel nudge = GraphAuthoring.addFunction(m, Fixture.class, "nudge", new Vector2f());
            GraphAuthoring.setInputConstant(nudge, "amount", 1.5f);
            return nudge;
        });
        pulled(
                model,
                "twice",
                y,
                m -> {
                    NodeModel twice = GraphAuthoring.addFunction(m, Fixture.class, "twice", new Vector2f());
                    GraphAuthoring.setInputConstant(twice, "x", 2.5f);
                    return twice;
                },
                MemberNodes.RESULT);
        pulled(
                model,
                "getCounter",
                y,
                m -> GraphAuthoring.addGetter(m, Fixture.class, "counter", new Vector2f()),
                MemberNodes.VALUE);
        chain(model, "setCounter", y, m -> {
            NodeModel set = GraphAuthoring.addSetter(m, Fixture.class, "counter", new Vector2f());
            GraphAuthoring.setInputConstant(set, MemberNodes.VALUE, 3);
            return set;
        });
        pulled(
                model,
                "bodyEnabled",
                y,
                m -> GraphAuthoring.addFunction(m, Body.class, "getActorEnableCollision", new Vector2f()),
                MemberNodes.RESULT);
        pulled(
                model,
                "timeSinceCreation",
                y,
                m -> GraphAuthoring.addFunction(m, ESTimers.class, "getTimeSinceCreation", new Vector2f()),
                MemberNodes.RESULT);
        once(model, "noopOnce", y, GraphAuthoring.addNode(model, NoopNode.class, new Vector2f()), "in");
        NodeModel delay = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f());
        GraphAuthoring.setInputConstant(delay, "duration", 1000f);
        once(model, "delayPending", y, delay, MemberNodes.TRIGGER);
        NodeModel retrigger =
                GraphAuthoring.addFunction(model, FlowControlLibrary.class, "retriggerableDelay", new Vector2f());
        GraphAuthoring.setInputConstant(retrigger, "duration", 1000f);
        once(model, "retriggerPending", y, retrigger, MemberNodes.TRIGGER);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A custom event running the one node. */
    private static void once(CustomGraphModelImpl model, String event, float[] y, NodeModel node, String in) {
        GraphAuthoring.wire(model, event(model, event, y), "next", node, in);
    }

    /** A custom event running {@value #CHAIN} exec nodes made by {@code make}, one after another. */
    private static void chain(
            CustomGraphModelImpl model, String event, float[] y, Function<CustomGraphModelImpl, NodeModel> make) {
        NodeModel last = event(model, event, y);
        String out = "next";
        for (int i = 0; i < CHAIN; i++) {
            NodeModel node = make.apply(model);
            boolean noop = node.getInputsById().containsKey("in");
            GraphAuthoring.wire(model, last, out, node, noop ? "in" : "trigger");
            last = node;
            out = noop ? "out" : "next";
        }
    }

    /** A custom event running {@value #CHAIN} Set Vars, each pulling {@code port} of its own pure node. */
    private static void pulled(
            CustomGraphModelImpl model,
            String event,
            float[] y,
            Function<CustomGraphModelImpl, NodeModel> make,
            String port) {
        NodeModel last = event(model, event, y);
        for (int i = 0; i < CHAIN; i++) {
            NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f());
            GraphAuthoring.setOption(set, "varName", "sink");
            GraphAuthoring.wire(model, make.apply(model), port, set, "value");
            GraphAuthoring.wire(model, last, "next", set, "trigger");
            last = set;
        }
    }

    private static NodeModel event(CustomGraphModelImpl model, String name, float[] y) {
        NodeModel event = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, y[0]));
        GraphAuthoring.setOption(event, "name", name);
        y[0] += 400f;
        return event;
    }
}
