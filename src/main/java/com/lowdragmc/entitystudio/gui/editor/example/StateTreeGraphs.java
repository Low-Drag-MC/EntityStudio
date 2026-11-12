package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeGraphNodeResource;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeNodeGraphCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeVariableDeclarationModel;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphCondition;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphEvaluator;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphNodeRun;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphSignature;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphTask;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeNodeGraphSettings;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>State tree node graphs drawn in code</b> — a task, a condition or an evaluator written as a node graph
 * ({@code es_state_tree_node}), what an author draws in its editor (Unreal's Blueprint StateTree task, condition and
 * evaluator) — and their places in a tree.
 */
final class StateTreeGraphs {

    private StateTreeGraphs() {}

    /** A node graph of {@code kind} as its asset holds it: what {@code build} draws on it, its settings as {@code set} leaves them. */
    static CompoundTag nodeGraph(
            StateTreeNodeTypes.Kind kind,
            Consumer<CustomGraphModelImpl> build,
            Consumer<StateTreeNodeGraphSettings> set) {
        EsStateTreeNodeGraph graph = EsStateTreeNodeGraph.factory(kind).get();
        build.accept(graph.graphModel);
        StateTreeNodeGraphSettings settings = new StateTreeNodeGraphSettings();
        settings.base = kind;
        set.accept(settings);
        return StateTreeNodeGraphCodec.write(graph.graphModel.serializeNBT(Platform.getFrozenRegistry()), settings);
    }

    static CompoundTag nodeGraph(StateTreeNodeTypes.Kind kind, Consumer<CustomGraphModelImpl> build) {
        return nodeGraph(kind, build, settings -> {});
    }

    /** Writes {@code graph} as {@code name} in {@code folder}; its ref. */
    static String write(String folder, String name, CompoundTag graph) {
        return ComboGraphs.write(StateTreeGraphNodeResource.INSTANCE, folder, name, graph);
    }

    /**
     * A variable the tree sees as {@code usage} — an Input, a Parameter, an Output or a Context. A Parameter is Instance
     * Editable: each node placed sets its own, in the tree's editor too.
     */
    static VariableDeclarationModelBase variable(
            CustomGraphModelImpl model,
            String name,
            Class<?> type,
            @Nullable Object value,
            StateTreeProperty.Usage usage) {
        var declaration = (VariableDeclarationModelBase) model.createVariable(name, type, value, VariableKind.LOCAL);
        if (!EsStateTreeVariableDeclarationModel.setUsage(declaration, usage)) {
            throw new IllegalStateException("a state tree node graph's variable cannot say what it is to the tree");
        }
        if (usage == StateTreeProperty.Usage.PARAMETER) {
            declaration.setScope(VariableScope.EXPOSED);
        }
        return declaration;
    }

    /** The same, of a type with no class of its own — a tag, a tag container ({@code EsTagTypeHandles}). */
    static VariableDeclarationModelBase variable(
            CustomGraphModelImpl model, String name, TypeHandle type, StateTreeProperty.Usage usage) {
        VariableDeclarationModelBase declaration = variable(model, name, String.class, "", usage);
        declaration.setDataTypeHandle(type);
        return declaration;
    }

    /** A read of {@code variable}, wired into {@code to}'s {@code port}. */
    static void readInto(
            CustomGraphModelImpl model,
            VariableDeclarationModelBase variable,
            NodeModel to,
            String port,
            float x,
            float y) {
        var read = model.createVariableNode(variable, new Vector2f(x, y), null, null);
        model.createWire(GraphAuthoring.port(to, port, true), read.getOutputPort());
    }

    /** {@code variable} set to what {@code from}'s {@code fromPort} gives, after {@code after}'s {@code afterPort}. */
    static NodeModel set(
            CustomGraphModelImpl model,
            NodeModel after,
            String afterPort,
            String variable,
            NodeModel from,
            String fromPort,
            float x,
            float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", variable);
        GraphAuthoring.wire(model, after, afterPort, set, "trigger");
        GraphAuthoring.wire(model, from, fromPort, set, "value");
        return set;
    }

    /** {@code variable} set to the constant {@code value}, after {@code after}'s {@code afterPort}. */
    static NodeModel set(
            CustomGraphModelImpl model,
            NodeModel after,
            String afterPort,
            String variable,
            Object value,
            float x,
            float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", variable);
        GraphAuthoring.wire(model, after, afterPort, set, "trigger");
        GraphAuthoring.setInputConstant(set, "value", value);
        return set;
    }

    /** Finish Task, {@code succeeded} or not, after {@code after}'s {@code port}. */
    static NodeModel finish(
            CustomGraphModelImpl model, NodeModel after, String port, boolean succeeded, float x, float y) {
        NodeModel finish = GraphAuthoring.addFunction(
                model, StateTreeGraphNodeRun.TaskRun.class, "finishTask", new Vector2f(x, y));
        GraphAuthoring.setInputConstant(finish, "succeeded", succeeded);
        GraphAuthoring.wire(model, after, port, finish, "trigger");
        return finish;
    }

    /**
     * {@code node} given the data {@code graph} declares — what the State Tree editor does as the node is placed — with
     * {@code parameters} set on it.
     */
    static <T extends StateTreeNodeBase> StateTreeEditorNode<T> placed(
            StateTreeEditorNode<T> node, CompoundTag graph, Consumer<StateTreePropertyBag> parameters) {
        StateTreeGraphSignature signature = StateTreeGraphSignature.of(graph);
        if (signature == null) {
            throw new IllegalStateException("a state tree node graph that cannot be read");
        }
        StateTreePropertyBag bag = signature.layout().newInstance();
        parameters.accept(bag);
        node.setInstanceData(bag);
        return node;
    }

    static StateTreeGraphTask task(String ref) {
        StateTreeGraphTask task = new StateTreeGraphTask();
        task.graph = AssetRef.of(ref);
        return task;
    }

    static StateTreeGraphCondition condition(String ref) {
        StateTreeGraphCondition condition = new StateTreeGraphCondition();
        condition.graph = AssetRef.of(ref);
        return condition;
    }

    static StateTreeGraphEvaluator evaluator(String ref) {
        StateTreeGraphEvaluator evaluator = new StateTreeGraphEvaluator();
        evaluator.graph = AssetRef.of(ref);
        return evaluator;
    }
}
