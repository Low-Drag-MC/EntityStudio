package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * Aim Offset: a blend space whose samples are <b>mesh-space rotation additives</b>, applied on top
 * of a base pose — Unreal's {@code Rotation Offset Blend Space}
 * ({@code AnimNode_RotationOffsetBlendSpace.cpp:40-68}). Design doc 30 §3.3.
 *
 * <p>One authored node for what is, underneath, a Blend Space Player wired into an Apply Mesh Space
 * Additive — which an author may equally build by hand. It exists because "aim offset" is the thing
 * people mean, and because a node that says so can have its samples checked: a blend space of
 * ordinary clips plugged in here is reported at bind time rather than silently adding absolute poses
 * to the character.
 *
 * <p>⚠️ <b>Not a separate asset type</b>, unlike Unreal's {@code UAimOffsetBlendSpace}. Our
 * {@code es_blendspace} already has the editor and the sample grid; Unreal's second class exists
 * mostly so its editor can validate the samples, and we do that from the node instead (doc 30 §3.3).
 */
@NodeAttribute(name = "es.node.aim_offset", group = "pose", graphTypes = AnimGraph.class)
public class AimOffsetEditorNode extends AnimEditorNode {

    @Override
    public String irTypeId() {
        return NodeTypeIds.AIM_OFFSET;
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        context.addOption("blendSpace", TypeHandles.STRING).withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> PinnableOptions.withPin(this, "blendSpace",
                        IConfigurable.create(group ->
                        group.addConfigurator(new AssetRefConfigurator<>(
                                "es.node.option.blend_space",
                                () -> value.getValue() instanceof String s ? s : "",
                                value::setValue,
                                BlendSpaceResource.INSTANCE, BlendSpace.class,
                                ref -> Icons.NODE)))))
                .build();
        PinnableOptions.definePin(context, "blendSpace");
        SyncOptions.define(context);
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        PinnableOptions.definePort(context, this, "blendSpace",
                com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                        com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.BLEND_SPACE), "",
                Component.translatable("es.node.option.blend_space"));
        context.addInputPort("base", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.base")).build();
        context.addInputPort("x", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.blend_x"))
                .withDefaultValue(0f)
                .build();
        context.addInputPort("y", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.blend_y"))
                .withDefaultValue(0f)
                .build();
        context.addInputPort("alpha", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.alpha"))
                .withDefaultValue(1f)
                .build();
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
    }
}
