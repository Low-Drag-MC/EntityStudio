package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.List;
import java.util.Locale;

/**
 * A state tree node graph's variable, <b>plus what it is to the tree</b> — Input, Output, Context or Parameter: what Unreal
 * reads from a Blueprint variable's {@code Category} text ({@code StateTreePropertyBindings.cpp:35-68}, doc 52 §4.1). Kept
 * as a setting of the variable rather than its category's words; the tree shows it as a node property, binds to it and
 * from it ({@code StateTreeGraphNodes}). Whether a Parameter is shown in the tree is the variable's being exposed — Unreal's
 * "Instance Editable".
 *
 * <p>Persisted by {@code PersistedParser} with the rest of the declaration, as the Event Graph's
 * {@code EsVariableDeclarationModel} keeps its {@code replicated}.
 */
public class EsStateTreeVariableDeclarationModel extends VariableDeclarationModel {

    @Persisted
    private StateTreeProperty.Usage stateTreeUsage = StateTreeProperty.Usage.PARAMETER;

    /** What {@code declaration} is to the tree: a Parameter for one that cannot say. */
    public static StateTreeProperty.Usage usageOf(VariableDeclarationModelBase declaration) {
        return declaration instanceof EsStateTreeVariableDeclarationModel model && model.stateTreeUsage != null
                ? model.stateTreeUsage
                : StateTreeProperty.Usage.PARAMETER;
    }

    /** @return false when the declaration cannot carry it */
    public static boolean setUsage(VariableDeclarationModelBase declaration, StateTreeProperty.Usage usage) {
        if (!(declaration instanceof EsStateTreeVariableDeclarationModel model)) {
            return false;
        }
        model.stateTreeUsage = usage;
        model.onValueChanged();
        return true;
    }

    /**
     * What a variable may be to the tree in a graph of {@code kind} — Unreal's categories in its order: an Output only in a
     * task's or an evaluator's, the two bases Unreal gives that category to.
     */
    public static List<StateTreeProperty.Usage> usagesFor(StateTreeNodeTypes.Kind kind) {
        return kind == StateTreeNodeTypes.Kind.TASK || kind == StateTreeNodeTypes.Kind.EVALUATOR
                ? List.of(
                        StateTreeProperty.Usage.INPUT,
                        StateTreeProperty.Usage.PARAMETER,
                        StateTreeProperty.Usage.OUTPUT,
                        StateTreeProperty.Usage.CONTEXT)
                : List.of(
                        StateTreeProperty.Usage.INPUT,
                        StateTreeProperty.Usage.PARAMETER,
                        StateTreeProperty.Usage.CONTEXT);
    }

    /** The Default Value rows, and under them what the variable is to the tree — the row Unreal's Category is. */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        if (!(getGraphModel() instanceof CustomGraphModelImpl model
                && model.getGraph() instanceof EsStateTreeNodeGraph graph)) {
            return;
        }
        SelectorConfigurator<StateTreeProperty.Usage> usage = new SelectorConfigurator<>(
                "es.state_tree_node.variable.usage",
                () -> usageOf(this),
                value -> setUsage(this, value == null ? StateTreeProperty.Usage.PARAMETER : value),
                StateTreeProperty.Usage.PARAMETER,
                true,
                usagesFor(graph.kind()),
                value -> "es.state_tree_node.usage." + value.name().toLowerCase(Locale.ROOT));
        usage.setTips("es.state_tree_node.variable.usage.tips");
        usage.setId("es_st_node_variable_usage");
        father.addConfigurators(usage);
    }
}
