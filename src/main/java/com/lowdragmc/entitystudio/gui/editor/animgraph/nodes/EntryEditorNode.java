package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * The fixed entry point of a state machine graph — wire it to the initial state
 * (exactly one outgoing wire; the compiler validates).
 */
@NodeAttribute(name = "es.node.entry", group = "state", graphTypes = AnimStateMachineGraph.class)
public class EntryEditorNode extends AnimEditorNode {

    @Override
    public String irTypeId() {
        return "sm.entry";
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addOutputPort("out", AnimTypeHandles.TRANSITION)
                .withDisplayName(Component.translatable("es.node.port.transition_out"))
                .build();
    }
}
