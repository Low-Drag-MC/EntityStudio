package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scroller;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>A skeleton's bones as a tree</b> — Unreal's Skeleton Tree, and the one implementation of it
 * every editor here shows: the blueprint's Skeleton pane, the clip editor's Skeleton Tree tab and
 * the montage editor's, which differ only in what they paint on a row and what a click does.
 *
 * <p>What every one of them gets from here:
 * <ul>
 *   <li>a <b>filter</b> box, because the library holds rigs of several hundred joints
 *       ({@link BoneTreeNode} on why a filter rather than a shallower tree);</li>
 *   <li>rows that are a <b>drag source</b> carrying {@link DraggedRigItem#bone} — the established
 *       way a name leaves a panel in this editor and lands on a field that wants it, a node's bone
 *       list or a notify's Bone;</li>
 *   <li>right-click → copy the name, because a name that cannot be typed wrong is the point;</li>
 *   <li>the whole rig expanded, so a 25-bone rig does not look like a two-bone one.</li>
 * </ul>
 *
 * <p>Owners hang their own meaning on the hooks: {@link #decorateRows} paints a row (a weight
 * swatch, a greyed unskinned bone), {@link #onSelect} hears a click, {@link #menu} replaces the
 * context menu. {@link #refresh} runs every tick and rebuilds only when the rig, the filter or an
 * owner's {@link #invalidateRows} says the rows are stale — typing in the filter never tears the
 * filter down.
 */
public class SkeletonTreePanel extends UIElement {

    public static final int TEXT = 0xFFDCDCDC;
    public static final int TEXT_DIM = 0xFF9A9A9A;

    /** Paints one bone's row once the panel has built it. The label is added <i>after</i> this runs. */
    public interface RowDecorator {
        void decorate(String bone, UIElement row, Label label);
    }

    /** Opens a bone's context menu at a point. */
    public interface BoneMenu {
        void open(String bone, float x, float y);
    }

    private final Supplier<Skeleton> rig;
    private final String idPrefix;
    private final TreeList<BoneTreeNode> tree = new TreeList<>();
    private final TextField search = new TextField();
    private final Label noMatch = new Label();

    @Nullable
    private RowDecorator decorator;
    @Nullable
    private Consumer<String> onSelect;
    @Nullable
    private Runnable onClear;
    @Nullable
    private BoneMenu menu;
    /** True while {@link #clearSelection()} is emptying the tree — see the selection listener. */
    private boolean clearing;

    /** The rig the rows were built from, so nothing rebuilds until it changes. */
    @Nullable
    private Skeleton built;
    private String queriedBy = "";
    private boolean rowsStale;
    /** True while the rows are being replaced — see the selection listener. */
    private boolean rebuilding;

    /**
     * @param rig      where the skeleton comes from, asked every tick; null draws nothing
     * @param idPrefix the id prefix of the rows ({@code prefix + bone}) and the filter box
     *                 ({@code prefix + "search"}), so a test can find them
     */
    public SkeletonTreePanel(Supplier<Skeleton> rig, String idPrefix) {
        this.rig = rig;
        this.idPrefix = idPrefix;
        addClass("es-skeleton-tree");
        layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));

        search.setId(idPrefix + "search");
        search.style(style -> style.tooltips(Component.translatable("es.skeleton.search.tip")));
        search.layout(l -> l.widthPercent(100).flexShrink(0).marginVertical(1));
        addChild(search);

        tree.setNodeUISupplier(this::row);
        // ⚠️ All three. A payload factory alone carries nothing: setDraggable is what makes the rows
        // a drag SOURCE, and without the refused reorder validator a drag inside the tree would be
        // read as "move this bone", which a bone hierarchy has no business allowing.
        tree.setDraggable(true)
                .setReorderValidator(request -> false)
                .setDragPayloadFactory(node -> DraggedRigItem.bone(node.getKey()));
        // ⚠️ Not while rebuilding: setRoot() clears the tree's selection and fires this, which is
        // the tree being rebuilt and not the author deselecting anything. And an EMPTY selection
        // is still a click on a bone — TreeList removes a node that was already selected and fires
        // anyway — so the owner hears null rather than nothing.
        tree.setOnSelectedChanged(selected -> {
            // ⚠️ Not while clearing either. An empty selection reaching onSelect means "the row you
            // clicked was the selected one" — which the clip pane answers by keeping the bone and
            // putting its rows back. A click on no bone means the opposite, so it goes to onClear;
            // routing both through one hook made deselecting impossible.
            if (rebuilding || clearing || onSelect == null) {
                return;
            }
            onSelect.accept(selected.stream().findFirst().map(BoneTreeNode::getKey).orElse(null));
        });
        tree.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 1) {
                BoneTreeNode hovered = tree.getHoveredNode();
                if (hovered != null) {
                    openMenu(hovered.getKey(), e.x, e.y);
                }
            }
        });
        tree.layout(l -> l.widthPercent(100));
        addChild(tree);

        noMatch.setValue(Component.translatable("es.skeleton.search.none"));
        noMatch.textStyle(style -> style.textColor(TEXT_DIM)
                .textWrap(TextWrap.WRAP).adaptiveWidth(false).adaptiveHeight(true));
        noMatch.layout(l -> l.widthPercent(100).paddingHorizontal(2).paddingVertical(1));
        noMatch.setDisplay(false);
        addChild(noMatch);

        addEventListener(UIEvents.TICK, e -> refresh());
    }

    // ------------------------------------------------------------------ hooks

    public SkeletonTreePanel decorateRows(@Nullable RowDecorator decorator) {
        this.decorator = decorator;
        rowsStale = true;
        return this;
    }

    /** Hears the bone clicked, or null when the click emptied the selection (the same bone again). */
    public SkeletonTreePanel onSelect(@Nullable Consumer<String> onSelect) {
        this.onSelect = onSelect;
        return this;
    }

    /** Replaces the right-click menu; the default copies the name. */
    public SkeletonTreePanel menu(@Nullable BoneMenu menu) {
        this.menu = menu;
        return this;
    }

    /** The rows are rebuilt on the next tick: the rig did not change, but what a row shows did. */
    public void invalidateRows() {
        rowsStale = true;
    }

    // ------------------------------------------------------------------ staying in step

    /** Rebuilds the rows when the rig, the filter or an owner says so. Cheap on a quiet tick. */
    public void refresh() {
        Skeleton current = rig.get();
        String query = query();
        if (current == built && query.equals(queriedBy) && !rowsStale) {
            return;
        }
        built = current;
        queriedBy = query;
        rowsStale = false;
        rebuilding = true;
        try {
            showRows(current, query);
        } finally {
            rebuilding = false;
        }
    }

    private void showRows(@Nullable Skeleton rig, String query) {
        tree.setDisplay(rig != null);
        if (rig == null) {
            tree.setRoot(null);
            noMatch.setDisplay(false);
            return;
        }
        BoneTreeNode root = BoneTreeNode.rootOf(rig, query);
        tree.setRoot(root);
        if (root != null) {
            tree.expandAllNodesIf(root, node -> true);
        }
        noMatch.setDisplay(!query.isEmpty() && root == null);
    }

    private String query() {
        return search.getValue() == null ? "" : search.getValue();
    }

    private UIElement row(BoneTreeNode node) {
        String bone = node.getKey();
        UIElement row = new UIElement();
        row.addClass("es-skeleton-bone-row");
        row.setId(idPrefix + bone);
        row.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(3);
        });
        Label label = new Label();
        label.setValue(Component.literal(bone));
        label.textStyle(style -> style.textColor(TEXT));
        if (decorator != null) {
            decorator.decorate(bone, row, label);
        }
        row.addChild(label);
        return row;
    }

    private void openMenu(String bone, float x, float y) {
        if (menu != null) {
            menu.open(bone, x, y);
            return;
        }
        Editor editor = editor();
        if (editor == null) {
            return;
        }
        TreeBuilder.Menu items = TreeBuilder.Menu.start();
        items.leaf(Icons.COPY, "es.skeleton.copy_bone", () ->
                net.minecraft.client.Minecraft.getInstance().keyboardHandler.setClipboard(bone));
        editor.openMenu(this, x, y, items);
    }

    /** The surrounding LDLib2 editor, or null before this is placed. */
    @Nullable
    public Editor editor() {
        UIElement element = this;
        while (element != null) {
            if (element instanceof Editor found) {
                return found;
            }
            element = element.getParent();
        }
        return null;
    }

    /** Told when a click landed on no bone at all, which is how an author lets go of one. */
    public SkeletonTreePanel onClear(@Nullable Runnable onClear) {
        this.onClear = onClear;
        return this;
    }

    /**
     * A click anywhere in {@code pane} that lands on no bone row lets go of the selected bone.
     *
     * <p>⚠️ On the PANE, not on this element. A tree is only as tall as its rows, and it is put
     * inside a scroller by whoever owns it — so the empty space an author actually clicks in belongs
     * to neither this nor the {@code TreeList}, and a listener on either of them never hears it.
     *
     * <p>⚠️⚠️ Which is exactly why the <b>scrollbars</b> have to be excluded by hand. LDLib2's
     * {@link Scroller} only stops the event for a drag of the bar itself ({@code Scroller:144-147});
     * a click on the track or on either arrow button bubbles on up to here, where no row is hovered
     * — so scrolling a long rig one notch would have thrown away the selected bone, at random, since
     * dragging the bar would not. The filter box is excluded for its own reason: clicking into it is
     * starting a search, not letting go of a bone.
     */
    public SkeletonTreePanel clearOnEmptyClickIn(UIElement pane) {
        pane.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0 || tree.getHoveredNode() != null
                    || isInside(e.target, search) || isInsideScrollbar(e.target)) {
                return;
            }
            clearSelection();
        });
        return this;
    }

    private static boolean isInside(@Nullable UIElement element, UIElement ancestor) {
        for (UIElement walk = element; walk != null; walk = walk.getParent()) {
            if (walk == ancestor) {
                return true;
            }
        }
        return false;
    }

    /** Whether the click landed on a scrollbar — its track and arrows do not stop the event. */
    private static boolean isInsideScrollbar(@Nullable UIElement element) {
        for (UIElement walk = element; walk != null; walk = walk.getParent()) {
            if (walk instanceof Scroller) {
                return true;
            }
        }
        return false;
    }

    /** Nothing is selected — a click that landed on no bone. */
    public void clearSelection() {
        clearing = true;
        try {
            tree.setSelected(List.of(), true);
        } finally {
            clearing = false;
        }
        if (onClear != null) {
            onClear.run();
        }
    }

    // ------------------------------------------------------------------ test hooks

    /** The rig the rows were built from, or null. */
    @Nullable
    public Skeleton rigForTest() {
        return built;
    }

    /** Every bone with a row on screen — read off the tree and not off the rig. */
    public List<String> bonesForTest() {
        return tree.getNodeUIs().keySet().stream().map(BoneTreeNode::getKey).sorted().toList();
    }

    /** What the tree itself has selected. */
    public List<String> selectionForTest() {
        return tree.getSelected().stream().map(BoneTreeNode::getKey).toList();
    }

    public TextField searchField() {
        return search;
    }
}
