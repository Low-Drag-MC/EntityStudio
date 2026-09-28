package com.lowdragmc.entitystudio.gui.editor.calculation;

import com.lowdragmc.entitystudio.gui.editor.script.ScriptGraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The graph half of the calculation editor.
 *
 * <p>⚠️ <b>Its Save writes the whole document</b>, graph and class defaults together — the same
 * arrangement {@code AbilityGraphEditorView} uses, so an edit in the Details pane dirties the same
 * button a moved node does and there is no way to write half a formula.
 *
 * <p>On the script canvas, whose menu holds the script members, as the ability editor's does.
 */
public class CalculationGraphEditorView extends GraphEditorView {

    private final CalculationDocument document;

    public CalculationGraphEditorView(CalculationDocument document) {
        super(ScriptGraphView::new);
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
