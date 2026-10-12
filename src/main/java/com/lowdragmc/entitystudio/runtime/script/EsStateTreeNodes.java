package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTransitionResult;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateChangeType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphNodeRun;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where a state tree node graph is entered</b> — Unreal's Blueprint StateTree node events
 * ({@code 52-research/ue-blueprint-nodes.md} §2): a task's Enter State, Exit State, State Completed and Tick; a condition's
 * Test Condition and an evaluator's Tree Start, Tree Stop and Tick; a consideration's Get Score — the two questions answered
 * by a Return node. Each is declared against its own kind of graph ({@link EsStateTreeNodeGraph}), as each Blueprint base
 * has its own events; a graph without one of them is never called for it.
 */
public final class EsStateTreeNodes {

    public static final String GROUP = "es_state_tree_node_graph";

    private EsStateTreeNodes() {
    }

    /** Class-load trigger — {@link EsStateTreeNodeGraph}'s constructor calls it. */
    public static void init() {
    }

    @Nullable
    static StateTreeGraphNodeRun.Call callOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(StateTreeGraphNodeRun.Call.class);
    }

    /** What a transition entry tells: the transition's change type, the tree's status as it was asked for, its priority. */
    public abstract static class TransitionEntry extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** Changed: a new instance of the state; Sustained: the state stays and is selected again. */
        @OutputPort
        public StateChangeType changeType;
        /** The tree's last tick status when the transition was asked for. */
        @OutputPort
        public StateTreeRunStatus currentRunStatus;
        @OutputPort
        public TransitionPriority priority;

        @Override
        public void execute(ExecContext ctx) {
            StateTreeGraphNodeRun.Call call = callOf(ctx);
            StateTreeTransitionResult transition = call == null ? null : call.transition;
            ctx.setOutput("changeType", transition == null ? StateChangeType.NONE : transition.changeType);
            ctx.setOutput("currentRunStatus", transition == null ? StateTreeRunStatus.UNSET : transition.currentRunStatus);
            ctx.setOutput("priority", transition == null ? TransitionPriority.NONE : transition.priority);
            ctx.flow("next");
        }
    }

    // ---- a task's ----

    /**
     * <b>Enter State</b> — Unreal's {@code ReceiveLatentEnterState}: the task's state was entered (or selected again,
     * if the task asks for that). Waits may follow; the task runs until {@code Finish Task}.
     */
    @NodeAttribute(name = "es_st_enter_state", group = GROUP, graphTypes = EsStateTreeNodeGraph.Task.class)
    public static class EnterState extends TransitionEntry {
    }

    /** <b>Exit State</b> — Unreal's {@code ReceiveExitState}: the state is left. Its waits and timers go after this. */
    @NodeAttribute(name = "es_st_exit_state", group = GROUP, graphTypes = EsStateTreeNodeGraph.Task.class)
    public static class ExitState extends TransitionEntry {
    }

    /** <b>State Completed</b> — Unreal's {@code ReceiveStateCompleted}: the active states completed with this status. */
    @NodeAttribute(name = "es_st_state_completed", group = GROUP, graphTypes = EsStateTreeNodeGraph.Task.class)
    public static class StateCompleted extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public StateTreeRunStatus completionStatus;

        @Override
        public void execute(ExecContext ctx) {
            StateTreeGraphNodeRun.Call call = callOf(ctx);
            ctx.setOutput("completionStatus", call == null || call.completionStatus == null ? StateTreeRunStatus.UNSET
                    : call.completionStatus);
            ctx.flow("next");
        }
    }

    /**
     * <b>Tick</b> — Unreal's {@code ReceiveLatentTick}: the task's state ticked. A task whose graph has one is ticked
     * every time its tree is, whatever "tick only on events" says.
     */
    @NodeAttribute(name = "es_st_tick", group = GROUP, graphTypes = EsStateTreeNodeGraph.Task.class)
    public static class TaskTick extends TickEntry {
    }

    /** What a Tick tells: the seconds since the last. */
    public abstract static class TickEntry extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public float deltaTime;

        @Override
        public void execute(ExecContext ctx) {
            StateTreeGraphNodeRun.Call call = callOf(ctx);
            ctx.setOutput("deltaTime", call == null ? 0.0f : call.deltaTime);
            ctx.flow("next");
        }
    }

    // ---- an evaluator's ----

    /** <b>Tree Start</b> — Unreal's evaluator {@code ReceiveTreeStart}: the tree started. */
    @NodeAttribute(name = "es_st_tree_start", group = GROUP, graphTypes = EsStateTreeNodeGraph.Evaluator.class)
    public static class TreeStart extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
    }

    /** <b>Tree Stop</b> — Unreal's evaluator {@code ReceiveTreeStop}: the tree stopped. Its waits are not let go. */
    @NodeAttribute(name = "es_st_tree_stop", group = GROUP, graphTypes = EsStateTreeNodeGraph.Evaluator.class)
    public static class TreeStop extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
    }

    /** <b>Tick</b> — Unreal's evaluator {@code ReceiveTick}. */
    @NodeAttribute(name = "es_st_evaluator_tick", group = GROUP, graphTypes = EsStateTreeNodeGraph.Evaluator.class)
    public static class EvaluatorTick extends TickEntry {
    }

    // ---- the questions ----

    /**
     * <b>Test Condition</b> — Unreal's {@code ReceiveTestCondition}: answer with a {@link ConditionReturn}. Reaching none
     * is false; nothing may wait here (a function, as Unreal's).
     */
    @NodeAttribute(name = "es_st_test_condition", group = GROUP, graphTypes = EsStateTreeNodeGraph.Condition.class)
    public static class TestCondition extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
    }

    /** <b>Return Node</b> — Test Condition's answer. The first one reached answers; the flow is not stopped there. */
    @NodeAttribute(name = "es_st_condition_return", group = GROUP, graphTypes = EsStateTreeNodeGraph.Condition.class)
    public static class ConditionReturn extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort(display = "es.node.member.return_value")
        public boolean returnValue;

        @Override
        public void execute(ExecContext ctx) {
            StateTreeGraphNodeRun.Call call = callOf(ctx);
            if (call == null) {
                WarnOnce.warn("state-tree-condition-return-unasked", "a state tree condition's Return Node was reached"
                        + " outside Test Condition — it answers nobody there");
                return;
            }
            call.answerCondition(ctx.getBool("returnValue", false));
        }
    }

    /**
     * <b>Get Score</b> — Unreal's {@code ReceiveGetScore}: answer with a {@link ScoreReturn}; the tree holds the score to
     * 0–1. Reaching none is 0.
     */
    @NodeAttribute(name = "es_st_get_score", group = GROUP, graphTypes = EsStateTreeNodeGraph.Consideration.class)
    public static class GetScore extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
    }

    /** <b>Return Node</b> — Get Score's answer. The first one reached answers. */
    @NodeAttribute(name = "es_st_score_return", group = GROUP, graphTypes = EsStateTreeNodeGraph.Consideration.class)
    public static class ScoreReturn extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort(display = "es.node.member.return_value")
        public float returnValue;

        @Override
        public void execute(ExecContext ctx) {
            StateTreeGraphNodeRun.Call call = callOf(ctx);
            if (call == null) {
                WarnOnce.warn("state-tree-score-return-unasked", "a state tree consideration's Return Node was reached"
                        + " outside Get Score — it answers nobody there");
                return;
            }
            call.answerScore(ctx.getFloat("returnValue", 0f));
        }
    }
}
