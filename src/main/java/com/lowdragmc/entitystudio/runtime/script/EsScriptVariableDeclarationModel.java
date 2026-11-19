package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.List;

/**
 * A prefab script's variable, plus whether clients are sent it ({@link VariableReplication}), carried out by
 * {@link ReplicatedScriptVariables}.
 */
public class EsScriptVariableDeclarationModel extends VariableDeclarationModel {

    @Persisted
    private VariableReplication replication = VariableReplication.NONE;

    /** {@link VariableReplication#NONE} too for a type with no form to send, whatever was picked before it changed. */
    public static VariableReplication replicationOf(VariableDeclarationModelBase declaration) {
        return declaration instanceof EsScriptVariableDeclarationModel model
                        && model.replication != null
                        && ReplicatedScriptVariables.canReplicate(declaration)
                ? model.replication
                : VariableReplication.NONE;
    }

    /** @return false when the declaration cannot carry it */
    public static boolean setReplication(VariableDeclarationModelBase declaration, VariableReplication replication) {
        if (!(declaration instanceof EsScriptVariableDeclarationModel model)) {
            return false;
        }
        model.replication = replication == null ? VariableReplication.NONE : replication;
        model.onValueChanged();
        return true;
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        if (!ReplicatedScriptVariables.canReplicate(this)) {
            return;
        }
        SelectorConfigurator<VariableReplication> row = new SelectorConfigurator<>(
                "es.script.variable.replication",
                () -> replicationOf(this),
                value -> setReplication(this, value),
                VariableReplication.NONE,
                true,
                List.of(VariableReplication.values()),
                EnumAccessor::getEnumDisplayKey);
        row.setTips("es.script.variable.replication.tips");
        row.setId("es_script_variable_replication");
        father.addConfigurators(row);
    }
}
