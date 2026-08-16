package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/** Blend Poses by Bool / by Int (design doc 06 §5.4) — selector blends with a timed fade. */
public final class BlendByEditorNodes {

    private BlendByEditorNodes() {
    }

    @NodeAttribute(name = "es.node.blend_bool", group = "pose", graphTypes = AnimGraph.class)
    public static class ByBool extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return "anim.blend_bool";
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            context.addOption("blendTime", TypeHandles.FLOAT).withDefaultValue(0.1f).build();
            context.addOption("resetOnActivation", TypeHandles.BOOL).withDefaultValue(false).build();
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("true", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.literal("True")).build();
            context.addInputPort("false", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.literal("False")).build();
            context.addInputPort("active", TypeHandles.BOOL)
                    .withDisplayName(Component.literal("Active")).withDefaultValue(false).build();
            context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.pose")).build();
        }
    }

    @NodeAttribute(name = "es.node.blend_int", group = "pose", graphTypes = AnimGraph.class)
    public static class ByInt extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return "anim.blend_int";
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            context.addOption("count", TypeHandles.INT).withDefaultValue(2).build();
            context.addOption("blendTime", TypeHandles.FLOAT).withDefaultValue(0.1f).build();
            context.addOption("resetOnActivation", TypeHandles.BOOL).withDefaultValue(false).build();
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            int count = Math.max(1, Math.min(16, readIntOption("count", 2)));
            for (int i = 0; i < count; i++) {
                context.addInputPort("pose" + i, AnimTypeHandles.POSE_LOCAL)
                        .withDisplayName(Component.literal("Pose " + i)).build();
            }
            context.addInputPort("index", TypeHandles.INT)
                    .withDisplayName(Component.literal("Index")).withDefaultValue(0).build();
            context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.pose")).build();
        }
    }
}
