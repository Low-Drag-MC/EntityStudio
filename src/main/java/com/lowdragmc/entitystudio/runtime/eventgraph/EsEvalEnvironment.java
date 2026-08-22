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
 */
public final class EsEvalEnvironment extends EvaluationEnvironment {

    @Nullable
    private AnimGraphInstance instance;
    private float deltaSeconds;

    public EsEvalEnvironment() {
        super(new VariableStore(), OptionalLong.empty());
    }

    private EsEvalEnvironment(VariableStore variables, EsEvalEnvironment parent) {
        super(variables, parent.seed());
        this.instance = parent.instance;
        this.deltaSeconds = parent.deltaSeconds;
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
     * The environment behind a context, or {@code null} if this graph is being run by something
     * other than {@link EventGraphExecution} (the node library's preview does exactly that).
     */
    @Nullable
    public static EsEvalEnvironment of(GraphExecutor executor) {
        return executor.getEnvironment() instanceof EsEvalEnvironment es ? es : null;
    }
}
