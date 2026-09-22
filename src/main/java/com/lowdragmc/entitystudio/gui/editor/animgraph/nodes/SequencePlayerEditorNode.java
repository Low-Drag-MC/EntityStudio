package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ChoiceOptions;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.mojang.serialization.Codec;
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
        // ⚠️ The row's own label is blank and the DISPLAY NAME carries it: the inspector overwrites
        // every option row's label with the option's display name, so a row that names itself and
        // an option that does not ends up anonymous — which is how three Anim Dynamics lists lost
        // their titles.
        // ⚠️ Unreal's Sequence: an Inspector row by default, a pin when the author says so — the
        // clip a state plays is the single most worth driving from the graph of anything on this
        // node, and until it could be, a Clip variable had nothing to connect to.
        PinnableOptions.define(context, "clip", TypeHandles.STRING, "", Codec.STRING,
                Component.translatable("es.node.option.clip"),
                (get, set) -> com.lowdragmc.lowdraglib2.configurator.IConfigurable.create(group ->
                        group.addConfigurator(new com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator<>(
                                "", get, set,
                                ClipResource.INSTANCE, com.lowdragmc.entitystudio.core.clip.Clip.class,
                                ref -> com.lowdragmc.lowdraglib2.gui.texture.Icons.FILE))));
        context.addOption("loop", TypeHandles.STRING).withDefaultValue("UseClip")
                .withDisplayName(Component.translatable("es.node.option.loop"))
                .withConfigurable((value, type) -> ChoiceOptions.build(value, LOOP_MODES))
                .showInInspectorOnly().build();
        // Unreal pins Start Position too — a montage-like "come in part way through" is a graph
        // decision as often as an authored one
        PinnableOptions.define(context, "startPosition", TypeHandles.FLOAT, 0f, Codec.FLOAT,
                Component.translatable("es.node.option.start_position"),
                (get, set) -> com.lowdragmc.lowdraglib2.configurator.IConfigurable.create(group ->
                        group.addConfigurator(new com.lowdragmc.lowdraglib2.configurator.ui
                                .NumberConfigurator("es.node.option.start_position",
                                get::get, v -> set.accept(v.floatValue()), 0f, true))));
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
        refreshTitle();
    }

    /**
     * ⚠️ <b>The clip's name, in the title.</b> Every setting on this node is a Details row now, so
     * the clip is not drawn on the node any more — and a locomotion graph is a dozen Sequence
     * Players. Unreal titles them {@code Play Idle_Walk_Run} for the same reason.
     */
    @Override
    public Component getDisplayName() {
        String clip = AssetLookup.displayName(readStringOption("clip", ""));
        return clip.isEmpty() ? super.getDisplayName()
                : Component.translatable("es.node.sequence_player.named", clip);
    }
}
