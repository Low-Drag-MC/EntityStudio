package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * One graph tab of the rig editor: the stock graph editor (its canvas, breadcrumb, save button and undo) over one of
 * the rig's graphs, with one change: what it saves, and what it compares to know whether there is anything to save,
 * is the whole rig ({@link ControlRigDocument#toPayload}), not the one graph. So an element added in the hierarchy
 * or a variable renamed makes the rig unsaved as a moved node does, and Save on any tab saves all of it.
 *
 * <p>As the Animation Blueprint editor's tabs do ({@code AbpGraphEditorView}), and for the same reason.
 *
 * <p>The comparing is of the file's tags, and a number tag that holds "not a number" is not equal to itself: a rig
 * with one anywhere in it would be unsaved for ever. Nothing a rig holds may be one; a node's pin does not default
 * to one ({@code RigUnitCatalogTest} keeps that so).
 */
public class RigGraphEditorView extends GraphEditorView {

    private final ControlRigDocument document;
    private final Supplier<Component> name;

    public RigGraphEditorView(ControlRigDocument document, Supplier<Component> name) {
        super(RigGraphView::new);
        this.document = document;
        this.name = name;
    }

    @Override
    public CompoundTag serializeGraph() {
        return document.toPayload();
    }

    /** {@code GraphEditorView.isDirty} is private; the save button is active exactly when it is true. */
    public boolean isDirty() {
        return saveButton.isActive();
    }

    /** The tab's label. No mark for unsaved work: the stock view adds its own. */
    public Component tabName() {
        return name.get();
    }
}
