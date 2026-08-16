package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.kilagraph.graph.exec.GraphExecutor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

/**
 * One entity's Event Graph: a KilaGraph executor over a shared graph, run once per update.
 *
 * <p><b>Executor per entity, graph per blueprint.</b> KilaGraph's executor is explicitly not
 * thread-safe and holds this run's value slots, its memo generation and its per-node cross-frame
 * state, so it belongs to one entity. Everything structural — the slot layout, the resolved input
 * sources, the dispatch tags — is cached against the graph model and therefore shared. This is the
 * shape KilaGraph's own benchmark uses, and it is why a second entity costs slots rather than
 * analysis.
 *
 * <p><b>The graph is frozen.</b> A running blueprint is a fixed graph: nobody edits the asset a
 * world entity is playing. Freezing skips the structural freshness check KilaGraph otherwise runs on
 * every top-level entry, which is over half the per-run cost. The editor's preview does <i>not</i>
 * take this path — it edits the graph it is running, so it pays for the check.
 */
public final class EventGraphExecution implements EventGraphRunner {

    private final EsEventGraph graph;
    private final NodeModel entry;
    private final EsEvalEnvironment environment = new EsEvalEnvironment();
    private final GraphExecutor executor;
    /** One complaint per instance: a graph that throws does it every update for every entity. */
    private boolean failed;

    private EventGraphExecution(EsEventGraph graph, NodeModel entry, boolean frozen) {
        this.graph = graph;
        this.entry = entry;
        this.executor = new GraphExecutor(graph, environment);
        this.executor.setGraphFrozen(frozen);
    }

    /**
     * A runner for one entity, or {@code null} when this blueprint has nothing to run.
     *
     * @param frozen whether the graph is guaranteed not to be edited while this runner lives.
     *               False for an editor preview, which recompiles the document it is running.
     */
    @Nullable
    public static EventGraphExecution create(@Nullable EsEventGraph graph, boolean frozen) {
        if (graph == null) {
            return null;
        }
        NodeModel entry = graph.entryNode();
        if (entry == null) {
            // A graph with no entry is not an error: an author can clear one out, and the fixed
            // entry is restored on load. It simply has nothing to run.
            return null;
        }
        return new EventGraphExecution(graph, entry, frozen);
    }

    @Override
    public void run(AnimGraphInstance instance, float deltaSeconds) {
        if (failed) {
            return;
        }
        environment.bind(instance, deltaSeconds);
        try {
            // Every input changed since last update, so last update's memo is all stale — this is
            // one generation bump, not a table walk.
            executor.clearCache();
            executor.executeFrom(entry);
            // Anything that remembers between updates advances every update, including on the
            // frames its branch was not taken — otherwise "the value last frame" silently means
            // "the value the last time this arm ran", which is a different and much less useful
            // thing. Already-pulled nodes are memoised, so this costs nothing for those.
            for (var port : graph.statefulOutputs()) {
                executor.evaluate(port, Object.class);
            }
        } catch (Exception e) {
            failed = true;
            EntityStudio.LOGGER.warn("Event Graph threw; it is disabled for this entity", e);
        }
    }

    /** The graph this runs, for tooling that wants to look at it. */
    public EsEventGraph graph() {
        return graph;
    }

    /**
     * Drops the prepared structure after the graph was edited under a frozen executor.
     *
     * <p>Only the editor needs this, and only because it is the one host that edits a graph while
     * something is running it. Freezing a graph and then editing it produces wrong answers rather
     * than an error, so this is not optional on that path.
     */
    public void graphEdited() {
        executor.invalidatePrepared();
        failed = false;
    }
}
