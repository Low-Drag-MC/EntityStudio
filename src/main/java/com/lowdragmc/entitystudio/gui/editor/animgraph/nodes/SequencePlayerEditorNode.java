package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ChoiceOptions;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * Plays one animation clip (asset referenced by name; resolved at bind time).
 * Options: clip name, loop override (UseClip | Loop | Once), start position (seconds).
 */
@NodeAttribute(name = "es.node.sequence_player", group = "pose", graphTypes = AnimGraph.class)
public class SequencePlayerEditorNode extends AnimEditorNode {

    @Override
    public String irTypeId() {
        return "anim.sequence_player";
    }

    /** UseClip = follow the clip asset's own loop flag; Loop/Once force the behavior. */
    private static final java.util.List<String> LOOP_MODES = java.util.List.of("UseClip", "Loop", "Once");

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        // stored value = serialized resource path; the row is a full asset reference
        // (selector dialog + drag-drop, incl. Source Model drawer tiles) — scales to any clip count
        // blank display name: the AssetRefConfigurator renders its own label (same reason as the
        // Blend Space Player's asset option)
        context.addOption("clip", TypeHandles.STRING).withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> com.lowdragmc.lowdraglib2.configurator.IConfigurable.create(group ->
                        group.addConfigurator(new com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator<>(
                                "es.node.option.clip",
                                () -> value.getValue() instanceof String s ? s : "",
                                value::setValue,
                                ClipResource.INSTANCE, com.lowdragmc.entitystudio.core.clip.Clip.class,
                                ref -> com.lowdragmc.lowdraglib2.gui.texture.Icons.FILE))))
                .build();
        context.addOption("loop", TypeHandles.STRING).withDefaultValue("UseClip")
                .withConfigurable((value, type) -> ChoiceOptions.build(value, LOOP_MODES))
                .build();
        context.addOption("startPosition", TypeHandles.FLOAT).withDefaultValue(0f).build();
        SyncOptions.define(context);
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
