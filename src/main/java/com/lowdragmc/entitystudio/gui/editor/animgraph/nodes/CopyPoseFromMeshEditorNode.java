package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.FittedRows;
import com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * Copy Pose From Mesh (doc 76 §10.5): another rig's pose this frame, by joint name, for more nodes to run over. Unreal's
 * node of the same name, its options in its order.
 */
@NodeAttribute(name = "es.node.copy_pose_from_mesh", group = "pose", graphTypes = AnimGraph.class)
public class CopyPoseFromMeshEditorNode extends AnimEditorNode {

    public static final String USE_ATTACHED_PARENT = "useAttachedParent";
    public static final String COPY_CURVES = "copyCurves";
    public static final String USE_MESH_POSE = "useMeshPose";
    public static final String ROOT_BONE_TO_COPY = "rootBoneToCopy";

    @Override
    public String irTypeId() {
        return NodeTypeIds.COPY_POSE_FROM_MESH;
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        bool(context, USE_ATTACHED_PARENT, "es.node.option.use_attached_parent");
        bool(context, COPY_CURVES, "es.node.option.copy_curves");
        bool(context, USE_MESH_POSE, "es.node.option.use_mesh_pose");
        context.addOption(ROOT_BONE_TO_COPY, AnimTypeHandles.BONE)
                .withDisplayName(Component.translatable("es.node.option.root_bone_to_copy"))
                .withCodec(BoneName.CODEC)
                .withDefaultValue(BoneName.EMPTY)
                .withConfigurable(FittedRows.of(
                        (value, type) -> IConfigurable.create(group -> group.addConfigurator(new BoneNameConfigurator(
                                        "",
                                        () -> value.getValue() instanceof BoneName bone ? bone.name() : "",
                                        name -> value.setValue(BoneName.of(name)),
                                        true)
                                .checkAgainst(this::previewSkeleton)))))
                .showInInspectorOnly()
                .build();
    }

    private static void bool(IOptionDefinitionContext context, String id, String label) {
        context.addOption(id, TypeHandles.BOOL)
                .withDisplayName(Component.translatable(label))
                .withDefaultValue(false)
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("source", EsScriptTypeHandles.COMPONENT)
                .withDisplayName(Component.translatable("es.node.port.source_mesh"))
                .build();
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
    }

    @Override
    public List<String> exportedOptions() {
        return List.of(USE_ATTACHED_PARENT, COPY_CURVES, USE_MESH_POSE, ROOT_BONE_TO_COPY);
    }

    @Override
    public List<BoneRef> boneReferences() {
        return List.of(
                new BoneRef(ROOT_BONE_TO_COPY, "es.node.option.root_bone_to_copy", boneOption(ROOT_BONE_TO_COPY)));
    }
}
