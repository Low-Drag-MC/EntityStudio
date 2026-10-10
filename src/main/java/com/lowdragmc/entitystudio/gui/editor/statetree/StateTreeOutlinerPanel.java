package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOutline;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.ColorBorderTexture;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * <b>The Outliner tab</b> — Unreal's {@code SStateTreeOutliner} over {@code SCompactTreeView} ({@code ue-editor-tabs.md} §2): the
 * states as a compact tree — the selection behaviour's icon in the state's colour, the name, a linked state's target, the
 * description as the tooltip, a switched-off state greyed — under a search box that keeps the states whose name holds any of
 * its words with their subtrees and the states above them, all open, the typed text lit. The selection is the document's, both
 * ways; the states that link or transition into it are outlined yellow, those it goes to green. Its menu and its keys (while
 * it has the focus) add, cut, copy, paste, duplicate, delete and switch states — no Rename, no Paste As Nodes, as Unreal's;
 * its rows are dragged before, onto or after another. Which states are folded is remembered per asset while the game runs.
 */
final class StateTreeOutlinerPanel extends UIElement {

    /** Unreal's search runs this long after the last key ({@code SSearchBox}, 0.25 s). */
    private static final long SEARCH_DELAY_MS = 250;
    /** Unreal's {@code Colors.StateLinkingIn} (yellow) and {@code Colors.StateLinkedOut} (green). */
    private static final IGuiTexture LINKING_IN = new ColorBorderTexture(1, 0xFFFFFF00);
    private static final IGuiTexture LINKED_OUT = new ColorBorderTexture(1, 0xFF00FF00);
    /** The folded states, per asset, for as long as the game runs (Unreal's static set of collapsed ids per asset). */
    private static final Map<Object, Set<UUID>> FOLDED = new HashMap<>();

    private final StateTreeEditorView host;
    private final StateTreeStatesPanel states;
    private final TextField search = new TextField();
    private final ScrollerView scroller = new ScrollerView();
    /** Takes the States view's rows dragged onto it too (Unreal's views share the drag of states). */
    private final TreeList<StateTreeStateNode> tree = new StateTreeStatesTree();
    private final StateTreeStateNode root;
    private final Map<UUID, StateTreeStateNode> rowNodes = new HashMap<>();
    /** The states the search keeps, null while it keeps all. */
    @Nullable
    private Set<UUID> shown;
    private String applied = "";
    private long searchAt = -1;
    private List<UUID> builtShape = List.of();
    private boolean syncingSelection;
    private StateTreeEditorOutline.Links links = new StateTreeEditorOutline.Links(Set.of(), Set.of());
    @Nullable
    private UUID pendingScroll;
    private int scrollTries;
    /** A row Shift+clicked on its arrow: its subtree to fold or open with it, once it has turned. */
    @Nullable
    private StateTreeStateNode subtreeFold;
    private boolean subtreeOpening;

    StateTreeOutlinerPanel(StateTreeEditorView host, StateTreeStatesPanel states) {
        this.host = host;
        this.states = states;
        this.root = new StateTreeStateNode(() -> host.document().data(), () -> shown);
        setId("es_st_outliner");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });

        UIElement bar = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.paddingAll(2);
            l.gapAll(2);
        });
        search.setId("es_st_outliner_search");
        search.layout(l -> {
            l.flex(1);
            l.height(12);
        });
        search.textFieldStyle(style -> style.placeholder(Component.translatable("es.state_tree.outliner.search")));
        search.setTextResponder(text -> searchAt = System.currentTimeMillis() + SEARCH_DELAY_MS);
        Button clear = StateTreeDetailsPanel.headerButton("✕", "es.state_tree.outliner.clear", e -> {
            search.setText("", true);
            searchAt = 0;
        });
        clear.setId("es_st_outliner_clear");
        bar.addChildren(search, clear);
        addChild(bar);

        scroller.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        addChild(scroller);
        scroller.addScrollViewChild(tree
                .setFlattenRoot(true)
                .setStaticTree(true)
                .setSupportMultipleSelection(true)
                .setDoubleClickToExpand(true)
                .setDraggable(true)
                .setReorderValidator(states::canMove)
                .setOnReorder(states::move)
                .setNodeUISupplier(node -> new Row(node.getKey()))
                .setOnNodeUICreated((node, ui) -> {
                    rowNodes.put(node.getKey(), node);
                    shiftClickFolds(node, ui);
                })
                .setOnSelectedChanged(selected -> {
                    if (syncingSelection) {
                        return;
                    }
                    List<UUID> ids = new ArrayList<>();
                    for (StateTreeStateNode node : selected) {
                        ids.add(node.getKey());
                    }
                    host.document().select(ids);
                }));
        syncingSelection = true;
        tree.setRoot(root);
        syncingSelection = false;
        rebuild();

        setFocusable(true);
        scroller.addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown, true);
        addEventListener(UIEvents.VALIDATE_COMMAND, e -> {
            if (commandFor(e) != null) {
                e.stopPropagation();
            }
        });
        addEventListener(UIEvents.EXECUTE_COMMAND, e -> {
            Runnable command = commandFor(e);
            if (command != null) {
                command.run();
                e.stopPropagation();
            }
        });
        addEventListener(UIEvents.KEY_DOWN, this::onKeyDown);
        addEventListener(UIEvents.TICK, e -> tick());
        host.document().onSelectionChanged(this::showSelection);
        host.document().onReloaded(this::rebuild);
        host.document().onChanged(() -> {
            if (!shape().equals(builtShape)) {
                rebuild();
            } else {
                refreshLinks();
            }
        });
    }

    // ------------------------------------------------------------------ rows

    /**
     * The tree made again — Unreal's {@code Refresh}: every state open but those folded for this asset (while searching, all
     * open, and folding is not remembered), the selection put back.
     */
    private void rebuild() {
        builtShape = shape();
        Set<UUID> folded = folded();
        syncingSelection = true;
        try {
            rowNodes.clear();
            tree.reloadList();
            tree.expandAllNodesIf(root, node -> node.getKey().equals(StateTreeStateNode.ROOT) || shown != null
                    || !folded.contains(node.getKey()));
        } finally {
            syncingSelection = false;
        }
        showSelection();
    }

    private List<UUID> shape() {
        List<UUID> out = new ArrayList<>();
        host.document().data().forEachState(state -> {
            out.add(state.id);
            out.add(state.parent() == null ? null : state.parent().id);
        });
        return out;
    }

    private Set<UUID> folded() {
        Object key = host.assetPath() != null ? host.assetPath().toString() : host.document();
        return FOLDED.computeIfAbsent(key, k -> new HashSet<>());
    }

    private void tick() {
        if (subtreeFold != null) {
            for (StateTreeStateNode child : subtreeFold.getChildren()) {
                if (child.isBranch()) {
                    setOpen(child, subtreeOpening);
                }
            }
            subtreeFold = null;
        }
        if (searchAt >= 0 && System.currentTimeMillis() >= searchAt) {
            searchAt = -1;
            String text = search.getValue();
            if (!text.equals(applied)) {
                applied = text;
                shown = StateTreeEditorOutline.search(host.document().data(), text);
                rebuild();
            }
        }
        if (shown == null) {
            // what is folded now is remembered (Unreal's ignores folding while a search is on)
            Set<UUID> folded = folded();
            for (Map.Entry<UUID, StateTreeStateNode> row : rowNodes.entrySet()) {
                StateTreeEditorState state = row.getValue().getContent();
                if (state != null && !state.children.isEmpty()) {
                    if (tree.isNodeExpanded(row.getValue())) {
                        folded.remove(row.getKey());
                    } else {
                        folded.add(row.getKey());
                    }
                }
            }
        }
        if (pendingScroll != null) {
            UIElement ui = rowUi(pendingScroll);
            if (++scrollTries > 20 || (ui != null && StateTreeScrolling.inView(scroller, ui))) {
                pendingScroll = null;
            } else if (ui != null) {
                StateTreeScrolling.intoView(scroller, ui);
            }
        }
    }

    @Nullable
    private UIElement rowUi(UUID id) {
        return StateTreeFocus.find(tree, "es_st_outliner_row_" + id);
    }

    /**
     * Unreal's Shift+click on a row's arrow: the whole subtree folded or opened ({@code SExpanderArrow.cpp:161-170}).
     * {@code container} is the tree's line for the row — its arrow, then the row.
     */
    private void shiftClickFolds(StateTreeStateNode node, UIElement container) {
        if (container.getChildren().isEmpty()) {
            return;
        }
        UIElement arrow = container.getChildren().getFirst();
        // the arrow's own press then turns the row itself (a target's bubble listeners run whatever its capture ones do);
        // everything under it follows on the next tick — a row opens only under a row that is shown
        arrow.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0 && e.isShiftDown() && node.isBranch()) {
                subtreeFold = node;
                subtreeOpening = !tree.isNodeExpanded(node);
            }
        }, true);
        // two quick presses on the arrow turn the row twice already: the row's double-click must not turn it a third time
        // (LDLib2's TreeList turns a row on its double-click as well as on its arrow's press)
        arrow.addEventListener(UIEvents.DOUBLE_CLICK, UIEvent::stopPropagation);
    }

    private void setOpen(StateTreeStateNode node, boolean open) {
        if (open) {
            tree.expandNode(node);
        } else {
            tree.collapseNode(node);
        }
        for (StateTreeStateNode child : node.getChildren()) {
            if (child.isBranch()) {
                setOpen(child, open);
            }
        }
    }

    // ------------------------------------------------------------------ selection

    /**
     * The document's selection on the rows a search shows — Unreal's {@code SetSelection} ({@code SCompactTreeView.cpp:81-109}):
     * scrolled to when it is one state; the states above it opened, as States does (Unreal's leaves a folded one unshown —
     * doc 52 §3.9).
     */
    private void showSelection() {
        List<StateTreeStateNode> nodes = new ArrayList<>();
        for (StateTreeEditorState state : host.document().selectedStates()) {
            if (shown == null || shown.contains(state.id)) {
                nodes.add(StateTreeStateNode.of(root, state));
            }
        }
        syncingSelection = true;
        try {
            for (StateTreeStateNode node : nodes) {
                if (node.getParent() instanceof StateTreeStateNode parent && !parent.getKey().equals(StateTreeStateNode.ROOT)) {
                    tree.expandNodeAlongPath(parent);
                    tree.expandNode(parent);
                }
            }
            tree.setSelected(nodes, false);
        } finally {
            syncingSelection = false;
        }
        if (nodes.size() == 1) {
            pendingScroll = nodes.getFirst().getKey();
            scrollTries = 0;
        }
        refreshLinks();
    }

    private void refreshLinks() {
        links = StateTreeEditorOutline.links(host.document().data(),
                host.document().selectedStates().stream().map(state -> state.id).toList());
    }

    // ------------------------------------------------------------------ menu and keys

    private void onMouseDown(UIEvent event) {
        if (event.button != 1) {
            return;
        }
        StateTreeStateNode hovered = tree.getHoveredNode();
        if (hovered != null && !host.document().isSelected(hovered.getKey())) {
            host.document().select(List.of(hovered.getKey()));
        }
        openMenu(event);
        event.stopPropagation();
    }

    /** Unreal's Outliner menu ({@code SStateTreeOutliner.cpp:310-360}). */
    private void openMenu(UIEvent event) {
        Editor editor = host.getEditor();
        if (editor == null) {
            return;
        }
        StateTreeEditorState first = host.document().firstSelected();
        boolean writable = host.document().writable;
        boolean any = first != null;
        boolean paste = writable && any && StateTreeStatesPanel.clipboardStates() != null;
        var menu = TreeBuilder.Menu.start();
        if (writable) {
            menu.branch(Icons.ADD, "es.state_tree.editor.menu.add_state", sub -> {
                sub.leaf(Icons.ADD, "es.state_tree.editor.menu.add_sibling_state", () -> {
                    if (first != null) {
                        states.addSibling(first);
                    } else {
                        states.addState();
                    }
                });
                if (any) {
                    sub.leaf(Icons.ADD, "es.state_tree.editor.menu.add_child_state", () -> states.addChild(first));
                } else {
                    sub.disabledLeaf(Icons.ADD, Component.translatable("es.state_tree.editor.menu.add_child_state"));
                }
            });
            menu.crossLine();
        }
        leaf(menu, Icons.CUT, "es.state_tree.editor.menu.cut", writable && any, states::cut);
        leaf(menu, Icons.COPY, "es.state_tree.editor.menu.copy", any, states::copySelection);
        if (writable) {
            menu.branch(Icons.PASTE, "es.state_tree.editor.menu.paste", sub -> {
                leaf(sub, Icons.PASTE, "es.state_tree.editor.menu.paste_siblings", paste, () -> states.paste(false));
                leaf(sub, Icons.PASTE, "es.state_tree.editor.menu.paste_children", paste, () -> states.paste(true));
            });
        }
        leaf(menu, Icons.COPY, "es.state_tree.editor.menu.duplicate", writable && any, states::duplicate);
        leaf(menu, Icons.DELETE, "es.state_tree.editor.menu.delete", writable && any, states::delete);
        if (writable && any) {
            // Unreal's tri-state check: a mixed selection is enabled by it
            boolean allEnabled = host.document().selectedStates().stream().allMatch(s -> s.enabled);
            menu.crossLine();
            menu.leaf(allEnabled ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK, "es.state_tree.editor.menu.state_enabled",
                    () -> states.setEnabled(!allEnabled));
        }
        editor.openMenu(event.x, event.y, menu);
    }

    private static void leaf(TreeBuilder.Menu menu, IGuiTexture icon, String key, boolean enabled, Runnable action) {
        if (enabled) {
            menu.leaf(icon, key, action);
        } else {
            menu.disabledLeaf(icon, Component.translatable(key));
        }
    }

    /** Copy, Cut, Paste (as siblings) and Duplicate through the editor's commands — as States takes them, while focused here. */
    @Nullable
    private Runnable commandFor(UIEvent event) {
        if (host.document().firstSelected() == null) {
            return null;
        }
        boolean writable = host.document().writable;
        if (CommandEvents.COPY.equals(event.command)) {
            return states::copySelection;
        }
        if (writable && CommandEvents.CUT.equals(event.command)) {
            return states::cut;
        }
        if (writable && CommandEvents.PASTE.equals(event.command)) {
            return () -> states.paste(false);
        }
        if (writable && CommandEvents.DUPLICATE.equals(event.command)) {
            return states::duplicate;
        }
        return null;
    }

    /** Delete and Ctrl+Shift+V (Paste As Children); no F2 — the Outliner has no Rename. */
    private void onKeyDown(UIEvent event) {
        if (!host.document().writable || host.document().firstSelected() == null) {
            return;
        }
        if (event.keyCode == GLFW.GLFW_KEY_DELETE) {
            states.delete();
            event.stopPropagation();
        } else if (event.keyCode == GLFW.GLFW_KEY_V && event.isCtrlDown() && event.isShiftDown() && !event.isAltDown()) {
            states.paste(true);
            event.stopPropagation();
        }
    }

    // ------------------------------------------------------------------ one row

    /** One state's row — Unreal's {@code SCompactTreeView} row ({@code SCompactTreeView.cpp:152-182}). */
    private final class Row extends UIElement {
        private final UUID id;
        private int builtVersion = Integer.MIN_VALUE;
        private String builtSearch = "";

        Row(UUID id) {
            this.id = id;
            setId("es_st_outliner_row_" + id);
            layout(l -> {
                l.flexDirection(FlexDirection.ROW);
                l.alignItems(AlignItems.CENTER);
                l.flex(1);
                l.height(11);
                l.paddingHorizontal(1);
                l.gapAll(3);
            });
            // the selection's links: yellow into it, green out of it — into wins
            style(style -> style.overlayTexture(DynamicTexture.of(() -> links.in().contains(id) ? LINKING_IN
                    : links.out().contains(id) ? LINKED_OUT : IGuiTexture.EMPTY)));
            addEventListener(UIEvents.TICK, e -> {
                if (builtVersion != host.document().version() || !builtSearch.equals(applied)) {
                    build();
                }
                // the outline as a class too, so what is drawn can be told
                boolean in = links.in().contains(id);
                boolean out = !in && links.out().contains(id);
                if (in != hasClass("es-st-linking-in")) {
                    if (in) {
                        addClass("es-st-linking-in");
                    } else {
                        removeClass("es-st-linking-in");
                    }
                }
                if (out != hasClass("es-st-linked-out")) {
                    if (out) {
                        addClass("es-st-linked-out");
                    } else {
                        removeClass("es-st-linked-out");
                    }
                }
            });
            build();
        }

        private void build() {
            builtVersion = host.document().version();
            builtSearch = applied;
            clearAllChildren();
            StateTreeEditorData data = host.document().data();
            StateTreeEditorState state = data.findState(id);
            if (state == null) {
                return;
            }
            int colour = 0xFF000000 | data.colorOf(state);
            Label icon = new Label();
            icon.setText(Component.literal(StateTreeStateRow.selectionGlyphText(state)));
            icon.textStyle(style -> style.adaptiveWidth(true).textAlignVertical(Vertical.CENTER)
                    .textColor(state.enabled ? colour : 0xFF707070));
            icon.layout(l -> l.heightPercent(100));
            Label name = new Label();
            name.setId("es_st_outliner_name_" + id);
            name.setText(lit(StateTreeTexts.stateName(state).getString(), applied));
            name.textStyle(style -> style.adaptiveWidth(true).textAlignVertical(Vertical.CENTER)
                    .textColor(state.enabled ? 0xFFFFFFFF : 0xFF808080));
            name.layout(l -> l.heightPercent(100));
            addChildren(icon, name);
            if (state.type == StateType.LINKED || state.type == StateType.LINKED_ASSET) {
                Label linked = new Label();
                linked.setText(Component.literal("↪ " + (state.type == StateType.LINKED ? state.linkedSubtree.name
                        : "None")));
                linked.textStyle(style -> style.adaptiveWidth(true).textAlignVertical(Vertical.CENTER)
                        .textColor(0xFF9A9A9A));
                linked.layout(l -> l.heightPercent(100));
                addChild(linked);
            }
            if (state.description.isEmpty()) {
                style(style -> style.tooltips(new Component[0]));
            } else {
                style(style -> style.tooltips(Component.literal(state.description)));
            }
        }
    }

    /** The name with the search box's text lit wherever it is (Unreal's highlight is the raw text, not its words). */
    static MutableComponent lit(String name, String text) {
        if (text.isEmpty()) {
            return Component.literal(name);
        }
        String lower = name.toLowerCase(Locale.ROOT);
        String needle = text.toLowerCase(Locale.ROOT);
        MutableComponent out = Component.empty();
        int at = 0;
        for (int found = lower.indexOf(needle); found >= 0; found = lower.indexOf(needle, at)) {
            out.append(Component.literal(name.substring(at, found)));
            out.append(Component.literal(name.substring(found, found + needle.length()))
                    .withStyle(ChatFormatting.YELLOW, ChatFormatting.UNDERLINE));
            at = found + needle.length();
        }
        out.append(Component.literal(name.substring(at)));
        return out;
    }
}
