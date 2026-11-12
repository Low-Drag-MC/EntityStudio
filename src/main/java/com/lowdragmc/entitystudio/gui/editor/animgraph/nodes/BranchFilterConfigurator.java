package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters;
import com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One layer's inline branch filter — Unreal's per-layer {@code BranchFilters} array, as an
 * <b>array</b>.
 *
 * <h2>⚠️ Why this is an {@link ArrayConfiguratorGroup} and not a hand-rolled list</h2>
 *
 * <p>It is a list of items that an author adds to, removes from and reorders, and LDLib2 already
 * has that widget — with a {@code +}, a {@code −}, and a drag grip on every row. The first version
 * of this pane re-implemented all three by hand: an Add button, an × per row, and a pair of ↑/↓
 * arrows, none of which behaved quite like the ones everywhere else in the editor, and a "drop
 * anywhere in the empty space to append a row" gesture that aimed at a rectangle with nothing drawn
 * in it.
 *
 * <p>Order is the semantics here — {@code arm_l:0, hand_l:-1} is "the whole arm except the hand",
 * and {@code BranchFilterWeights} accumulates entries in sequence — so the group's own reordering is
 * not decoration either.
 *
 * <p>Each item is a {@link BranchFilterEntryConfigurator}: a bone field that <b>is</b> the drop
 * target, and the depth beside it.
 *
 * <p>This knows nothing about which layer it belongs to or how layers are packed into one option.
 * It is handed one layer's bones and hands them back, and {@link LayerListConfigurator} above it
 * puts them where they go — so the encoding has exactly one writer,
 * {@link LayeredBlendPerBoneEditorNode#setLayers}.
 */
public class BranchFilterConfigurator extends ArrayConfiguratorGroup<BranchFilters.Entry> {

    public BranchFilterConfigurator(
            LayeredBlendPerBoneEditorNode node,
            Supplier<List<BranchFilters.Entry>> get,
            Consumer<List<BranchFilters.Entry>> set) {
        super(
                "es.node.option.branch_filter",
                false,
                get,
                (getter, setter) -> new BranchFilterEntryConfigurator(node, getter, setter),
                true);
        setAddDefault(() -> new BranchFilters.Entry("", BranchFilters.INCLUDE));
        setCanAdd(true);
        setCanRemove(true);
        setCanReorder(true);
        setOnUpdate(set);
        // One of these per layer, so a test addresses them by row: query("#es_bones_add").nth(layer)
        addButton.setId("es_bones_add");
        removeButton.setId("es_bones_remove");

        // ⚠️ The header line — "Layer 1 Bones" — takes a dropped bone and appends it to THIS layer.
        // On the header rather than the whole group, so it cannot overlap the rows: a bone released
        // on a row replaces that row's bone, and if the group listened too, one drop would do both.
        // Two visible targets, no overlap, and neither of them guesses which layer was meant — which
        // is what the node body used to do, always answering "the first one".
        lineContainer.setId("es_bones_header");
        // ⚠️ dragHandler is null-checked, the way every other drop site in this editor checks it
        // (ESAnimGraphView, SkeletonEditorView). A DRAG_* event dispatched with no handler attached
        // — a drag cancelled mid-flight, a synthetic event from the test harness — would otherwise
        // throw out of the UI event loop instead of being ignored.
        lineContainer.addEventListener(UIEvents.DRAG_PERFORM, event -> {
            String dropped = event.dragHandler == null ? null : RigDrop.boneOf(event.dragHandler.getDraggingObject());
            // not into a read-only graph's Details, which are inactive — as LDLib2's own drop targets refuse
            if (dropped != null && isActiveInHierarchy()) {
                var entries = new ArrayList<>(get.get());
                entries.add(new BranchFilters.Entry(dropped, BranchFilters.INCLUDE));
                set.accept(entries);
            }
            lineContainer.style(style -> style.overlayTexture(IGuiTexture.EMPTY));
        });
        lineContainer.addEventListener(
                UIEvents.DRAG_ENTER,
                event -> {
                    if (event.dragHandler != null && RigDrop.boneOf(event.dragHandler.getDraggingObject()) != null) {
                        lineContainer.style(style -> style.overlayTexture(ColorPattern.T_BLUE.rectTexture()));
                    }
                },
                true);
        lineContainer.addEventListener(
                UIEvents.DRAG_LEAVE,
                event -> lineContainer.style(style -> style.overlayTexture(IGuiTexture.EMPTY)),
                true);
    }
}
