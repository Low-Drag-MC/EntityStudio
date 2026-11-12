package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * The two Apply Additive nodes — design doc 30 §3.3, Unreal's {@code Apply Additive} and
 * {@code Apply Mesh Space Additive}.
 *
 * <p>Two node types rather than one with a checkbox, because that is how the author's asset is
 * marked: a clip is authored as a local-space additive or as a rotation offset (doc 30 §2.2), and a
 * node that quietly applied the wrong one would look like a rig with a broken shoulder. Unreal
 * splits them for the same reason.
 */
public final class ApplyAdditiveEditorNodes {

    private ApplyAdditiveEditorNodes() {}

    private abstract static class Base extends AnimEditorNode {
        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("base", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.base"))
                    .build();
            context.addInputPort("additive", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.additive"))
                    .build();
            // 1 rather than a blend's 0: an additive with nothing wired to its alpha is meant to be on
            context.addInputPort("alpha", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.alpha"))
                    .withDefaultValue(1f)
                    .build();
            context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.pose"))
                    .build();
        }
    }

    /** Adds joint-local deltas onto the base pose. */
    @NodeAttribute(name = "es.node.apply_additive", group = "pose", graphTypes = AnimGraph.class)
    public static class Local extends Base {
        @Override
        public String irTypeId() {
            return NodeTypeIds.APPLY_ADDITIVE;
        }
    }

    /** Adds mesh-space rotation deltas onto the base pose — what an aim offset's clips carry. */
    @NodeAttribute(name = "es.node.apply_mesh_space_additive", group = "pose", graphTypes = AnimGraph.class)
    public static class MeshSpace extends Base {
        @Override
        public String irTypeId() {
            return NodeTypeIds.APPLY_MESH_SPACE_ADDITIVE;
        }
    }
}
