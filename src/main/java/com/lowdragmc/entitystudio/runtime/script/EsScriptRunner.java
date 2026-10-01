package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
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
    private final EsScriptEnv environment = new EsScriptEnv();
    private final GraphExecutor executor;

    /** One complaint per runner: a graph that throws does it on every pull, twenty times a second. */
    private boolean failed;

    /**
     * Whether a run is in progress, and the runs asked for while it was.
     *
     * <p>⚠️ <b>The executor is not re-entrant</b>, and a run can ask for another on the same runner:
     * a {@code Call Server RPC} node whose call runs locally — on the server, in the editor — enters
     * the rpc entry of the very graph that is running. Nesting that would let the inner run's
     * {@code clearCache} and its final {@code bind(null)} wipe the outer run's memo and context, so
     * every node after the call node answered its no-run default. The inner run is queued instead
     * and runs when the outer one has finished, as its own run — unless it asks to run now
     * ({@link #executeNow}), which nests it inside the running one without either of those.
     */
    private boolean running;
    private final java.util.ArrayDeque<Object[]> deferred = new java.util.ArrayDeque<>();

    /** @see #retainExecOutputsWhile */
    private BooleanSupplier retainExecOutputs = () -> false;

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
        if (failed || entries.isEmpty()) {
            return;
        }
        if (running) {
            // copied: callers reuse their entry list between runs
            deferred.add(new Object[]{context, List.copyOf(entries)});
            return;
        }
        running = true;
        try {
            run(context, entries);
            Object[] next;
            while (!failed && (next = deferred.poll()) != null) {
                @SuppressWarnings("unchecked")
                List<NodeModel> queued = (List<NodeModel>) next[1];
                run((ScriptContext) next[0], queued);
            }
        } finally {
            running = false;
            deferred.clear();
            settleExecOutputs();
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
     */
    public void executeNow(ScriptContext context, List<NodeModel> entries) {
        if (!running) {
            execute(context, entries);
            return;
        }
        if (failed || entries.isEmpty()) {
            return;
        }
        ScriptContext outer = environment.context();
        Runnable closeScope = context.openScope();
        environment.bind(context);
        try {
            for (int i = 0; i < entries.size(); i++) {
                executor.executeFrom(entries.get(i));
            }
        } catch (Exception e) {
            failed = true;
            EntityStudio.LOGGER.warn("[es] a prefab script threw; it is disabled for this host", e);
        } finally {
            environment.bind(outer);
            closeScope.run();
        }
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

    private void settleExecOutputs() {
        boolean retain = retainExecOutputs.getAsBoolean();
        executor.retainExecOutputs(retain);
        if (!retain) {
            executor.clearCache();
        }
    }

    private void run(ScriptContext context, List<NodeModel> entries) {
        Runnable closeScope = context.openScope();
        environment.bind(context);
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
            environment.bind(null);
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

    public EsScriptGraph graph() {
        return graph;
    }

    /**
     * A graph variable's current value, or null — what a {@code Set Variable} node left behind.
     * For tests, which have no other way to see what a run did that did not touch the world.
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
