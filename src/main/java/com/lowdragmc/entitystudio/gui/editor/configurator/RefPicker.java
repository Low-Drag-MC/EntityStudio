package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * What an object or component reference points at, picked from the prefab's own tree: None first, then the
 * Hierarchy as it stands. For a component, an object is only a way through to the components on it that the field
 * takes, and an object with none of those anywhere under it is left out. A search keeps the tree's shape — what matches
 * with everything above it — and a component matches by its object's name too, so typing a bone's name lists what is on
 * that bone.
 */
public final class RefPicker extends ItemLibraryPanel<RefPicker.Entry> {

    /** Picks an object ({@code accepts} null) or a component of one of these classes. */
    @Nullable
    private final List<Class<? extends ESComponent>> accepts;

    private final ESObject root;

    private RefPicker(
            UIElement host,
            ESObject root,
            @Nullable List<Class<? extends ESComponent>> accepts,
            @Nullable Object current) {
        super(host, Entry::root);
        this.root = root;
        this.accepts = accepts;
        title.setText(accepts == null ? "es.ref_picker.object" : "es.ref_picker.component");
        tailLabel.setText("es.ref_picker.hint");
        searchField.setId("es_ref_search");
        setPopupSize(180, 220);
        // over a Dialog (zIndex 1) when a reference row inside one opens it, as Menu and Selector's lists are
        style(style -> style.zIndex(2));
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
     * Opens the picker at the cursor over {@code root}'s tree; {@code onPicked} is handed the object or component chosen,
     * or null for None — nothing when it is dismissed.
     */
    public static void show(
            UIElement host,
            float x,
            float y,
            ESObject root,
            @Nullable List<Class<? extends ESComponent>> accepts,
            @Nullable Object current,
            Consumer<@Nullable Object> onPicked) {
        new RefPicker(host, root, accepts, current).show(x, y, picked -> {
            if (picked != null && picked.pickable) {
                onPicked.accept(picked.target);
            }
        });
    }

    private TreeNode<Entry, Void> build(Predicate<Entry> matches) {
        var builder = TreeBuilder.<Entry, Void>start(Entry.root());
        Entry none = Entry.none();
        if (matches.test(none)) {
            builder.leaf(none, null);
        }
        if (offers(root, matches)) {
            addObject(builder, root, matches);
        }
        return builder.build();
    }

    private void addObject(TreeBuilder<Entry, Void> builder, ESObject object, Predicate<Entry> matches) {
        Entry row = Entry.of(object, accepts == null);
        List<Entry> components = components(object, matches);
        List<ESObject> children = object.childObjects().stream()
                .filter(child -> offers(child, matches))
                .toList();
        if (components.isEmpty() && children.isEmpty()) {
            builder.leaf(row, null);
            return;
        }
        builder.branch(row, b -> {
            components.forEach(component -> b.leaf(component, null));
            children.forEach(child -> addObject(b, child, matches));
        });
    }

    /** Whether {@code object} or anything under it is offered and matches. */
    private boolean offers(ESObject object, Predicate<Entry> matches) {
        boolean self = accepts == null
                ? matches.test(Entry.of(object, true))
                : !components(object, matches).isEmpty();
        return self || object.childObjects().stream().anyMatch(child -> offers(child, matches));
    }

    private List<Entry> components(ESObject object, Predicate<Entry> matches) {
        if (accepts == null) {
            return List.of();
        }
        List<Entry> found = new ArrayList<>();
        for (ESComponent component : object.components()) {
            if (InspectorFields.takes(accepts, component)) {
                Entry entry = Entry.of(component, object);
                if (matches.test(entry)) {
                    found.add(entry);
                }
            }
        }
        return found;
    }

    @Nullable
    private static TreeNode<Entry, Void> find(TreeNode<Entry, Void> node, @Nullable Object target) {
        Entry entry = node.getKey();
        if (entry.pickable && entry.target == target) {
            return node;
        }
        for (TreeNode<Entry, Void> child : node.getChildren()) {
            TreeNode<Entry, Void> found = find(child, target);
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

    /** An object with children is a pick too, when objects are what is picked; its arrow opens it. */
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
        ui.setId((tree == searchTree ? "es_ref_found_" : "es_ref_pick_") + node.getKey().uiId);
    }

    /** The picture an object is shown with, as its Hierarchy row shows it. */
    public static IGuiTexture iconOf(ESObject object) {
        if (PrefabUtility.isOutermostInstanceRoot(object)) {
            return ESIcons.PREFAB;
        }
        IGuiTexture first = ComponentIcons.ofFirstComponent(object);
        return first == null ? Icons.MODEL : first;
    }

    /** A component's name: its kind's, numbered when its object has more than one of that kind. */
    public static Component nameOf(ESComponent component) {
        Component kind = component.componentType().label();
        int[] place = placeOf(component);
        return place[1] > 1 ? Component.empty().append(kind).append(" #" + place[0]) : kind;
    }

    /** Which of its kind on its object {@code component} is, from 1, and how many of that kind the object has. */
    private static int[] placeOf(ESComponent component) {
        ESObject owner = component.owner();
        int index = 1;
        int same = 0;
        if (owner != null) {
            for (ESComponent other : owner.components()) {
                if (other.type().equals(component.type())) {
                    same++;
                    if (other == component) {
                        index = same;
                    }
                }
            }
        }
        return new int[] {index, Math.max(same, 1)};
    }

    /** One row: None, an object, or a component. */
    public static final class Entry implements ILibraryItem {
        @Nullable
        final Object target;

        final boolean pickable;
        private final IGuiTexture icon;
        private final Component name;
        final String searchable;
        final String uiId;

        private Entry(
                @Nullable Object target,
                boolean pickable,
                IGuiTexture icon,
                Component name,
                String searchable,
                String uiId) {
            this.target = target;
            this.pickable = pickable;
            this.icon = icon;
            this.name = name;
            this.searchable = searchable.toLowerCase(Locale.ROOT);
            this.uiId = uiId;
        }

        static Entry none() {
            return new Entry(null, true, Icons.REMOVE, Component.translatable("es.ref_picker.none"), "none", "none");
        }

        static Entry of(ESObject object, boolean pickable) {
            return new Entry(
                    object,
                    pickable,
                    iconOf(object),
                    Component.literal(object.name()),
                    object.name(),
                    idOf(object.name()));
        }

        static Entry of(ESComponent component, ESObject owner) {
            Component name = nameOf(component);
            int[] place = placeOf(component);
            return new Entry(
                    component,
                    true,
                    ComponentIcons.of(component.componentType()),
                    name,
                    owner.name() + " " + name.getString() + " " + component.type(),
                    idOf(owner.name()) + "_" + component.type() + (place[1] > 1 ? "_" + place[0] : ""));
        }

        static Entry root() {
            return new Entry(null, false, IGuiTexture.EMPTY, Component.empty(), "", "root");
        }

        private static String idOf(String text) {
            return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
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
