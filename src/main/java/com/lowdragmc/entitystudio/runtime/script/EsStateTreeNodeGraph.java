package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A state tree node written as a graph</b> — Unreal's Blueprint StateTree nodes (doc 52 §4.1,
 * {@code 52-research/ue-blueprint-nodes.md}): a task, a condition, an evaluator or a consideration, each a kind of graph of
 * its own with its own entries ({@link EsStateTreeNodes}), as Unreal's four Blueprint bases each have their own events.
 * Its variables say what they are to the tree ({@link EsStateTreeVariableDeclarationModel}); the node's own functions —
 * Send Event, Request Transition, Finish Task — are its run's ({@code StateTreeGraphNodeRun}), found only in these graphs.
 *
 * <p>Extends {@link EsScriptGraph} for the reason {@link EsAbilityGraph} gives: the graph model is where KilaGraph's wire
 * rules live. The script library comes along; the entries only a {@code ScriptComponent} runs do not.
 */
public abstract class EsStateTreeNodeGraph extends EsScriptGraph {

    protected EsStateTreeNodeGraph() {
        super();
        EsStateTreeNodes.init();
    }

    /** Which of the four node bases it is. */
    public abstract StateTreeNodeTypes.Kind kind();

    /** Its own kind's entries. */
    protected abstract GraphNodeRegistry ownNodes();

    /** A new graph of {@code kind} — what reads a saved one back. */
    public static Supplier<EsStateTreeNodeGraph> factory(StateTreeNodeTypes.Kind kind) {
        return switch (kind) {
            case TASK -> Task::new;
            case CONDITION -> Condition::new;
            case EVALUATOR -> Evaluator::new;
            case CONSIDERATION -> Consideration::new;
            // Unreal has no Blueprint property function
            case PROPERTY_FUNCTION ->
                throw new IllegalArgumentException("a property function is not written as a graph");
        };
    }

    /** Its kind's nodes, the script's, and KilaGraph's — also the whitelist a saved graph is read against. */
    @Override
    public List<Class<? extends Node>> getSupportNodes() {
        List<Class<? extends Node>> cached = supportNodes;
        if (cached == null) {
            List<Class<? extends Node>> nodes = new ArrayList<>(ownNodes().getNodeClasses());
            nodes.addAll(super.getSupportNodes());
            cached = List.copyOf(nodes);
            supportNodes = cached;
        }
        return cached;
    }

    @Nullable
    private volatile List<Class<? extends Node>> supportNodes;

    /** ⚠️ Every entry only a {@code ScriptComponent} runs is hidden, as in {@link EsAbilityGraph}: nothing runs it here. */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return super.getLibrarySupportNodes().stream()
                .filter(node -> !ScriptHostedEntry.class.isAssignableFrom(node))
                .toList();
    }

    @Override
    protected Class<? extends VariableDeclarationModel> variableDeclarationType() {
        return EsStateTreeVariableDeclarationModel.class;
    }

    /**
     * A state of the tree a node is in — Unreal's {@code FStateTreeStateLink}, what Request Transition is handed: a variable
     * of it is picked on the node in the tree's Details, a graph not knowing the trees it is used in.
     */
    public static final TypeHandle STATE_LINK =
            TypeHandleHelpers.fromType(StateTreeStateLink.class, "State Tree State Link");

    /**
     * What a variable of these graphs can be — so what a property of a node written as one can be, and a tree's parameter
     * bound to it: every script variable's types, a state link and each kind of component. The same for the four kinds.
     */
    public static List<TypeHandle> variableTypes() {
        List<TypeHandle> known = variableTypes;
        if (known == null) {
            known = List.copyOf(
                    factory(StateTreeNodeTypes.Kind.TASK).get().graphModel.getVariableSupportTypes());
            variableTypes = known;
        }
        return known;
    }

    @Nullable
    private static volatile List<TypeHandle> variableTypes;

    /** A state link, and one kind of component — what a Context variable found on the owner is ({@link EsComponentTypeHandles}). */
    @Override
    protected List<TypeHandle> extraVariableTypes() {
        List<TypeHandle> types = new ArrayList<>();
        types.add(STATE_LINK);
        types.addAll(EsComponentTypeHandles.all());
        return types;
    }

    private static GraphNodeRegistry registry(String path, Class<? extends EsStateTreeNodeGraph> graph) {
        return GraphNodeRegistry.create(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, path), graph);
    }

    /** Unreal's {@code UStateTreeTaskBlueprintBase}. */
    public static class Task extends EsStateTreeNodeGraph {
        public static final GraphNodeRegistry NODE_REGISTRY = registry("state_tree_task_graph", Task.class);

        @Override
        public StateTreeNodeTypes.Kind kind() {
            return StateTreeNodeTypes.Kind.TASK;
        }

        @Override
        protected GraphNodeRegistry ownNodes() {
            return NODE_REGISTRY;
        }
    }

    /** Unreal's {@code UStateTreeConditionBlueprintBase}: asked, it answers — a function graph, nothing in it waits. */
    public static class Condition extends EsStateTreeNodeGraph implements EsFunctionGraph {
        public static final GraphNodeRegistry NODE_REGISTRY = registry("state_tree_condition_graph", Condition.class);

        @Override
        public StateTreeNodeTypes.Kind kind() {
            return StateTreeNodeTypes.Kind.CONDITION;
        }

        @Override
        protected GraphNodeRegistry ownNodes() {
            return NODE_REGISTRY;
        }
    }

    /** Unreal's {@code UStateTreeEvaluatorBlueprintBase}. */
    public static class Evaluator extends EsStateTreeNodeGraph {
        public static final GraphNodeRegistry NODE_REGISTRY = registry("state_tree_evaluator_graph", Evaluator.class);

        @Override
        public StateTreeNodeTypes.Kind kind() {
            return StateTreeNodeTypes.Kind.EVALUATOR;
        }

        @Override
        protected GraphNodeRegistry ownNodes() {
            return NODE_REGISTRY;
        }
    }

    /** Unreal's {@code UStateTreeConsiderationBlueprintBase}: asked, it answers — a function graph, as a condition. */
    public static class Consideration extends EsStateTreeNodeGraph implements EsFunctionGraph {
        public static final GraphNodeRegistry NODE_REGISTRY =
                registry("state_tree_consideration_graph", Consideration.class);

        @Override
        public StateTreeNodeTypes.Kind kind() {
            return StateTreeNodeTypes.Kind.CONSIDERATION;
        }

        @Override
        protected GraphNodeRegistry ownNodes() {
            return NODE_REGISTRY;
        }
    }
}
