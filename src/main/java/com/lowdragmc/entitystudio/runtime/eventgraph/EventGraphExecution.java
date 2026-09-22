package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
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
    /** Null in a graph an author cleared the entry out of; the notify handlers still run. */
    @Nullable
    private final NodeModel entry;
    private final EsEvalEnvironment environment = new EsEvalEnvironment();
    private final GraphExecutor executor;
    /** One complaint per instance: a graph that throws does it every update for every entity. */
    private boolean failed;

    /**
     * Whether the host is running frame work on worker threads at all.
     *
     * <p>Off by default and set by the client's parallel driver. Sealing a graph nobody is going to
     * run concurrently would be a behaviour change bought for nothing: a sealed graph refuses to
     * admit a node it does not have, and the whole point of the {@link #warmUp} check below is that
     * we only make that trade when there is something to gain.
     */
    private static volatile boolean workerExecutionAllowed;

    /** What this runner has worked out about running on a worker. */
    private enum WorkerState {
        /** Has not run yet, or has run but the seal has not been attempted. */
        WARMING,
        /** Sealed and safe to hand to a worker. */
        READY,
        /** Something said no — and it will not be asked again. */
        REFUSED
    }

    private WorkerState workerState = WorkerState.WARMING;

    /** Lets the host say whether anything will ever run this off the render thread. */
    public static void setWorkerExecutionAllowed(boolean allowed) {
        workerExecutionAllowed = allowed;
    }

    private EventGraphExecution(EsEventGraph graph, @Nullable NodeModel entry, boolean frozen) {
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
        if (entry == null && graph.notifyHandlers().isEmpty()) {
            // A graph with no entry is not an error: an author can clear one out, and the fixed
            // entry is restored on load. It simply has nothing to run — unless it has notify
            // handlers, which are entered from an event rather than from the update.
            return null;
        }
        return new EventGraphExecution(graph, entry, frozen);
    }

    @Override
    public void run(AnimGraphInstance instance, float deltaSeconds) {
        if (failed || entry == null) {
            return;
        }
        environment.bind(instance, deltaSeconds);
        try {
            // ⚠️ Around the run, not inside it: a node resolves its cell once and reads through
            // the reference afterwards, so this is once per variable per update rather than once
            // per read. It is what lets KilaGraph's own variable machinery — a blackboard node, a
            // SetVar, subgraph composition — see the same values ES's own Get/Set do (doc 39 V5).
            EventGraphVariables.seed(instance, environment.variables());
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

    /**
     * Whether this runner may go to a worker — and, on the way to saying yes, the thing that makes
     * it true.
     *
     * <p><b>Called on the render thread, before anything forks</b>, which is not a nicety: sealing
     * releases everything {@code build()} and the warm-up produced, and the workers' happens-before
     * comes from the fork. Sealing during the fork would publish half of it.
     *
     * <h2>Why a graph cannot simply be run on a worker</h2>
     *
     * <p>KilaGraph resolves a graph's structure into a {@code PreparedGraph} that is <b>shared by
     * every executor over the same graph model</b> — which is what makes a crowd of entities playing
     * one blueprint cheap — and that structure can still <b>grow during a run</b>: a pull that
     * reaches a node the discovery pass did not see appends to it. One entity growing it while
     * another reads it is a data race on an {@code IdentityHashMap}.
     *
     * <p>{@code seal()} is KilaGraph's answer: the structure stops growing, and a sealed graph asked
     * for a node it does not have records {@code sealBreached()} instead of adding one. So the
     * sequence is <b>warm up serially, prove nothing was admitted, seal, then fork</b> — after which
     * every reader sees a structure that cannot change under it.
     *
     * <h2>The two ways this answers no</h2>
     *
     * <ul>
     *   <li><b>{@code admitCount() != 0}</b> — this graph reached a node its build pass never saw, so
     *       sealing it would be a bet rather than a statement. It stays on the render thread.</li>
     *   <li><b>{@code sealBreached()}</b> — it happened anyway, on some frame, to some entity. The
     *       seal is released and this runner never goes back. ⚠️ The frame that breached produced one
     *       null where a value was expected, so <b>one frame of that entity's animation was wrong</b>.
     *       Checked here, at the top of the next frame, rather than swept for after every join: this
     *       is a pose, one bad frame of it is a flicker, and a per-frame sweep over every graph would
     *       cost more than the failure it is looking for. A blueprint whose node set is incomplete is
     *       a permanent fact and will be caught on its first occurrence either way.</li>
     * </ul>
     */
    @Override
    public boolean readyForWorker() {
        // ⚠️ The host switch is checked FIRST, not only on the way in. A runner that sealed while
        // parallel evaluation was on must go back to the render thread the moment it is turned off,
        // or the switch only works for graphs that had not warmed up yet — which is the kind of
        // half-off switch that looks like it works everywhere it is tested.
        if (!workerExecutionAllowed || workerState == WorkerState.REFUSED) {
            return false;
        }
        // ⚠️ Asked before the seal, because sealing is about the node set being COMPLETE and this is
        // about what those nodes DO — a graph can be perfectly sealed and still place a block. This
        // is Unreal's per-node question (FAnimNode_Base::CanUpdateInWorkerThread,
        // AnimBlueprintCompiler.cpp:1053) and, like Unreal, the answer downgrades the graph to
        // serial and names the node rather than refusing to run it: an author's graph must not stop
        // working because it is honest about a node.
        //
        // ⚠️⚠️ In practice this only ever fires for a node some OTHER mod registered. Every
        // KilaGraph node that declares itself unsafe is in a group EsEventGraph drops from
        // getSupportNodes() — which is also the deserialisation whitelist, so such a node cannot be
        // in a loaded graph at all. That is deliberate (those nodes have no business in an Event
        // Graph whatever thread they are on), and it leaves this gate with exactly one real job:
        // a third-party node, whose group is its own and which therefore arrives offered.
        String unsafe = graph.unsafeNodeName();
        if (unsafe != null) {
            // already logged once per graph by unsafeNodeName(); a crowd shares the graph and would
            // otherwise log once per entity
            workerState = WorkerState.REFUSED;
            prepared = null;
            return false;
        }
        if (workerState == WorkerState.READY) {
            if (!prepared.sealBreached()) {
                return true;
            }
            // sticky, and unsealing is not optional — a sealed graph keeps answering null on the
            // serial retry too
            prepared.unseal();
            refuse("its prepared node set turned out to be incomplete (a sealed lookup missed)");
            return false;
        }
        return warmUp();
    }

    /** The prepared structure this runner sealed, so the breach check does not re-resolve it. */
    @Nullable
    private com.lowdragmc.kilagraph.graph.exec.PreparedGraph prepared;

    /**
     * One attempt to move from "has run at least once" to "sealed". Returns false while there is
     * still nothing to seal, which is the ordinary answer on the first frame of an entity's life.
     */
    private boolean warmUp() {
        var graph = executor.preparedGraph();
        if (graph == null) {
            return false;   // has not run yet; this frame runs it on the render thread and then it has
        }
        if (graph.admitCount() != 0) {
            refuse("its prepared node set grew during the warm-up run (" + graph.admitCount()
                    + " node(s) the build pass had not found)");
            return false;
        }
        graph.seal();
        prepared = graph;
        workerState = WorkerState.READY;
        return true;
    }

    private void refuse(String why) {
        workerState = WorkerState.REFUSED;
        prepared = null;
        // once per runner, and it is worth saying: it is the difference between this blueprint
        // costing a share of a worker and costing the render thread
        EntityStudio.LOGGER.warn("Event Graph stays on the render thread: {}", why);
    }

    /**
     * Runs every notify entry that matches — the far end of a named notify an author placed on a
     * clip: {@code On Anim Notify} for a point, the state begin / tick / end entries for a window.
     *
     * <p><b>On the game thread</b>, from {@code AnimGraphInstance.dispatchNotifies}, after the update
     * that found the notify has been joined. The executor is this entity's own and nothing else is
     * using it at that moment, so a handler that plays a sound or spawns a particle is on the one
     * thread that may. Unreal fires {@code AnimNotify_<Name>} from the same place
     * ({@code TriggerAnimNotifies}, game thread, after the parallel update).
     *
     * <p><b>The memo table is deliberately not cleared.</b> {@code run} starts a generation because
     * every input moved since last update; a notify is delivered <i>after</i> that same update, so
     * the values it reads are this frame's and re-pulling them would be pure cost — and a
     * {@code clearCache} here would make every stateful node the handler touches step a second time
     * in one frame, which is the exact hazard {@code EsEventGraph.withDownstream} documents. What
     * does get forgotten is the handler's own outputs and the pure nodes they feed, or two notifies
     * in one frame would both report the first one's name.
     */
    @Override
    public void onNotify(AnimGraphInstance instance, NotifyFire fire) {
        if (failed) {
            return;
        }
        var handlers = graph.notifyHandlers();
        if (handlers.isEmpty()) {
            return;
        }
        // The host, but not the delta: a notify can be delivered on a frame `run` was skipped on
        // (Update Rate Optimization), and it is emphatically not a new run.
        environment.bindHost(instance);
        for (var handler : handlers) {
            if (handler.phase() != fire.phase()) {
                continue;
            }
            if (!handler.filter().isEmpty() && !handler.filter().equals(fire.name())) {
                continue;
            }
            environment.bindFire(fire);
            try {
                for (var stale : handler.dataClosure()) {
                    executor.invalidateNodeOutputs(stale);
                }
                executor.executeFrom(handler.node());
            } catch (Exception e) {
                failed = true;
                EntityStudio.LOGGER.warn("Event Graph threw handling notify '{}' ({}); it is disabled "
                        + "for this entity", fire.name(), fire.phase(), e);
                return;
            } finally {
                // Cleared whatever happened: outside a dispatch "which notify" has no answer, and
                // leaving the last one behind would let a pin drawn in the editor, or a handler
                // that somehow runs later, report a delivery that is long over.
                environment.bindFire(null);
            }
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
        // ⚠️ Before invalidating, not after: the seal has to come off the instance this runner
        // sealed, and invalidating drops the reference to it. A graph left sealed keeps answering
        // null for anything the edit added, for ever, in every other executor over it.
        if (prepared != null) {
            prepared.unseal();
            prepared = null;
        }
        workerState = WorkerState.WARMING;
        executor.invalidatePrepared();
        failed = false;
    }
}
