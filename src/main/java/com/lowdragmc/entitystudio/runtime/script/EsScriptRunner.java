package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.kilagraph.graph.exec.EvaluationEnvironment;
import com.lowdragmc.kilagraph.graph.exec.GraphExecutor;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * One script: a KilaGraph executor over a deserialised graph, run once per call.
 *
 * <p><b>Executor per holder, not shared across threads.</b> KilaGraph's executor is explicitly not
 * thread-safe and holds the run's value slots, its memo generation and its per-node cross-run
 * state. A {@code ScriptComponent} therefore owns one; a script notify holds one per side
 * ({@code ScriptNotifyRunner}), which is safe because notifies are delivered on one thread
 * per side. None of the sealing and worker machinery {@code EventGraphExecution} needs
 * applies: no script runs on a worker.
 *
 * <p>Deserialised privately rather than through a shared cache for the same reason: one holder, and
 * an editor that may be saving over the asset while it runs.
 */
public final class EsScriptRunner {

    private final EsScriptGraph graph;
    /** The environment, as the executor holds it and as each run binds into it — one object */
    private final EvaluationEnvironment environment;
    private final BindableRunEnvironment binding;
    private final GraphExecutor executor;
    /** What it is said to be when it gives up */
    private final String whatItRuns;

    /** One complaint per runner: a graph that throws does it on every pull, twenty times a second. */
    private boolean failed;

    /**
     * What a node that throws is said under when it loses only the flow it was in, rather than retiring the runner —
     * null for a runner that retires; see {@link #keepFailuresInTheirFlow}.
     */
    @Nullable
    private String failuresSaidAs;
    /** Which definition of it that is — a failure is said once for each. */
    @Nullable
    private Object failuresSaidFor;
    /** And on which copy — a failure is said once on each. */
    @Nullable
    private String failuresSaidOn;

    /**
     * Whether a run is in progress, and the runs asked for while it was.
     *
     * <p>⚠️ <b>The executor is not re-entrant</b>, and a run can ask for another on the same runner:
     * a {@code Call Server RPC} node whose call runs locally — on the server, in the editor — enters
     * the rpc entry of the very graph that is running. Nesting that would let the inner run's
     * {@code clearCache} and its final {@code bind(null)} wipe the outer run's memo and context, so
     * every node after the call node answered its no-run default. The inner run is queued instead
     * and runs when the outer one has finished, as its own run — unless it asks to run now
     * ({@link #executeNow}), which nests it inside the running one without either of those: what Unreal
     * runs inside the call that set it off does that — a custom event called, an event's or a bound
     * event's broadcast, an rpc run locally, an ability task's delegate, an ability's end. What is still
     * queued is a wait coming back, which Unreal runs on a tick of its own.
     */
    private boolean running;
    private final java.util.ArrayDeque<Object[]> deferred = new java.util.ArrayDeque<>();
    /**
     * How deep runs may be in one another on one thread, whichever runners they are on — Unreal's
     * {@code GScriptRecurseLimit} ({@code ScriptCore.cpp:79}) — see {@link #deeper}.
     */
    public static final int RECURSE_LIMIT = 120;
    /**
     * How deep runs are in one another on this thread now, and whether the limit was reached — Unreal's
     * {@code FBlueprintContextTracker}, a thread's, not a script's ({@code ScriptCore.cpp:306}): a chain that goes
     * through several scripts shares one budget.
     */
    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[2]);

    /** @see #retainExecOutputsWhile */
    private BooleanSupplier retainExecOutputs = () -> false;

    private <E extends EvaluationEnvironment & BindableRunEnvironment> EsScriptRunner(EsScriptGraph graph,
                                                                                      E environment, String whatItRuns) {
        this.graph = graph;
        this.environment = environment;
        this.binding = environment;
        this.executor = new GraphExecutor(graph, environment);
        this.whatItRuns = whatItRuns;
    }

    /**
     * A runner over a graph already built, in an environment of the host's own — an Animation Blueprint's Event Graph,
     * whose environment also carries the instance it writes.
     *
     * @param whatItRuns what it is said to be when it gives up — "an Animation Blueprint's Event Graph"
     */
    public static <E extends EvaluationEnvironment & BindableRunEnvironment> EsScriptRunner over(EsScriptGraph graph,
                                                                                               E environment,
                                                                                               String whatItRuns) {
        return new EsScriptRunner(graph, environment, whatItRuns);
    }

    /**
     * Builds a runner from a saved graph, or null when there is nothing runnable in it.
     *
     * <p>Null is not an error and is the common case: a component with no script assigned, or an
     * asset this side cannot resolve. Both mean the component contributes nothing, which is what it
     * did before anybody assigned a script.
     *
     * <p>⚠️ A graph with <b>no entry nodes</b> is still a valid runner. It simply never runs — which
     * is exactly what an author who has not added an entry yet has built, and refusing to load it
     * would make "I added a node and it started working" impossible to reach by adding a node.
     */
    @Nullable
    public static EsScriptRunner of(@Nullable CompoundTag graphTag) {
        return of(graphTag, EsScriptGraph::new);
    }

    /**
     * The same, for a graph type that is not a plain script — today {@code EsAbilityGraph}, whose
     * library is the script's plus the ability's.
     *
     * <p>⚠️ The factory rather than a class: a graph's constructor is what loads its node families
     * into the registry, so "which type" has to be decided by calling one, not by reflection over a
     * class that may never have been touched.
     */
    @Nullable
    public static EsScriptRunner of(@Nullable CompoundTag graphTag,
                                    java.util.function.Supplier<? extends EsScriptGraph> factory) {
        if (graphTag == null || graphTag.isEmpty()) {
            return null;
        }
        try {
            // Straight to the graph model rather than through GraphResource: the resource API's
            // signatures name editor GUI types, and a prefab carrying a script has to load on a
            // dedicated server too — where it now runs as well.
            EsScriptGraph graph = factory.get();
            graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), graphTag);
            return new EsScriptRunner(graph, new EsScriptEnv(), "a prefab script");
        } catch (Exception | LinkageError e) {
            // once for this saved graph and the place it broke: what carries it may ask again — an ability's grant
            // asks at each start — and a node class that is not there is not there the next time either
            StackTraceElement[] at = e.getStackTrace();
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("script-load-threw-"
                            + Integer.toHexString(System.identityHashCode(graphTag)) + "#" + e.getClass().getName() + "@"
                            + (at.length == 0 ? "?" : at[0].toString()), e,
                    "a script graph failed to load; what carries it does nothing with it");
            return null;
        }
    }

    /**
     * <b>Runs the graph from each of {@code entries}, in order, as one run.</b>
     *
     * <p>One bind and one memo generation for the whole batch, because it is one moment: what one
     * entry's exec nodes published stays readable to the next, and clearing between them would make
     * that depend on which event happened to fire first. (A pure node is worked out again for each exec
     * node that reads it either way — KilaGraph's rule, as Unreal's.)
     *
     * <p>⚠️ <b>An empty list does nothing at all — not even the bind.</b> That is the point of the
     * design it replaced: a tick on which nothing was pressed costs one {@code isEmpty()} rather
     * than a walk of the whole graph.
     *
     * @param context what this run is for — see {@link ScriptContext}
     * @param entries which entry nodes to run; the caller decides what an entry is and which ones
     *                are live this moment
     */
    public void execute(ScriptContext context, List<NodeModel> entries) {
        executeFlow(context, entries, null);
    }

    /**
     * {@link #execute}, with {@code after} run at the end of the entries' run, inside it — what was published still
     * readable: an Animation Blueprint's update stepping the nodes that remember once a run, whichever arm ran.
     */
    public void execute(ScriptContext context, List<NodeModel> entries, @Nullable Runnable after) {
        executeFlow(context, entries, after);
    }

    /** @return whether the entries' own flow threw — false when it was queued behind a run under way */
    private boolean executeFlow(ScriptContext context, List<NodeModel> entries, @Nullable Runnable after) {
        if (failed || entries.isEmpty()) {
            return false;
        }
        if (running) {
            // copied: callers reuse their entry list between runs
            deferred.add(new Object[]{context, List.copyOf(entries), after});
            return false;
        }
        running = true;
        boolean threw = false;
        try {
            if (deeper(entries)) {
                try {
                    threw = run(context, entries, after);
                } finally {
                    shallower();
                }
            }
            Object[] next;
            while (!failed && (next = deferred.poll()) != null) {
                @SuppressWarnings("unchecked")
                List<NodeModel> queued = (List<NodeModel>) next[1];
                if (deeper(queued)) {
                    try {
                        run((ScriptContext) next[0], queued, (Runnable) next[2]);
                    } finally {
                        shallower();
                    }
                }
            }
        } finally {
            running = false;
            deferred.clear();
            settleExecOutputs();
        }
        return threw;
    }

    /**
     * <b>One run deeper on this thread</b>, {@link #shallower} after it — not at all past {@link #RECURSE_LIMIT} runs in
     * one another, whichever runners they are on (an event that calls itself, scripts that call each other), as Unreal's
     * VM stops at {@code GScriptRecurseLimit} ({@code ScriptCore.cpp:1241-1262}): said once, and nothing more runs on the
     * thread until its outermost run ends, as Unreal's runaway flag returns every later call at once. A pair rather than
     * a wrapper taking the run: a run makes nothing for it (doc 50 §5.15 — a lambda here was every run's allocation).
     *
     * <p>⚠️ Not quite Unreal's: it counts script frames — a custom event called from a script is two, its stub and the
     * ubergraph — so a self-calling event stops there at about 60; and its flag is reset on the next world tick
     * ({@code LevelTick.cpp:1563}), ours when the outermost run ends. Its shipping builds have no limit at all.
     *
     * @return whether to run — false, and nothing to undo, when not
     */
    private static boolean deeper(List<NodeModel> entries) {
        int[] depth = DEPTH.get();
        if (depth[1] != 0) {
            return false;
        }
        if (depth[0] >= RECURSE_LIMIT) {
            depth[1] = 1;
            NodeModel entry = entries.getFirst();
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("script-recursion-" + entry.getUid(),
                    "script runs went {} deep in one another — Unreal's infinite script recursion — at '{}': what was asked"
                            + " for after that was dropped until the outermost run ended", RECURSE_LIMIT,
                    entry.getTitle().getString());
            return false;
        }
        depth[0]++;
        return true;
    }

    /** The run {@link #deeper} let in is over. */
    private static void shallower() {
        int[] depth = DEPTH.get();
        if (--depth[0] == 0) {
            depth[1] = 0;
        }
    }

    /**
     * <b>Runs {@code entries} before returning, even from inside a run of this graph</b> — an event called in the
     * middle of another, as Unreal's VM calls {@code K2_OnEndAbility} from inside the {@code End Ability} node that
     * ended the ability ({@code GameplayAbility.cpp:819}): the event's chain has run, whole, by the time the node that
     * asked for it goes on.
     *
     * <p>With no run under way it is {@link #execute}. Inside one it is nested on the running frame rather than
     * queued behind it: no {@code clearCache} — what the outer run published stays readable to the inner, as one
     * ubergraph frame is — and the outer run's context bound again afterwards, so the nodes after the call go on
     * answering for their own run. KilaGraph starts a session of its own for a flow entered from inside another.
     *
     * <p>Whether its context is still wanted is the caller's to know: it asks this of something going on right now. A
     * run queued instead is asked again as its turn comes ({@link ScriptContext#whileLive}).
     *
     * <p>⚠️ No deeper than {@link #RECURSE_LIMIT} runs in one another on the thread ({@link #deeper}).
     *
     * @return whether that flow threw
     */
    public boolean executeNow(ScriptContext context, List<NodeModel> entries) {
        if (!running) {
            return executeFlow(context, entries, null);
        }
        if (failed || entries.isEmpty()) {
            return false;
        }
        if (!deeper(entries)) {
            return false;
        }
        try {
            ScriptContext outer = binding.context();
            Runnable closeScope = context.openScope();
            binding.bind(context);
            try {
                for (int i = 0; i < entries.size(); i++) {
                    executor.executeFrom(entries.get(i));
                }
                return false;
            } catch (Exception | LinkageError e) {
                threw(e);
                return true;
            } finally {
                binding.bind(outer);
                closeScope.run();
            }
        } finally {
            shallower();
        }
    }

    /**
     * <b>A node that throws loses only the flow it was in</b> — for a host whose graph lives as long as something that
     * goes on running entries on it: an ability's instance, whose On End, waits and next runs still run after one of
     * its flows broke. Said once, with its stack, for each kind of failure and place it threw from — the source line,
     * not the graph's node: two broken nodes of one kind are one place — and for each definition of the ability, however
     * many instances of it run: saved again, it is a new definition, and what still throws is said again.
     *
     * <p>⚠️ Still not Unreal's: its Blueprint VM goes on past a runtime error — an Accessed None reads a default, is
     * logged, and the same flow carries on — and halts a flow only for an abort ({@code ScriptCore.cpp:225-274}). A
     * KilaGraph node that throws cannot be gone past, so here the flow ends where it broke: a broken node early in
     * {@code On Activate} leaves the ability running, where Unreal's would likely still reach its {@code End Ability}.
     *
     * <p>⚠️ Not for a character's script, ticked twenty times a second, whose one complaint and retirement are the
     * point: a graph that throws there does it on every pull.
     *
     * @param sayAs      what its failures are said under — the ability's id
     * @param definition which definition of it this is — the ability's, kept as long as that is not saved again
     * @param side       which copy it runs on — a world played alone runs the server's and the client's in one game, and
     *                   the one that threw first would keep the other's quiet
     */
    public void keepFailuresInTheirFlow(String sayAs, Object definition, String side) {
        failuresSaidAs = sayAs;
        failuresSaidFor = definition;
        failuresSaidOn = side;
    }

    /**
     * ⚠️ What a flow throws, kept: an exception, or a {@link LinkageError} — a node reaching a class that is not there
     * (an optional mod missing) is that node broken and nothing else, as a member's call keeps it ({@code MemberCall}).
     * Any other {@code Error} goes on out.
     */
    private void threw(Throwable e) {
        if (failuresSaidAs == null) {
            failed = true;
            EntityStudio.LOGGER.warn("[es] {} threw; it is disabled for this host", whatItRuns, e);
            return;
        }
        StackTraceElement[] at = e.getStackTrace();
        String place = e.getClass().getName() + "@" + (at.length == 0 ? "?" : at[0].toString());
        com.lowdragmc.entitystudio.core.util.WarnOnce.warn("graph-flow-threw-" + failuresSaidOn + "-" + failuresSaidAs + "#"
                        + Integer.toHexString(System.identityHashCode(failuresSaidFor)) + "-" + place, e,
                "the graph of '{}' threw; the flow it was in stopped, and the rest of it goes on — said once for this"
                        + " place",
                failuresSaidAs);
    }

    /**
     * <b>While {@code pending} answers true, what the entries published stays readable to a run
     * that resumes the graph mid-chain</b> — Unreal's ubergraph frame, for exactly as long as it is
     * needed (design doc 24 §14.4).
     *
     * <p>Asked at the end of every run. A {@code Delay} coming back on a later tick, or a
     * {@code Play Montage} pin firing when the montage ends, re-enters the graph at that node as
     * a run of its own, and the nodes after it pull the entry's outputs — the notify's name, the
     * event's arguments — from an entry that does not run again. Retained, they read what it
     * published, the latest time it ran. Once nothing is pending the memo is released at once,
     * references included, rather than at the next run: a script that fires rarely would
     * otherwise hold what it last saw for as long as it stays quiet.</p>
     */
    public void retainExecOutputsWhile(BooleanSupplier pending) {
        this.retainExecOutputs = pending == null ? () -> false : pending;
    }

    /**
     * What is pending changed between runs — a task ended after its last delegate's chain had run: what the entries
     * published is let go now if nothing is pending any more, rather than kept until the next run. Nothing inside a run,
     * whose end asks anyway.
     */
    public void settle() {
        if (!running) {
            settleExecOutputs();
        }
    }

    /**
     * Forgets what the graph's nodes remember between runs — a Do Once done, a Flip Flop's side, a loop's place — for a host
     * whose runs are each a fresh copy of the graph (Unreal's object made anew), which keeps one runner rather than reading
     * the graph again. Nothing inside a run.
     */
    public void clearNodeState() {
        if (!running) {
            executor.clearNodeState();
        }
    }

    private void settleExecOutputs() {
        boolean retain = retainExecOutputs.getAsBoolean();
        executor.retainExecOutputs(retain);
        if (!retain) {
            executor.clearCache();
        }
    }

    /** @return whether it threw */
    private boolean run(ScriptContext context, List<NodeModel> entries, @Nullable Runnable after) {
        // a run queued behind another may no longer be wanted by the time its turn comes (ScriptContext.whileLive)
        if (!context.isLive()) {
            return false;
        }
        Runnable closeScope = context.openScope();
        binding.bind(context);
        try {
            // Every input changed since the last run, so the last run's memo is all stale. One
            // generation bump, not a table walk.
            executor.clearCache();
            for (int i = 0; i < entries.size(); i++) {
                executor.executeFrom(entries.get(i));
            }
            if (after != null) {
                after.run();
            }
            return false;
        } catch (Exception | LinkageError e) {
            threw(e);
            return true;
        } finally {
            // ⚠️ Unbound afterwards, always. The host is the thing a script is allowed to write to,
            // and leaving it bound would let the editor's pin-preview evaluation — which runs the
            // same nodes with no run in progress — write into a request nobody is building.
            binding.bind(null);
            closeScope.run();
        }
    }

    /** {@link #execute(ScriptContext, List)} with nothing behind the run but the host — for tests. */
    public void execute(@Nullable Object host, float deltaSeconds, List<NodeModel> entries) {
        execute(ScriptContext.standalone(host, deltaSeconds), entries);
    }

    /** How many entry publications are being kept for a pending resume — zero once nothing is. For tests. */
    public int retainedExecOutputs() {
        return executor.retainedExecOutputs();
    }

    /** Whether this runner has given up. Useful to a test that wants to prove it did not. */
    public boolean hasFailed() {
        return failed;
    }

    /** Whether a run is under way. */
    public boolean isRunning() {
        return running;
    }

    /** Runs again after giving up — the graph was edited under it, in an editor that runs what it edits. */
    public void clearFailure() {
        failed = false;
    }

    /** The executor — for a host that freezes the graph, seals it for a worker, or pulls a pin after a run. */
    public GraphExecutor executor() {
        return executor;
    }

    public EsScriptGraph graph() {
        return graph;
    }

    /**
     * A graph variable's current value, or null — what a {@code Set Variable} node left behind: what a host that keeps the
     * values elsewhere between runs reads back (a state tree node graph's run), and what a test reads.
     */
    @Nullable
    public Object variable(String name) {
        return environment.variables().get(name);
    }

    /**
     * Sets a graph variable — an instance's value over the declaration's default, which is what
     * the executor falls back to when the store has nothing under the name (design doc 24 §12.3).
     */
    public void setVariable(String name, @Nullable Object value) {
        environment.variables().put(name, value);
    }

    /** Whether the store holds a value under the name — a null one counts; an absent one does not. */
    public boolean hasVariable(String name) {
        return environment.variables().contains(name);
    }

    /**
     * Forgets a graph variable, so the next read falls back to the declaration's default. Not
     * {@code setVariable(name, null)}: that is a value, and a reference variable reads it as
     * "unset" while a number reads it as nothing at all.
     */
    public void clearVariable(String name) {
        environment.variables().remove(name);
    }
}
