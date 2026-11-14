package com.lowdragmc.entitystudio.gui.editor.ability;

import com.lowdragmc.entitystudio.gui.editor.script.ScriptGraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The graph half of the ability editor.
 *
 * <p>Its Save writes the whole document, graph and class defaults together, as
 * {@code AbpGraphEditorView} does.
 *
 * <p>On the script canvas, whose menu holds the script members: an ability graph has every script node,
 * and a member is one only through that menu.
 */
public class AbilityGraphEditorView extends GraphEditorView {

    private final AbilityDocument document;
    /** Set by the save callback during {@link #notifySaved} when the write did not reach the library. */
    private boolean saveFailed;

    public AbilityGraphEditorView(AbilityDocument document) {
        super(ScriptGraphView::new);
        this.document = document;
    }

    void saveFailed() {
        saveFailed = true;
    }

    /** A failed write leaves the tab dirty: {@code GraphEditorView} clears it after the callback whatever happened. */
    @Override
    public void notifySaved() {
        saveFailed = false;
        super.notifySaved();
        if (saveFailed) {
            markAsDirty();
        }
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
