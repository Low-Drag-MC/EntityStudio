package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ILibraryItem;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemLibraryPanel;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import dev.vfyjxf.taffy.style.TaffyDisplay;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The tag picker's popup — Unreal's {@code SGameplayTagPicker}: every declared tag as a tree by its dotted path, a
 * search that keeps the path of what it found, and the chosen tag's comment beside the list.
 *
 * <p>It is LDLib2's {@code ItemLibraryPanel}, the window the node graph and Add Component open, so it drags,
 * resizes and answers the arrow keys and Enter the same way.
 *
 * <ul>
 *   <li>Every row is a tag, the folders too: {@code state} is as much a tag as {@code state.stunned}, and an
 *       author looking for "any state" is looking for it.</li>
 *   <li>None is the first row: the field is emptied.</li>
 *   <li>A well-formed name nobody declared is offered while it is typed, so the first field that needs a new
 *       tag can name it and a table can declare it later.</li>
 * </ul>
 */
final class GameplayTagPicker extends ItemLibraryPanel<GameplayTagPicker.Item> {

    private final TreeList<TreeNode<Item, Void>> tree;
    /** The registered tags under each one, the roots under {@link GameplayTag#NONE}; read once, at open. */
    private final Map<GameplayTag, List<GameplayTag>> children = new HashMap<>();

    private GameplayTagPicker(UIElement host) {
        super(host, Item::root);
        title.setText("es.tag_picker.title");
        tailLabel.setText("es.tag_picker.hint");
        searchField.setId("es_tag_picker_search");
        setPopupSize(180, 220);
        for (GameplayTag tag : GameplayTags.registered()) {
            GameplayTag parent = tag.parent() == null ? GameplayTag.NONE : tag.parent();
            children.computeIfAbsent(parent, key -> new ArrayList<>()).add(tag);
        }
        tree = addContentTree();
        // the root is "everything"; a row for it would cost a click before any real choice
        tree.setFlattenRoot(true);
        var builder = TreeBuilder.<Item, Void>start(Item.root());
        builder.leaf(Item.none(), null);
        addTags(builder, GameplayTag.NONE, null);
        tree.setRoot(builder.build());
    }

    /**
     * Opens it at the cursor on {@code current}, its path unfolded and the row selected, and hands back the name
     * picked — empty for None. Dismissing it hands back nothing.
     */
    static void show(UIElement host, float mouseX, float mouseY, String current, Consumer<String> onPicked) {
        var picker = new GameplayTagPicker(host);
        picker.show(mouseX, mouseY, picked -> {
            if (picked != null && picked.name != null) {
                onPicked.accept(picked.name);
            }
        });
        picker.reveal(current == null ? "" : current);
    }

    private void reveal(String current) {
        var root = tree.getRoot();
        if (root == null) {
            return;
        }
        for (var node : root.flatten()) {
            if (node instanceof TreeNode<Item, Void> row && current.equals(row.getKey().name)) {
                tree.expandNodeAlongPath(row);
                tree.setSelected(List.of(row), true);
                return;
            }
        }
    }

    /** The tags under {@code parent}, each a branch of its own children — only those in {@code only}, if given. */
    private void addTags(TreeBuilder<Item, Void> builder, GameplayTag parent, @Nullable Set<GameplayTag> only) {
        for (GameplayTag tag : children.getOrDefault(parent, List.of())) {
            if (only != null && !only.contains(tag)) {
                continue;
            }
            if (children.containsKey(tag)) {
                builder.branch(Item.of(tag), branch -> addTags(branch, tag, only));
            } else {
                builder.leaf(Item.of(tag), null);
            }
        }
    }

    /**
     * The tags whose names hold the word, with the path down to them unfolded, rather than LDLib2's flat list: a list
     * of {@code stunned} rows from three trees cannot be told apart, and the path is what a tag means.
     */
    @Override
    protected void onSearchWordChanged(String word) {
        String wanted = word.trim().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            clearSearchResult();
            return;
        }
        clearKeyboardSelection();
        var builder = TreeBuilder.<Item, Void>start(Item.root());
        String undeclared = undeclared(wanted);
        if (undeclared != null) {
            builder.leaf(Item.undeclared(undeclared), null);
        }
        addTags(builder, GameplayTag.NONE, matching(wanted));
        var found = builder.build();
        Style.importantPipeline(searchTree.getLayout(), l -> l.display(TaffyDisplay.FLEX));
        searchTree.setRoot(found);
        searchTree.expandAllNodesIf(found, node -> true);
        Style.importantPipeline(treeContainer.getLayout(), l -> l.display(TaffyDisplay.NONE));
    }

    /**
     * The registered tags whose names hold {@code wanted} — or whose short name in the language does, so a search
     * in the reader's own language finds them — and every tag on the way down to them.
     */
    static Set<GameplayTag> matching(String wanted) {
        Set<GameplayTag> shown = new HashSet<>();
        for (GameplayTag tag : GameplayTags.registered()) {
            if (tag.name().contains(wanted) || GameplayTagLabels.shortNameHolds(tag.name(), wanted)) {
                for (GameplayTag each = tag; each != null; each = each.parent()) {
                    shown.add(each);
                }
            }
        }
        return shown;
    }

    /** What was typed, as a tag of its own — when it could be one and nothing declared it; null otherwise. */
    @Nullable
    static String undeclared(String wanted) {
        if (wanted.isEmpty() || !GameplayTag.isWellFormed(wanted)) {
            return null;
        }
        GameplayTag declared = GameplayTags.lookup(wanted);
        return declared != null && declared.isRegistered() ? null : GameplayTag.canonical(wanted);
    }

    /** Every row but the root: a folder is a tag too. */
    @Override
    protected boolean isDecidable(ITreeNode<Item, ?> node) {
        return node.getKey().name != null;
    }

    @Override
    protected void onRowBuilt(TreeList<TreeNode<Item, Void>> list, TreeNode<Item, Void> node, UIElement ui) {
        // addressable, so a UI test presses the actual row; the two trees hold the same tags while a search runs
        ui.setId((list == searchTree ? "es_tag_found_" : "es_tag_pick_")
                + node.getKey().uiId());
    }

    /** The name, what it is for, and who declared it. */
    @Override
    @Nullable
    protected UIElement createDescriptionUI(Item item) {
        if (item.name == null) {
            return null;
        }
        var container = new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.gapAll(3);
        });
        if (item.name.isEmpty()) {
            container.addChildren(
                    text(Component.translatable("es.tag_picker.none").withStyle(ChatFormatting.BOLD)),
                    text(Component.translatable("es.tag_picker.none.description")));
            return container;
        }
        container.addChild(text(Component.literal(GameplayTagLabels.withShortName(item.name, item.name))
                .withStyle(ChatFormatting.BOLD)));
        GameplayTag tag = GameplayTags.lookup(item.name);
        if (tag == null || !tag.isRegistered()) {
            container.addChild(text(Component.translatable("es.tag_picker.undeclared.description")));
            return container;
        }
        String description = GameplayTagLabels.description(tag);
        container.addChild(text(
                description.isEmpty()
                        ? Component.translatable("es.tag_picker.no_comment").withStyle(ChatFormatting.GRAY)
                        : Component.literal(description)));
        if (!tag.source().isEmpty()) {
            container.addChild(text(
                    Component.translatable("es.tag_picker.source", tag.source()).withStyle(ChatFormatting.GRAY)));
        }
        return container;
    }

    private static Label text(Component text) {
        return (Label) new Label()
                .textStyle(style ->
                        style.textWrap(TextWrap.WRAP).adaptiveHeight(true).fontSize(6))
                .setText(text)
                .layout(layout -> layout.widthPercent(100));
    }

    /**
     * One row: a tag by its full name, drawn by its last segment; None, whose name is empty; or the root, whose
     * name is null.
     */
    record Item(@Nullable String name, Component displayName) implements ILibraryItem {

        static Item of(GameplayTag tag) {
            return new Item(tag.name(), Component.literal(GameplayTagLabels.withShortName(tag.leaf(), tag.name())));
        }

        static Item none() {
            return new Item("", Component.translatable("es.tag_picker.none").withStyle(ChatFormatting.ITALIC));
        }

        static Item undeclared(String name) {
            return new Item(name, Component.translatable("es.tag_picker.undeclared", name));
        }

        static Item root() {
            return new Item(null, Component.empty());
        }

        String uiId() {
            return name == null ? "root" : name.isEmpty() ? "none" : name.replace('.', '_');
        }

        @Override
        public IGuiTexture getIcon() {
            return IGuiTexture.EMPTY;
        }

        @Override
        public Component getDisplayName() {
            return displayName;
        }

        @Override
        public String getSearchableName() {
            return name == null ? "" : name;
        }
    }
}
