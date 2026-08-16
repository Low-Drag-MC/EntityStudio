package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.NodeDefinitionScope;
import net.minecraft.network.chat.Component;

/**
 * The State Machine node inside an ANIMGRAPH graph (design doc 06 §5.8): a
 * {@link SubgraphNodeModel} whose inner LOCAL graph is an {@link AnimStateMachineGraph}
 * (double-click dives via the framework's SubgraphNodeElement). Instead of variable-mirrored
 * ports it exposes a single fixed {@code pose} output. Serialized with the discriminator
 * {@code es_state_machine} (see {@link AnimGraphModel}).
 */
public class StateMachineNodeModel extends SubgraphNodeModel {

    @Override
    protected void onDefineNode(NodeDefinitionScope<? extends NodeModel> scope) {
        // no variable mirroring — the fixed pose output is the node's only port
        var pose = scope.nodeModel.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL, null, null, null);
        pose.setTitle(Component.translatable("es.node.port.pose"));
    }
}
