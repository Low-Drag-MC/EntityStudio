package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.FittedRows;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * Pose Snapshot (doc 56 §20): the pose a script saved by name with Save Pose Snapshot — Unreal's {@code Pose Snapshot}
 * node in its Named Snapshot mode, what a body getting up after lying as a ragdoll blends out of. A name nothing was saved
 * under is the reference pose.
 */
@NodeAttribute(name = "es.node.pose_snapshot", group = "pose", graphTypes = AnimGraph.class)
public class PoseSnapshotEditorNode extends AnimEditorNode {

    public static final String OPTION_SNAPSHOT_NAME = "snapshotName";

    @Override
    public String irTypeId() {
        return NodeTypeIds.POSE_SNAPSHOT;
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        context.addOption(OPTION_SNAPSHOT_NAME, TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.snapshot_name"))
                .withDefaultValue("")
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
    }

    /** The snapshot's name in the title, as UE's node shows it. */
    @Override
    public Component getDisplayName() {
        String name = readStringOption(OPTION_SNAPSHOT_NAME, "");
        return name.isEmpty() ? super.getDisplayName() : Component.translatable("es.node.pose_snapshot.named", name);
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
        refreshTitle();
    }

    @Override
    public List<String> exportedOptions() {
        return List.of(OPTION_SNAPSHOT_NAME);
    }
}
