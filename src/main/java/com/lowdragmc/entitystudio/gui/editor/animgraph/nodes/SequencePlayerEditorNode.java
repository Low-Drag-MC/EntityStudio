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
        // ⚠️ Unreal's Sequence: an Inspector row by default, a pin when the author says so — the
        // clip a state plays is the single most worth driving from the graph of anything on this
        // node, and until it could be, a Clip variable had nothing to connect to.
        context.addOption("clip", TypeHandles.STRING).withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> PinnableOptions.withPin(this, "clip",
                        com.lowdragmc.lowdraglib2.configurator.IConfigurable.create(group ->
                        group.addConfigurator(new com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator<>(
                                "es.node.option.clip",
                                () -> value.getValue() instanceof String s ? s : "",
                                value::setValue,
                                ClipResource.INSTANCE, com.lowdragmc.entitystudio.core.clip.Clip.class,
                                ref -> com.lowdragmc.lowdraglib2.gui.texture.Icons.FILE)))))
                .build();
        PinnableOptions.definePin(context, "clip");
        context.addOption("loop", TypeHandles.STRING).withDefaultValue("UseClip")
                .withConfigurable((value, type) -> ChoiceOptions.build(value, LOOP_MODES))
                .build();
        // Unreal pins Start Position too — a montage-like "come in part way through" is a graph
        // decision as often as an authored one
        context.addOption("startPosition", TypeHandles.FLOAT).withDefaultValue(0f)
                // ⚠️ The number row is built here rather than left to the default, because wrapping
                // it is what adds the Pin switch — and a wrapper handed no editor would leave the
                // setting with a switch and nowhere to type when it is NOT pinned.
                .withConfigurable((value, type) -> PinnableOptions.withPin(this, "startPosition",
                        com.lowdragmc.lowdraglib2.configurator.IConfigurable.create(group ->
                                group.addConfigurator(new com.lowdragmc.lowdraglib2.configurator.ui
                                        .NumberConfigurator("es.node.option.start_position",
                                        () -> value.getValue() instanceof Number n ? n.floatValue() : 0f,
                                        v -> value.setValue(v.floatValue()), 0f, true)))))
                .build();
        PinnableOptions.definePin(context, "startPosition");
        SyncOptions.define(context);
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        // pinned settings first, so the node reads in the order the Details lists them
        PinnableOptions.definePort(context, this, "clip",
                com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                        com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.CLIP), "",
                Component.translatable("es.node.option.clip"));
        PinnableOptions.definePort(context, this, "startPosition", TypeHandles.FLOAT, 0f,
                Component.translatable("es.node.option.start_position"));
        context.addInputPort("playRate", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.play_rate"))
                .withDefaultValue(1f)
                .build();
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
    }
}
