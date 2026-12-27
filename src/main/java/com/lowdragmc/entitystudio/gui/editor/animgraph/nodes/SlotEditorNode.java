package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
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
 * Slot (doc 24 §4.3): the point in the pose graph where montages playing on the named slot take
 * over from the source pose — Unreal's {@code Slot} node. A graph without one never shows a
 * montage; a character usually has {@code DefaultSlot} just before its output, and an upper-body
 * slot under a layered blend.
 */
@NodeAttribute(name = "es.node.slot", group = "pose", graphTypes = AnimGraph.class)
public class SlotEditorNode extends AnimEditorNode {

    /** Shows the main blueprint's montages rather than this one's (doc 76 §10.4); ours, Unreal has no such slot. */
    public static final String FROM_MAIN = "montagesFromMain";

    /** The source goes on under a montage that covers it: Unreal's {@code bAlwaysUpdateSourcePose}. */
    public static final String ALWAYS_UPDATE_SOURCE = "alwaysUpdateSourcePose";

    @Override
    public String irTypeId() {
        return NodeTypeIds.SLOT;
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        context.addOption("slotName", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.slot_name"))
                .withDefaultValue(MontageSlotTrack.DEFAULT_SLOT)
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
        context.addOption(FROM_MAIN, TypeHandles.BOOL)
                .withDisplayName(Component.translatable("es.node.option.montages_from_main"))
                .withDefaultValue(false)
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
        context.addOption(ALWAYS_UPDATE_SOURCE, TypeHandles.BOOL)
                .withDisplayName(Component.translatable("es.node.option.always_update_source"))
                .withDefaultValue(false)
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
    }

    /** The slot's name in the title — a character has a body slot and an upper-body one. */
    @Override
    public Component getDisplayName() {
        String slot = readStringOption("slotName", "");
        return slot.isEmpty() ? super.getDisplayName() : Component.translatable("es.node.slot.named", slot);
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("source", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.source"))
                .build();
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
        refreshTitle();
    }

    /** Options travel to the IR by name; see {@link AnimEditorNode#exportedOptions()}. */
    @Override
    public List<String> exportedOptions() {
        return List.of("slotName", FROM_MAIN, ALWAYS_UPDATE_SOURCE);
    }
}
