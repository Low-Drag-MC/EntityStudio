package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.FittedRows;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * Make Dynamic Additive: {@code source - base}, turning two ordinary poses into a delta: Unreal's
 * {@code Make Dynamic Additive} ({@code FAnimNode_MakeDynamicAdditive}). Design doc 30 §3.3.
 *
 * <p>The {@code meshSpace} option decides which kind of delta comes out, and therefore which Apply
 * node it belongs under; a mismatch is reported at bind time.
 */
@NodeAttribute(name = "es.node.make_dynamic_additive", group = "pose", graphTypes = AnimGraph.class)
public class MakeDynamicAdditiveEditorNode extends AnimEditorNode {

    @Override
    public String irTypeId() {
        return NodeTypeIds.MAKE_DYNAMIC_ADDITIVE;
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        context.addOption("meshSpace", TypeHandles.BOOL)
                .withDisplayName(Component.translatable("es.node.option.mesh_space"))
                .withDefaultValue(false)
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("base", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.base"))
                .build();
        context.addInputPort("source", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.source"))
                .build();
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.additive"))
                .build();
    }
}
