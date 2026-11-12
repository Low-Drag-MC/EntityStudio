package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorPropertyBinding;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTrace;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The States view</b> — Unreal's {@code SStateTreeView} ({@code ue-editor.md} §3): the tree's states as a tree of rows
 * ({@link StateTreeStateRow}), its "+ Add State" button, the context menu and its shortcuts — Cut / Copy (Ctrl+X / C), Paste As
 * Siblings (Ctrl+V), Paste As Children (Ctrl+Shift+V), Duplicate (Ctrl+D), Delete, Rename (F2) — and dragging selected states
 * above, onto (as the first children) or below another. Every change goes through the editor's undo; where a state goes is
 * {@link StateTreeEditorOps}' to say.
 *
 * <p>The rows are made again whenever the tree's shape changes or it is reloaded, as Unreal's view regenerates its items: each
 * state's own open flag opens its row (and a row opened or closed writes its flag, which is no edit), and the selection is put
 * back.
 */
final class StateTreeStatesPanel extends UIElement {

    private final StateTreeEditorView host;
    private final ScrollerView scroller = new ScrollerView();
    /** Takes the Outliner's rows dragged onto it too. */
    private final StateTreeStatesTree tree;

    private final StateTreeStateNode root;
    /** The rows on screen, by state — for renaming in place — and the tree node each is for. */
    private final Map<UUID, StateTreeStateRow> rows = new HashMap<>();

    private final Map<UUID, StateTreeStateNode> rowNodes = new HashMap<>();
    /** A state to open for renaming as soon as its row exists — a new one, Unreal's way. */
    @Nullable
    private UUID pendingRename;

    private int renameTries;
    private boolean syncingSelection;
    /** The shape the rows were last made for ({@link #shape}). */
    private List<UUID> builtShape = List.of();

    private boolean rebuildRequested;
    /** A state's row to bring into view once it is laid out — Unreal's {@code RequestScrollIntoView}. */
    @Nullable
    private UUID pendingScroll;

    private int scrollTries;
    /** The row a dragged chip would go onto. */
    @Nullable
    private UUID nodeDropTarget;
    /** The node and transition menus' actions, for the chips. */
    private final StateTreeNodeEditor nodeActions;

    private final StateTreeTransitionActions transitionActions;

    /**
     * A task's or a condition's chip being dragged — Unreal's {@code FStateTreeSelectedDragDrop} with a node — from the
     * editor it is in: only that editor's rows take it (a copied asset keeps its ids, so another's would find its own node).
     */
    record NodeDrag(Object owner, UUID stateId, UUID nodeId, boolean copy) {}

    StateTreeStatesPanel(StateTreeEditorView host) {
        this.host = host;
        this.tree = new StateTreeStatesTree(host);
        this.nodeActions = new StateTreeNodeEditor(host, this, () -> {});
        this.transitionActions = new StateTreeTransitionActions(host, () -> {});
        this.root = new StateTreeStateNode(() -> host.document().data());
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });
        addChild(header());
        scroller.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        addChild(scroller);
        scroller.addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown, true);
        scroller.addScrollViewChild(tree.setFlattenRoot(true)
                // made again from the document when its shape changes (rebuild), not diffed row by row
                .setStaticTree(true)
                .setSupportMultipleSelection(true)
                .setDoubleClickToExpand(false)
                .setDraggable(true)
                .setReorderValidator(this::canMove)
                .setOnReorder(this::move)
                .setNodeUISupplier(node -> new StateTreeStateRow(this, node.getKey()))
                .setOnNodeUICreated((node, ui) -> {
                    for (UIElement child : ui.getChildren()) {
                        if (child instanceof StateTreeStateRow row) {
                            rows.put(row.stateId(), row);
                            rowNodes.put(row.stateId(), node);
                        }
                    }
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
        // a click in the view focuses it, so its keys and its Ctrl+C / V / D come here rather than to the editor's own
        // panes — a press goes to what is focused, and with nothing focused the first pane to claim a command takes it
        setFocusable(true);
        addEventListener(UIEvents.VALIDATE_COMMAND, this::onValidateCommand);
        addEventListener(UIEvents.EXECUTE_COMMAND, this::onExecuteCommand);
        addEventListener(UIEvents.KEY_DOWN, this::onKeyDown);
        addEventListener(UIEvents.TICK, e -> {
            if (rebuildRequested) {
                rebuildRequested = false;
                rebuild();
            }
            rows.entrySet().removeIf(entry -> {
                boolean gone = entry.getValue().getParent() == null;
                if (gone) {
                    rowNodes.remove(entry.getKey());
                }
                return gone;
            });
            keepExpansion();
            if (pendingScroll != null) {
                // tried for a few ticks: a row just opened is made and laid out a tick or two later
                StateTreeStateRow row = rows.get(pendingScroll);
                boolean shown = row != null && row.getParent() != null;
                if (++scrollTries > 20 || (shown && StateTreeScrolling.inView(scroller, row))) {
                    pendingScroll = null;
                } else if (shown) {
                    StateTreeScrolling.intoView(scroller, row);
                }
            }
            if (pendingRename != null) {
                StateTreeEditorState state = host.document().data().findState(pendingRename);
                StateTreeStateRow row = rows.get(pendingRename);
                if (state == null || ++renameTries > 20) {
                    // given up as Unreal's is after its one try: no rename box minutes later, taking the keys
                    pendingRename = null;
                } else if (row != null && row.getParent() != null) {
                    pendingRename = null;
                    row.startRename();
                }
            }
        });
        host.document().onSelectionChanged(this::onSelectionChanged);
        host.document().onChanged(() -> {
            if (!shape().equals(builtShape)) {
                rebuildRequested = true;
            }
        });
        host.document().onReloaded(() -> rebuildRequested = true);
    }

    StateTreeDocument document() {
        return host.document();
    }

    private UIElement header() {
        UIElement bar = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.height(16);
            l.paddingHorizontal(2);
            l.gapAll(2);
        });
        Button add = new Button();
        add.setText("es.state_tree.editor.add_state")
                .setOnClick(e -> addState())
                .setId("es_st_add_state");
        add.style(style -> style.tooltips(Component.translatable("es.state_tree.editor.add_state.tips")));
        // a tree that cannot be written has nothing to add to — the debugger's among them
        add.setDisplay(host.document().writable);
        bar.addChild(add);
        // Unreal's view options, right-aligned after "+ Add State" (SStateTreeView.cpp:125-143)
        bar.addChild(new UIElement().layout(l -> l.flex(1)));
        bar.addChild(StateTreeViewOptions.button());
        return bar;
    }

    // ------------------------------------------------------------------ rows, selection and expansion

    /**
     * The rows made again — Unreal's {@code UpdateTree} ({@code SStateTreeView.cpp:442-482}): every state whose open flag is
     * set opened (only ever opened — a rebuild never closes a row), then the selection put back.
     */
    private void rebuild() {
        builtShape = shape();
        syncingSelection = true;
        try {
            tree.reloadList();
            tree.expandAllNodesIf(root, node -> {
                if (node.getKey().equals(StateTreeStateNode.ROOT)) {
                    return true;
                }
                StateTreeEditorState state = node.getContent();
                return state != null && state.expanded;
            });
        } finally {
            syncingSelection = false;
        }
        showSelection(false);
    }

    /** The tree's shape: every state's id in order, each followed by its children's and a mark where they end. */
    private List<UUID> shape() {
        List<UUID> out = new ArrayList<>();
        for (StateTreeEditorState state : host.document().data().subTrees) {
            shape(state, out);
        }
        return out;
    }

    private static void shape(@Nullable StateTreeEditorState state, List<UUID> out) {
        if (state == null) {
            return;
        }
        out.add(state.id);
        for (StateTreeEditorState child : state.children) {
            shape(child, out);
        }
        out.add(StateTreeStateNode.ROOT);
    }

    /**
     * A row opened or closed writes its state's flag — Unreal's {@code HandleTreeExpansionChanged}
     * ({@code SStateTreeView.cpp:595-603}): no edit, so neither an undo step nor a change to save; Save writes it with the
     * rest, and an undo leaves it as it is ({@link StateTreeDocument#restore}).
     */
    private void keepExpansion() {
        boolean[] changed = new boolean[1];
        host.document().data().forEachState(state -> {
            StateTreeStateNode node = rowNodes.get(state.id);
            if (node != null && !state.children.isEmpty()) {
                boolean open = tree.isNodeExpanded(node);
                if (state.expanded != open) {
                    state.expanded = open;
                    changed[0] = true;
                }
            }
        });
        if (changed[0]) {
            host.viewStateChanged();
        }
    }

    /**
     * The document's selection on the rows. {@code reveal}: the states above a newly selected one opened so its row shows —
     * their flags too, so a rebuild still pending (a state just added) opens them again — ours (doc 52 §3.9); Unreal's leaves
     * it in a folded parent. Not on a rebuild: the selection is not new then, and a row folded over a selected state stays
     * folded (Unreal's {@code UpdateTree} puts the selection back as it is).
     */
    private void showSelection(boolean reveal) {
        List<StateTreeStateNode> nodes = new ArrayList<>();
        boolean[] opened = new boolean[1];
        for (StateTreeEditorState state : host.document().selectedStates()) {
            nodes.add(StateTreeStateNode.of(root, state));
            if (reveal) {
                for (StateTreeEditorState above = state.parent(); above != null; above = above.parent()) {
                    opened[0] |= !above.expanded;
                    above.expanded = true;
                }
            }
        }
        if (opened[0]) {
            host.viewStateChanged();
        }
        syncingSelection = true;
        try {
            if (reveal) {
                for (StateTreeStateNode node : nodes) {
                    if (node.getParent() instanceof StateTreeStateNode parent) {
                        tree.expandNodeAlongPath(parent);
                        tree.expandNode(parent);
                    }
                }
            }
            tree.setSelected(nodes, false);
        } finally {
            syncingSelection = false;
        }
    }

    /** A new selection of one state: its row brought into view (SStateTreeView.cpp:541-559). */
    private void onSelectionChanged() {
        showSelection(true);
        List<StateTreeEditorState> selected = host.document().selectedStates();
        if (selected.size() == 1) {
            pendingScroll = selected.getFirst().id;
            scrollTries = 0;
        }
    }

    private void selectAndRename(StateTreeEditorState state) {
        host.document().select(List.of(state.id));
        pendingRename = state.id;
        renameTries = 0;
    }

    // ------------------------------------------------------------------ commands

    /** Unreal's "+ Add State" ({@code SStateTreeView.cpp:752-783}). */
    void addState() {
        StateTreeEditorState[] added = new StateTreeEditorState[1];
        host.edit(
                "es.state_tree.editor.undo.add_state",
                () -> added[0] = StateTreeEditorOps.addState(
                        host.document().data(), host.document().firstSelected()));
        if (added[0] != null) {
            selectAndRename(added[0]);
        }
    }

    void addSibling(StateTreeEditorState state) {
        StateTreeEditorState[] added = new StateTreeEditorState[1];
        host.edit(
                "es.state_tree.editor.undo.add_state",
                () -> added[0] =
                        StateTreeEditorOps.addSiblingState(host.document().data(), state));
        if (added[0] != null) {
            selectAndRename(added[0]);
        }
    }

    void addChild(StateTreeEditorState state) {
        StateTreeEditorState[] added = new StateTreeEditorState[1];
        host.edit(
                "es.state_tree.editor.undo.add_child_state", () -> added[0] = StateTreeEditorOps.addChildState(state));
        if (added[0] != null) {
            selectAndRename(added[0]);
        }
    }

    void renameState(UUID id, String name) {
        StateTreeEditorState state = host.document().data().findState(id);
        if (state != null && !state.name.equals(name)) {
            host.edit("es.state_tree.editor.undo.rename", () -> state.name = name);
        }
    }

    private void rename() {
        StateTreeEditorState state = host.document().firstSelected();
        if (state != null) {
            StateTreeStateRow row = rows.get(state.id);
            if (row != null) {
                row.startRename();
            }
        }
    }

    void delete() {
        List<StateTreeEditorState> selected = host.document().selectedStates();
        if (selected.isEmpty()) {
            return;
        }
        host.edit(
                "es.state_tree.editor.undo.delete_state",
                () -> StateTreeEditorOps.deleteStates(host.document().data(), selected));
        host.document().select(List.of());
    }

    void setEnabled(boolean enabled) {
        List<StateTreeEditorState> selected = host.document().selectedStates();
        host.edit(
                "es.state_tree.editor.undo.set_state_enabled", () -> StateTreeEditorOps.setEnabled(selected, enabled));
    }

    /**
     * Copy ({@code StateTreeViewModel.cpp:1790-1805}): the top-most selected states, in the order they were selected, with what
     * is under them and the bindings into them, onto the clipboard.
     */
    boolean copySelection() {
        StateTreeEditorData data = host.document().data();
        List<StateTreeEditorState> top =
                StateTreeEditorOps.topMost(host.document().selectedStates());
        if (top.isEmpty()) {
            return false;
        }
        CompoundTag tag = StateTreeCodec.writeStates(top, StateTreeEditorOps.bindingsInto(data, top));
        Minecraft.getInstance().keyboardHandler.setClipboard(tag.toString());
        return true;
    }

    void cut() {
        if (copySelection()) {
            delete();
        }
    }

    /** What the clipboard holds as states, or null. */
    @Nullable
    static StateTreeCodec.StatesFragment clipboardStates() {
        return StateTreeCodec.readStatesText(
                Minecraft.getInstance().keyboardHandler.getClipboard());
    }

    @Nullable
    private static StateTreeCodec.EditorDataFragment clipboardItems() {
        return StateTreeCodec.readEditorDataText(
                Minecraft.getInstance().keyboardHandler.getClipboard());
    }

    /**
     * Paste As Nodes and Transitions ({@code StateTreeViewModel.cpp:1250-1294, 2601-2703}): into every selected state, in the
     * order they were selected, its own copies of what the clipboard holds — conditions as enter conditions, considerations,
     * tasks (a copied global task too, as Unreal's), transitions; evaluators left out. Refused, with Unreal's message, for a
     * copy the tree's schema cannot take.
     */
    private void pasteNodesAndTransitions() {
        String text = Minecraft.getInstance().keyboardHandler.getClipboard();
        StateTreeCodec.EditorDataFragment copies = StateTreeCodec.readEditorDataText(text);
        List<StateTreeEditorState> states = host.document().selectedStates();
        if (copies == null || states.isEmpty()) {
            return;
        }
        StateTreeEditorOps.PasteRefusal refusal = StateTreeEditorOps.canPasteIntoStates(
                host.document().data().schema, copies.nodes(), copies.transitions());
        if (refusal != null) {
            StateTreeNodeEditor.refuse(host, refusal, StateTreeNodeEditor.kindName(StateTreeNodeTypes.Kind.CONDITION));
            return;
        }
        host.edit(
                "es.state_tree.editor.undo.paste_nodes_to_states",
                () -> StateTreeEditorOps.pasteNodesAndTransitions(
                        host.document().data(), states, () -> copied(text)));
    }

    /** A fresh copy of what {@code text} holds, its ids as copied. */
    private static StateTreeEditorOps.CopiedNodes copied(String text) {
        StateTreeCodec.EditorDataFragment copy = StateTreeCodec.readEditorDataText(text);
        return copy == null
                ? new StateTreeEditorOps.CopiedNodes(List.of(), List.of(), List.of())
                : new StateTreeEditorOps.CopiedNodes(copy.nodes(), copy.transitions(), copy.bindings());
    }

    // ------------------------------------------------------------------ chips

    StateTreeEditorView host() {
        return host;
    }

    /**
     * A chip's menu ({@code SStateTreeContextMenuButton.cpp:130-265}): Navigate on a transition that goes to a state, then the
     * item's Copy, Copy All, Paste, Duplicate, Delete and Delete All — what its Details menu does.
     */
    void openChipMenu(UIEvent event, UUID stateId, UUID itemId) {
        StateTreeEditorData data = host.document().data();
        StateTreeEditorState state = data.findState(stateId);
        StateTreeEditorOps.ItemHandle item = state == null ? null : StateTreeEditorOps.findItem(state, itemId);
        if (item == null) {
            return;
        }
        var menu = TreeBuilder.Menu.start();
        StateTreeDebugSource debug = host.debugSource();
        if (item.isTransition()) {
            // there and greyed when the transition goes to no state (SStateTreeContextMenuButton.cpp:139-157)
            if (StateTreeEditorOps.navigationTarget(data, state, item.transition()) != null) {
                menu.leaf(Icons.RIGHT, "es.state_tree.editor.chip.navigate", keepKeys(() -> navigate(stateId, itemId)));
            } else {
                menu.disabledLeaf(Icons.RIGHT, Component.translatable("es.state_tree.editor.chip.navigate"));
            }
            menu.crossLine();
            if (debug != null) {
                // Unreal's Transition Debug Options (StateTreeDebuggerUIExtensions.cpp:880-926)
                breakpointLeaf(
                        menu,
                        debug,
                        itemId,
                        StateTreeTrace.Breakpoint.Type.ON_TRANSITION,
                        "es.state_tree.debugger.break_on_transition");
            } else {
                transitionActions.addEditLeaves(menu, stateId, itemId);
            }
        } else {
            StateTreeNodeEditor.ListRef list = StateTreeNodeEditor.ListRef.forItem(item);
            if (list == null) {
                return;
            }
            if (debug != null) {
                // Unreal's Task Debug Options (StateTreeDebuggerUIExtensions.cpp:625-723) — a task's only
                if (item.node() != null && item.node().getNode() instanceof StateTreeTaskBase) {
                    breakpointLeaf(
                            menu,
                            debug,
                            itemId,
                            StateTreeTrace.Breakpoint.Type.ON_ENTER,
                            "es.state_tree.debugger.break_on_enter");
                    breakpointLeaf(
                            menu,
                            debug,
                            itemId,
                            StateTreeTrace.Breakpoint.Type.ON_EXIT,
                            "es.state_tree.debugger.break_on_exit");
                }
            } else {
                nodeActions.addEditLeaves(menu, list, itemId);
            }
        }
        host.openMenu(this, event.x, event.y, menu);
    }

    /** A breakpoint's check item — ticked while it is set — for the debugger's menus. */
    private void breakpointLeaf(
            TreeBuilder.Menu menu,
            StateTreeDebugSource debug,
            UUID element,
            StateTreeTrace.Breakpoint.Type type,
            String key) {
        menu.leaf(
                debug.hasBreakpoint(element, type) ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK,
                key,
                keepKeys(() -> debug.toggleBreakpoint(element, type)));
    }

    /**
     * Alt+click on a transition's chip, or its Navigate: where it goes selected (StateTreeViewModel.cpp:915-942) — and, as
     * Unreal's Alt+click, nothing selected when it goes to no state (SStateTreeContextMenuButton.cpp:111-116).
     */
    void navigate(UUID stateId, UUID transitionId) {
        StateTreeEditorData data = host.document().data();
        StateTreeEditorState state = data.findState(stateId);
        StateTreeEditorOps.ItemHandle item = state == null ? null : StateTreeEditorOps.findItem(state, transitionId);
        if (item == null || !item.isTransition()) {
            return;
        }
        StateTreeEditorState target = StateTreeEditorOps.navigationTarget(data, state, item.transition());
        host.document().select(target == null ? List.of() : List.of(target.id));
    }

    /** A node's chip dragged — Unreal's decorator says Move or Copy and the node ({@code StateTreeDragDrop.cpp:34-48}). */
    void startNodeDrag(StateTreeStateRow.Chip chip, boolean copy) {
        StateTreeEditorData data = host.document().data();
        StateTreeEditorState state = data.findState(chip.stateId);
        StateTreeEditorOps.ItemHandle item = state == null ? null : StateTreeEditorOps.findItem(state, chip.itemId);
        StateTreeEditorNode<?> node = item == null ? null : item.node();
        if (node == null || !host.document().writable) {
            return;
        }
        Component title = StateTreeTexts.nodeTitle(data, node);
        chip.startDrag(
                new NodeDrag(host, chip.stateId, chip.itemId, copy),
                new TextTexture(Component.translatable(
                                copy ? "es.state_tree.editor.chip.drag_copy" : "es.state_tree.editor.chip.drag_move",
                                title)
                        .getString()));
    }

    /** Whether the row of {@code stateId} takes what is being dragged: a node's chip, from another state of this editor. */
    boolean acceptsNodeDrop(UIEvent event, UUID stateId) {
        return event.dragHandler != null
                && event.dragHandler.draggingObject instanceof NodeDrag drag
                && drag.owner() == host
                && !drag.stateId().equals(stateId);
    }

    boolean isNodeDropTarget(UUID stateId) {
        return stateId.equals(nodeDropTarget);
    }

    void setNodeDropTarget(UUID stateId) {
        nodeDropTarget = stateId;
    }

    /** No row is the drop's target any more — this one's left, or with {@code null} any. */
    void clearNodeDropTarget(@Nullable UUID stateId) {
        if (stateId == null || stateId.equals(nodeDropTarget)) {
            nodeDropTarget = null;
        }
    }

    /**
     * A node's chip dropped on another state's row: moved there — the same node, its id and the bindings into it kept
     * ({@code StateTreeViewModel.cpp:1296-1372}) — or, with Ctrl held as the drag began, a copy pasted into it
     * ({@code SStateTreeViewRow.cpp:2319-2330}).
     */
    void dropNode(UIEvent event, UUID targetId) {
        if (!(event.dragHandler.draggingObject instanceof NodeDrag drag)
                || drag.owner() != host
                || !host.document().writable) {
            return;
        }
        StateTreeEditorData data = host.document().data();
        StateTreeEditorState from = data.findState(drag.stateId());
        StateTreeEditorState target = data.findState(targetId);
        StateTreeEditorOps.ItemHandle item = from == null ? null : StateTreeEditorOps.findItem(from, drag.nodeId());
        StateTreeEditorNode<?> node = item == null ? null : item.node();
        if (target == null || node == null || target == from) {
            return;
        }
        if (drag.copy()) {
            // Unreal copies through the clipboard (CopyNode, then PasteNodesToStates, which checks the copy first); the
            // clipboard is left alone here
            String text = StateTreeCodec.writeEditorData(
                            List.of(node), List.of(), StateTreeEditorOps.bindingsIntoNodes(data, List.of(node)))
                    .toString();
            StateTreeEditorOps.CopiedNodes copy = copied(text);
            StateTreeEditorOps.PasteRefusal refusal =
                    StateTreeEditorOps.canPasteIntoStates(data.schema, copy.nodes(), copy.transitions());
            if (refusal != null) {
                StateTreeNodeEditor.refuse(
                        host, refusal, StateTreeNodeEditor.kindName(StateTreeNodeTypes.Kind.CONDITION));
                return;
            }
            host.edit(
                    "es.state_tree.editor.undo.paste_nodes_to_states",
                    () -> StateTreeEditorOps.pasteNodesAndTransitions(data, List.of(target), () -> copied(text)));
        } else {
            host.edit("es.state_tree.editor.undo.move_node", () -> StateTreeEditorOps.moveNode(data, node, target));
        }
    }

    /**
     * Paste As Siblings / As Children ({@code StateTreeViewModel.cpp:1816-1851}): new ids for the copies, their links and
     * bindings among themselves moved with them, then after or under the first selected state.
     */
    void paste(boolean asChildren) {
        StateTreeEditorState anchor = host.document().firstSelected();
        StateTreeCodec.StatesFragment fragment = clipboardStates();
        if (anchor == null || fragment == null || fragment.states().isEmpty()) {
            return;
        }
        // Unreal names both "Paste State(s)"
        insertCopies(
                anchor, fragment.states(), fragment.bindings(), asChildren, "es.state_tree.editor.undo.paste_states");
    }

    /**
     * Duplicate ({@code StateTreeViewModel.cpp:1929-1957}): copies of the top-most selected states, in the order they were
     * selected, right after the first of them.
     */
    void duplicate() {
        StateTreeEditorData data = host.document().data();
        List<StateTreeEditorState> top =
                StateTreeEditorOps.topMost(host.document().selectedStates());
        if (top.isEmpty()) {
            return;
        }
        StateTreeEditorState anchor = top.getFirst();
        CompoundTag tag = StateTreeCodec.writeStates(top, StateTreeEditorOps.bindingsInto(data, top));
        StateTreeCodec.StatesFragment fragment = StateTreeCodec.readStates(tag);
        if (fragment != null) {
            insertCopies(
                    anchor,
                    fragment.states(),
                    fragment.bindings(),
                    false,
                    "es.state_tree.editor.undo.duplicate_states");
        }
    }

    private void insertCopies(
            StateTreeEditorState anchor,
            List<StateTreeEditorState> copies,
            List<StateTreeEditorPropertyBinding> bindings,
            boolean asChildren,
            String undoKey) {
        UUID anchorId = anchor.id;
        host.edit(undoKey, () -> {
            StateTreeEditorData data = host.document().data();
            StateTreeEditorState at = data.findState(anchorId);
            if (at == null) {
                return;
            }
            List<StateTreeEditorPropertyBinding> moved = StateTreeEditorOps.reidentify(copies, bindings);
            if (asChildren) {
                StateTreeEditorOps.insertAsChildren(at, copies);
            } else {
                StateTreeEditorOps.insertAfter(data, at, copies);
            }
            moved.forEach(data::addPropertyBinding);
        });
        List<UUID> ids = new ArrayList<>();
        for (StateTreeEditorState copy : copies) {
            ids.add(copy.id);
        }
        host.document().select(ids);
    }

    // ------------------------------------------------------------------ dragging

    boolean canMove(TreeList.ReorderRequest<StateTreeStateNode> request) {
        StateTreeEditorState target = request.target().getContent();
        if (target == null || !host.document().writable) {
            return false;
        }
        for (StateTreeStateNode dragged : request.dragged()) {
            StateTreeEditorState state = dragged.getContent();
            if (state == null || StateTreeEditorOps.isSelfOrAncestor(state, target)) {
                return false;
            }
        }
        return true;
    }

    /** Unreal's drag ({@code StateTreeViewModel.cpp:2437-2570}): before, onto — the first children — or after. */
    void move(TreeList.ReorderRequest<StateTreeStateNode> request) {
        StateTreeEditorState target = request.target().getContent();
        if (target == null) {
            return;
        }
        List<StateTreeEditorState> moving = new ArrayList<>();
        for (StateTreeStateNode node : request.dragged()) {
            StateTreeEditorState state = node.getContent();
            if (state != null) {
                moving.add(state);
            }
        }
        // in the order they were selected, as Unreal moves its selection (StateTreeViewModel.cpp:2445) — the drag hands
        // its
        // rows over as an unordered set
        List<StateTreeEditorState> selection = host.document().selectedStates();
        moving.sort(Comparator.comparingInt(
                state -> selection.contains(state) ? selection.indexOf(state) : Integer.MAX_VALUE));
        StateTreeEditorOps.Drop drop =
                switch (request.mode()) {
                    case BEFORE -> StateTreeEditorOps.Drop.BEFORE;
                    case INTO -> StateTreeEditorOps.Drop.INTO;
                    case AFTER -> StateTreeEditorOps.Drop.AFTER;
                };
        host.edit(
                "es.state_tree.editor.undo.move",
                () -> StateTreeEditorOps.moveStates(host.document().data(), moving, target, drop));
        // Unreal selects what was moved — the top-most of it (StateTreeViewModel.cpp:2560-2566)
        host.document()
                .select(StateTreeEditorOps.topMost(moving).stream()
                        .map(state -> state.id)
                        .toList());
    }

    // ------------------------------------------------------------------ menu and keys

    private void onMouseDown(UIEvent event) {
        if (event.button != 1) {
            return;
        }
        // a chip has its own menu, and a right click on it selects nothing (SStateTreeContextMenuButton.cpp:81-117)
        for (UIElement at = event.target; at != null && at != this; at = at.getParent()) {
            if (at instanceof StateTreeStateRow.Chip chip) {
                openChipMenu(event, chip.stateId, chip.itemId);
                event.stopPropagation();
                return;
            }
        }
        StateTreeStateNode hovered = tree.getHoveredNode();
        if (hovered != null && !host.document().isSelected(hovered.getKey())) {
            host.document().select(List.of(hovered.getKey()));
        }
        openMenu(event);
        event.stopPropagation();
    }

    /** Unreal's context menu ({@code SStateTreeView.cpp:697-749}). */
    private void openMenu(UIEvent event) {
        StateTreeDocument document = host.document();
        StateTreeEditorState first = document.firstSelected();
        boolean writable = document.writable;
        var menu = TreeBuilder.Menu.start();
        StateTreeDebugSource debug = host.debugSource();
        if (debug != null && first != null) {
            // Unreal's Break on Enter (F9) / Break on Exit (Shift+F9), there while a debugger is
            // (SStateTreeView.cpp:742-746)
            breakpointLeaf(
                    menu,
                    debug,
                    first.id,
                    StateTreeTrace.Breakpoint.Type.ON_ENTER,
                    "es.state_tree.debugger.break_on_enter");
            breakpointLeaf(
                    menu,
                    debug,
                    first.id,
                    StateTreeTrace.Breakpoint.Type.ON_EXIT,
                    "es.state_tree.debugger.break_on_exit");
            menu.crossLine();
        }
        if (writable) {
            menu.branch(Icons.ADD, "es.state_tree.editor.menu.add_state", sub -> {
                sub.leaf(Icons.ADD, "es.state_tree.editor.menu.add_sibling_state", keepKeys(() -> {
                    if (first != null) {
                        addSibling(first);
                    } else {
                        addState();
                    }
                }));
                if (first != null) {
                    sub.leaf(Icons.ADD, "es.state_tree.editor.menu.add_child_state", keepKeys(() -> addChild(first)));
                }
            });
        }
        if (first != null) {
            if (writable) {
                menu.leaf(Icons.CUT, "es.state_tree.editor.menu.cut", keepKeys(this::cut));
            }
            menu.leaf(Icons.COPY, "es.state_tree.editor.menu.copy", keepKeys(this::copySelection));
            // Unreal's Paste ▸ (SStateTreeView.cpp:723-734): states as siblings or children; nodes and transitions into
            // them
            boolean states = writable && clipboardStates() != null;
            StateTreeCodec.EditorDataFragment items = writable ? clipboardItems() : null;
            boolean nodes = items != null
                    && (!items.nodes().isEmpty() || !items.transitions().isEmpty());
            if (states || nodes) {
                menu.branch(Icons.PASTE, "es.state_tree.editor.menu.paste", sub -> {
                    if (states) {
                        sub.leaf(Icons.PASTE, "es.state_tree.editor.menu.paste_siblings", keepKeys(() -> paste(false)));
                        sub.leaf(Icons.PASTE, "es.state_tree.editor.menu.paste_children", keepKeys(() -> paste(true)));
                    }
                    if (nodes) {
                        sub.leaf(
                                Icons.PASTE,
                                "es.state_tree.editor.menu.paste_nodes",
                                keepKeys(this::pasteNodesAndTransitions));
                    }
                });
            }
            if (writable) {
                menu.leaf(Icons.COPY, "es.state_tree.editor.menu.duplicate", keepKeys(this::duplicate));
                menu.leaf(Icons.DELETE, "es.state_tree.editor.menu.delete", keepKeys(this::delete));
                menu.leaf(Icons.EDIT_FILE, "es.state_tree.editor.menu.rename", this::rename);
                // Unreal's tri-state check: a mixed selection is enabled by it
                boolean allEnabled = document.selectedStates().stream().allMatch(s -> s.enabled);
                menu.crossLine();
                menu.leaf(
                        allEnabled ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK,
                        "es.state_tree.editor.menu.state_enabled",
                        keepKeys(() -> setEnabled(!allEnabled)));
            }
        }
        host.openMenu(this, event.x, event.y, menu);
    }

    /** A menu entry done, the keys come back to the tree — the menu had them while it was open. */
    private Runnable keepKeys(Runnable action) {
        return () -> {
            action.run();
            focus();
        };
    }

    @Nullable
    private Runnable commandFor(UIEvent event) {
        if (CommandEvents.SELECT_ALL.equals(event.command)) {
            return this::selectAll;
        }
        if (host.document().firstSelected() == null) {
            return null;
        }
        boolean writable = host.document().writable;
        if (CommandEvents.COPY.equals(event.command)) {
            return this::copySelection;
        }
        if (writable && CommandEvents.CUT.equals(event.command)) {
            return this::cut;
        }
        if (writable && CommandEvents.PASTE.equals(event.command)) {
            return () -> paste(false);
        }
        if (writable && CommandEvents.DUPLICATE.equals(event.command)) {
            return this::duplicate;
        }
        return null;
    }

    /** Unreal's Ctrl+A on its tree: every row shown selected, top to bottom ({@code SListView.h:704-716}). */
    void selectAll() {
        host.document()
                .select(tree.shownRows().stream()
                        .map(StateTreeStateNode::getKey)
                        .toList());
    }

    private void onValidateCommand(UIEvent event) {
        if (commandFor(event) != null) {
            event.stopPropagation();
        }
    }

    private void onExecuteCommand(UIEvent event) {
        Runnable command = commandFor(event);
        if (command != null) {
            command.run();
            event.stopPropagation();
        }
    }

    /**
     * Delete, F2 and Paste As Children (Ctrl+Shift+V) — the keys Unreal's view binds that are not editor commands here (the
     * editor's Paste is Ctrl+V alone).
     */
    private void onKeyDown(UIEvent event) {
        StateTreeEditorState first = host.document().firstSelected();
        StateTreeDebugSource debug = host.debugSource();
        if (debug != null && first != null && event.keyCode == GLFW.GLFW_KEY_F9 && !event.isCtrlDown()) {
            // Unreal's Break on Enter / Break on Exit (StateTreeEditorCommands.cpp:40-41)
            debug.toggleBreakpoint(
                    first.id,
                    event.isShiftDown()
                            ? StateTreeTrace.Breakpoint.Type.ON_EXIT
                            : StateTreeTrace.Breakpoint.Type.ON_ENTER);
            event.stopPropagation();
            return;
        }
        if (!host.document().writable || first == null) {
            return;
        }
        if (event.keyCode == GLFW.GLFW_KEY_DELETE) {
            delete();
            event.stopPropagation();
        } else if (event.keyCode == GLFW.GLFW_KEY_F2) {
            rename();
            event.stopPropagation();
        } else if (event.keyCode == GLFW.GLFW_KEY_V
                && event.isCtrlDown()
                && event.isShiftDown()
                && !event.isAltDown()) {
            paste(true);
            event.stopPropagation();
        }
    }
}
