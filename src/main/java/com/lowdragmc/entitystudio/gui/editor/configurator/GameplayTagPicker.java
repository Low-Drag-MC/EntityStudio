package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ILibraryItem;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemLibraryPanel;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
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
import org.lwjgl.glfw.GLFW;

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
 *   <li>A well-formed name nobody declared is offered while it is searched for, and can be typed into the name
 *       field below the list, so the first field that needs a new tag can name it and a table can declare it
 *       later. The name field follows the selected row; Enter in it, or Use, chooses what it holds.</li>
 * </ul>
 */
final class GameplayTagPicker extends ItemLibraryPanel<GameplayTagPicker.Item> {

    private final TreeList<TreeNode<Item, Void>> tree;
    /** The registered tags under each one, the roots under {@link GameplayTag#NONE}; read once, at open. */
    private final Map<GameplayTag, List<GameplayTag>> children = new HashMap<>();

    private final NameField nameField = new NameField();

    /**
     * The name field: a name put in it from outside — the selected row's — is checked as a typed one is, which
     * {@link TextField#setText} does not do, so a row chosen after a bad name typed is not left red.
     */
    private static final class NameField extends TextField {
        void hold(String name) {
            setText(name, false);
            onRawTextUpdate();
        }
    }

    private GameplayTagPicker(UIElement host) {
        super(host, Item::root);
        title.setText("es.tag_picker.title");
        tailLabel.setText("es.tag_picker.hint");
        searchField.setId("es_tag_picker_search");
        setPopupSize(180, 236);
        nameField.setId("es_tag_picker_name");
        nameField.setCharValidator(GameplayTagPicker::fitsAName);
        nameField.setTextValidator(GameplayTagPicker::isName);
        nameField.textFieldStyle(style -> style.placeholder(Component.translatable("es.tag_picker.name")));
        nameField.style(style -> style.tooltips(Component.translatable("es.tag_picker.name.tips")));
        nameField.layout(layout -> layout.flex(1));
        nameField.setTextResponder(this::onNameTyped);
        Button use = new Button();
        use.setText("es.tag_picker.use");
        use.setId("es_tag_picker_use");
        use.setOnClick(event -> chooseTyped());
        UIElement nameBar = new UIElement()
                .layout(layout -> layout.flexDirection(FlexDirection.ROW)
                        .alignItems(AlignItems.CENTER)
                        .gapAll(2))
                .addChildren(nameField, use);
        addChildAt(nameBar, getChildren().indexOf(tailBar));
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
        String name = current == null ? "" : current;
        // a name no row holds (undeclared) is still what the field holds
        picker.nameField.hold(name);
        picker.reveal(name);
    }

    /** What the name field may take as it is typed: a tag name's own characters, lower case. */
    static boolean fitsAName(char typed) {
        return (typed >= 'a' && typed <= 'z')
                || (typed >= '0' && typed <= '9')
                || typed == '_'
                || typed == '-'
                || typed == '.';
    }

    /** Whether {@code text} is a tag name as written — {@code aa.bb.cc}, lower case — or empty, for None. */
    static boolean isName(String text) {
        return GameplayTag.isWellFormed(text) && text.equals(GameplayTag.canonical(text));
    }

    /** Chooses what the name field holds, declared or not; nothing while it is not a name. */
    private void chooseTyped() {
        String name = nameField.getRawText();
        if (isName(name)) {
            onNodeDecided(named(name));
        }
    }

    /**
     * A name typed over the selected row's: the row is no longer what Enter or Use would choose, so it is let go of,
     * and the description beside the list is the typed name's.
     */
    private void onNameTyped(String name) {
        if (selectedItem != null && name.equals(selectedItem.name)) {
            return;
        }
        clearKeyboardSelection();
        updateDescription(named(name));
    }

    private static Item named(String name) {
        if (name.isEmpty()) {
            return Item.none();
        }
        GameplayTag declared = GameplayTags.lookup(name);
        return declared != null && declared.isRegistered() ? Item.of(declared) : Item.undeclared(name);
    }

    /** The selected row's name, put in the name field — what Enter there or Use chooses until it is typed over. */
    @Override
    protected void prepareSelectedItemData(@Nullable Item item) {
        if (item != null && item.name != null) {
            nameField.hold(item.name);
        }
    }

    @Override
    protected void onKeyDown(UIEvent event) {
        if ((event.keyCode == GLFW.GLFW_KEY_ENTER || event.keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && nameField.isFocused()) {
            chooseTyped();
            event.stopPropagation();
            return;
        }
        super.onKeyDown(event);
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
