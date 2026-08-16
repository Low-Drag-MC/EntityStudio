package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/** Two-way pose blend: {@code lerp(A, B, alpha)}; the inactive extreme's time freezes. */
@NodeAttribute(name = "es.node.blend", group = "pose", graphTypes = AnimGraph.class)
public class BlendEditorNode extends AnimEditorNode {

    @Override
    public String irTypeId() {
        return "anim.blend";
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("a", AnimTypeHandles.POSE_LOCAL).withDisplayName(Component.literal("A")).build();
        context.addInputPort("b", AnimTypeHandles.POSE_LOCAL).withDisplayName(Component.literal("B")).build();
        context.addInputPort("alpha", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.alpha"))
                .withDefaultValue(0f)
                .build();
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
    }
}
