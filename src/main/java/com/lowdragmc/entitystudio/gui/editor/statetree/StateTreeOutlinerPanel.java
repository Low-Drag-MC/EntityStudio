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
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The Outliner tab</b> — Unreal's {@code SStateTreeOutliner} over {@code SCompactTreeView} ({@code ue-editor-tabs.md} §2):
 * the states as a compact tree — the selection behaviour's icon in the state's colour, the name, a linked state's target, the
 * description as the tooltip, a switched-off state greyed — under a search box that keeps the states whose name holds any of
 * its words with their subtrees and the states above them, all open, the typed text lit. The selection is the document's,
 * both ways; the states that link or transition into it are outlined yellow, those it goes to green. Its menu and its keys
 * (while it has the focus) add, cut, copy, paste, duplicate, delete and switch states — no Rename, no Paste As Nodes, as
 * Unreal's; its rows drag as the States view's.
 */
final class StateTreeOutlinerPanel extends UIElement {

    /** Unreal's search runs this long after the last key ({@code SSearchBox}, 0.25 s). */
    private static final long SEARCH_DELAY_MS = 250;
    /** Unreal's {@code Colors.StateLinkingIn} (yellow) and {@code Colors.StateLinkedOut} (green). */
    private static final IGuiTexture LINKING_IN = new ColorBorderTexture(1, 0xFFFFFF00);

    private static final IGuiTexture LINKED_OUT = new ColorBorderTexture(1, 0xFF00FF00);
    /**
     * A state active in the run the debugger shows: Unreal's yellow ring, and lit within — a pixel, a pixel in from the row's
     * top and bottom, as Unreal's debugger tree pads its rings ({@code SCompactTreeDebuggerView.cpp:139-142}): the active
     * states are a parent and its children one under another, and rings to the row's edges ran into one block.
     */
    private static final IGuiTexture ACTIVE = (graphics, mouseX, mouseY, x, y, width, height, partialTicks) -> {
        DrawerHelper.drawSolidRect(graphics, x, y + 1, width, height - 2, 0x33FFFF00);
        DrawerHelper.drawBorder(graphics, x, y + 1, width, height - 2, StateTreeDebugSource.ACTIVE, 1);
    };
    /** A row's height; while a run is shown, two more — room for its ring's gap above and below the name. */
    private static final int ROW_HEIGHT = 11;

    private static final int DEBUG_ROW_HEIGHT = 13;
    /**
     * The folded states, per asset path, for as long as the game runs — Unreal's static collapsed ids per asset
     * ({@code SCompactTreeView.cpp:246-266, 408-431}).
     */
    private static final Map<String, Set<UUID>> FOLDED = new HashMap<>();

    private final StateTreeEditorView host;
    private final StateTreeStatesPanel states;
    private final TextField search = new TextField();
    private final ScrollerView scroller = new ScrollerView();
    /** Takes the States view's rows dragged onto it too. */
    private final StateTreeStatesTree tree;

    private final StateTreeStateNode root;
    /** The folded states in use: the asset path's, once the path is known (it is given after the panel is made). */
    private Set<UUID> folded = new HashSet<>();

    @Nullable
    private String foldedFor;
    /** The rows shown last tick: one shown since — its parent just opened — opens as remembered (LDLib2's tree forgets). */
    private Set<UUID> shownBefore = new HashSet<>();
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
        this.tree = new StateTreeStatesTree(host);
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
        // LDLib2's field height: at 12 the theme's padding left the text no room
        search.layout(l -> {
            l.flex(1);
            l.height(14);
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
        scroller.addScrollViewChild(tree.setFlattenRoot(true)
                .setStaticTree(true)
                .setSupportMultipleSelection(true)
                .setDoubleClickToExpand(true)
                .setDraggable(true)
                .setReorderValidator(states::canMove)
                .setOnReorder(states::move)
                .setNodeUISupplier(node -> new Row(node.getKey()))
                .setOnNodeUICreated(this::shiftClickFolds)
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
        host.document().onSelectionChanged(() -> showSelection(true));
        host.document().onReloaded(this::rebuild);
        // Unreal refreshes on every change of the states — the search run again on what they are now
        // (SStateTreeOutliner.cpp:185-243, SCompactTreeView.cpp:66-79)
        host.document().onChanged(() -> {
            if (!shape().equals(builtShape)
                    || !Objects.equals(
                            StateTreeEditorOutline.search(host.document().data(), applied), shown)) {
                rebuild();
            } else {
                refreshLinks();
            }
        });
    }

    // ------------------------------------------------------------------ rows

    /**
     * The tree made again — Unreal's {@code Refresh}: the search run again on the states as they are, every state open but
     * those folded for this asset (while searching, all open, and folding is not remembered), the selection put back.
     */
    private void rebuild() {
        builtShape = shape();
        shown = StateTreeEditorOutline.search(host.document().data(), applied);
        syncingSelection = true;
        try {
            tree.reloadList();
            tree.expandAllNodesIf(
                    root,
                    node -> node.getKey().equals(StateTreeStateNode.ROOT)
                            || shown != null
                            || !folded.contains(node.getKey()));
        } finally {
            syncingSelection = false;
        }
        shownBefore = shownIds();
        showSelection(false);
    }

    private Set<UUID> shownIds() {
        Set<UUID> out = new HashSet<>();
        for (StateTreeStateNode row : tree.shownRows()) {
            out.add(row.getKey());
        }
        return out;
    }

    private List<UUID> shape() {
        List<UUID> out = new ArrayList<>();
        host.document().data().forEachState(state -> {
            out.add(state.id);
            out.add(state.parent() == null ? null : state.parent().id);
        });
        return out;
    }

    private void tick() {
        // the path as it reads (a path object is new each time the asset is opened)
        String path = host.assetPath() == null ? null : host.assetPath().getPathWithType();
        if (path != null && !path.equals(foldedFor)) {
            // the asset's path is known now: what was folded in it before comes back (Unreal's RestoreExpansionState)
            foldedFor = path;
            folded = FOLDED.computeIfAbsent(path, k -> new HashSet<>());
            rebuild();
        }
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
                rebuild();
            }
        }
        Set<UUID> shownNow = new HashSet<>();
        for (StateTreeStateNode row : tree.shownRows()) {
            shownNow.add(row.getKey());
            if (shown != null || !row.isBranch()) {
                continue;
            }
            if (!shownBefore.contains(row.getKey())) {
                // shown since its parent opened: open as it was left, not as LDLib2's tree forgot it
                if (!folded.contains(row.getKey())) {
                    tree.expandNode(row);
                }
            } else if (tree.isNodeExpanded(row)) {
                // a row turned by hand, remembered (Unreal's OnExpansionChanged; not while a search is on)
                folded.remove(row.getKey());
            } else {
                folded.add(row.getKey());
            }
        }
        shownBefore = shownNow;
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
        // the arrow's own press then turns the row itself (a target's bubble listeners run whatever its capture ones
        // do);
        // everything under it follows on the next tick — a row opens only under a row that is shown
        arrow.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button == 0 && e.isShiftDown() && node.isBranch()) {
                        subtreeFold = node;
                        subtreeOpening = !tree.isNodeExpanded(node);
                    }
                },
                true);
    }

    /** A subtree turned whole — every row in it remembered so, shown or not (Unreal's recursive expansion reports each). */
    private void setOpen(StateTreeStateNode node, boolean open) {
        if (open) {
            tree.expandNode(node);
        } else {
            tree.collapseNode(node);
        }
        if (shown == null) {
            if (open) {
                folded.remove(node.getKey());
            } else {
                folded.add(node.getKey());
            }
        }
        for (StateTreeStateNode child : node.getChildren()) {
            if (child.isBranch()) {
                setOpen(child, open);
            }
        }
    }

    // ------------------------------------------------------------------ selection

    /**
     * The document's selection on the rows a search shows — Unreal's {@code SetSelection}
     * ({@code SCompactTreeView.cpp:81-109}), scrolled to when it is one state. {@code reveal}: the states above it opened, as
     * in the States view (ours, doc 52 §3.9).
     */
    private void showSelection(boolean reveal) {
        List<StateTreeStateNode> nodes = new ArrayList<>();
        for (StateTreeEditorState state : host.document().selectedStates()) {
            if (shown == null || shown.contains(state.id)) {
                nodes.add(StateTreeStateNode.of(root, state));
            }
        }
        syncingSelection = true;
        try {
            if (reveal) {
                for (StateTreeStateNode node : nodes) {
                    if (node.getParent() instanceof StateTreeStateNode parent
                            && !parent.getKey().equals(StateTreeStateNode.ROOT)) {
                        tree.expandNodeAlongPath(parent);
                        tree.expandNode(parent);
                    }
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
        links = StateTreeEditorOutline.links(
                host.document().data(),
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
                sub.leaf(Icons.ADD, "es.state_tree.editor.menu.add_sibling_state", keepKeys(() -> {
                    if (first != null) {
                        states.addSibling(first);
                    } else {
                        states.addState();
                    }
                }));
                if (any) {
                    sub.leaf(
                            Icons.ADD,
                            "es.state_tree.editor.menu.add_child_state",
                            keepKeys(() -> states.addChild(first)));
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
            menu.leaf(
                    allEnabled ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK,
                    "es.state_tree.editor.menu.state_enabled",
                    keepKeys(() -> states.setEnabled(!allEnabled)));
        }
        editor.openMenu(event.x, event.y, menu);
    }

    private void leaf(TreeBuilder.Menu menu, IGuiTexture icon, String key, boolean enabled, Runnable action) {
        if (enabled) {
            menu.leaf(icon, key, keepKeys(action));
        } else {
            menu.disabledLeaf(icon, Component.translatable(key));
        }
    }

    /** As in the States view: a menu entry done, the keys come back here. */
    private Runnable keepKeys(Runnable action) {
        return () -> {
            action.run();
            focus();
        };
    }

    /**
     * Select All — every row shown ({@code SListView.h:704-716}) — and Copy, Cut, Paste (as siblings) and Duplicate through the
     * editor's commands, as States takes them, while focused here.
     */
    @Nullable
    private Runnable commandFor(UIEvent event) {
        if (CommandEvents.SELECT_ALL.equals(event.command)) {
            return () -> host.document()
                    .select(tree.shownRows().stream()
                            .map(StateTreeStateNode::getKey)
                            .toList());
        }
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
        } else if (event.keyCode == GLFW.GLFW_KEY_V
                && event.isCtrlDown()
                && event.isShiftDown()
                && !event.isAltDown()) {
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
            // the selection's links: yellow into it, green out of it — into wins; while a run is shown, its active
            // states
            // over both, as Unreal's compact debugger tree rings them (SCompactTreeView.cpp:141-182)
            StateTreeDebugSource debug = host.debugSource();
            layout(l -> {
                l.flexDirection(FlexDirection.ROW);
                l.alignItems(AlignItems.CENTER);
                l.flex(1);
                l.height(debug != null ? DEBUG_ROW_HEIGHT : ROW_HEIGHT);
                l.paddingHorizontal(1);
                l.gapAll(3);
            });
            style(style -> style.overlayTexture(DynamicTexture.of(() -> debug != null && debug.isStateActive(id)
                    ? ACTIVE
                    : links.in().contains(id)
                            ? LINKING_IN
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
            icon.textStyle(style -> style.adaptiveWidth(true)
                    .textAlignVertical(Vertical.CENTER)
                    .textColor(state.enabled ? colour : 0xFF707070));
            icon.layout(l -> {
                l.heightPercent(100);
                l.flexShrink(0);
            });
            // the narrow pane's names: clipped where the pane ends, rolling on hover
            Label name = StateTreeWidgets.fit(new Label());
            name.setId("es_st_outliner_name_" + id);
            name.setText(lit(StateTreeTexts.stateName(state).getString(), applied));
            name.textStyle(style ->
                    style.textAlignVertical(Vertical.CENTER).textColor(state.enabled ? 0xFFFFFFFF : 0xFF808080));
            name.layout(l -> l.heightPercent(100));
            addChildren(icon, name);
            if (state.type == StateType.LINKED || state.type == StateType.LINKED_ASSET) {
                Label linked = StateTreeWidgets.fit(new Label());
                linked.setId("es_st_outliner_linked_" + id);
                linked.setText(Component.literal("↪ " + StateTreeTexts.linkedName(state)));
                linked.textStyle(
                        style -> style.textAlignVertical(Vertical.CENTER).textColor(0xFF9A9A9A));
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

    /**
     * The name with the search box's text lit wherever it is (Unreal's highlight is the raw text, not its words) — matched on
     * the name itself, a character at a time, case not minded: a lower-cased copy can be longer than the name ('İ' is two).
     */
    static MutableComponent lit(String name, String text) {
        if (text.isEmpty()) {
            return Component.literal(name);
        }
        MutableComponent out = Component.empty();
        int at = 0;
        for (int i = 0; i + text.length() <= name.length(); ) {
            if (name.regionMatches(true, i, text, 0, text.length())) {
                out.append(Component.literal(name.substring(at, i)));
                out.append(Component.literal(name.substring(i, i + text.length()))
                        .withStyle(ChatFormatting.YELLOW, ChatFormatting.UNDERLINE));
                i += text.length();
                at = i;
            } else {
                i++;
            }
        }
        out.append(Component.literal(name.substring(at)));
        return out;
    }
}
