package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ILibraryItem;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemLibraryPanel;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import dev.vfyjxf.taffy.style.TaffyDisplay;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which node to add</b> — Unreal's {@code SStateTreeNodeTypePicker} ({@code ue-editor.md} §7): the entries a list takes — a
 * type, or each graph of a node written as one ({@link StateTreeNodeTypes#entries}) — filed by their category's levels,
 * categories first, by name, then the entries by name — every level open. Searching keeps the tree: every word typed must be
 * in an entry's name, or in a category's, which then shows all it holds. A category is not a pick; picking is a double click
 * or Enter, as every LDLib2 picker's (Unreal picks on a single click).
 */
final class StateTreeNodePicker extends ItemLibraryPanel<StateTreeNodePicker.Item> {

    private final Category top = new Category(Component.empty());

    private StateTreeNodePicker(
            UIElement host, List<StateTreeNodeTypes.Entry> entries, @Nullable StateTreeNodeTypes.Entry current) {
        super(host, Item::root);
        title.setText("es.state_tree.editor.picker.node");
        tailLabel.setText("es.state_tree.editor.picker.hint");
        searchField.setId("es_st_node_search");
        setPopupSize(200, 150);
        for (StateTreeNodeTypes.Entry entry : entries) {
            Category at = top;
            for (String level : entry.categoryPath()) {
                at = at.child(level);
            }
            at.entries.add(entry);
        }
        TreeList<TreeNode<Item, Void>> tree = addContentTree();
        tree.setFlattenRoot(true);
        var builder = TreeBuilder.<Item, Void>start(Item.root());
        build(builder, top, null);
        TreeNode<Item, Void> root = builder.build();
        tree.setRoot(root);
        tree.expandAllNodesIf(root, node -> true);
        if (current != null) {
            // Unreal's Replace With opens on the node's own entry, selected
            select(tree, root, current);
        }
    }

    private static boolean select(
            TreeList<TreeNode<Item, Void>> tree, TreeNode<Item, Void> node, StateTreeNodeTypes.Entry entry) {
        if (node.getKey().entry != null && node.getKey().entry.id().equals(entry.id())) {
            tree.setSelected(List.of(node), false);
            return true;
        }
        for (TreeNode<Item, Void> child : node.getChildren()) {
            if (select(tree, child, entry)) {
                return true;
            }
        }
        return false;
    }

    /** Opens the picker at the cursor; {@code onPicked} is handed the entry chosen — nothing when it is dismissed. */
    static void show(
            UIElement host,
            float x,
            float y,
            List<StateTreeNodeTypes.Entry> entries,
            @Nullable StateTreeNodeTypes.Entry current,
            Consumer<StateTreeNodeTypes.Entry> onPicked) {
        new StateTreeNodePicker(host, entries, current).show(x, y, picked -> {
            if (picked != null && picked.entry != null) {
                onPicked.accept(picked.entry);
            }
        });
    }

    /** {@code category}'s levels then its entries — or, with {@code words}, only what they find. */
    private static void build(TreeBuilder<Item, Void> builder, Category category, @Nullable String words) {
        List<Map.Entry<String, Category>> children = new ArrayList<>(category.children.entrySet());
        children.sort(
                Comparator.comparing(entry -> entry.getValue().name.getString().toLowerCase(Locale.ROOT)));
        for (Map.Entry<String, Category> entry : children) {
            Category child = entry.getValue();
            boolean named = words != null && StateTreeEditorOps.searchMatches(words, child.name.getString());
            if (words == null || named || child.holdsMatch(words)) {
                builder.branch(Item.category(child.name, entry.getKey()), b -> build(b, child, named ? null : words));
            }
        }
        List<StateTreeNodeTypes.Entry> entries = new ArrayList<>(category.entries);
        entries.sort(Comparator.comparing(entry -> nameOf(entry).getString().toLowerCase(Locale.ROOT)));
        for (StateTreeNodeTypes.Entry entry : entries) {
            if (words == null
                    || StateTreeEditorOps.searchMatches(words, nameOf(entry).getString())) {
                builder.leaf(Item.of(entry), null);
            }
        }
    }

    private static Component nameOf(StateTreeNodeTypes.Entry entry) {
        return StateTreeTexts.text(entry.name());
    }

    /** Unreal's search: the tree kept, filtered and open; nothing typed shows the whole tree again. */
    @Override
    protected void onSearchWordChanged(String word) {
        if (word.isBlank()) {
            clearSearchResult();
            return;
        }
        clearKeyboardSelection();
        var builder = TreeBuilder.<Item, Void>start(Item.root());
        build(builder, top, word);
        TreeNode<Item, Void> root = builder.build();
        Style.importantPipeline(searchTree.getLayout(), l -> l.display(TaffyDisplay.FLEX));
        searchTree.setRoot(root);
        searchTree.expandAllNodesIf(root, node -> true);
        Style.importantPipeline(treeContainer.getLayout(), l -> l.display(TaffyDisplay.NONE));
    }

    @Override
    protected boolean isDecidable(ITreeNode<Item, ?> node) {
        return node.getKey().entry != null;
    }

    @Override
    protected boolean isClickToExpand(ITreeNode<Item, ?> node) {
        return node.getKey().entry == null;
    }

    @Override
    protected void onRowBuilt(TreeList<TreeNode<Item, Void>> tree, TreeNode<Item, Void> node, UIElement ui) {
        ui.setId((tree == searchTree ? "es_st_node_found_" : "es_st_node_pick_") + node.getKey().uiId);
    }

    /** A level of categories: its name, the levels under it, the entries filed in it. */
    private static final class Category {
        final Component name;
        final Map<String, Category> children = new LinkedHashMap<>();
        final List<StateTreeNodeTypes.Entry> entries = new ArrayList<>();

        Category(Component name) {
            this.name = name;
        }

        Category child(String level) {
            return children.computeIfAbsent(level, key -> new Category(Component.translatable(key)));
        }

        boolean holdsMatch(String words) {
            for (StateTreeNodeTypes.Entry entry : entries) {
                if (StateTreeEditorOps.searchMatches(words, nameOf(entry).getString())) {
                    return true;
                }
            }
            for (Category child : children.values()) {
                if (StateTreeEditorOps.searchMatches(words, child.name.getString()) || child.holdsMatch(words)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** One row: an entry, or a category. */
    static final class Item implements ILibraryItem {
        @Nullable
        final StateTreeNodeTypes.Entry entry;

        private final IGuiTexture icon;
        private final Component name;
        final String uiId;

        private Item(@Nullable StateTreeNodeTypes.Entry entry, IGuiTexture icon, Component name, String uiId) {
            this.entry = entry;
            this.icon = icon;
            this.name = name;
            this.uiId = uiId;
        }

        static Item of(StateTreeNodeTypes.Entry entry) {
            IGuiTexture icon = IGuiTexture.EMPTY;
            try {
                icon = StateTreeNodeIcons.texture(entry.create());
            } catch (RuntimeException ignored) {
                // an entry whose node cannot be made here is listed without its icon
            }
            return new Item(entry, icon, nameOf(entry), entry.id().replaceAll("[^A-Za-z0-9_]", "_"));
        }

        /** Unreal's category row: bold, no icon ({@code SStateTreeNodeTypePicker.cpp:299, 353}). */
        static Item category(Component name, String key) {
            return new Item(
                    null,
                    IGuiTexture.EMPTY,
                    name.copy().withStyle(ChatFormatting.BOLD),
                    "category_" + key.replace('.', '_').replace('|', '_'));
        }

        static Item root() {
            return new Item(null, IGuiTexture.EMPTY, Component.empty(), "root");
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
            return name.getString();
        }
    }
}
