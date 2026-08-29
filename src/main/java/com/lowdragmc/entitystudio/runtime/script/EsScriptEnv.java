package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.kilagraph.graph.exec.EvaluationEnvironment;
import com.lowdragmc.kilagraph.graph.exec.GraphExecutor;
import com.lowdragmc.kilagraph.graph.exec.VariableStore;
import org.jetbrains.annotations.Nullable;

import java.util.OptionalLong;

/**
 * What one run of a prefab script can see: the component that hosts it, and the time owed to the
 * run.
 *
 * <p>The host is deliberately an {@link Object}. A script graph is not an input graph — that is only
 * the first thing to host one — and typing this field to the input component would make the graph
 * type know about its first customer. Each node casts to the host it needs and answers its declared
 * default when the cast fails, which is the same tolerance
 * {@code EsEvalEnvironment} already requires: the editor pulls a pin to draw it long before anything
 * is running.
 *
 * <p><b>It survives into a subgraph</b>, so a function an author factors out still reaches the host.
 * Without that seam every node one level down would answer zero, silently — the lesson
 * {@code EsEvalEnvironment} records from the Event Graph.
 */
public final class EsScriptEnv extends EvaluationEnvironment {

    @Nullable
    private Object host;
    private float deltaSeconds;

    public EsScriptEnv() {
        super(new VariableStore(), OptionalLong.empty());
    }

    private EsScriptEnv(VariableStore variables, EsScriptEnv parent) {
        super(variables, parent.seed());
        this.host = parent.host;
        this.deltaSeconds = parent.deltaSeconds;
    }

    @Override
    public EvaluationEnvironment createChild(VariableStore childVariables) {
        return new EsScriptEnv(childVariables, this);
    }

    /** Rebinds for one run. Called immediately before {@code executeFrom}. */
    public void bind(@Nullable Object host, float deltaSeconds) {
        this.host = host;
        this.deltaSeconds = deltaSeconds;
    }

    /** The host, as the type a node wants, or null when there is none or it is something else. */
    @Nullable
    public <T> T host(Class<T> type) {
        return type.isInstance(host) ? type.cast(host) : null;
    }

    public float deltaSeconds() {
        return deltaSeconds;
    }

    /** The environment behind an executor, or null when something else is running the graph. */
    @Nullable
    public static EsScriptEnv of(GraphExecutor executor) {
        return executor.getEnvironment() instanceof EsScriptEnv env ? env : null;
    }
}
