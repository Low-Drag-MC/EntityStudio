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
import com.mojang.serialization.Codec;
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
    public static final String LOOP_USE_CLIP = "UseClip";

    public static final String LOOP_FORCED = "Loop";
    private static final java.util.List<String> LOOP_MODES = java.util.List.of(LOOP_USE_CLIP, LOOP_FORCED, "Once");

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        // Stored value = the serialized resource path; the row is a full asset reference (selector
        // dialog + drag-drop). ⚠️ Its own label is blank and the DISPLAY NAME carries it: the
        // inspector overwrites every row's label with the option's display name, so a row that
        // names itself and an option that does not ends up anonymous.
        PinnableOptions.define(
                context,
                "clip",
                TypeHandles.STRING,
                "",
                Codec.STRING,
                Component.translatable("es.node.option.clip"),
                (get, set) ->
                        com.lowdragmc.lowdraglib2.configurator.IConfigurable.create(group -> group.addConfigurator(
                                new com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator<>(
                                        "",
                                        get,
                                        set,
                                        ClipResource.INSTANCE,
                                        com.lowdragmc.entitystudio.core.clip.Clip.class,
                                        ref -> com.lowdragmc.lowdraglib2.gui.texture.Icons.FILE))));
        // ⚠️ Pinned, this becomes a BOOL port — Unreal's bLoopAnimation, which is a pin there too.
        // The third setting ("follow the clip") is an authoring answer and has nothing for a graph
        // to say, so the pin carries the two that do.
        PinnableOptions.define(
                context,
                "loop",
                TypeHandles.STRING,
                LOOP_USE_CLIP,
                Codec.STRING,
                Component.translatable("es.node.option.loop"),
                (get, set) -> ChoiceOptions.build(get, set, LOOP_MODES, mode -> "es.node.option.loop." + mode));
        PinnableOptions.defineFloat(
                context, "startPosition", 0f, Component.translatable("es.node.option.start_position"));
        SyncOptions.define(context);
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        // pinned settings first, so the node reads in the order the Details lists them
        PinnableOptions.definePort(
                context,
                this,
                "clip",
                com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                        com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.CLIP),
                "",
                Component.translatable("es.node.option.clip"));
        PinnableOptions.definePort(
                context,
                this,
                "loop",
                TypeHandles.BOOL,
                Component.translatable("es.node.option.loop"),
                LOOP_FORCED.equals(readStringOption("loop", LOOP_USE_CLIP)));
        PinnableOptions.defineFloatPort(
                context, this, "startPosition", 0f, Component.translatable("es.node.option.start_position"));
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
        return clip.isEmpty() ? super.getDisplayName() : Component.translatable("es.node.sequence_player.named", clip);
    }
}
