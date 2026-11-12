package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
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
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which type</b> — Unreal's {@code STypeSelector} ({@code ue-editor.md} §2.4) over the types a parameter can be
 * ({@link StateTreeTypeCatalog}): by name, with each type's icon; searched by every word typed; the current type selected; a
 * pick is a double click or Enter, as the node and state pickers. With {@code withNone} the first entry is None — a payload
 * that is no class.
 */
final class StateTreeTypePicker extends ItemLibraryPanel<StateTreeTypePicker.Entry> {

    private final List<StateTreeTypeCatalog.Choice> choices;
    private final boolean withNone;

    private StateTreeTypePicker(UIElement host, @Nullable Class<?> current, boolean withNone) {
        super(host, Entry::root);
        this.choices = StateTreeTypeCatalog.all();
        this.withNone = withNone;
        title.setText("es.state_tree.editor.picker.type");
        tailLabel.setText("es.state_tree.editor.picker.hint");
        searchField.setId("es_st_type_search");
        setPopupSize(180, 160);
        TreeList<TreeNode<Entry, Void>> tree = addContentTree();
        tree.setFlattenRoot(true);
        TreeNode<Entry, Void> root = build(null);
        tree.setRoot(root);
        for (TreeNode<Entry, Void> node : root.getChildren()) {
            Entry entry = node.getKey();
            if (entry.none ? current == null : current != null && entry.type == StateTreeTypeCatalog.unbox(current)) {
                tree.setSelected(List.of(node), false);
            }
        }
    }

    /** Opens the picker at the cursor; {@code onPicked} is handed the class chosen — null for None. */
    static void show(
            UIElement host,
            float x,
            float y,
            @Nullable Class<?> current,
            boolean withNone,
            Consumer<Class<?>> onPicked) {
        new StateTreeTypePicker(host, current, withNone).show(x, y, picked -> {
            if (picked != null && (picked.none || picked.type != null)) {
                onPicked.accept(picked.none ? null : picked.type);
            }
        });
    }

    private TreeNode<Entry, Void> build(@Nullable String words) {
        var builder = TreeBuilder.<Entry, Void>start(Entry.root());
        if (withNone
                && (words == null
                        || StateTreeEditorOps.searchMatches(
                                words,
                                Component.translatable("es.state_tree.editor.type.none")
                                        .getString()))) {
            builder.leaf(Entry.none(), null);
        }
        for (StateTreeTypeCatalog.Choice choice : choices) {
            if (words == null
                    || StateTreeEditorOps.searchMatches(words, choice.name().getString())) {
                builder.leaf(Entry.of(choice), null);
            }
        }
        return builder.build();
    }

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
        Style.importantPipeline(treeContainer.getLayout(), l -> l.display(TaffyDisplay.NONE));
    }

    @Override
    protected boolean isDecidable(ITreeNode<Entry, ?> node) {
        return node.getKey().none || node.getKey().type != null;
    }

    @Override
    protected void onRowBuilt(TreeList<TreeNode<Entry, Void>> tree, TreeNode<Entry, Void> node, UIElement ui) {
        ui.setId((tree == searchTree ? "es_st_type_found_" : "es_st_type_pick_") + node.getKey().uiId);
    }

    /** One row: a type, or None. */
    static final class Entry implements ILibraryItem {
        @Nullable
        final Class<?> type;

        final boolean none;
        private final IGuiTexture icon;
        private final Component name;
        final String uiId;

        private Entry(@Nullable Class<?> type, boolean none, IGuiTexture icon, Component name, String uiId) {
            this.type = type;
            this.none = none;
            this.icon = icon;
            this.name = name;
            this.uiId = uiId;
        }

        static Entry of(StateTreeTypeCatalog.Choice choice) {
            return new Entry(
                    choice.type(),
                    false,
                    choice.icon(),
                    choice.name(),
                    choice.type().getName().replace('.', '_').replace('$', '_').toLowerCase(Locale.ROOT));
        }

        static Entry none() {
            return new Entry(
                    null, true, IGuiTexture.EMPTY, Component.translatable("es.state_tree.editor.type.none"), "none");
        }

        static Entry root() {
            return new Entry(null, false, IGuiTexture.EMPTY, Component.empty(), "root");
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
