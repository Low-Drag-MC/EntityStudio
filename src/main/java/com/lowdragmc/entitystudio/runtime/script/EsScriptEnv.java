package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.script.member.MemberCallScope;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.EvaluationEnvironment;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.kilagraph.graph.exec.GraphExecutor;
import com.lowdragmc.kilagraph.graph.exec.VariableStore;
import java.util.OptionalLong;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * What one run of a prefab script can see: its {@link ScriptContext}.
 *
 * <p>Nodes reach the context through {@link #context()} and the host that started the run through
 * {@link #host(Class)} — the latter is the context's {@link ScriptContext#extra(Class) extra}, kept under its old name
 * because every input node reads it and none of them care what else a context carries. Each node casts to the type it
 * needs and answers its declared default when the cast fails, the same tolerance {@code EsEvalEnvironment} requires:
 * the editor pulls a pin to draw it long before anything is running.
 *
 * <p>It survives into a subgraph, so a function an author factors out still reaches the context. Without that every
 * node one level down would answer zero, silently — the lesson {@code EsEvalEnvironment} records from the Event
 * Graph.
 */
public final class EsScriptEnv extends EvaluationEnvironment implements BindableRunEnvironment, MemberCallScope.Holder {

    @Nullable
    private ScriptContext context;

    /** The run that entered this subgraph, or null for the runner's own. */
    @Nullable
    private final EsScriptEnv parent;

    /** The graph may be shared by many runners ({@link SharedScriptGraphs}): a node's own call state would be theirs. */
    @Nullable
    private MemberCallScope memberCalls;

    /** See {@link EsScriptRunner#onVariableSet}. */
    @Nullable
    private Consumer<String> variableSet;

    public EsScriptEnv() {
        super(new VariableStore(), OptionalLong.empty());
        this.parent = null;
    }

    private EsScriptEnv(VariableStore variables, EsScriptEnv parent) {
        super(variables, parent.seed());
        this.context = parent.context;
        this.parent = parent;
    }

    /** A subgraph's run keeps them with the run that entered it, whose environment is made on every call. */
    @Override
    public MemberCallScope memberCalls() {
        if (parent != null) {
            return parent.memberCalls();
        }
        if (memberCalls == null) {
            memberCalls = new MemberCallScope();
        }
        return memberCalls;
    }

    @Override
    public EvaluationEnvironment createChild(VariableStore childVariables) {
        return new EsScriptEnv(childVariables, this);
    }

    /** Not a subgraph's: its store is its own, and its variables are not the script's. */
    @Override
    public void onVariableSet(String name) {
        if (parent == null && variableSet != null) {
            variableSet.accept(name);
        }
    }

    void listenForVariableSets(@Nullable Consumer<String> listener) {
        variableSet = listener;
    }

    /** Rebinds for one run. Called immediately before {@code executeFrom}; null between runs. */
    public void bind(@Nullable ScriptContext context) {
        this.context = context;
    }

    /** The run's context, or null between runs — which is when the editor draws pins. */
    @Nullable
    public ScriptContext context() {
        return context;
    }

    @Override
    @Nullable
    public ScriptContext scriptContext() {
        return context;
    }

    /** The starting host, as the type a node wants, or null when there is none or it is something else. */
    @Nullable
    public <T> T host(Class<T> type) {
        return context == null ? null : context.extra(type);
    }

    public float deltaSeconds() {
        return context == null ? 0f : context.deltaSeconds();
    }

    /** The environment behind an executor, or null when something else is running the graph. */
    @Nullable
    public static EsScriptEnv of(GraphExecutor executor) {
        return executor.getEnvironment() instanceof EsScriptEnv env ? env : null;
    }

    /**
     * The context behind a node being run, or null — null both while the editor is drawing pins and when something
     * else is running the graph.
     */
    @Nullable
    public static ScriptContext contextOf(ExecContext ctx) {
        return ctx.getExecutor().getEnvironment() instanceof ScriptRunEnvironment run ? run.scriptContext() : null;
    }

    /** {@link #contextOf(ExecContext)} for a pin being evaluated rather than a node being run. */
    @Nullable
    public static ScriptContext contextOf(EvalContext ctx) {
        return ctx.getExecutor().getEnvironment() instanceof ScriptRunEnvironment run ? run.scriptContext() : null;
    }
}
