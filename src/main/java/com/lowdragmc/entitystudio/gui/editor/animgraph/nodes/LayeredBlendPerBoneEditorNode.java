package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * Per-bone layered blend (Unreal branch-filter semantics). {@code layers} drives the dynamic
 * blendN/weightN port pairs. Branch filters are written in the {@code filters} option, one
 * layer per ';'-separated segment, entries as {@code bone:depth} (depth 0 = include subtree,
 * -1 = exclude), e.g. {@code "arm_l:0, arm_r:0; head:0"} — the front-end parses this into
 * the IR's per-layer bone/depth arrays.
 */
@NodeAttribute(name = "es.node.layered_blend_per_bone", group = "pose", graphTypes = AnimGraph.class)
public class LayeredBlendPerBoneEditorNode extends AnimEditorNode {

    @Override
    public String irTypeId() {
        return "anim.layered_blend_per_bone";
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        context.addOption("layers", TypeHandles.INT).withDefaultValue(1).build();
        context.addOption("filters", TypeHandles.STRING).withDefaultValue("").build();
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("base", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.base"))
                .build();
        int layers = Math.max(1, Math.min(8, readIntOption("layers", 1)));
        for (int i = 0; i < layers; i++) {
            context.addInputPort("blend" + i, AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.literal("Blend " + i))
                    .build();
            context.addInputPort("weight" + i, TypeHandles.FLOAT)
                    .withDisplayName(Component.literal("Weight " + i))
                    .withDefaultValue(1f)
                    .build();
        }
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
    }
}
