package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.gui.editor.script.ScriptGraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The graph half of a state tree node graph's editor. ⚠️ Its Save writes the whole asset — the graph and its settings
 * together — as the sense editor's does.
 */
public class StateTreeGraphNodeGraphView extends GraphEditorView {

    private final StateTreeGraphNodeDocument document;

    public StateTreeGraphNodeGraphView(StateTreeGraphNodeDocument document) {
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
        return Component.translatable("es.state_tree_node.graph.title");
    }
}
