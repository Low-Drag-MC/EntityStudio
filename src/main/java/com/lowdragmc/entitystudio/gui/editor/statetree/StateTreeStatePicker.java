package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOutline;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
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
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where a transition goes</b> — Unreal's state-link picker ({@code StateTreeStateLinkDetails}, {@code ue-editor.md} §5.4):
 * the kinds of target first — None, Parent, Next State, Next Selectable State, Next Parent, Next Selectable Parent, Tree
 * Succeeded, Tree Failed — then the tree's states, a state that cannot be selected left out but its children kept; the
 * current target selected as it opens. A search keeps the tree as Unreal's compact tree view does: any word in a state's name
 * keeps it with all under it and all above it ({@link StateTreeEditorOutline#search}), every row open. For a Linked state's
 * subtree ({@code subtreesOnly}) only Subtree states, and no kinds.
 */
final class StateTreeStatePicker extends ItemLibraryPanel<StateTreeStatePicker.Entry> {

    private final StateTreeEditorData data;
    private final boolean subtreesOnly;

    private StateTreeStatePicker(
            UIElement host, StateTreeEditorData data, boolean subtreesOnly, @Nullable StateTreeStateLink current) {
        super(host, Entry::root);
        this.data = data;
        this.subtreesOnly = subtreesOnly;
        title.setText("es.state_tree.editor.picker.state");
        tailLabel.setText("es.state_tree.editor.picker.hint");
        searchField.setId("es_st_state_search");
        setPopupSize(170, 220);
        TreeList<TreeNode<Entry, Void>> tree = addContentTree();
        tree.setFlattenRoot(true);
        var builder = TreeBuilder.<Entry, Void>start(Entry.root());
        if (!subtreesOnly) {
            for (TransitionType kind : new TransitionType[] {
                TransitionType.NONE,
                TransitionType.PARENT,
                TransitionType.NEXT_STATE,
                TransitionType.NEXT_SELECTABLE_STATE,
                TransitionType.NEXT_PARENT,
                TransitionType.NEXT_SELECTABLE_PARENT,
                TransitionType.SUCCEEDED,
                TransitionType.FAILED
            }) {
                StateTreeStateLink link = new StateTreeStateLink(kind);
                builder.leaf(
                        Entry.of(
                                link,
                                StateTreeTexts.target(data, link),
                                "kind_" + kind.name().toLowerCase()),
                        null);
            }
        }
        builder.branch(Entry.group("es.state_tree.editor.picker.states"), b -> {
            for (StateTreeEditorState state : data.subTrees) {
                addState(b, state, null);
            }
        });
        TreeNode<Entry, Void> root = builder.build();
        tree.setRoot(root);
        tree.expandAllNodesIf(root, node -> true);
        TreeNode<Entry, Void> picked = current == null ? null : find(root, current);
        if (picked != null) {
            // told, so the panel takes it as its selection: Enter picks it again
            tree.setSelected(List.of(picked), true);
        }
    }

    /** {@code state}'s row and its children's — of those {@code kept}, when a search is on. */
    private void addState(TreeBuilder<Entry, Void> builder, StateTreeEditorState state, @Nullable Set<UUID> kept) {
        if (kept != null && !kept.contains(state.id)) {
            return;
        }
        boolean listed =
                state.selectionBehavior != SelectionBehavior.NONE && (!subtreesOnly || state.type == StateType.SUBTREE);
        if (!listed) {
            for (StateTreeEditorState child : state.children) {
                addState(builder, child, kept);
            }
            return;
        }
        Entry entry = Entry.of(StateTreeStateLink.to(state), StateTreeTexts.stateName(state), "state_" + state.id);
        if (state.children.isEmpty()) {
            builder.leaf(entry, null);
        } else {
            builder.branch(entry, b -> {
                for (StateTreeEditorState child : state.children) {
                    addState(b, child, kept);
                }
            });
        }
    }

    /** The row for where {@code link} goes, or null. */
    @Nullable
    private static TreeNode<Entry, Void> find(TreeNode<Entry, Void> node, StateTreeStateLink link) {
        StateTreeStateLink here = node.getKey().link;
        if (here != null
                && here.linkType == link.linkType
                && (link.linkType != TransitionType.GOTO_STATE || Objects.equals(here.id, link.id))) {
            return node;
        }
        for (TreeNode<Entry, Void> child : node.getChildren()) {
            TreeNode<Entry, Void> found = find(child, link);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The search as Unreal's compact tree view's: the states kept as a tree, not a list of names. */
    @Override
    protected void onSearchWordChanged(String word) {
        if (word.isBlank()) {
            clearSearchResult();
            return;
        }
        clearKeyboardSelection();
        Set<UUID> kept = StateTreeEditorOutline.search(data, word);
        var builder = TreeBuilder.<Entry, Void>start(Entry.root());
        for (StateTreeEditorState state : data.subTrees) {
            addState(builder, state, kept);
        }
        TreeNode<Entry, Void> root = builder.build();
        Style.importantPipeline(searchTree.getLayout(), l -> l.display(TaffyDisplay.FLEX));
        searchTree.setRoot(root);
        searchTree.expandAllNodesIf(root, node -> true);
        Style.importantPipeline(treeContainer.getLayout(), l -> l.display(TaffyDisplay.NONE));
    }

    /**
     * Opens the picker at the cursor, {@code current} selected; {@code onPicked} is handed the link chosen — nothing when it
     * is dismissed.
     */
    static void show(
            UIElement host,
            float x,
            float y,
            StateTreeEditorData data,
            boolean subtreesOnly,
            @Nullable StateTreeStateLink current,
            Consumer<StateTreeStateLink> onPicked) {
        new StateTreeStatePicker(host, data, subtreesOnly, current).show(x, y, picked -> {
            if (picked != null && picked.link != null) {
                onPicked.accept(picked.link);
            }
        });
    }

    /** A state with children is a pick too, as in Unreal's compact tree; its arrow opens it. */
    @Override
    protected boolean isDecidable(ITreeNode<Entry, ?> node) {
        return node.getKey().link != null;
    }

    @Override
    protected boolean isClickToExpand(ITreeNode<Entry, ?> node) {
        return node.getKey().link == null;
    }

    @Override
    protected void onRowBuilt(TreeList<TreeNode<Entry, Void>> tree, TreeNode<Entry, Void> node, UIElement ui) {
        ui.setId((tree == searchTree ? "es_st_found_" : "es_st_pick_") + node.getKey().uiId);
    }

    /** One row: a kind of target, a state, or the states' heading. */
    static final class Entry implements ILibraryItem {
        @Nullable
        final StateTreeStateLink link;

        private final IGuiTexture icon;
        private final Component name;
        private final String searchable;
        final String uiId;

        private Entry(
                @Nullable StateTreeStateLink link, IGuiTexture icon, Component name, String searchable, String uiId) {
            this.link = link;
            this.icon = icon;
            this.name = name;
            this.searchable = searchable;
            this.uiId = uiId;
        }

        static Entry of(StateTreeStateLink link, Component name, String uiId) {
            return new Entry(
                    link,
                    link.linkType == TransitionType.GOTO_STATE ? Icons.WIDGET_GROUP : Icons.RIGHT,
                    name,
                    name.getString(),
                    uiId);
        }

        static Entry group(String key) {
            return new Entry(null, Icons.FOLDER, Component.translatable(key), key, "group");
        }

        static Entry root() {
            return new Entry(null, IGuiTexture.EMPTY, Component.empty(), "", "root");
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
