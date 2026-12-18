package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.FittedRows;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * Save / Use Cached Pose (design doc 06 §5.11) — the sanctioned way to fan one pose out to
 * several consumers (pose wires are single-connection). Names are scoped to the graph body
 * they're declared in.
 */
public final class CachedPoseEditorNodes {

    private CachedPoseEditorNodes() {}

    @NodeAttribute(name = "es.node.save_cached_pose", group = "pose", graphTypes = AnimGraph.class)
    public static class Save extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return "anim.save_cached_pose";
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            context.addOption("name", TypeHandles.STRING)
                    .withDefaultValue("Cache")
                    .withDisplayName(Component.translatable("es.node.option.cache_name"))
                    .withConfigurable(FittedRows.STANDARD)
                    .showInInspectorOnly()
                    .build();
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("pose", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.pose"))
                    .build();
            refreshTitle();
        }

        /** The name is a Details row, so the title carries it — a graph has several of these. */
        @Override
        public Component getDisplayName() {
            String name = readStringOption("name", "");
            return name.isEmpty()
                    ? super.getDisplayName()
                    : Component.translatable("es.node.save_cached_pose.named", name);
        }
    }

    @NodeAttribute(name = "es.node.use_cached_pose", group = "pose", graphTypes = AnimGraph.class)
    public static class Use extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return "anim.use_cached_pose";
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            context.addOption("name", TypeHandles.STRING)
                    .withDefaultValue("Cache")
                    .withDisplayName(Component.translatable("es.node.option.cache_name"))
                    .withConfigurable(FittedRows.STANDARD)
                    .showInInspectorOnly()
                    .build();
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.pose"))
                    .build();
            refreshTitle();
        }

        /** The name is a Details row, so the title carries it — a graph has several of these. */
        @Override
        public Component getDisplayName() {
            String name = readStringOption("name", "");
            return name.isEmpty()
                    ? super.getDisplayName()
                    : Component.translatable("es.node.use_cached_pose.named", name);
        }
    }
}
