package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;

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
                ? model.stateTreeUsage : StateTreeProperty.Usage.PARAMETER;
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
}
