package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ILibraryItem;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemLibraryPanel;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.function.Consumer;

/**
 * <b>Unity's Add Component</b>: a popup at the cursor with a search field over the categorised list,
 * rather than a modal dialog in the middle of the screen listing everything at once.
 *
 * <p>It is LDLib2's {@code ItemLibraryPanel} — the same window the node graph opens to pick a node,
 * which is why it drags, resizes, searches and answers the arrow keys without any of that being
 * written here. That window used to be welded to the graph; it was split in two so this could be the
 * second thing to use it instead of the second thing to look like it.
 *
 * <p><b>It offers only what would actually be attached.</b> A type
 * {@link ESObject#addRefusalReason} would turn away is left out, because an entry that can be picked
 * and then silently dropped is a click that does nothing and explains nothing.
 */
final class AddComponentLibrary extends ItemLibraryPanel<AddComponentLibrary.Entry> {

    private final ESObject object;

    private AddComponentLibrary(ESObject object, UIElement host) {
        super(host, Entry::root);
        this.object = object;
        title.setText("entitystudio.inspector.add_component");
        tailLabel.setText("entitystudio.inspector.add_component.hint");
        searchField.setId("es_add_component_search");
        // wider than the graph's default, because these rows are English words rather than node
        // names — "Skinned Mesh Renderer" is clipped at 150 and reads as a different component
        setPopupSize(190, 200);

        var tree = addContentTree();
        // the root is "everything"; showing a row for it would cost a click before any real choice
        tree.setFlattenRoot(true);
        TreeNode<Entry, Void> root = buildEntries();
        tree.setRoot(root);
        // every category open: there are a handful of them, and a list that opens folded asks for a
        // click before it has shown you anything to choose between
        tree.expandAllNodesIf(root, node -> true);
    }

    /**
     * Opens the picker at the cursor and hands the chosen <b>kind</b> back — the picker decides what
     * may be offered, the caller decides what attaching one means (which is where the undo entry is
     * pushed). Dismissing it calls nothing.
     */
    static void show(ESObject object, UIElement host, float mouseX, float mouseY,
                     Consumer<ESComponentType> onPicked) {
        var library = new AddComponentLibrary(object, host);
        library.show(mouseX, mouseY, picked -> {
            ESComponentType type = picked == null ? null : picked.type;
            if (type != null) {
                onPicked.accept(type);
            }
        });
    }

    /** Category folders in registration order, each holding the types that named it. */
    private TreeNode<Entry, Void> buildEntries() {
        var builder = TreeBuilder.<Entry, Void>start(Entry.root());
        var categories = new LinkedHashMap<String, Entry>();
        for (ESComponentType type : ESComponents.all()) {
            ESComponent probe = ESComponents.create(type.id());
            if (probe == null || object.addRefusalReason(probe) != null) {
                continue;   // unknown, or an add that would be refused
            }
            Entry category = categories.computeIfAbsent(type.category(), Entry::category);
            builder.branch(category, b -> b.leaf(Entry.of(type), null));
        }
        return builder.build();
    }

    @Override
    protected void onRowBuilt(TreeList<TreeNode<Entry, Void>> tree, TreeNode<Entry, Void> node, UIElement ui) {
        // addressable, so a UI test presses the actual row instead of calling what it is wired to.
        // The two trees are told apart because both hold the same entries while a search is running.
        ui.setId((tree == searchTree ? "es_found_" : "es_pick_") + node.getKey().uiId);
    }

    /** One row: a component type, or a category folder holding some. */
    static final class Entry implements ILibraryItem {
        @Nullable
        private final ESComponentType type;
        private final IGuiTexture icon;
        private final Component displayName;
        private final String searchableName;
        private final String uiId;

        private Entry(@Nullable ESComponentType type, IGuiTexture icon, Component displayName,
                      String searchableName, String uiId) {
            this.type = type;
            this.icon = icon;
            this.displayName = displayName;
            this.searchableName = searchableName;
            this.uiId = uiId;
        }

        static Entry of(ESComponentType type) {
            // the id, so typing "mesh" finds mesh_renderer whether or not the language file is loaded
            return new Entry(type, ComponentIcons.of(type), Component.translatable(type.displayName()),
                    type.id(), type.id());
        }

        static Entry category(String key) {
            return new Entry(null, Icons.FOLDER, Component.translatable(key), key,
                    key.replace('.', '_'));
        }

        /** The throwaway root the search results hang from; flattened, so never drawn. */
        static Entry root() {
            return new Entry(null, IGuiTexture.EMPTY, Component.empty(), "", "root");
        }

        @Override
        public IGuiTexture getIcon() {
            return icon;
        }

        @Override
        public Component getDisplayName() {
            return displayName;
        }

        @Override
        public String getSearchableName() {
            return searchableName;
        }
    }
}
