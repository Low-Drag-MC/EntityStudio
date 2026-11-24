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
import java.util.LinkedHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Unity's Add Component: a popup at the cursor with a search field over the categorised list, rather than a modal
 * dialog listing everything at once.
 *
 * <p>It is LDLib2's {@code ItemLibraryPanel}, the window the node graph opens to pick a node (split out of the graph
 * for this), which is why it drags, resizes, searches and answers the arrow keys without any of that written here.
 *
 * <p>It offers only what would actually be attached: a type {@link ESObject#addRefusalReason} would turn away is left
 * out, because an entry picked and then silently dropped is a click that does nothing and explains nothing.
 */
public final class AddComponentLibrary extends ItemLibraryPanel<AddComponentLibrary.Entry> {

    private final ESObject object;

    private AddComponentLibrary(ESObject object, UIElement host) {
        super(host, Entry::root);
        this.object = object;
        title.setText("es.inspector.add_component");
        tailLabel.setText("es.inspector.add_component.hint");
        searchField.setId("es_add_component_search");
        // wider than the graph's default: these rows are words rather than node names, and "Skinned Mesh Renderer"
        // clipped at 150 reads as a different component
        setPopupSize(190, 200);
        // the description beside the list has paragraphs and a property list to fit, not a node's one line
        descriptionWidth = 210;

        var tree = addContentTree();
        // the root is "everything"; showing a row for it would cost a click before any real choice
        tree.setFlattenRoot(true);
        TreeNode<Entry, Void> root = buildEntries();
        tree.setRoot(root);
        // every category open: there are a handful, and a list that opens folded asks for a click before it has
        // shown anything to choose between
        tree.expandAllNodesIf(root, node -> true);
    }

    /**
     * What was chosen: the kind, and how to make it (the kind's own factory, or one of its
     * {@linkplain ESComponentType#presets() presets}).
     */
    public record Pick(ESComponentType type, Supplier<? extends ESComponent> factory) {}

    /**
     * Opens the picker at the cursor and hands the choice back: the picker decides what may be offered, the caller
     * what attaching one means (and pushes the undo entry). Dismissing it calls nothing.
     */
    public static void show(ESObject object, UIElement host, float mouseX, float mouseY, Consumer<Pick> onPicked) {
        var library = new AddComponentLibrary(object, host);
        library.show(mouseX, mouseY, picked -> {
            if (picked != null && picked.type != null && picked.factory != null) {
                onPicked.accept(new Pick(picked.type, picked.factory));
            }
        });
    }

    /**
     * Category folders in registration order, each holding the types that named it — and a type with
     * presets as a folder of its own, one row per preset.
     */
    private TreeNode<Entry, Void> buildEntries() {
        var builder = TreeBuilder.<Entry, Void>start(Entry.root());
        var categories = new LinkedHashMap<String, Entry>();
        for (ESComponentType type : ESComponents.all()) {
            ESComponent probe = ESComponents.create(type.id());
            if (probe == null || object.addRefusalReason(probe) != null) {
                continue; // unknown, or an add that would be refused
            }
            Entry category = categories.computeIfAbsent(type.category(), Entry::category);
            if (type.presets().isEmpty()) {
                builder.branch(category, b -> b.leaf(Entry.of(type), null));
            } else {
                builder.branch(
                        category,
                        b -> b.branch(Entry.folderOf(type), f -> {
                            for (ESComponentType.Preset preset : type.presets()) {
                                f.leaf(Entry.of(type, preset), null);
                            }
                        }));
            }
        }
        return builder.build();
    }

    /** What the highlighted kind is, beside the list, as a node's description is in the node library. */
    @Override
    @Nullable
    protected UIElement createDescriptionUI(Entry item) {
        return item.type == null ? null : ComponentDescriptions.build(item.type, item.preset);
    }

    @Override
    protected void onRowBuilt(TreeList<TreeNode<Entry, Void>> tree, TreeNode<Entry, Void> node, UIElement ui) {
        // addressable, so a UI test presses the actual row instead of calling what it is wired to.
        // The two trees are told apart because both hold the same entries while a search is running.
        ui.setId((tree == searchTree ? "es_found_" : "es_pick_") + node.getKey().uiId);
    }

    /** One row: a component type or one of its presets, or a folder holding some. */
    static final class Entry implements ILibraryItem {
        @Nullable
        private final ESComponentType type;
        /** The way of adding it this row stands for, if it is one of its type's presets. */
        @Nullable
        private final ESComponentType.Preset preset;
        /** How a pick of this row makes its component; null for a folder, which is not a pick. */
        @Nullable
        private final Supplier<? extends ESComponent> factory;

        private final IGuiTexture icon;
        private final Component displayName;
        private final String searchableName;
        private final String uiId;

        private Entry(
                @Nullable ESComponentType type,
                @Nullable ESComponentType.Preset preset,
                @Nullable Supplier<? extends ESComponent> factory,
                IGuiTexture icon,
                Component displayName,
                String searchableName,
                String uiId) {
            this.type = type;
            this.preset = preset;
            this.factory = factory;
            this.icon = icon;
            this.displayName = displayName;
            this.searchableName = searchableName;
            this.uiId = uiId;
        }

        static Entry of(ESComponentType type) {
            // the id, so typing "mesh" finds mesh_renderer whether or not the language file is loaded
            return new Entry(
                    type,
                    null,
                    () -> ESComponents.create(type.id()),
                    ComponentIcons.of(type),
                    Component.translatable(type.displayName()),
                    type.id(),
                    type.id());
        }

        /**
         * One way of adding a kind. Searchable by the kind's id and the preset's, so "collider" lists
         * every way of adding one and "trigger" finds that one.
         */
        static Entry of(ESComponentType type, ESComponentType.Preset preset) {
            return new Entry(
                    type,
                    preset,
                    preset.factory(),
                    ComponentIcons.of(type),
                    Component.translatable(preset.displayName()),
                    type.id() + " " + preset.id(),
                    type.id() + "_" + preset.id());
        }

        /** A kind with presets: its own folder, drawn with its icon, which is not itself a pick. */
        static Entry folderOf(ESComponentType type) {
            // the type, so the folder describes its kind; still not a pick, having no factory
            return new Entry(
                    type,
                    null,
                    null,
                    ComponentIcons.of(type),
                    Component.translatable(type.displayName()),
                    type.id(),
                    type.id());
        }

        static Entry category(String key) {
            return new Entry(null, null, null, Icons.FOLDER, Component.translatable(key), key, key.replace('.', '_'));
        }

        /** The throwaway root the search results hang from; flattened, so never drawn. */
        static Entry root() {
            return new Entry(null, null, null, IGuiTexture.EMPTY, Component.empty(), "", "root");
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
