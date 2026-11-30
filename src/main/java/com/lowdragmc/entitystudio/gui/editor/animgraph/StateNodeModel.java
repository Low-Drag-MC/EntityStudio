package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.lowdraglib2.nodegraphtookit.api.port.PortCapacity;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.Capabilities;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.NodeDefinitionScope;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.network.chat.Component;

/**
 * A State inside a state machine graph (design doc 06 §6.1): a {@link SubgraphNodeModel}
 * whose inner LOCAL graph is the state's ANIMGRAPH body (its Output Pose is the state's pose
 * exit; double-click dives). Fixed transition ports replace variable mirroring — both accept
 * multiple wires (a state can have many incoming and outgoing transitions). The node's name
 * (renamable inline) is the state name. Discriminator {@code es_state}.
 *
 * <p>It also carries the three notifies Unreal's state node does ({@code StateEntered}, {@code StateLeft},
 * {@code StateFullyBlended}) — names, delivered to the Event Graph's On Anim Notify as a transition's are.
 */
public class StateNodeModel extends SubgraphNodeModel {

    @Persisted
    private String enteredNotify = "";

    @Persisted
    private String leftNotify = "";

    @Persisted
    private String fullyBlendedNotify = "";

    public StateNodeModel() {
        // the state machine canvas draws every state at one size, so a Min Width row would do nothing
        setCapability(Capabilities.RESIZABLE, false);
    }

    @Override
    protected void onDefineNode(NodeDefinitionScope<? extends NodeModel> scope) {
        var in = scope.nodeModel.addInputPort("in", AnimTypeHandles.TRANSITION, null, null, null, null, null);
        in.setTitle(Component.translatable("es.node.port.transition_in"));
        in.setPortCapacity(PortCapacity.MULTIPLE);
        var out = scope.nodeModel.addOutputPort("out", AnimTypeHandles.TRANSITION, null, null, null);
        out.setTitle(Component.translatable("es.node.port.transition_out"));
        out.setPortCapacity(PortCapacity.MULTIPLE);
    }

    public String enteredNotify() {
        return enteredNotify;
    }

    public void setEnteredNotify(String name) {
        enteredNotify = name == null ? "" : name;
    }

    public String leftNotify() {
        return leftNotify;
    }

    public void setLeftNotify(String name) {
        leftNotify = name == null ? "" : name;
    }

    public String fullyBlendedNotify() {
        return fullyBlendedNotify;
    }

    public void setFullyBlendedNotify(String name) {
        fullyBlendedNotify = name == null ? "" : name;
    }
}
