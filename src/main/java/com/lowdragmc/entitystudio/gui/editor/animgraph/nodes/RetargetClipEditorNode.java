package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.retarget.IKRetargeter;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ChoiceOptions;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.IKRetargeterResource;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.mojang.serialization.Codec;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * Editor node for {@link com.lowdragmc.entitystudio.core.animgraph.nodes.RetargetClipNode}: plays a source clip through
 * an {@link IKRetargeter} asset onto this Animation Blueprint's target skeleton.
 */
@NodeAttribute(name = "es.node.retarget_clip", group = "pose", graphTypes = AnimGraph.class)
public class RetargetClipEditorNode extends AnimEditorNode {

    private static final List<String> LOOP_MODES =
            List.of(SequencePlayerEditorNode.LOOP_USE_CLIP, SequencePlayerEditorNode.LOOP_FORCED, "Once");

    @Override
    public String irTypeId() {
        return NodeTypeIds.RETARGET_CLIP;
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        PinnableOptions.define(
                context,
                "retargeter",
                TypeHandles.STRING,
                "",
                Codec.STRING,
                Component.translatable("es.node.option.retargeter"),
                (get, set) -> IConfigurable.create(group -> group.addConfigurator(new AssetRefConfigurator<>(
                        "",
                        get,
                        set,
                        IKRetargeterResource.INSTANCE,
                        IKRetargeter.class,
                        ref -> IKRetargeterResource.INSTANCE.getIcon()))));
        PinnableOptions.define(
                context,
                "clip",
                TypeHandles.STRING,
                "",
                Codec.STRING,
                Component.translatable("es.node.option.clip"),
                (get, set) -> IConfigurable.create(group -> group.addConfigurator(new AssetRefConfigurator<>(
                        "", get, set, ClipResource.INSTANCE, Clip.class, ref -> Icons.FILE))));
        PinnableOptions.define(
                context,
                "loop",
                TypeHandles.STRING,
                SequencePlayerEditorNode.LOOP_USE_CLIP,
                Codec.STRING,
                Component.translatable("es.node.option.loop"),
                (get, set) -> ChoiceOptions.build(get, set, LOOP_MODES, m -> "es.node.option.loop." + m));
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("playRate", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.play_rate"))
                .withDefaultValue(1f)
                .build();
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
    }
}
