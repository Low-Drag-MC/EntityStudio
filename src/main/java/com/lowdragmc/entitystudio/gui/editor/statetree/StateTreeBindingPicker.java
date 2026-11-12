package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings.Member;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings.Section;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings.SourceStruct;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ILibraryItem;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemLibraryPanel;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import dev.vfyjxf.taffy.style.TaffyDisplay;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>What to bind a property to</b> — Unreal's binding menu ({@code SPropertyBinding::OnGenerateDelegateMenu},
 * {@code 52-research/ue-binding-ui.md} §2) as a searchable list: Remove Binding under "Bindings" when the row is bound; Promote
 * to Parameter (a destination per section, or one entry when the row can read one struct); then a section per place — Global,
 * a state's path, its enter conditions, a transition — holding each struct that can be bound whole or has a member that fits,
 * its members under it, an array's element with its index box. Searching keeps the tree: every word typed must be in an
 * entry's name, or in one above it, which then shows all it holds. A pick is a double click or Enter.
 */
final class StateTreeBindingPicker extends ItemLibraryPanel<StateTreeBindingPicker.Entry> {

    /**
     * What a pick asks for: Remove Binding, a promotion into a parameters struct, or a source — with {@code function} a new
     * property function of that type, {@code source}'s segments the path in its data.
     */
    record Pick(
            Kind kind,
            @Nullable PropertyBindingPath source,
            @Nullable StateTreeEditorBindings.Destination destination,
            @Nullable StateTreeNodeTypes.Type function) {
        Pick(
                Kind kind,
                @Nullable PropertyBindingPath source,
                @Nullable StateTreeEditorBindings.Destination destination) {
            this(kind, source, destination, null);
        }
    }

    enum Kind {
        ROOT,
        HEADING,
        REMOVE,
        PROMOTE,
        DESTINATION,
        STRUCT,
        MEMBER,
        ELEMENT,
        /** A property function's category folder (Unreal's submenu). */
        CATEGORY,
        FUNCTION
    }

    private final List<Section> sections;
    private final List<StateTreeEditorBindings.FunctionChoice> functions;
    private final boolean bound;
    private final List<StateTreeEditorBindings.Destination> destinations;
    private final boolean promoteSubmenu;

    private StateTreeBindingPicker(UIElement host, StateTreeEditorData data, PropertyBindingPath target) {
        super(host, Entry::root);
        this.sections = StateTreeEditorBindings.sources(data, target);
        this.functions = StateTreeEditorBindings.functions(data, target);
        this.bound = StateTreeEditorBindings.at(data, target) != null;
        this.destinations = StateTreeEditorBindings.promoteDestinations(data, target);
        this.promoteSubmenu = StateTreeEditorBindings.promoteIsSubmenu(data, target);
        title.setText("es.state_tree.binding.picker");
        tailLabel.setText("es.state_tree.editor.picker.hint");
        searchField.setId("es_st_bind_search");
        setPopupSize(220, 180);
        TreeList<TreeNode<Entry, Void>> tree = addContentTree();
        tree.setFlattenRoot(true);
        TreeNode<Entry, Void> root = build(null);
        tree.setRoot(root);
        // headings and Promote open, structs closed (Unreal's submenus) — the root first, or nothing under it is
        // reached
        tree.expandAllNodesIf(
                root,
                node -> node.getKey().kind == Kind.ROOT
                        || node.getKey().kind == Kind.HEADING
                        || node.getKey().kind == Kind.PROMOTE);
    }

    /** Opens the menu at the cursor; {@code onPicked} is handed what was picked — nothing when it is dismissed. */
    static void show(
            UIElement host,
            float x,
            float y,
            StateTreeEditorData data,
            PropertyBindingPath target,
            Consumer<Pick> onPicked) {
        new StateTreeBindingPicker(host, data, target).show(x, y, picked -> {
            if (picked != null && picked.kind != Kind.ROOT && picked.kind != Kind.HEADING) {
                onPicked.accept(picked.pick());
            }
        });
    }

    // ---- the tree ----

    private TreeNode<Entry, Void> build(@Nullable String words) {
        var builder = TreeBuilder.<Entry, Void>start(Entry.root());
        if (bound) {
            branchIfAny(
                    builder,
                    Entry.heading(Component.translatable("es.state_tree.binding.menu.bindings"), "bindings"),
                    List.of(Entry.remove()),
                    words);
        }
        if (!destinations.isEmpty()) {
            if (promoteSubmenu) {
                Entry promote = Entry.promote(null);
                boolean named = words != null && matches(words, promote);
                List<Entry> places = new ArrayList<>();
                for (StateTreeEditorBindings.Destination destination : destinations) {
                    places.add(Entry.destination(destination));
                }
                if (words == null || named || anyMatches(words, places)) {
                    builder.branch(promote, b -> {
                        for (Entry place : places) {
                            if (words == null || named || matches(words, place)) {
                                b.branch(
                                        Entry.heading(
                                                Component.literal(place.destination.heading()),
                                                "promote_"
                                                        + place.destination
                                                                .struct()
                                                                .id()),
                                        bb -> bb.leaf(place, null));
                            }
                        }
                    });
                }
            } else {
                Entry promote = Entry.promote(destinations.getFirst());
                if (words == null || matches(words, promote)) {
                    builder.leaf(promote, null);
                }
            }
        }
        for (int i = 0; i < sections.size(); i++) {
            Section section = sections.get(i);
            Entry heading = Entry.heading(Component.literal(section.heading()), "section_" + i);
            boolean named = words != null && matches(words, heading);
            List<Entry> structs = new ArrayList<>();
            for (SourceStruct struct : section.structs()) {
                structs.add(Entry.struct(struct));
            }
            if (words != null && !named && structs.stream().noneMatch(entry -> holdsMatch(entry, words))) {
                continue;
            }
            builder.branch(heading, b -> {
                for (Entry struct : structs) {
                    addEntry(b, struct, named ? null : words);
                }
            });
        }
        addFunctions(builder, words);
        return builder.build();
    }

    /**
     * The last section — Unreal's "Property Functions" ({@code StateTreeBindingExtension.cpp:469-528}): each function that
     * fits, filed in its category's folders, a level each; picked whole, or by an Output or what is under one.
     */
    private void addFunctions(TreeBuilder<Entry, Void> builder, @Nullable String words) {
        if (functions.isEmpty()) {
            return;
        }
        Entry heading = Entry.heading(Component.literal(StateTreeEditorBindings.PROPERTY_FUNCTIONS), "functions");
        boolean named = words != null && matches(words, heading);
        String matching = named ? null : words;
        // the folders, as Unreal's category submenus: a node per level, the functions under the last
        CategoryFolder top = new CategoryFolder("");
        for (StateTreeEditorBindings.FunctionChoice choice : functions) {
            Entry entry = Entry.function(choice);
            // a folder the words name shows all it holds
            boolean folderNamed = matching != null
                    && choice.type().categoryPath().stream()
                            .anyMatch(level -> StateTreeEditorOps.searchMatches(
                                    matching, Component.translatable(level).getString()));
            if (matching != null && !folderNamed && !holdsMatch(entry, matching)) {
                continue;
            }
            CategoryFolder folder = top;
            for (String level : choice.type().categoryPath()) {
                folder = folder.child(level);
            }
            folder.entries.add(new Placed(entry, folderNamed ? null : matching));
        }
        if (top.isEmpty()) {
            return;
        }
        builder.branch(heading, b -> addFolder(b, top));
    }

    private void addFolder(TreeBuilder<Entry, Void> builder, CategoryFolder folder) {
        for (CategoryFolder child : folder.children.values()) {
            builder.branch(Entry.category(child.level(), child.path), b -> addFolder(b, child));
        }
        for (Placed placed : folder.entries) {
            addEntry(builder, placed.entry(), placed.words());
        }
    }

    /** A function in its folder, and the words its rows are filtered by — none under a folder the words name. */
    private record Placed(Entry entry, @Nullable String words) {}

    /** A category's level in the menu: its folders, then its functions. */
    private static final class CategoryFolder {
        final String path;
        final Map<String, CategoryFolder> children = new LinkedHashMap<>();
        final List<Placed> entries = new ArrayList<>();

        CategoryFolder(String path) {
            this.path = path;
        }

        CategoryFolder child(String level) {
            return children.computeIfAbsent(level, l -> new CategoryFolder(path + "|" + l));
        }

        boolean isEmpty() {
            return entries.isEmpty() && children.values().stream().allMatch(CategoryFolder::isEmpty);
        }

        String level() {
            return path.substring(path.lastIndexOf('|') + 1);
        }
    }

    /** {@code entry} and what it holds — or, with {@code words}, only what they find (all of it under a name they find). */
    private void addEntry(TreeBuilder<Entry, Void> builder, Entry entry, @Nullable String words) {
        if (words != null && !holdsMatch(entry, words)) {
            return;
        }
        boolean named = words != null && matches(words, entry);
        List<Entry> children = entry.children();
        if (children.isEmpty()) {
            builder.leaf(entry, null);
            return;
        }
        builder.branch(entry, b -> {
            for (Entry child : children) {
                addEntry(b, child, named ? null : words);
            }
        });
    }

    private void branchIfAny(
            TreeBuilder<Entry, Void> builder, Entry heading, List<Entry> entries, @Nullable String words) {
        boolean named = words != null && matches(words, heading);
        List<Entry> shown = entries.stream()
                .filter(entry -> words == null || named || matches(words, entry))
                .toList();
        if (!shown.isEmpty()) {
            builder.branch(heading, b -> shown.forEach(entry -> b.leaf(entry, null)));
        }
    }

    private boolean holdsMatch(Entry entry, String words) {
        if (matches(words, entry)) {
            return true;
        }
        for (Entry child : entry.children()) {
            if (holdsMatch(child, words)) {
                return true;
            }
        }
        return false;
    }

    private static boolean anyMatches(String words, List<Entry> entries) {
        return entries.stream().anyMatch(entry -> matches(words, entry));
    }

    private static boolean matches(String words, Entry entry) {
        return StateTreeEditorOps.searchMatches(words, entry.getSearchableName());
    }

    /** Unreal's search: the tree kept, filtered and open; nothing typed shows the whole tree again. */
    @Override
    protected void onSearchWordChanged(String word) {
        if (word.isBlank()) {
            clearSearchResult();
            return;
        }
        clearKeyboardSelection();
        TreeNode<Entry, Void> root = build(word);
        Style.importantPipeline(searchTree.getLayout(), l -> l.display(TaffyDisplay.FLEX));
        searchTree.setRoot(root);
        searchTree.expandAllNodesIf(root, node -> true);
        Style.importantPipeline(treeContainer.getLayout(), l -> l.display(TaffyDisplay.NONE));
    }

    @Override
    protected boolean isDecidable(ITreeNode<Entry, ?> node) {
        return node.getKey().decidable;
    }

    @Override
    protected boolean isClickToExpand(ITreeNode<Entry, ?> node) {
        return !node.isLeaf();
    }

    /** Ids for a UI test; an element's row gets its index box (Unreal's "Array Index", Enter in it picks). */
    @Override
    protected void onRowBuilt(TreeList<TreeNode<Entry, Void>> tree, TreeNode<Entry, Void> node, UIElement ui) {
        Entry entry = node.getKey();
        ui.setId((tree == searchTree ? "es_st_bind_found_" : "es_st_bind_pick_") + entry.uiId);
        if (entry.kind != Kind.ELEMENT) {
            return;
        }
        TextField index = new TextField();
        index.setNumbersOnlyInt(0, Integer.MAX_VALUE);
        index.setText(Integer.toString(entry.index), false);
        index.setId((tree == searchTree ? "es_st_bind_found_index_" : "es_st_bind_pick_index_") + entry.uiId);
        index.layout(l -> {
            l.width(24);
            l.height(10);
        });
        index.style(style -> style.tooltips(Component.translatable("es.state_tree.binding.menu.array_index")));
        index.setTextResponder(text -> {
            try {
                entry.index = Math.max(0, Integer.parseInt(text));
            } catch (NumberFormatException ignored) {
                entry.index = 0;
            }
        });
        // a click in the box is a click in the box, not on the row
        index.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
        index.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == GLFW.GLFW_KEY_ENTER && entry.decidable) {
                e.stopPropagation();
                onNodeDecided(entry);
            }
        });
        ui.addChild(index);
    }

    // ---- one row ----

    /** One row: a heading, an action, a struct, a member or an array's element. */
    static final class Entry implements ILibraryItem {
        final Kind kind;
        private final Component name;
        private final IGuiTexture icon;
        final String uiId;
        final boolean decidable;

        @Nullable
        final StateTreeEditorBindings.Destination destination;

        @Nullable
        final SourceStruct struct;

        @Nullable
        final Member member;
        /** For a member under an array's element: that element's row, whose index the path takes. */
        @Nullable
        final Entry elementOwner;
        /** A property function's row; for a member under one, the function it is in. */
        @Nullable
        final StateTreeEditorBindings.FunctionChoice function;
        /** An element row's index — its box. */
        int index;

        private Entry(
                Kind kind,
                Component name,
                IGuiTexture icon,
                String uiId,
                boolean decidable,
                @Nullable StateTreeEditorBindings.Destination destination,
                @Nullable SourceStruct struct,
                @Nullable Member member,
                @Nullable Entry elementOwner,
                @Nullable StateTreeEditorBindings.FunctionChoice function) {
            this.kind = kind;
            this.name = name;
            this.icon = icon;
            this.uiId = uiId;
            this.decidable = decidable;
            this.destination = destination;
            this.struct = struct;
            this.member = member;
            this.elementOwner = elementOwner;
            this.function = function;
        }

        static Entry root() {
            return new Entry(
                    Kind.ROOT, Component.empty(), IGuiTexture.EMPTY, "root", false, null, null, null, null, null);
        }

        static Entry heading(Component name, String key) {
            return new Entry(
                    Kind.HEADING,
                    name.copy().withStyle(ChatFormatting.GRAY),
                    IGuiTexture.EMPTY,
                    "heading_" + key,
                    false,
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        /** A category's folder: its level's name — a lang key or words — and the levels above, its id. */
        static Entry category(String level, String path) {
            return new Entry(
                    Kind.CATEGORY,
                    Component.translatable(level),
                    IGuiTexture.EMPTY,
                    "category_" + path.replaceAll("[^A-Za-z0-9_]", "_"),
                    false,
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        static Entry remove() {
            return new Entry(
                    Kind.REMOVE,
                    Component.translatable("es.state_tree.binding.menu.remove"),
                    Icons.REMOVE,
                    "remove",
                    true,
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        /** Promote to Parameter: the submenu ({@code only} null) or the single entry into {@code only}. */
        static Entry promote(@Nullable StateTreeEditorBindings.Destination only) {
            return new Entry(
                    Kind.PROMOTE,
                    Component.translatable("es.state_tree.binding.menu.promote"),
                    only == null ? IGuiTexture.EMPTY : Icons.ADD,
                    "promote",
                    only != null,
                    only,
                    null,
                    null,
                    null,
                    null);
        }

        static Entry destination(StateTreeEditorBindings.Destination destination) {
            return new Entry(
                    Kind.DESTINATION,
                    Component.translatable("es.state_tree.struct.parameters"),
                    IGuiTexture.EMPTY,
                    "destination_" + destination.struct().id(),
                    true,
                    destination,
                    null,
                    null,
                    null,
                    null);
        }

        static Entry struct(SourceStruct struct) {
            return new Entry(
                    Kind.STRUCT,
                    StateTreeTexts.text(struct.name()),
                    IGuiTexture.EMPTY,
                    "struct_" + struct.struct().id(),
                    struct.whole(),
                    null,
                    struct,
                    null,
                    null,
                    null);
        }

        /** A property function: its name and icon, picked whole when its one Output fits. */
        static Entry function(StateTreeEditorBindings.FunctionChoice choice) {
            StateTreeNodeBase node = choice.type().create();
            return new Entry(
                    Kind.FUNCTION,
                    StateTreeTexts.typeName(choice.type()),
                    StateTreeNodeIcons.texture(node),
                    "function_" + choice.type().id().replace(':', '_'),
                    choice.whole(),
                    null,
                    null,
                    null,
                    null,
                    choice);
        }

        static Entry member(
                Member member,
                @Nullable Entry elementOwner,
                @Nullable StateTreeEditorBindings.FunctionChoice function) {
            return new Entry(
                    Kind.MEMBER,
                    Component.literal(member.label()),
                    typeIcon(member.type()),
                    "member_" + key(member.path()),
                    member.fits(),
                    null,
                    null,
                    member,
                    elementOwner,
                    function);
        }

        static Entry element(
                Member member,
                @Nullable Entry elementOwner,
                @Nullable StateTreeEditorBindings.FunctionChoice function) {
            return new Entry(
                    Kind.ELEMENT,
                    Component.literal(member.label()),
                    typeIcon(member.type().element()),
                    "element_" + key(member.path()),
                    member.elementFits(),
                    null,
                    null,
                    member,
                    elementOwner,
                    function);
        }

        private static IGuiTexture typeIcon(StateTreePropertyType type) {
            Class<?> value = type.isContainer() && type.elementType() != null ? type.elementType() : type.type();
            StateTreeTypeCatalog.Choice choice = StateTreeTypeCatalog.of(value);
            return choice == null ? IGuiTexture.EMPTY : choice.icon();
        }

        /** {@code struct_path}: a path as an id. */
        static String key(PropertyBindingPath path) {
            return path.structId() + "_"
                    + path.toString().replace('.', '_').replace('[', '_').replace(']', '_');
        }

        /**
         * What is under the row: a struct's members; a function's; a member's; an element's — and after an array, its
         * element.
         */
        List<Entry> children() {
            List<Member> members =
                    switch (kind) {
                        case STRUCT -> struct.members();
                        case FUNCTION -> function.members();
                        case MEMBER -> member.members();
                        case ELEMENT -> member.elementMembers();
                        default -> List.of();
                    };
            Entry owner = kind == Kind.ELEMENT ? this : elementOwner;
            List<Entry> out = new ArrayList<>();
            for (Member child : members) {
                out.add(member(child, owner, function));
                if (child.elementPath() != null) {
                    out.add(element(child, owner, function));
                }
            }
            return out;
        }

        /** The pick this row is, its path given the indices of the element rows it is under. */
        Pick pick() {
            StateTreeNodeTypes.Type type = function == null ? null : function.type();
            return switch (kind) {
                case REMOVE -> new Pick(Kind.REMOVE, null, null);
                case PROMOTE, DESTINATION -> new Pick(Kind.PROMOTE, null, destination);
                case STRUCT ->
                    new Pick(
                            Kind.STRUCT,
                            PropertyBindingPath.empty(struct.struct().id()),
                            null);
                case FUNCTION -> new Pick(Kind.FUNCTION, function.wholePath(), null, type);
                case ELEMENT -> new Pick(Kind.ELEMENT, indexed(member.elementPath(), this), null, type);
                default -> new Pick(Kind.MEMBER, indexed(member.path(), elementOwner), null, type);
            };
        }

        /** {@code path} with each element row above it giving its segment its index. */
        private static PropertyBindingPath indexed(PropertyBindingPath path, @Nullable Entry owner) {
            PropertyBindingPath out = path;
            for (Entry at = owner; at != null; at = at.elementOwner) {
                PropertyBindingPath element = at.member.elementPath();
                int depth = element.segments().size() - 1;
                List<PropertyBindingPath.Segment> segments = new ArrayList<>(out.segments());
                PropertyBindingPath.Segment segment = segments.get(depth);
                segments.set(depth, new PropertyBindingPath.Segment(segment.name(), at.index));
                out = out.withSegments(segments);
            }
            return out;
        }

        @Override
        public IGuiTexture getIcon() {
            return icon;
        }

        @Override
        public Component getDisplayName() {
            return decidable || kind == Kind.HEADING || kind == Kind.ROOT || kind == Kind.CATEGORY
                    ? name
                    : name.copy().withStyle(style -> style.withColor(ColorPattern.LIGHT_GRAY.color));
        }

        @Override
        public String getSearchableName() {
            return name.getString();
        }
    }
}
