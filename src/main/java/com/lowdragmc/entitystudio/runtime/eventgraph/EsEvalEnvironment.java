package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.kilagraph.graph.exec.EvaluationEnvironment;
import com.lowdragmc.kilagraph.graph.exec.GraphExecutor;
import com.lowdragmc.kilagraph.graph.exec.VariableStore;
import org.jetbrains.annotations.Nullable;

import java.util.OptionalLong;

/**
 * What one entity's Event Graph run can see: the animation instance it derives values for, and the
 * time owed to this run.
 *
 * <p><b>Why a subclass rather than variables in the store.</b> KilaGraph's {@link VariableStore} is
 * a {@code Map<String, Object>}, so routing the parameter block through it would box every float
 * every frame for every entity — the one allocation KilaGraph's own benchmark still admits to. The
 * Event Graph's whole job is to write numbers into {@link AnimGraphInstance}'s {@code float[]}, so
 * ES's Get/Set nodes reach through here and touch the array directly. The store stays for whatever
 * a KilaGraph node wants to keep in it; it is simply not where ABP variables live.
 *
 * <p><b>It survives into a subgraph.</b> The executor asks the environment for its child rather
 * than building a bare one, so a Get inside a function still reads the entity's parameter block and
 * a damped node inside one still gets the delta owed to this update. Without that seam the
 * capability could not have been offered at all: every ES node one level down would have answered
 * zero, silently.
 *
 * <p>⚠️ What it does not carry is a node's memory: a function's executor keeps no node state from one
 * call to the next, as an Unreal function keeps no locals, so an Interp To or a Previous Value inside
 * one starts from nothing on every call. One that has to remember goes in the graph itself.
 */
public final class EsEvalEnvironment extends EvaluationEnvironment {

    @Nullable
    private AnimGraphInstance instance;
    private float deltaSeconds;
    /**
     * The delivery currently being handled, while an {@code On Anim Notify} (or a state begin /
     * tick / end) entry is running.
     *
     * <p>Null the rest of the time, which is what the node's own outputs fall back on — a notify
     * node pulled by the editor to draw its pins is not inside a dispatch.
     */
    @Nullable
    private com.lowdragmc.entitystudio.core.notify.NotifyFire currentFire;
    /**
     * Where a subgraph's environment reads the current delivery from — its parent, <b>live</b>.
     *
     * <p>Copied like {@link #instance} would have been a latent bug: a child is built when a
     * subgraph is entered, and if KilaGraph ever holds on to one across calls, a handler inside a
     * function would see whichever event was in flight the first time it ran. Reading through
     * cannot go stale.
     */
    @Nullable
    private final EsEvalEnvironment eventSource;

    public EsEvalEnvironment() {
        super(new VariableStore(), OptionalLong.empty());
        this.eventSource = null;
    }

    private EsEvalEnvironment(VariableStore variables, EsEvalEnvironment parent) {
        super(variables, parent.seed());
        this.instance = parent.instance;
        this.deltaSeconds = parent.deltaSeconds;
        this.eventSource = parent;
    }

    /**
     * A subgraph's environment: its own variables, the same host.
     *
     * <p>Locals are local — that is the whole point of the child store — but which entity this is
     * running for, and how much time it owes, are properties of the run, not of the graph level.
     */
    @Override
    public EvaluationEnvironment createChild(VariableStore childVariables) {
        return new EsEvalEnvironment(childVariables, this);
    }

    /** Rebinds for one run. Called once per update, before {@code executeFrom}. */
    void bind(AnimGraphInstance instance, float deltaSeconds) {
        this.instance = instance;
        this.deltaSeconds = deltaSeconds;
        run++;
    }

    private long run;

    /**
     * Which run this is: one number for every read within it, a new one each update — a notify is not
     * a run ({@link #bindHost}). A node that remembers steps once per run by it, because a pure node is
     * worked out again for each exec node that reads it (KilaGraph, as Unreal), and a memory stepped on
     * every read would move twice in a frame that reads it twice. Read through the parent in a subgraph.
     */
    public long run() {
        return eventSource != null ? eventSource.run() : run;
    }

    /**
     * The graph being driven, or {@code null} when a node is evaluated outside a run — the editor
     * pulls a pin to draw its value long before any entity exists. Every ES node has to tolerate
     * that and fall back to a declared default rather than throwing.
     */
    @Nullable
    public AnimGraphInstance instance() {
        return instance;
    }

    /** Seconds owed to this run — accumulated across frames skipped by Update Rate Optimization. */
    public float deltaSeconds() {
        return deltaSeconds;
    }

    /**
     * Points the environment at an entity without disturbing the delta.
     *
     * <p>A notify dispatch needs the host but is <b>not</b> a new run, and it can happen on a frame
     * the Event Graph itself did not run at all: under Update Rate Optimization the pose graph walks
     * every frame and produces events every frame, while {@code run} is called every Nth. Binding a
     * fresh delta here would hand a damped node the same seconds twice.
     */
    void bindHost(AnimGraphInstance instance) {
        this.instance = instance;
    }

    /** Sets, or clears, the delivery a notify entry is currently being run for. */
    void bindFire(@Nullable com.lowdragmc.entitystudio.core.notify.NotifyFire fire) {
        this.currentFire = fire;
    }

    /** The delivery being handled right now, or null outside a notify dispatch. */
    @Nullable
    public com.lowdragmc.entitystudio.core.notify.NotifyFire currentFire() {
        return eventSource != null ? eventSource.currentFire() : currentFire;
    }

    /**
     * The environment behind a context, or {@code null} if this graph is being run by something
     * other than {@link EventGraphExecution} (the node library's preview does exactly that).
     */
    @Nullable
    public static EsEvalEnvironment of(GraphExecutor executor) {
        return executor.getEnvironment() instanceof EsEvalEnvironment es ? es : null;
    }
}
