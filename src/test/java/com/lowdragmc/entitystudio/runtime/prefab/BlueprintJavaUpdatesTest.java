package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Java updates run in the order a blueprint picks them, then its Event Graph, and hear its whole life. */
class BlueprintJavaUpdatesTest {

    private record Recording(String name, List<String> log) implements EventGraphRunner {
        @Override
        public void run(AnimGraphInstance instance, float deltaSeconds) {
            log.add(name + ".run");
        }

        @Override
        public void initialize(AnimGraphInstance instance) {
            log.add(name + ".initialize");
        }

        @Override
        public void retire(AnimGraphInstance instance) {
            log.add(name + ".retire");
        }

        @Override
        public boolean readyForWorker() {
            return true;
        }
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
}
