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
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * <b>Which node to add</b> — Unreal's {@code SStateTreeNodeTypePicker} ({@code ue-editor.md} §7): the types a list takes, filed
 * by their category's levels — categories first, by name, then the types by name — every level open. Searching keeps the
 * tree: every word typed must be in a type's name, or in a category's, which then shows all it holds. A category is not a
 * pick; picking is a double click or Enter, as every LDLib2 picker's (Unreal picks on a single click).
 */
final class StateTreeNodePicker extends ItemLibraryPanel<StateTreeNodePicker.Entry> {

    private final Category top = new Category(Component.empty());

    private StateTreeNodePicker(UIElement host, List<StateTreeNodeTypes.Type> types,
                                @Nullable StateTreeNodeTypes.Type current) {
        super(host, Entry::root);
        title.setText("es.state_tree.editor.picker.node");
        tailLabel.setText("es.state_tree.editor.picker.hint");
        searchField.setId("es_st_node_search");
        setPopupSize(200, 150);
        for (StateTreeNodeTypes.Type type : types) {
            Category at = top;
            for (String level : type.categoryPath()) {
                at = at.child(level);
            }
            at.types.add(type);
        }
        TreeList<TreeNode<Entry, Void>> tree = addContentTree();
        tree.setFlattenRoot(true);
        var builder = TreeBuilder.<Entry, Void>start(Entry.root());
        build(builder, top, null);
        TreeNode<Entry, Void> root = builder.build();
        tree.setRoot(root);
        tree.expandAllNodesIf(root, node -> true);
        if (current != null) {
            // Unreal's Replace With opens on the node's own type, selected
            selectType(tree, root, current);
        }
    }

    private static boolean selectType(TreeList<TreeNode<Entry, Void>> tree, TreeNode<Entry, Void> node,
                                      StateTreeNodeTypes.Type type) {
        if (node.getKey().type == type) {
            tree.setSelected(List.of(node), false);
            return true;
        }
        for (TreeNode<Entry, Void> child : node.getChildren()) {
            if (selectType(tree, child, type)) {
                return true;
            }
        }
        return false;
    }

    /** Opens the picker at the cursor; {@code onPicked} is handed the type chosen — nothing when it is dismissed. */
    static void show(UIElement host, float x, float y, List<StateTreeNodeTypes.Type> types,
                     @Nullable StateTreeNodeTypes.Type current, Consumer<StateTreeNodeTypes.Type> onPicked) {
        new StateTreeNodePicker(host, types, current).show(x, y, picked -> {
            if (picked != null && picked.type != null) {
                onPicked.accept(picked.type);
            }
        });
    }

    /** {@code category}'s levels then its types — or, with {@code words}, only what they find. */
    private static void build(TreeBuilder<Entry, Void> builder, Category category, @Nullable String words) {
        List<Map.Entry<String, Category>> children = new ArrayList<>(category.children.entrySet());
        children.sort(Comparator.comparing(entry -> entry.getValue().name.getString().toLowerCase(Locale.ROOT)));
        for (Map.Entry<String, Category> entry : children) {
            Category child = entry.getValue();
            boolean named = words != null && StateTreeEditorOps.searchMatches(words, child.name.getString());
            if (words == null || named || child.holdsMatch(words)) {
                builder.branch(Entry.category(child.name, entry.getKey()), b -> build(b, child, named ? null : words));
            }
        }
        List<StateTreeNodeTypes.Type> types = new ArrayList<>(category.types);
        types.sort(Comparator.comparing(type -> StateTreeTexts.typeName(type).getString().toLowerCase(Locale.ROOT)));
        for (StateTreeNodeTypes.Type type : types) {
            if (words == null || StateTreeEditorOps.searchMatches(words, StateTreeTexts.typeName(type).getString())) {
                builder.leaf(Entry.of(type), null);
            }
        }
    }

    /** Unreal's search: the tree kept, filtered and open; nothing typed shows the whole tree again. */
    @Override
    protected void onSearchWordChanged(String word) {
        if (word.isBlank()) {
            clearSearchResult();
            return;
        }
        clearKeyboardSelection();
        var builder = TreeBuilder.<Entry, Void>start(Entry.root());
        build(builder, top, word);
        TreeNode<Entry, Void> root = builder.build();
        Style.importantPipeline(searchTree.getLayout(), l -> l.display(TaffyDisplay.FLEX));
        searchTree.setRoot(root);
        searchTree.expandAllNodesIf(root, node -> true);
        Style.importantPipeline(treeContainer.getLayout(), l -> l.display(TaffyDisplay.NONE));
    }

    @Override
    protected boolean isDecidable(ITreeNode<Entry, ?> node) {
        return node.getKey().type != null;
    }

    @Override
    protected boolean isClickToExpand(ITreeNode<Entry, ?> node) {
        return node.getKey().type == null;
    }

    @Override
    protected void onRowBuilt(TreeList<TreeNode<Entry, Void>> tree, TreeNode<Entry, Void> node, UIElement ui) {
        ui.setId((tree == searchTree ? "es_st_node_found_" : "es_st_node_pick_") + node.getKey().uiId);
    }

    /** A level of categories: its name, the levels under it, the types filed in it. */
    private static final class Category {
        final Component name;
        final Map<String, Category> children = new LinkedHashMap<>();
        final List<StateTreeNodeTypes.Type> types = new ArrayList<>();

        Category(Component name) {
            this.name = name;
        }

        Category child(String level) {
            return children.computeIfAbsent(level, key -> new Category(Component.translatable(key)));
        }

        boolean holdsMatch(String words) {
            for (StateTreeNodeTypes.Type type : types) {
                if (StateTreeEditorOps.searchMatches(words, StateTreeTexts.typeName(type).getString())) {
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

    /** One row: a type, or a category. */
    static final class Entry implements ILibraryItem {
        @Nullable
        final StateTreeNodeTypes.Type type;
        private final IGuiTexture icon;
        private final Component name;
        final String uiId;

        private Entry(@Nullable StateTreeNodeTypes.Type type, IGuiTexture icon, Component name, String uiId) {
            this.type = type;
            this.icon = icon;
            this.name = name;
            this.uiId = uiId;
        }

        static Entry of(StateTreeNodeTypes.Type type) {
            IGuiTexture icon = IGuiTexture.EMPTY;
            try {
                icon = StateTreeNodeIcons.texture(type.create());
            } catch (RuntimeException ignored) {
                // a type that cannot be made here is listed without its icon
            }
            return new Entry(type, icon, StateTreeTexts.typeName(type), type.id().replace(':', '_'));
        }

        /** Unreal's category row: bold, no icon ({@code SStateTreeNodeTypePicker.cpp:299, 353}). */
        static Entry category(Component name, String key) {
            return new Entry(null, IGuiTexture.EMPTY, name.copy().withStyle(net.minecraft.ChatFormatting.BOLD),
                    "category_" + key.replace('.', '_').replace('|', '_'));
        }

        static Entry root() {
            return new Entry(null, IGuiTexture.EMPTY, Component.empty(), "root");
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
