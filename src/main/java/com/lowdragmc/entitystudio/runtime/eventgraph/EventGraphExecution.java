package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.runtime.event.ESEventCall;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptEventBindings;
import com.lowdragmc.kilagraph.graph.exec.GraphExecutor;
import com.lowdragmc.kilagraph.graph.exec.PreparedGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * One entity's Event Graph: a script runner over a shared graph, its update run once per update.
 *
 * <p><b>The script's runner</b> ({@link EsScriptRunner}), as an ability's graph and a script's are run: what queues a
 * run asked for inside another, nests one that has to run there and then, and stops a recursion is one piece of code.
 * What this adds is the blueprint's: the update's own entry and the memories it steps, its parameter block bound
 * around each run, the worker seal, and its host ({@link AnimationBlueprintRun}) — Unreal's AnimInstance, which owns
 * the waits, tasks and bound events of its graph.
 *
 * <p><b>Executor per entity, graph per blueprint.</b> KilaGraph's executor is explicitly not thread-safe and holds
 * this run's value slots, its memo generation and its per-node cross-frame state, so it belongs to one entity.
 * Everything structural — the slot layout, the resolved input sources, the dispatch tags — is cached against the
 * graph model and therefore shared. This is the shape KilaGraph's own benchmark uses, and it is why a second entity
 * costs slots rather than analysis.
 *
 * <p><b>The graph is frozen.</b> A running blueprint is a fixed graph: nobody edits the asset a world entity is
 * playing. Freezing skips the structural freshness check KilaGraph otherwise runs on every top-level entry, which is
 * over half the per-run cost. The editor's preview does <i>not</i> take this path — it edits the graph it is running,
 * so it pays for the check.
 */
public final class EventGraphExecution implements EventGraphRunner {

    private final EsEventGraph graph;
    /** The update's entry, in a list — empty in a graph an author cleared it out of; its other entries still run. */
    private List<NodeModel> update = List.of();

    private final EsEvalEnvironment environment = new EsEvalEnvironment();
    private final EsScriptRunner runner;
    private final GraphExecutor executor;
    private final AnimationBlueprintRun blueprintRun = new AnimationBlueprintRun(this);
    private final Runnable stepMemories = this::stepMemories;
    /** Reused for one notify handler at a time, so a notify allocates nothing */
    private final List<NodeModel> handler = new ArrayList<>(1);

    private List<NodeModel> initializeEntries = List.of();
    private List<NodeModel> beginPlayEntries = List.of();
    private List<NodeModel> postEvaluateEntries = List.of();
    private List<NodeModel> layersEntries = List.of();
    private Map<String, List<NodeModel>> customEvents = Map.of();
    /** The graph's event entries — Unreal's bound events — subscribed while it plays */
    private final ScriptEventBindings events = new ScriptEventBindings(new ScriptEventBindings.Host() {
        @Override
        public void resolve() {}

        /** There and then — fired from inside a run of the graph too, before the node that set it off goes on. */
        @Override
        public void runEventEntries(List<NodeModel> entries, ESEventCall call) {
            if (begun) {
                runEntries(call, entries, true);
            }
        }

        @Override
        public String side() {
            return blueprintRun.side();
        }
    });
    /** Whether Begin Play has run, so its events are listened to */
    private boolean begun;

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

    private EventGraphExecution(EsEventGraph graph, boolean frozen) {
        this.graph = graph;
        this.runner = EsScriptRunner.over(graph, environment, "an Animation Blueprint's Event Graph");
        this.executor = runner.executor();
        this.executor.setGraphFrozen(frozen);
        environment.hostedBy(blueprintRun);
        // what an entry published stays readable to a wait that comes back into its chain, while one is pending
        runner.retainExecOutputsWhile(blueprintRun::hasPending);
        index();
    }

    /**
     * A runner for one entity, or {@code null} when there is no graph.
     *
     * @param frozen whether the graph is guaranteed not to be edited while this runner lives.
     *               False for an editor preview, which recompiles the document it is running.
     */
    @Nullable
    public static EventGraphExecution create(@Nullable EsEventGraph graph, boolean frozen) {
        return graph == null ? null : new EventGraphExecution(graph, frozen);
    }

    /** Where each entry is — again after the graph is edited ({@link #graphEdited}). */
    private void index() {
        NodeModel entry = graph.entryNode();
        update = entry == null ? List.of() : List.of(entry);
        initializeEntries = graph.entriesOf(EsEventNodes.InitializeAnimation.class);
        beginPlayEntries = graph.entriesOf(EsScriptNodes.BeginPlay.class);
        postEvaluateEntries = graph.entriesOf(EsEventNodes.PostEvaluateAnimation.class);
        layersEntries = graph.entriesOf(EsEventNodes.LinkedAnimationLayersInitialized.class);
        Map<String, List<NodeModel>> named = new HashMap<>();
        for (NodeModel node : graph.entriesOf(EsLatentNodes.CustomScriptEvent.class)) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsLatentNodes.CustomScriptEvent event
                    && !event.eventName().isEmpty()) {
                named.computeIfAbsent(event.eventName(), k -> new ArrayList<>()).add(node);
            }
        }
        customEvents = named.isEmpty() ? Map.of() : named;
        events.index(graph);
    }

    @Override
    public void run(AnimGraphInstance instance, float deltaSeconds) {
        if (runner.hasFailed() || update.isEmpty()) {
            return;
        }
        environment.bind(instance, deltaSeconds);
        // ⚠️ Around the run, not inside it: a node resolves its cell once and reads through
        // the reference afterwards, so this is once per variable per update rather than once
        // per read. It is what lets KilaGraph's own variable machinery — a blackboard node, a
        // subgraph's composition — see the same values ES's own Get/Set do (doc 39 V5).
        EventGraphVariables.seed(instance, environment.variables());
        runner.execute(environment.updateContext(), update, stepMemories);
    }

    /**
     * Anything that remembers between updates advances every update, including on the frames its branch was not
     * taken — otherwise "the value last frame" silently means "the value the last time this arm ran", which is a
     * different and much less useful thing. One a statement already read this run answers from its memory without
     * stepping again (EsEventNodes.Memory). Inside the update's run, before what it published is let go.
     */
    private void stepMemories() {
        for (var port : graph.statefulOutputs()) {
            executor.evaluate(port, Object.class);
        }
    }

    /**
     * Runs {@code entries} for {@code extra} — a wait come back, a custom event, a task's delegate, a bound event:
     * {@code now}, nested in a run under way as Unreal's broadcast runs its listeners; otherwise queued behind one.
     * Game thread. Nothing before the instance has been bound once.
     */
    void runEntries(Object extra, List<NodeModel> entries, boolean now) {
        AnimGraphInstance instance = environment.instance();
        if (instance == null) {
            return;
        }
        if (!runner.isRunning()) {
            EventGraphVariables.seed(instance, environment.variables());
        }
        ScriptContext context = ScriptContext.of(
                ownerOf(instance), componentOf(instance), ScriptContext.timeOf(extra), extra, blueprintRun);
        if (now) {
            runner.executeNow(context, entries);
        } else {
            // queued behind a run under way, which may retire the graph before its turn comes
            runner.execute(context.whileLive(blueprintRun::isLive), entries);
        }
    }

    /** A custom event's entries, by name. */
    Map<String, List<NodeModel>> customEvents() {
        return customEvents;
    }

    /** One of the blueprint's own entries, as a run of its own, on the game thread. */
    private void runOwn(AnimGraphInstance instance, List<NodeModel> entries) {
        if (entries.isEmpty() || runner.hasFailed()) {
            return;
        }
        // the host, not a new update: what remembers steps on updates only
        environment.bindHost(instance);
        EventGraphVariables.seed(instance, environment.variables());
        runner.execute(environment.updateContext(), entries);
    }

    @Override
    public void initialize(AnimGraphInstance instance) {
        runOwn(instance, initializeEntries);
    }

    /**
     * Subscribes what the graph listens to, then {@code Begin Play}, then what was already under way — subscribing
     * first, as a script does: a montage played in Begin Play says it started on the spot.
     */
    @Override
    public void beginPlay(AnimGraphInstance instance) {
        if (begun) {
            return;
        }
        begun = true;
        environment.bindHost(instance);
        blueprintRun.bind(instance);
        blueprintRun.open();
        events.refresh(ownerOf(instance));
        runOwn(instance, beginPlayEntries);
        events.tellOwed();
    }

    /** What the graph listens to looked for again — and what a source found now already had under way, told. */
    @Override
    public void tick(AnimGraphInstance instance) {
        if (begun) {
            events.refresh(ownerOf(instance));
            events.tellOwed();
        }
    }

    @Override
    public void postEvaluate(AnimGraphInstance instance) {
        runOwn(instance, postEvaluateEntries);
    }

    @Override
    public void linkedLayersInitialized(AnimGraphInstance instance) {
        runOwn(instance, layersEntries);
    }

    /** ⚠️ And settled: what the executor kept for a wait no longer coming back — another entity's component, an
     * event's payload — let go with it rather than held for as long as the component is off. */
    @Override
    public void retire(AnimGraphInstance instance) {
        events.unbind();
        begun = false;
        blueprintRun.retire();
        runner.settle();
    }

    @Override
    public void reopen(AnimGraphInstance instance) {
        blueprintRun.open();
    }

    /** A task given back — what its chain kept readable let go once nothing else is pending. */
    void settle() {
        runner.settle();
    }

    /** Whether what entries published is being kept for a wait or task to come back to. For tests. */
    public boolean retainsExecOutputs() {
        return executor.retainsExecOutputs();
    }

    @Nullable
    private static ESObject ownerOf(AnimGraphInstance instance) {
        return instance.host() instanceof ESObject object ? object : null;
    }

    @Nullable
    private static ESComponent componentOf(AnimGraphInstance instance) {
        return instance.blueprint() instanceof ESComponent component ? component : null;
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
    private PreparedGraph prepared;

    /**
     * One attempt to move from "has run at least once" to "sealed". Returns false while there is
     * still nothing to seal, which is the ordinary answer on the first frame of an entity's life.
     */
    private boolean warmUp() {
        var preparedGraph = executor.preparedGraph();
        if (preparedGraph == null) {
            return false; // has not run yet; this frame runs it on the render thread and then it has
        }
        if (preparedGraph.admitCount() != 0) {
            refuse("its prepared node set grew during the warm-up run (" + preparedGraph.admitCount()
                    + " node(s) the build pass had not found)");
            return false;
        }
        preparedGraph.seal();
        prepared = preparedGraph;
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
     * <p>A notify is not a new <i>update</i> ({@link EsEvalEnvironment#run}): it is delivered after the update that
     * found it, so what it reads is this frame's, and a node that remembers answers it from memory rather than
     * stepping twice in one frame.
     */
    @Override
    public void onNotify(AnimGraphInstance instance, NotifyFire fire) {
        if (runner.hasFailed()) {
            return;
        }
        var handlers = graph.notifyHandlers();
        if (handlers.isEmpty()) {
            return;
        }
        // The host, but not the delta: a notify can be delivered on a frame `run` was skipped on
        // (Update Rate Optimization), and it is emphatically not a new run.
        environment.bindHost(instance);
        NotifyFire outer = environment.currentFire();
        for (var notifyHandler : handlers) {
            if (notifyHandler.phase() != fire.phase()) {
                continue;
            }
            if (!notifyHandler.filter().isEmpty() && !notifyHandler.filter().equals(fire.name())) {
                continue;
            }
            environment.bindFire(fire);
            try {
                if (runner.isRunning()) {
                    // ⚠️ Delivered from inside a run — a handler stopping a montage closes its windows on the spot:
                    // nested, as Unreal calls AnimNotify_ at once. Queued, it would run after its delivery was let go.
                    runner.executeNow(environment.updateContext(), List.of(notifyHandler.node()));
                } else {
                    handler.clear();
                    handler.add(notifyHandler.node());
                    runner.execute(environment.updateContext(), handler);
                }
            } finally {
                // Put back whatever happened: outside a dispatch "which notify" has no answer, and inside one
                // it is the outer handler's — leaving this one behind would let a pin drawn in the editor, or the
                // rest of an outer handler, report a delivery that is over.
                environment.bindFire(outer);
            }
        }
    }

    /** Whether it has given up after a node threw — it runs nothing more until the graph is edited. */
    public boolean hasFailed() {
        return runner.hasFailed();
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
        runner.clearFailure();
        index();
    }
}
