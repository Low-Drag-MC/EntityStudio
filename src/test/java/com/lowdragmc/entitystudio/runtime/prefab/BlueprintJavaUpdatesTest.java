package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.TestGraphs;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRVariable;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/** Java updates run in the order a blueprint picks them, then its Event Graph, and hear its whole life. */
class BlueprintJavaUpdatesTest {

    private static class Recording implements EventGraphRunner {
        final String name;
        final List<String> log;

        Recording(String name, List<String> log) {
            this.name = name;
            this.log = log;
        }

        void called(String callback) {
            log.add(name + "." + callback);
        }

        @Override
        public void run(AnimGraphInstance instance, float deltaSeconds) {
            called("run");
        }

        @Override
        public boolean readyForWorker() {
            return true;
        }

        @Override
        public void onNotify(AnimGraphInstance instance, NotifyFire fire) {
            called("onNotify");
        }

        @Override
        public void initialize(AnimGraphInstance instance) {
            called("initialize");
        }

        @Override
        public void beginPlay(AnimGraphInstance instance) {
            called("beginPlay");
        }

        @Override
        public void tick(AnimGraphInstance instance) {
            called("tick");
        }

        @Override
        public void postEvaluate(AnimGraphInstance instance) {
            called("postEvaluate");
        }

        @Override
        public void linkedLayersInitialized(AnimGraphInstance instance) {
            called("linkedLayersInitialized");
        }

        @Override
        public void retire(AnimGraphInstance instance) {
            called("retire");
        }

        @Override
        public void reopen(AnimGraphInstance instance) {
            called("reopen");
        }
    }

    /** Records like {@link Recording}, and throws from the one callback named, every time it is called. */
    private static final class Throwing extends Recording {
        private final String failing;
        private final Runnable thrower;

        Throwing(String name, List<String> log, String failing, Runnable thrower) {
            super(name, log);
            this.failing = failing;
            this.thrower = thrower;
        }

        @Override
        void called(String callback) {
            super.called(callback);
            if (callback.equals(failing)) {
                thrower.run();
            }
        }
    }

    private record Ready(boolean ready) implements EventGraphRunner {
        @Override
        public void run(AnimGraphInstance instance, float deltaSeconds) {}

        @Override
        public boolean readyForWorker() {
            return ready;
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    @Test
    void updatesRunInOrderAndTheGraphLast() {
        List<String> log = new ArrayList<>();
        EventGraphRunner chained = BlueprintJavaUpdates.chain(
                List.of(new Recording("a", log), new Recording("b", log)), new Recording("graph", log));
        chained.run(null, 0.05f);
        chained.initialize(null);
        chained.retire(null);
        assertEquals(
                List.of(
                        "a.run",
                        "b.run",
                        "graph.run",
                        "a.initialize",
                        "b.initialize",
                        "graph.initialize",
                        "a.retire",
                        "b.retire",
                        "graph.retire"),
                log);
    }

    @Test
    void everyCallbackReachesTheUpdatesThenTheGraph() {
        List<String> log = new ArrayList<>();
        EventGraphRunner chained = BlueprintJavaUpdates.chain(
                List.of(new Recording("a", log), new Recording("b", log)), new Recording("graph", log));
        chained.run(null, 0.05f);
        chained.onNotify(null, null);
        chained.initialize(null);
        chained.beginPlay(null);
        chained.tick(null);
        chained.postEvaluate(null);
        chained.linkedLayersInitialized(null);
        chained.retire(null);
        chained.reopen(null);
        assertEquals(
                List.of(
                        "a.run",
                        "b.run",
                        "graph.run",
                        "a.onNotify",
                        "b.onNotify",
                        "graph.onNotify",
                        "a.initialize",
                        "b.initialize",
                        "graph.initialize",
                        "a.beginPlay",
                        "b.beginPlay",
                        "graph.beginPlay",
                        "a.tick",
                        "b.tick",
                        "graph.tick",
                        "a.postEvaluate",
                        "b.postEvaluate",
                        "graph.postEvaluate",
                        "a.linkedLayersInitialized",
                        "b.linkedLayersInitialized",
                        "graph.linkedLayersInitialized",
                        "a.retire",
                        "b.retire",
                        "graph.retire",
                        "a.reopen",
                        "b.reopen",
                        "graph.reopen"),
                log);
    }

    @Test
    void nothingToChainIsNothingAndOneIsItself() {
        assertNull(BlueprintJavaUpdates.chain(List.of(), null));
        Recording graph = new Recording("graph", new ArrayList<>());
        assertSame(graph, BlueprintJavaUpdates.chain(List.of(), graph));
        Recording update = new Recording("a", new ArrayList<>());
        assertSame(update, BlueprintJavaUpdates.chain(List.of(update), null));
    }

    @Test
    void anUpdateKeepsTheBlueprintOffTheWorkersUnlessEveryPartSaysItMay() {
        List<String> log = new ArrayList<>();
        EventGraphRunner mainThreadOnly = (instance, dt) -> {};
        assertFalse(BlueprintJavaUpdates.chain(List.of(mainThreadOnly), new Recording("graph", log))
                .readyForWorker());
    }

    @Test
    void aChainMayGoToAWorkerOnlyWhenEveryPartMay() {
        Ready yes = new Ready(true);
        Ready no = new Ready(false);
        assertTrue(BlueprintJavaUpdates.chain(List.of(yes), yes).readyForWorker());
        assertFalse(BlueprintJavaUpdates.chain(List.of(yes), no).readyForWorker());
        assertFalse(BlueprintJavaUpdates.chain(List.of(no), yes).readyForWorker());
        assertFalse(BlueprintJavaUpdates.chain(List.of(no), no).readyForWorker());
        assertTrue(BlueprintJavaUpdates.chain(List.of(yes, yes), yes).readyForWorker());
        assertFalse(BlueprintJavaUpdates.chain(List.of(yes, no), yes).readyForWorker());
    }

    @Test
    void anUpdateThatThrowsIsSwitchedOffAndTheRestRunOn() {
        List<String> log = new ArrayList<>();
        ResourceLocation id = id("throws_in_run");
        EventGraphRunner update = BlueprintJavaUpdates.instantiate(new BlueprintJavaUpdates.Update(
                id,
                () -> new Throwing("bad", log, "run", () -> {
                    throw new IllegalStateException("thrown by the test");
                }),
                List.of()));
        assertNotNull(update);
        EventGraphRunner chained =
                BlueprintJavaUpdates.chain(List.of(update, new Recording("next", log)), new Recording("graph", log));
        chained.run(null, 0.05f);
        chained.run(null, 0.05f);
        chained.initialize(null);
        assertEquals(
                List.of(
                        "bad.run",
                        "next.run",
                        "graph.run",
                        "next.run",
                        "graph.run",
                        "next.initialize",
                        "graph.initialize"),
                log);
        assertTrue(WarnOnce.said("abp-java-update-failed-" + id));
    }

    /** An update built against another version of what it calls fails with a linkage error, not an exception. */
    @Test
    void anUpdateWhoseNotifyThrowsIsSwitchedOffToo() {
        List<String> log = new ArrayList<>();
        ResourceLocation id = id("throws_in_notify");
        EventGraphRunner update = BlueprintJavaUpdates.instantiate(new BlueprintJavaUpdates.Update(
                id,
                () -> new Throwing("bad", log, "onNotify", () -> {
                    throw new NoSuchMethodError("thrown by the test");
                }),
                List.of()));
        assertNotNull(update);
        EventGraphRunner chained = BlueprintJavaUpdates.chain(List.of(update), new Recording("graph", log));
        chained.run(null, 0.05f);
        chained.onNotify(null, null);
        chained.run(null, 0.05f);
        chained.tick(null);
        assertEquals(List.of("bad.run", "graph.run", "bad.onNotify", "graph.onNotify", "graph.run", "graph.tick"), log);
        assertTrue(WarnOnce.said("abp-java-update-failed-" + id));
    }

    @Test
    void anUpdateThatCannotBeMadeIsNone() {
        ResourceLocation throwing = id("factory_throws");
        assertNull(BlueprintJavaUpdates.instantiate(new BlueprintJavaUpdates.Update(
                throwing,
                () -> {
                    throw new IllegalStateException("thrown by the test");
                },
                List.of())));
        assertTrue(WarnOnce.said("abp-java-update-create-" + throwing));
        assertNull(BlueprintJavaUpdates.instantiate(
                new BlueprintJavaUpdates.Update(id("factory_gives_nothing"), () -> null, List.of())));
    }

    /** Declared in this order: Speed is slot 0, Velocity slots 1 to 3, Target none, Grounded slot 4. */
    private static AnimGraphInstance declaring() {
        VarType target = VarType.reference("estest:target", "Target", Runnable.class, 0xFF123456);
        IRGraph ir = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                List.of(new IRNode(UUID.randomUUID(), NodeTypeIds.OUTPUT_POSE, Map.of())),
                List.of(),
                List.of(
                        new IRVariable("Speed", VarType.FLOAT, 0f),
                        new IRVariable("Velocity", VarType.VECTOR, 0f),
                        IRVariable.reference("Target", target),
                        new IRVariable("Grounded", VarType.BOOL, 0f)),
                Map.of());
        return AnimGraphBinding.bind(TestGraphs.compileOk(ir), TestGraphs.skeleton3(), TestGraphs.resolver())
                .newInstance();
    }

    @Test
    void anUpdateWritesWhereTheBlueprintKeepsTheVariable() {
        AnimGraphInstance instance = declaring();
        assertEquals(0, BlueprintJavaUpdates.slot(instance, "Speed", VarType.FLOAT));
        assertEquals(1, BlueprintJavaUpdates.slot(instance, "Velocity", VarType.VECTOR));
        assertEquals(4, BlueprintJavaUpdates.slot(instance, "Grounded", VarType.BOOL));
        // one slot each, as the graph converts between them
        assertEquals(4, BlueprintJavaUpdates.slot(instance, "Grounded", VarType.FLOAT));
        assertEquals(0, BlueprintJavaUpdates.slot(instance, "Speed", VarType.INT));
    }

    @Test
    void anUpdateWritesNothingTheBlueprintCannotHold() {
        AnimGraphInstance instance = declaring();
        VarType other = VarType.reference("estest:other", "Other", Runnable.class, 0xFF654321);
        assertEquals(-1, BlueprintJavaUpdates.slot(instance, "Missing", VarType.FLOAT));
        assertEquals(-1, BlueprintJavaUpdates.slot(instance, "Velocity", VarType.FLOAT), "a vector is not a float");
        assertEquals(-1, BlueprintJavaUpdates.slot(instance, "Speed", VarType.VECTOR), "it would run into Velocity");
        assertEquals(
                -1, BlueprintJavaUpdates.slot(instance, "Target", VarType.FLOAT), "the blueprint's is a reference");
        assertEquals(-1, BlueprintJavaUpdates.slot(instance, "Speed", other), "the update's is a reference");
    }
}
