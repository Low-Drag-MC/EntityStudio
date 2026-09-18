package com.lowdragmc.entitystudio.gui.editor.ability;

import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The graph half of the ability editor.
 *
 * <p>⚠️ <b>Its Save writes the whole document</b>, graph and class defaults together — the same
 * arrangement {@code AbpGraphEditorView} uses and for the same reason: an ability is one asset, so
 * there is one Save, and an edit in the Details pane dirties the same button a moved node does. No
 * new save infrastructure, and no way to write half an ability.
 */
public class AbilityGraphEditorView extends GraphEditorView {

    private final AbilityDocument document;

    public AbilityGraphEditorView(AbilityDocument document) {
        this.document = document;
    }

    @Override
    public CompoundTag serializeGraph() {
        // the live graph as the canvas has it right now, and the class defaults beside it
        return document.toPayload();
    }

    /** {@code GraphEditorView.isDirty} is private; the save button's active state mirrors it exactly. */
    public boolean isDirty() {
        return saveButton.isActive();
    }

    public Component tabName() {
        return Component.translatable("es.ability.graph.title");
    }
}
