package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;

import java.util.Set;

/**
 * <b>The States view's and the Outliner's tree</b>: a drag of the other one's rows is taken as its own — Unreal's two views share
 * one drag of the selected states ({@code SCompactTreeEditorView.cpp:269-334}, {@code StateTreeDragDrop.cpp:13-65}): above,
 * onto or below a row, the same checks and the same move. (LDLib2's tree takes only drags it started; the rows are the same
 * states in both, a row being its state's chain of ids.)
 */
final class StateTreeStatesTree extends TreeList<StateTreeStateNode> {

    /** What a drag of rows carries: the tree it began in, and its rows. */
    record StatesDrag(StateTreeStatesTree from, Set<StateTreeStateNode> rows) {
    }

    /** Whether the rows being dragged over this tree came from the other one. */
    private boolean adopted;

    StateTreeStatesTree() {
        setDragPayloadFactory(pressed -> new StatesDrag(this, Set.copyOf(draggingNodes)));
    }

    @Override
    protected void onDragOver(UIEvent event) {
        adopt(event);
        super.onDragOver(event);
    }

    @Override
    protected void onDragLeave(UIEvent event) {
        super.onDragLeave(event);
        if (adopted && (event.relatedTarget == null || !isAncestorOf(event.relatedTarget))) {
            // left this tree: the other one's rows are not this one's to drop any more
            clearDragState();
        }
    }

    @Override
    protected void onDragPerform(UIEvent event) {
        adopt(event);
        super.onDragPerform(event);
    }

    @Override
    protected void clearDragState() {
        super.clearDragState();
        adopted = false;
    }

    private void adopt(UIEvent event) {
        if (event.dragHandler != null && event.dragHandler.draggingObject instanceof StatesDrag drag && drag.from() != this
                && (!adopted || !draggingNodes.equals(drag.rows()))) {
            draggingNodes.clear();
            draggingNodes.addAll(drag.rows());
            adopted = true;
        }
    }
}
