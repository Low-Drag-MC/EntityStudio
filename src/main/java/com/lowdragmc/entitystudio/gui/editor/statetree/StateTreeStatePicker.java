package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ILibraryItem;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemLibraryPanel;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * <b>Where a transition goes</b> — Unreal's state-link picker ({@code StateTreeStateLinkDetails}, {@code ue-editor.md} §5.4):
 * the kinds of target first — None, Parent, Next State, Next Selectable State, Next Parent, Next Selectable Parent, Tree
 * Succeeded, Tree Failed — then the tree's states, searchable, a state that cannot be selected left out but its children
 * kept. For a Linked state's subtree ({@code subtreesOnly}) only Subtree states, and no kinds.
 */
final class StateTreeStatePicker extends ItemLibraryPanel<StateTreeStatePicker.Entry> {

    private StateTreeStatePicker(UIElement host, StateTreeEditorData data, boolean subtreesOnly) {
        super(host, Entry::root);
        title.setText("es.state_tree.editor.picker.state");
        tailLabel.setText("es.state_tree.editor.picker.hint");
        searchField.setId("es_st_state_search");
        setPopupSize(170, 220);
        TreeList<TreeNode<Entry, Void>> tree = addContentTree();
        tree.setFlattenRoot(true);
        var builder = TreeBuilder.<Entry, Void>start(Entry.root());
        if (!subtreesOnly) {
            for (TransitionType kind : new TransitionType[]{TransitionType.NONE, TransitionType.PARENT,
                    TransitionType.NEXT_STATE, TransitionType.NEXT_SELECTABLE_STATE, TransitionType.NEXT_PARENT,
                    TransitionType.NEXT_SELECTABLE_PARENT, TransitionType.SUCCEEDED, TransitionType.FAILED}) {
                StateTreeStateLink link = new StateTreeStateLink(kind);
                builder.leaf(Entry.of(link, StateTreeTexts.target(data, link), "kind_" + kind.name().toLowerCase()),
                        null);
            }
        }
        builder.branch(Entry.group("es.state_tree.editor.picker.states"), b -> {
            for (StateTreeEditorState state : data.subTrees) {
                addState(b, state, subtreesOnly);
            }
        });
        TreeNode<Entry, Void> root = builder.build();
        tree.setRoot(root);
        tree.expandAllNodesIf(root, node -> true);
    }

    private static void addState(TreeBuilder<Entry, Void> builder, StateTreeEditorState state, boolean subtreesOnly) {
        boolean listed = state.selectionBehavior != SelectionBehavior.NONE
                && (!subtreesOnly || state.type == StateType.SUBTREE);
        if (!listed) {
            for (StateTreeEditorState child : state.children) {
                addState(builder, child, subtreesOnly);
            }
            return;
        }
        Entry entry = Entry.of(StateTreeStateLink.to(state), StateTreeTexts.stateName(state), "state_" + state.id);
        if (state.children.isEmpty()) {
            builder.leaf(entry, null);
        } else {
            builder.branch(entry, b -> {
                for (StateTreeEditorState child : state.children) {
                    addState(b, child, subtreesOnly);
                }
            });
        }
    }

    /** Opens the picker at the cursor; {@code onPicked} is handed the link chosen — nothing when it is dismissed. */
    static void show(UIElement host, float x, float y, StateTreeEditorData data, boolean subtreesOnly,
                     Consumer<StateTreeStateLink> onPicked) {
        new StateTreeStatePicker(host, data, subtreesOnly).show(x, y, picked -> {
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

        private Entry(@Nullable StateTreeStateLink link, IGuiTexture icon, Component name, String searchable, String uiId) {
            this.link = link;
            this.icon = icon;
            this.name = name;
            this.searchable = searchable;
            this.uiId = uiId;
        }

        static Entry of(StateTreeStateLink link, Component name, String uiId) {
            return new Entry(link, link.linkType == TransitionType.GOTO_STATE ? Icons.WIDGET_GROUP : Icons.RIGHT,
                    name, name.getString(), uiId);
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
