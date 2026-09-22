package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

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
 * Plays a {@link BlendSpace} asset: X (and Y) pick a point, the samples around it blend, and they
 * all share one normalized phase so a walk↔run blend does not slide (design doc 06 §5.7).
 *
 * <p>Both axis pins always exist, even for a 1D blend space, which then ignores Y. The alternative
 * — redefining the ports from the referenced asset's dimension — would make the node's shape depend
 * on an asset that may be missing or edited elsewhere, and a wire silently disappearing because
 * someone changed a shared asset is a worse trade than one unused pin.
 */
@NodeAttribute(name = "es.node.blend_space", group = "pose", graphTypes = AnimGraph.class)
public class BlendSpacePlayerEditorNode extends AnimEditorNode {

    @Override
    public String irTypeId() {
        return "anim.blend_space";
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        // stored value = serialized resource path, same reference form as a Sequence Player's clip
        // blank display name: the AssetRefConfigurator below renders its own label, and the option
        // row would otherwise show "blendSpace" next to "Blend Space"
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
        context.addInputPort("x", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.blend_x"))
                .withDefaultValue(0f)
                .build();
        context.addInputPort("y", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.blend_y"))
                .withDefaultValue(0f)
                .build();
        // ⚠️ Default 1, so every blend space authored before this pin existed keeps playing at the
        // blended cycle length: an unconnected pin evaluates to its default, and the compiler asks
        // for the same 1 when the pin is missing from an older saved graph.
        context.addInputPort("playRate", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.play_rate"))
                .withDefaultValue(1f)
                .build();
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
    }
}
