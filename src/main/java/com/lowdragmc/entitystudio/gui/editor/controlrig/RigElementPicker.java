package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ILibraryItem;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemLibraryPanel;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import dev.vfyjxf.taffy.style.TaffyDisplay;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * An element of the rig, picked from the rig's own tree: None first, then the hierarchy as it stands. A search keeps
 * the tree's shape, what matches with everything above it, as the picker of an object of a prefab does
 * ({@code RefPicker}).
 */
public final class RigElementPicker extends ItemLibraryPanel<RigElementPicker.Entry> {

    private final RigHierarchy hierarchy;
    private final Predicate<RigElement> accepts;

    private RigElementPicker(
            UIElement host, RigHierarchy hierarchy, Predicate<RigElement> accepts, @Nullable RigElementKey current) {
        super(host, Entry::root);
        this.hierarchy = hierarchy;
        this.accepts = accepts;
        title.setText("es.control_rig.element_picker");
        tailLabel.setText("es.ref_picker.hint");
        searchField.setId("es_rig_element_search");
        setPopupSize(180, 220);
        TreeList<TreeNode<Entry, Void>> tree = addContentTree();
        tree.setFlattenRoot(true);
        TreeNode<Entry, Void> built = build(entry -> true);
        tree.setRoot(built);
        tree.expandAllNodesIf(built, node -> true);
        TreeNode<Entry, Void> picked = find(built, current);
        if (picked != null) {
            tree.setSelected(List.of(picked), true);
        }
    }

    /**
     * Opens the picker at the cursor.
     *
     * @param accepts  which elements may be picked; the others are shown, greyed by not being pickable, only where
     *                 one that may be is under them
     * @param onPicked handed the key chosen, or {@link RigElementKey#NONE} for None; nothing when it is dismissed
     */
    public static void show(
            UIElement host,
            float x,
            float y,
            RigHierarchy hierarchy,
            Predicate<RigElement> accepts,
            @Nullable RigElementKey current,
            Consumer<RigElementKey> onPicked) {
        new RigElementPicker(host, hierarchy, accepts, current).show(x, y, picked -> {
            if (picked != null && picked.pickable) {
                onPicked.accept(picked.key);
            }
        });
    }

    private TreeNode<Entry, Void> build(Predicate<Entry> matches) {
        var builder = TreeBuilder.<Entry, Void>start(Entry.root());
        Entry none = Entry.none();
        if (matches.test(none)) {
            builder.leaf(none, null);
        }
        for (RigElement root : RigElements.roots(hierarchy)) {
            if (offers(root, matches)) {
                add(builder, root, matches);
            }
        }
        return builder.build();
    }

    private void add(TreeBuilder<Entry, Void> builder, RigElement element, Predicate<Entry> matches) {
        Entry row = Entry.of(element, accepts.test(element));
        List<RigElement> children = RigElements.children(element).stream()
                .filter(child -> offers(child, matches))
                .toList();
        if (children.isEmpty()) {
            builder.leaf(row, null);
            return;
        }
        builder.branch(row, b -> children.forEach(child -> add(b, child, matches)));
    }

    /** Whether {@code element} or anything under it may be picked and matches. */
    private boolean offers(RigElement element, Predicate<Entry> matches) {
        if (accepts.test(element) && matches.test(Entry.of(element, true))) {
            return true;
        }
        for (RigElement child : RigElements.children(element)) {
            if (offers(child, matches)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static TreeNode<Entry, Void> find(TreeNode<Entry, Void> node, @Nullable RigElementKey current) {
        Entry entry = node.getKey();
        if (entry.pickable && current != null && current.isValid() && current.equals(entry.key)) {
            return node;
        }
        for (TreeNode<Entry, Void> child : node.getChildren()) {
            TreeNode<Entry, Void> found = find(child, current);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Override
    protected void onSearchWordChanged(String word) {
        if (word.isBlank()) {
            clearSearchResult();
            return;
        }
        clearKeyboardSelection();
        String lower = word.toLowerCase(Locale.ROOT);
        TreeNode<Entry, Void> found = build(entry -> entry.searchable.contains(lower));
        Style.importantPipeline(searchTree.getLayout(), l -> l.display(TaffyDisplay.FLEX));
        searchTree.setRoot(found);
        searchTree.expandAllNodesIf(found, node -> true);
        Style.importantPipeline(treeContainer.getLayout(), l -> l.display(TaffyDisplay.NONE));
    }

    /** An element with others under it is a pick too; its arrow opens it. */
    @Override
    protected boolean isDecidable(ITreeNode<Entry, ?> node) {
        return node.getKey().pickable;
    }

    @Override
    protected boolean isClickToExpand(ITreeNode<Entry, ?> node) {
        return !node.getKey().pickable;
    }

    @Override
    protected void onRowBuilt(TreeList<TreeNode<Entry, Void>> tree, TreeNode<Entry, Void> node, UIElement ui) {
        ui.setId((tree == searchTree ? "es_rig_element_found_" : "es_rig_element_pick_") + node.getKey().uiId);
    }

    /** One row: None, or an element. */
    public static final class Entry implements ILibraryItem {
        final RigElementKey key;
        final boolean pickable;
        private final IGuiTexture icon;
        private final Component name;
        final String searchable;
        final String uiId;

        private Entry(
                RigElementKey key, boolean pickable, IGuiTexture icon, Component name, String searchable, String uiId) {
            this.key = key;
            this.pickable = pickable;
            this.icon = icon;
            this.name = name;
            this.searchable = searchable.toLowerCase(Locale.ROOT);
            this.uiId = uiId;
        }

        static Entry none() {
            return new Entry(
                    RigElementKey.NONE,
                    true,
                    Icons.REMOVE,
                    Component.translatable("es.ref_picker.none"),
                    "none",
                    "none");
        }

        static Entry of(RigElement element, boolean pickable) {
            String kind = element.type().name().toLowerCase(Locale.ROOT);
            return new Entry(
                    element.key(),
                    pickable,
                    RigElements.icon(element.type()),
                    Component.literal(element.name()),
                    element.name() + " " + kind,
                    kind + "_" + element.name().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_"));
        }

        static Entry root() {
            return new Entry(RigElementKey.NONE, false, IGuiTexture.EMPTY, Component.empty(), "", "root");
        }

        @Override
        public IGuiTexture getIcon() {
            return icon;
        }

        @Override
        public Component getDisplayName() {
            return name;
        }

        @Override
        public String getSearchableName() {
            return searchable;
        }
    }
}
