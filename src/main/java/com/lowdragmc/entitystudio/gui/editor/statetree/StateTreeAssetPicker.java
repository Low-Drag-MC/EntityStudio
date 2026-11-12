package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ILibraryItem;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemLibraryPanel;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which tree a Linked Asset state runs</b> — Unreal's asset picker menu as its Linked Asset row opens it
 * ({@code SPropertyMenuAssetPicker.cpp:60-240}): Create New Asset, which makes a tree of this tree's kind
 * ({@code StateTreeStateDetails.cpp:247-266}); the current asset's Edit and Clear; then the trees to pick from — only those
 * of this tree's kind, its schema ({@code :268-271}; a tree with none offers every tree), this tree among them (its compile
 * says a tree may not link itself), by name — the current one selected as it opens. Copy and Paste are the row's own right
 * click menu's, as every asset row's are.
 */
final class StateTreeAssetPicker extends ItemLibraryPanel<StateTreeAssetPicker.Entry> {

    /** What a row does when it is picked. */
    enum Action {
        CREATE,
        EDIT,
        CLEAR,
        PICK
    }

    private StateTreeAssetPicker(UIElement host, Predicate<CompoundTag> ofItsKind, @Nullable String current) {
        super(host, Entry::root);
        title.setText("es.state_tree.editor.details.linked_asset");
        tailLabel.setText("es.state_tree.editor.picker.hint");
        searchField.setId("es_st_asset_search");
        setPopupSize(190, 240);
        TreeList<TreeNode<Entry, Void>> tree = addContentTree();
        tree.setFlattenRoot(true);
        boolean set = current != null && !current.isEmpty();
        var builder = TreeBuilder.<Entry, Void>start(Entry.root());
        builder.branch(
                Entry.group("es.state_tree.editor.picker.asset.create", "create_new"),
                b -> b.leaf(
                        new Entry(
                                Action.CREATE,
                                null,
                                Icons.ADD_FILE,
                                Component.translatable("es.state_tree.editor.picker.asset.state_tree"),
                                "create"),
                        null));
        builder.branch(Entry.group("es.state_tree.editor.picker.asset.current", "current"), b -> {
            if (set) {
                b.leaf(
                        new Entry(
                                Action.EDIT,
                                current,
                                Icons.EDIT_FILE,
                                Component.translatable("es.state_tree.editor.picker.asset.edit"),
                                "edit"),
                        null);
            }
            b.leaf(
                    new Entry(
                            Action.CLEAR,
                            null,
                            Icons.REMOVE,
                            Component.translatable("es.state_tree.editor.picker.asset.clear"),
                            "clear"),
                    null);
        });
        List<IResourcePath> paths = new ArrayList<>();
        Map<String, Integer> named = new HashMap<>();
        for (var entry : AssetLookup.listResourceEntries(StateTreeResource.INSTANCE)) {
            CompoundTag payload = entry.getResource();
            if (payload == null || !ofItsKind.test(payload)) {
                continue;
            }
            paths.add(entry.path());
            named.merge(AssetLookup.displayName(entry.path()), 1, Integer::sum);
        }
        List<Entry> trees = new ArrayList<>();
        for (IResourcePath path : paths) {
            String name = AssetLookup.displayName(path);
            // two trees of one name told apart by the folder each is in — on screen and to a test
            String folder = named.get(name) > 1 ? folderOf(path) : "";
            trees.add(new Entry(
                    Action.PICK,
                    path.getPathWithType(),
                    StateTreeResource.INSTANCE.getIcon(),
                    Component.literal(folder.isEmpty() ? name : name + " (" + folder + ")"),
                    "tree_" + name + (folder.isEmpty() ? "" : "_" + folder)));
        }
        trees.sort(Comparator.comparing(entry -> entry.name.getString(), String.CASE_INSENSITIVE_ORDER));
        builder.branch(Entry.group("es.state_tree.editor.picker.asset.browse", "browse"), b -> {
            for (Entry entry : trees) {
                b.leaf(entry, null);
            }
        });
        TreeNode<Entry, Void> root = builder.build();
        tree.setRoot(root);
        tree.expandAllNodesIf(root, node -> true);
        if (set) {
            TreeNode<Entry, Void> picked = find(root, current);
            if (picked != null) {
                // told, so the panel takes it as its selection: Enter picks it again
                tree.setSelected(List.of(picked), true);
            }
        }
    }

    /** The folder an asset is in — the last one on its path — or nothing for one at the top of its provider. */
    private static String folderOf(IResourcePath path) {
        String full = path.getPath().replace('\\', '/');
        int file = full.lastIndexOf('/');
        if (file <= 0) {
            return "";
        }
        String parent = full.substring(0, file);
        return parent.substring(Math.max(parent.lastIndexOf('/'), parent.lastIndexOf(':')) + 1);
    }

    /** The tree row for {@code ref}, or null. */
    @Nullable
    private static TreeNode<Entry, Void> find(TreeNode<Entry, Void> node, String ref) {
        if (node.getKey().action == Action.PICK && ref.equals(node.getKey().ref)) {
            return node;
        }
        for (TreeNode<Entry, Void> child : node.getChildren()) {
            TreeNode<Entry, Void> found = find(child, ref);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * Opens the picker at the cursor for the trees {@code ofItsKind} takes, the tree {@code current} selected;
     * {@code onPicked} is handed the row chosen — nothing when it is dismissed.
     */
    static void show(
            UIElement host,
            float x,
            float y,
            Predicate<CompoundTag> ofItsKind,
            @Nullable String current,
            Consumer<Entry> onPicked) {
        new StateTreeAssetPicker(host, ofItsKind, current).show(x, y, picked -> {
            if (picked != null && picked.action != null) {
                onPicked.accept(picked);
            }
        });
    }

    @Override
    protected boolean isDecidable(ITreeNode<Entry, ?> node) {
        return node.getKey().action != null;
    }

    @Override
    protected boolean isEntryItem(Entry item) {
        return item.action != null;
    }

    @Override
    protected void onRowBuilt(TreeList<TreeNode<Entry, Void>> tree, TreeNode<Entry, Void> node, UIElement ui) {
        ui.setId((tree == searchTree ? "es_st_asset_found_" : "es_st_asset_pick_") + node.getKey().uiId);
    }

    /** One row: an action, a tree, or a section's heading. */
    static final class Entry implements ILibraryItem {
        @Nullable
        final Action action;
        /** The tree picked, or the one Edit opens. */
        @Nullable
        final String ref;

        private final IGuiTexture icon;
        private final Component name;
        final String uiId;

        private Entry(@Nullable Action action, @Nullable String ref, IGuiTexture icon, Component name, String uiId) {
            this.action = action;
            this.ref = ref;
            this.icon = icon;
            this.name = name;
            this.uiId = uiId;
        }

        static Entry group(String key, String uiId) {
            return new Entry(null, null, IGuiTexture.EMPTY, Component.translatable(key), "group_" + uiId);
        }

        static Entry root() {
            return new Entry(null, null, IGuiTexture.EMPTY, Component.empty(), "root");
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
