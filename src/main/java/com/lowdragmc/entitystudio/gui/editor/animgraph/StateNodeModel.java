package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.lowdraglib2.nodegraphtookit.api.port.PortCapacity;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.NodeDefinitionScope;
import net.minecraft.network.chat.Component;

/**
 * A State inside a state machine graph (design doc 06 §6.1): a {@link SubgraphNodeModel}
 * whose inner LOCAL graph is the state's ANIMGRAPH body (its Output Pose is the state's pose
 * exit; double-click dives). Fixed transition ports replace variable mirroring — both accept
 * multiple wires (a state can have many incoming and outgoing transitions). The node's name
 * (renamable inline) is the state name. Discriminator {@code es_state}.
 */
public class StateNodeModel extends SubgraphNodeModel {

    @Override
    protected void onDefineNode(NodeDefinitionScope<? extends NodeModel> scope) {
        var in = scope.nodeModel.addInputPort("in", AnimTypeHandles.TRANSITION, null, null, null, null, null);
        in.setTitle(Component.translatable("es.node.port.transition_in"));
        in.setPortCapacity(PortCapacity.MULTIPLE);
        var out = scope.nodeModel.addOutputPort("out", AnimTypeHandles.TRANSITION, null, null, null);
        out.setTitle(Component.translatable("es.node.port.transition_out"));
        out.setPortCapacity(PortCapacity.MULTIPLE);
    }
}
