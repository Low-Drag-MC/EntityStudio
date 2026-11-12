package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTransitionResult;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.NodeFormatting;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateChangeType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphNodeRun;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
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

    private EsStateTreeNodes() {}

    /** Class-load trigger — {@link EsStateTreeNodeGraph}'s constructor calls it. */
    public static void init() {}

    @Nullable
    static StateTreeGraphNodeRun.Call callOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(StateTreeGraphNodeRun.Call.class);
    }

    /** An entry that tells nothing but that it was called. */
    public abstract static class PlainEntry extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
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
            ctx.setOutput(
                    "currentRunStatus", transition == null ? StateTreeRunStatus.UNSET : transition.currentRunStatus);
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
    public static class EnterState extends TransitionEntry {}

    /**
     * <b>Exit State</b> — Unreal's {@code ReceiveExitState}: the state is left. Its waits and timers go after this, and what
     * it bound (⚠️ not Unreal's, doc 52 §4.4.1 deviation 9).
     */
    @NodeAttribute(name = "es_st_exit_state", group = GROUP, graphTypes = EsStateTreeNodeGraph.Task.class)
    public static class ExitState extends TransitionEntry {}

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
            ctx.setOutput(
                    "completionStatus",
                    call == null || call.completionStatus == null ? StateTreeRunStatus.UNSET : call.completionStatus);
            ctx.flow("next");
        }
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

    /**
     * <b>Tick</b> — Unreal's {@code ReceiveLatentTick}: the task's state ticked. A task whose graph has one is ticked
     * every time its tree is, whatever "tick only on events" says.
     */
    @NodeAttribute(name = "es_st_task_tick", group = GROUP, graphTypes = EsStateTreeNodeGraph.Task.class)
    public static class TaskTick extends TickEntry {}

    // ---- an evaluator's ----

    /** <b>Tree Start</b> — Unreal's evaluator {@code ReceiveTreeStart}: the tree started. */
    @NodeAttribute(name = "es_st_tree_start", group = GROUP, graphTypes = EsStateTreeNodeGraph.Evaluator.class)
    public static class TreeStart extends PlainEntry {}

    /**
     * <b>Tree Stop</b> — Unreal's evaluator {@code ReceiveTreeStop}: the tree stopped. Its waits, timers and bindings go
     * after this (⚠️ not Unreal's, doc 52 §4.4.1 deviation 8).
     */
    @NodeAttribute(name = "es_st_tree_stop", group = GROUP, graphTypes = EsStateTreeNodeGraph.Evaluator.class)
    public static class TreeStop extends PlainEntry {}

    /** <b>Tick</b> — Unreal's evaluator {@code ReceiveTick}. */
    @NodeAttribute(name = "es_st_evaluator_tick", group = GROUP, graphTypes = EsStateTreeNodeGraph.Evaluator.class)
    public static class EvaluatorTick extends TickEntry {}

    // ---- the questions ----

    /**
     * <b>Test Condition</b> — Unreal's {@code ReceiveTestCondition}: answer with a {@link ConditionReturn}. Reaching none
     * is false; nothing may wait here (a function, as Unreal's).
     */
    @NodeAttribute(name = "es_st_test_condition", group = GROUP, graphTypes = EsStateTreeNodeGraph.Condition.class)
    public static class TestCondition extends PlainEntry {}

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
                WarnOnce.warn(
                        "state-tree-condition-return-unasked",
                        "a state tree condition's Return Node was reached"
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
    public static class GetScore extends PlainEntry {}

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
                WarnOnce.warn(
                        "state-tree-score-return-unasked",
                        "a state tree consideration's Return Node was reached"
                                + " outside Get Score — it answers nobody there");
                return;
            }
            call.answerScore(ctx.getFloat("returnValue", 0f));
        }
    }

    // ---- every node's ----

    /**
     * <b>Get Description</b> — Unreal's {@code ReceiveGetDescription} ({@code StateTreeNodeBlueprintBase.h:82-84}): what a
     * node of the graph says it does in the tree editor, when its graph's Description is blank; answered by its Return Node.
     * Asked in the editor alone, on the node's properties as edited; {@code Formatting} says whether the answer may be marked
     * up — always Rich Text in our editor, which draws every part in its style.
     */
    @NodeAttribute(
            name = "es_st_get_description",
            group = GROUP,
            graphTypes = {
                EsStateTreeNodeGraph.Task.class,
                EsStateTreeNodeGraph.Condition.class,
                EsStateTreeNodeGraph.Evaluator.class,
                EsStateTreeNodeGraph.Consideration.class
            })
    public static class GetDescription extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** Rich Text: {@code <b>…</>} bold, {@code <s>…</>} subdued, no nesting; Text: as it is. */
        @OutputPort
        public NodeFormatting formatting;

        @Override
        public void execute(ExecContext ctx) {
            StateTreeGraphNodeRun.Call call = callOf(ctx);
            ctx.setOutput("formatting", call == null ? NodeFormatting.RICH_TEXT : call.formatting);
            ctx.flow("next");
        }
    }

    /** <b>Return Node</b> — Get Description's answer. The first one reached answers. */
    @NodeAttribute(
            name = "es_st_description_return",
            group = GROUP,
            graphTypes = {
                EsStateTreeNodeGraph.Task.class,
                EsStateTreeNodeGraph.Condition.class,
                EsStateTreeNodeGraph.Evaluator.class,
                EsStateTreeNodeGraph.Consideration.class
            })
    public static class DescriptionReturn extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;

        @InputPort(display = "es.node.member.return_value")
        public String returnValue;

        @Override
        public void execute(ExecContext ctx) {
            StateTreeGraphNodeRun.Call call = callOf(ctx);
            if (call == null) {
                WarnOnce.warn(
                        "state-tree-description-return-unasked",
                        "a state tree node graph's Return Node of Get"
                                + " Description was reached outside Get Description — it answers nobody there");
                return;
            }
            call.answerDescription(ctx.getInput("returnValue", String.class, ""));
        }
    }

    /**
     * <b>Get Description for</b> a variable — Unreal's {@code UK2Node_StateTreeNodeGetPropertyDescription}
     * ({@code K2Node_StateTreeNodeGetPropertyDescription.cpp:16-93}): pure, its variable picked on the node as Unreal's
     * {@code Variable} member reference is and followed through a rename by its id ({@link SetVarNode}'s two options), its
     * title naming it. It gives where the node's property is bound from in the tree, else the property's value as text —
     * inside Get Description; nothing anywhere else ({@link StateTreeGraphNodeRun#getPropertyDescriptionByPropertyName}).
     * ⚠️ A variable that is not there gives nothing, where Unreal's Blueprint will not compile.
     */
    @NodeAttribute(
            name = "es_st_get_property_description",
            group = GROUP,
            graphTypes = {
                EsStateTreeNodeGraph.Task.class,
                EsStateTreeNodeGraph.Condition.class,
                EsStateTreeNodeGraph.Evaluator.class,
                EsStateTreeNodeGraph.Consideration.class
            })
    public static class GetPropertyDescription extends AnnotatedNode {
        @OutputPort(display = "es.node.member.return_value")
        public String returnValue;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext context) {
            context.addOption(SetVarNode.NAME_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.node.st_get_property_description.variable"))
                    .withDefaultValue("")
                    .withConfigurable((value, type) -> IConfigurable.create(group -> {
                        String current = value.getValue() instanceof String name ? name : "";
                        List<String> names = new ArrayList<>();
                        for (VariableDeclarationModelBase declaration : declarations()) {
                            names.add(declaration.getName());
                        }
                        // one that is gone stays picked, as Set's does, rather than the first standing in for it
                        if (!current.isEmpty() && !names.contains(current)) {
                            names.add(current);
                        }
                        group.addConfigurator(new SelectorConfigurator<>(
                                "es.node.st_get_property_description.variable",
                                () -> current,
                                name -> {
                                    value.setValue(name == null ? "" : name);
                                    remember(name);
                                },
                                "",
                                false,
                                names,
                                Function.identity()));
                    }))
                    .build();
            context.addOption(SetVarNode.UID_OPTION, TypeHandles.STRING)
                    .withDefaultValue("")
                    .withoutConfigurator()
                    .build();
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext context) {
            EsDelegateNodes.retitle(this);
        }

        /** Unreal's title: "Get Description for" the variable's name, or {@code <None>}. */
        @Override
        public Component getDisplayName() {
            VariableDeclarationModelBase declaration = declaration();
            String name =
                    declaration != null ? declaration.getName() : optionValue(SetVarNode.NAME_OPTION, String.class, "");
            return Component.translatable(
                    "es.node.st_get_property_description.title",
                    name.isEmpty()
                            ? Component.translatable("es.node.st_get_property_description.none")
                            : Component.literal(name));
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            String said = "";
            if (context != null && context.latent() instanceof StateTreeGraphNodeRun run) {
                String uid = ctx.getOption(SetVarNode.UID_OPTION, String.class, "");
                String property = run.propertyOf(
                        uid.isEmpty() ? null : UUID.fromString(uid),
                        ctx.getOption(SetVarNode.NAME_OPTION, String.class, ""));
                said = property == null ? "" : run.getPropertyDescriptionByPropertyName(property);
            }
            ctx.setOutput("returnValue", said);
        }

        private List<VariableDeclarationModelBase> declarations() {
            var model = getNodeModel();
            return model == null || model.getGraphModel() == null
                    ? List.of()
                    : model.getGraphModel().getGraphVariableModels();
        }

        /** The variable it points at: by its id, else by its name. */
        @Nullable
        private VariableDeclarationModelBase declaration() {
            String uid = optionValue(SetVarNode.UID_OPTION, String.class, "");
            String name = optionValue(SetVarNode.NAME_OPTION, String.class, "");
            for (VariableDeclarationModelBase declaration : declarations()) {
                if (!uid.isEmpty() && uid.equals(declaration.getUid().toString())) {
                    return declaration;
                }
            }
            for (VariableDeclarationModelBase declaration : declarations()) {
                if (!name.isEmpty() && name.equals(declaration.getName())) {
                    return declaration;
                }
            }
            return null;
        }

        /** A name picked: the id of the variable it is kept beside it, which a rename does not change. */
        private void remember(@Nullable String name) {
            if (!(getNodeModel() instanceof NodeModel node) || name == null) {
                return;
            }
            for (VariableDeclarationModelBase declaration : declarations()) {
                if (name.equals(declaration.getName())) {
                    for (var option : node.getNodeOptions()) {
                        var constant = option.id.equals(SetVarNode.UID_OPTION)
                                ? node.getInputConstantsById().get(option.portModel.getUniqueName())
                                : null;
                        if (constant != null) {
                            constant.setValue(declaration.getUid().toString());
                        }
                    }
                    return;
                }
            }
        }
    }
}
