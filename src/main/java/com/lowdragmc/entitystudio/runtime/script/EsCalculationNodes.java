package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.effects.ExecutionContext;
import com.lowdragmc.entitystudio.core.effects.ExecutionOutput;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where a damage formula begins</b> (doc 33 §4.3). What it reads of the two bodies and what it writes back are
 * {@link ExecutionContext}'s and {@link ExecutionOutput}'s script functions (doc 47) — the same Java the executions
 * that ship ({@code es:damage_execution}, {@code es:vanilla_armor_execution}) call, so the built-ins stay readable as
 * worked examples of what a graph is allowed to do.
 *
 * <p>⚠️ Declared against {@link EsCalculationGraph} only. A formula's entry in a character script has no execution to
 * be run by, and a node that compiles, runs and does nothing is the failure this layer is least able to afford.
 */
public final class EsCalculationNodes {

    public static final String GROUP = "es_calculation_graph";

    private EsCalculationNodes() {
    }

    /** Class-load trigger — {@link EsCalculationGraph}'s constructor calls it. */
    public static void init() {
    }

    /**
     * <b>What one run of a calculation is handed.</b> Put on the run as its {@code extra}, because a
     * calculation has no owner, no component and no body — {@link ScriptContext#standalone} is the
     * whole of its world.
     */
    public record Run(ExecutionContext context, ExecutionOutput output) {
    }

    @Nullable
    static Run runOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(Run.class);
    }

    /**
     * <b>Event Calculate</b> — where a formula begins. Unreal's {@code Event Execute}.
     *
     * <p>⚠️ It runs <b>to completion, now</b>. There is no waiting in a calculation: the engine is
     * part-way through applying a gameplay effect and is going to read the answer as soon as this
     * returns. A {@code Delay} dropped in here would return control with nothing written, and the
     * hit would land for zero.
     */
    @NodeAttribute(name = "es_calculate", group = GROUP, graphTypes = EsCalculationGraph.class)
    public static class OnCalculate extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** The effect's level — the same number every scalable magnitude in it reads. */
        @OutputPort(display = "es.pin.level")
        public int level;
        /** How many stacks are on the body. ⚠️ The engine scales the output by this unless you say not to. */
        @OutputPort
        public int stacks;

        @Override
        public void execute(ExecContext ctx) {
            Run run = runOf(ctx);
            ctx.setOutput("level", run == null ? 1 : run.context().level());
            ctx.setOutput("stacks", run == null ? 1 : run.context().stacks());
            ctx.flow("next");
        }
    }
}
