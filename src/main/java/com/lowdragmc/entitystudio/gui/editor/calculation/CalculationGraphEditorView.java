package com.lowdragmc.entitystudio.gui.editor.calculation;

import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The graph half of the calculation editor.
 *
 * <p>⚠️ <b>Its Save writes the whole document</b>, graph and class defaults together — the same
 * arrangement {@code AbilityGraphEditorView} uses, so an edit in the Details pane dirties the same
 * button a moved node does and there is no way to write half a formula.
 */
public class CalculationGraphEditorView extends GraphEditorView {

    private final CalculationDocument document;

    public CalculationGraphEditorView(CalculationDocument document) {
        this.document = document;
    }

    @Override
    public CompoundTag serializeGraph() {
        return document.toPayload();
    }

    /** {@code GraphEditorView.isDirty} is private; the save button's active state mirrors it exactly. */
    public boolean isDirty() {
        return saveButton.isActive();
    }

    public Component tabName() {
        return Component.translatable("es.calculation.graph.title");
    }
}
