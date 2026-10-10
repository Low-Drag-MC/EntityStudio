package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * <b>The States view's and the Outliner's tree</b>: a drag of the other one's rows is taken as its own — Unreal's two views share
 * one drag of the selected states ({@code SCompactTreeEditorView.cpp:269-334}, {@code StateTreeDragDrop.cpp:13-65}): above,
 * onto or below a row, the same checks and the same move. (LDLib2's tree takes only drags it started; the rows are the same
 * states in both, a row being its state's chain of ids.) Only the views of one document share: Unreal moves its own view
 * model's selection ({@code StateTreeViewModel.cpp:2437-2446}), never another asset's states.
 */
final class StateTreeStatesTree extends TreeList<StateTreeStateNode> {

    /** What a drag of rows carries: the tree it began in, and its rows. */
    record StatesDrag(StateTreeStatesTree from, Set<StateTreeStateNode> rows) {
    }

    /** The document editor the tree is in: drags are shared with its other tree only. */
    private final Object owner;
    /** Whether the rows being dragged over this tree came from the other one. */
    private boolean adopted;
    /** A row being folded: the selected rows it hides leave the tree's selection, not the document's. */
    private boolean folding;

    StateTreeStatesTree(Object owner) {
        this.owner = owner;
        setDragPayloadFactory(pressed -> new StatesDrag(this, Set.copyOf(draggingNodes)));
    }

    /**
     * Unreal's views pass on only the selections a user makes: a fold drops the rows it hides from the tree's selection as a
     * selection by code ({@code ESelectInfo::Direct}), which neither view reports ({@code SStateTreeView.cpp:582-586},
     * {@code SCompactTreeView.cpp:212-222}) — the states stay selected.
     */
    @Override
    public TreeList<StateTreeStateNode> setOnSelectedChanged(Consumer<Set<StateTreeStateNode>> listener) {
        return super.setOnSelectedChanged(selected -> {
            if (!folding) {
                listener.accept(selected);
            }
        });
    }

    @Override
    public void collapseNode(StateTreeStateNode node) {
        folding = true;
        try {
            super.collapseNode(node);
        } finally {
            folding = false;
        }
    }

    /** The rows shown, top to bottom — what Ctrl+A selects (Unreal's list selects every item it shows, {@code SListView.h:704-716}). */
    List<StateTreeStateNode> shownRows() {
        List<StateTreeStateNode> out = new ArrayList<>();
        if (getRoot() != null) {
            shownRows(getRoot(), out);
        }
        return out;
    }

    private void shownRows(StateTreeStateNode node, List<StateTreeStateNode> out) {
        for (StateTreeStateNode child : displayedChildren.getOrDefault(node, List.of())) {
            out.add(child);
            shownRows(child, out);
        }
    }

    /**
     * Unreal's expander arrow takes its own clicks ({@code SExpanderArrow}): a click on it turns the row and does not pick it,
     * and two quick ones turn it twice, not a third time by the row's double-click. (LDLib2's row hears its arrow's clicks.)
     */
    @Override
    public UIElement createNodeUI(StateTreeStateNode node) {
        UIElement line = super.createNodeUI(node);
        if (!line.getChildren().isEmpty()) {
            UIElement arrow = line.getChildren().getFirst();
            arrow.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
            arrow.addEventListener(UIEvents.DOUBLE_CLICK, UIEvent::stopPropagation);
        }
        return line;
    }

    /**
     * A drop that changes the document can make the tree again before the drag ends: the row it began on is gone by then, and
     * the end of the drag — sent to that row only — never reaches the tree to clear it ({@code DragHandler.stopDrag}). Left as
     * it was, any later drag over the tree would be taken for its rows.
     */
    @Override
    public TreeList<StateTreeStateNode> reloadList() {
        clearDragState();
        return super.reloadList();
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
                && drag.from().owner == owner && (!adopted || !draggingNodes.equals(drag.rows()))) {
            draggingNodes.clear();
            draggingNodes.addAll(drag.rows());
            adopted = true;
        }
    }
}
