package com.lowdragmc.entitystudio.gui.editor.sense;

import com.lowdragmc.entitystudio.gui.editor.script.ScriptGraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The graph half of the sense editor. ⚠️ Its Save writes the whole document, graph and class defaults together, as the
 * calculation's does.
 */
public class SenseGraphEditorView extends GraphEditorView {

    private final SenseDocument document;

    public SenseGraphEditorView(SenseDocument document) {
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
        return Component.translatable("es.sense.graph.title");
    }
}
