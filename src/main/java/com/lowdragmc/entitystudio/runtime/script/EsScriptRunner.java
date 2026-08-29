package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.kilagraph.graph.exec.GraphExecutor;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;

import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * One component's script: a KilaGraph executor over a deserialised graph, run once per pull.
 *
 * <p><b>Executor per host, not shared.</b> KilaGraph's executor is explicitly not thread-safe and
 * holds the run's value slots, its memo generation and its per-node cross-run state. A script is
 * cheap here in a way the Event Graph is not, though — <b>there is one of these per driving
 * client</b>, not one per entity in a crowd — so none of the sharing, sealing and worker machinery
 * {@code EventGraphExecution} needs applies. If a second host ever runs scripts on a thousand
 * entities, that is the moment to reach for the shared-graph cache, and not before.
 *
 * <p>Deserialised privately rather than through a shared cache for the same reason: one holder, and
 * an editor that may be saving over the asset while it runs.
 */
public final class EsScriptRunner {

    private final EsScriptGraph graph;
    private final EsScriptEnv environment = new EsScriptEnv();
    private final GraphExecutor executor;

    /** One complaint per runner: a graph that throws does it on every pull, twenty times a second. */
    private boolean failed;

    private EsScriptRunner(EsScriptGraph graph) {
        this.graph = graph;
        this.executor = new GraphExecutor(graph, environment);
    }

    /**
     * Builds a runner from a saved graph, or null when there is nothing runnable in it.
     *
     * <p>Null is not an error and is the common case: a component with no script assigned, or an
     * asset this side cannot resolve. Both mean the component contributes nothing, which is what it
     * did before anybody assigned a script.
     *
     * <p>⚠️ A graph with <b>no entry nodes</b> is still a valid runner. It simply never runs — which
     * is exactly what an author who has not added an input action event yet has built, and refusing
     * to load it would make "I added a node and it started working" impossible to reach by adding a
     * node.
     */
    @Nullable
    public static EsScriptRunner of(@Nullable CompoundTag graphTag) {
        if (graphTag == null || graphTag.isEmpty()) {
            return null;
        }
        try {
            // Straight to the graph model rather than through GraphResource: the resource API's
            // signatures name editor GUI types, and a prefab carrying a script has to load on a
            // dedicated server too — where it will simply never be run.
            EsScriptGraph graph = new EsScriptGraph();
            graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), graphTag);
            return new EsScriptRunner(graph);
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("[es] a prefab script failed to load; the component that "
                    + "carries it will contribute nothing", e);
            return null;
        }
    }

    /**
     * <b>Runs the graph from each of {@code entries}, in order, as one run.</b>
     *
     * <p>One bind and one memo generation for the whole batch, because it is one tick: two entries
     * that both read the same pure sub-expression must see one answer, and clearing between them
     * would make what a node published depend on which event happened to fire first.
     *
     * <p>⚠️ <b>An empty list does nothing at all — not even the bind.</b> That is the point of the
     * design it replaced: a tick on which nothing was pressed costs one {@code isEmpty()} rather
     * than a walk of the whole graph.
     *
     * @param host    what the nodes reach through — see {@code ScriptInputHost}
     * @param entries which entry nodes to run; the caller decides what an entry is and which ones
     *                are live this tick
     */
    public void execute(Object host, float deltaSeconds, List<NodeModel> entries) {
        if (failed || entries.isEmpty()) {
            return;
        }
        environment.bind(host, deltaSeconds);
        try {
            // Every input changed since the last run, so the last run's memo is all stale. One
            // generation bump, not a table walk.
            executor.clearCache();
            for (int i = 0; i < entries.size(); i++) {
                executor.executeFrom(entries.get(i));
            }
        } catch (Exception e) {
            failed = true;
            EntityStudio.LOGGER.warn("[es] a prefab script threw; it is disabled for this host", e);
        } finally {
            // ⚠️ Unbound afterwards, always. The host is the thing a script is allowed to write to,
            // and leaving it bound would let the editor's pin-preview evaluation — which runs the
            // same nodes with no run in progress — write into a request nobody is building.
            environment.bind(null, 0f);
        }
    }

    /** Whether this runner has given up. Useful to a test that wants to prove it did not. */
    public boolean hasFailed() {
        return failed;
    }

    public EsScriptGraph graph() {
        return graph;
    }
}
