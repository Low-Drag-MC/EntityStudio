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
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A skeleton's bones as a tree: Unreal's Skeleton Tree, shared by the blueprint's Skeleton pane, the clip editor's
 * Skeleton Tree tab and the montage editor's, which differ only in what they paint on a row and what a click does.
 *
 * <p>Each gets a filter box ({@link BoneTreeNode} on why a filter rather than a shallower tree); rows that are a drag
 * source carrying {@link DraggedRigItem#bone}, the way a bone name reaches a field that wants it (a node's bone list, a
 * notify's Bone); right-click to copy the name, so it cannot be typed wrong; and the whole rig expanded.
 *
 * <p>Owners hang their meaning on the hooks: {@link #decorateRows} paints a row (a weight swatch, a greyed unskinned
 * bone), {@link #onSelect} hears a click, {@link #menu} replaces the context menu. {@link #refresh} runs every tick and
 * rebuilds only when the rig, the filter or {@link #invalidateRows} says so; typing in the filter never tears the
 * filter down.
 */
public class SkeletonTreePanel extends UIElement {

    public static final int TEXT = 0xFFDCDCDC;
    public static final int TEXT_DIM = 0xFF9A9A9A;

    /** Paints one bone's row once the panel has built it. The label is added after this runs. */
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
    /** True while {@link #clearSelection()} is emptying the tree; see the selection listener. */
    private boolean clearing;

    /** The rig the rows were built from, so nothing rebuilds until it changes. */
    @Nullable
    private Skeleton built;

    private String queriedBy = "";
    private boolean rowsStale;
    /** True while the rows are being replaced; see the selection listener. */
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
        // All three: setDraggable makes the rows a drag source (a payload factory alone carries nothing), and without
        // the refusing reorder validator a drag inside the tree would read as "move this bone".
        tree.setDraggable(true)
                .setReorderValidator(request -> false)
                .setDragPayloadFactory(node -> DraggedRigItem.bone(node.getKey()));
        // Not while rebuilding: setRoot() clears the selection and fires this, which is not the author deselecting.
        // An empty selection is still a click on a bone (TreeList deselects an already-selected node and fires
        // anyway), so the owner hears null rather than nothing.
        tree.setOnSelectedChanged(selected -> {
            // Nor while clearing. An empty selection reaching onSelect means "the row you clicked was the selected
            // one", which the clip pane answers by keeping the bone; a click on no bone means the opposite and goes to
            // onClear. Routing both through one hook made deselecting impossible.
            if (rebuilding || clearing || onSelect == null) {
                return;
            }
            onSelect.accept(
                    selected.stream().findFirst().map(BoneTreeNode::getKey).orElse(null));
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
                .textWrap(TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true));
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
        items.leaf(Icons.COPY, "es.skeleton.copy_bone", () -> Minecraft.getInstance()
                .keyboardHandler
                .setClipboard(bone));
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
     * A click anywhere in {@code pane} that lands on no bone row lets go of the selected bone. On the pane, not this
     * element: a tree is only as tall as its rows and its owner puts it in a scroller, so the empty space an author
     * clicks belongs to neither this nor the {@code TreeList}.
     *
     * <p>So the scrollbars have to be excluded by hand: LDLib2's {@link Scroller} only stops the event when the bar
     * itself is grabbed, and a click on the track or an arrow button bubbles up here with no row hovered, which would
     * drop the selected bone when scrolling a long rig one notch. The filter box is excluded because clicking into it
     * starts a search.
     */
    public SkeletonTreePanel clearOnEmptyClickIn(UIElement pane) {
        pane.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0
                    || tree.getHoveredNode() != null
                    || isInside(e.target, search)
                    || isInsideScrollbar(e.target)) {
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

    /** Whether the click landed on a scrollbar; its track and arrows do not stop the event. */
    private static boolean isInsideScrollbar(@Nullable UIElement element) {
        for (UIElement walk = element; walk != null; walk = walk.getParent()) {
            if (walk instanceof Scroller) {
                return true;
            }
        }
        return false;
    }

    /** Nothing is selected: a click that landed on no bone. */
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
}
