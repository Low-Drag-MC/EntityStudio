package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * The fixed root of every ANIMGRAPH graph — also the pose exit of a state's body
 * (design doc 06 §5.1). Created automatically; not offered for manual placement beyond that
 * (duplicates are a compile error).
 */
@NodeAttribute(name = "es.node.output_pose", group = "pose", graphTypes = AnimGraph.class)
public class OutputPoseEditorNode extends AnimEditorNode {

    @Override
    public String irTypeId() {
        return "anim.output_pose";
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("result", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.result"))
                .build();
    }
}
