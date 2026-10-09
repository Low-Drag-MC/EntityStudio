package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorPropertyBinding;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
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
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
    private final TreeList<StateTreeStateNode> tree = new TreeList<>();
    private final StateTreeStateNode root;
    /** The rows on screen, by state — for renaming in place — and the tree node each is for. */
    private final Map<UUID, StateTreeStateRow> rows = new HashMap<>();
    private final Map<UUID, StateTreeStateNode> rowNodes = new HashMap<>();
    /** A state to open for renaming as soon as its row exists — a new one, Unreal's way. */
    @Nullable
    private UUID pendingRename;
    private boolean syncingSelection;
    /** The shape the rows were last made for ({@link #shape}). */
    private List<UUID> builtShape = List.of();
    private boolean rebuildRequested;

    StateTreeStatesPanel(StateTreeEditorView host) {
        this.host = host;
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
        scroller.addScrollViewChild(tree
                .setFlattenRoot(true)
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
            if (pendingRename != null) {
                StateTreeEditorState state = host.document().data().findState(pendingRename);
                StateTreeStateRow row = rows.get(pendingRename);
                if (state == null) {
                    pendingRename = null;
                } else if (row != null && row.getParent() != null) {
                    pendingRename = null;
                    row.startRename();
                }
            }
        });
        host.document().onSelectionChanged(this::showSelection);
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
        add.setText("es.state_tree.editor.add_state").setOnClick(e -> addState()).setId("es_st_add_state");
        add.style(style -> style.tooltips(Component.translatable("es.state_tree.editor.add_state.tips")));
        bar.addChild(add);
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
        showSelection();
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
     * The document's selection on the rows — Unreal's {@code HandleModelSelectionChanged}: selected, their ancestors opened
     * (which opens their flags too, as Unreal's expansion handler does).
     */
    private void showSelection() {
        List<StateTreeStateNode> nodes = new ArrayList<>();
        for (StateTreeEditorState state : host.document().selectedStates()) {
            nodes.add(StateTreeStateNode.of(root, state));
        }
        syncingSelection = true;
        try {
            for (StateTreeStateNode node : nodes) {
                if (node.getParent() instanceof StateTreeStateNode parent) {
                    tree.expandNodeAlongPath(parent);
                    tree.expandNode(parent);
                }
            }
            tree.setSelected(nodes, false);
        } finally {
            syncingSelection = false;
        }
    }

    private void selectAndRename(StateTreeEditorState state) {
        host.document().select(List.of(state.id));
        pendingRename = state.id;
    }

    // ------------------------------------------------------------------ commands

    /** Unreal's "+ Add State" ({@code StateTreeView.cpp:752-783}). */
    void addState() {
        StateTreeEditorState[] added = new StateTreeEditorState[1];
        host.edit("es.state_tree.editor.undo.add_state",
                () -> added[0] = StateTreeEditorOps.addState(host.document().data(), host.document().firstSelected()));
        if (added[0] != null) {
            selectAndRename(added[0]);
        }
    }

    private void addSibling(StateTreeEditorState state) {
        StateTreeEditorState[] added = new StateTreeEditorState[1];
        host.edit("es.state_tree.editor.undo.add_state",
                () -> added[0] = StateTreeEditorOps.addSiblingState(host.document().data(), state));
        if (added[0] != null) {
            selectAndRename(added[0]);
        }
    }

    private void addChild(StateTreeEditorState state) {
        StateTreeEditorState[] added = new StateTreeEditorState[1];
        host.edit("es.state_tree.editor.undo.add_child_state", () -> added[0] = StateTreeEditorOps.addChildState(state));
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

    private void delete() {
        List<StateTreeEditorState> selected = host.document().selectedStates();
        if (selected.isEmpty()) {
            return;
        }
        host.edit("es.state_tree.editor.undo.delete_state",
                () -> StateTreeEditorOps.deleteStates(host.document().data(), selected));
        host.document().select(List.of());
    }

    private void setEnabled(boolean enabled) {
        List<StateTreeEditorState> selected = host.document().selectedStates();
        host.edit("es.state_tree.editor.undo.set_state_enabled", () -> StateTreeEditorOps.setEnabled(selected, enabled));
    }

    /**
     * Copy ({@code StateTreeViewModel.cpp:1790-1805}): the top-most selected states, in the order they were selected, with what
     * is under them and the bindings into them, onto the clipboard.
     */
    private boolean copySelection() {
        StateTreeEditorData data = host.document().data();
        List<StateTreeEditorState> top = StateTreeEditorOps.topMost(host.document().selectedStates());
        if (top.isEmpty()) {
            return false;
        }
        CompoundTag tag = StateTreeCodec.writeStates(top, StateTreeEditorOps.bindingsInto(data, top));
        Minecraft.getInstance().keyboardHandler.setClipboard(tag.toString());
        return true;
    }

    private void cut() {
        if (copySelection()) {
            delete();
        }
    }

    /** What the clipboard holds as states, or null. */
    @Nullable
    private static StateTreeCodec.StatesFragment clipboardStates() {
        return StateTreeCodec.readStatesText(Minecraft.getInstance().keyboardHandler.getClipboard());
    }

    /**
     * Paste As Siblings / As Children ({@code StateTreeViewModel.cpp:1816-1851}): new ids for the copies, their links and
     * bindings among themselves moved with them, then after or under the first selected state.
     */
    private void paste(boolean asChildren) {
        StateTreeEditorState anchor = host.document().firstSelected();
        StateTreeCodec.StatesFragment fragment = clipboardStates();
        if (anchor == null || fragment == null || fragment.states().isEmpty()) {
            return;
        }
        insertCopies(anchor, fragment.states(), fragment.bindings(), asChildren,
                asChildren ? "es.state_tree.editor.undo.paste_states" : "es.state_tree.editor.undo.paste_states");
    }

    /**
     * Duplicate ({@code StateTreeViewModel.cpp:1929-1957}): copies of the top-most selected states, in the order they were
     * selected, right after the first of them.
     */
    private void duplicate() {
        StateTreeEditorData data = host.document().data();
        List<StateTreeEditorState> top = StateTreeEditorOps.topMost(host.document().selectedStates());
        if (top.isEmpty()) {
            return;
        }
        StateTreeEditorState anchor = top.getFirst();
        CompoundTag tag = StateTreeCodec.writeStates(top, StateTreeEditorOps.bindingsInto(data, top));
        StateTreeCodec.StatesFragment fragment = StateTreeCodec.readStates(tag);
        if (fragment != null) {
            insertCopies(anchor, fragment.states(), fragment.bindings(), false, "es.state_tree.editor.undo.duplicate_states");
        }
    }

    private void insertCopies(StateTreeEditorState anchor, List<StateTreeEditorState> copies,
                              List<StateTreeEditorPropertyBinding> bindings, boolean asChildren, String undoKey) {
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

    private boolean canMove(TreeList.ReorderRequest<StateTreeStateNode> request) {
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
    private void move(TreeList.ReorderRequest<StateTreeStateNode> request) {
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
        StateTreeEditorOps.Drop drop = switch (request.mode()) {
            case BEFORE -> StateTreeEditorOps.Drop.BEFORE;
            case INTO -> StateTreeEditorOps.Drop.INTO;
            case AFTER -> StateTreeEditorOps.Drop.AFTER;
        };
        host.edit("es.state_tree.editor.undo.move",
                () -> StateTreeEditorOps.moveStates(host.document().data(), moving, target, drop));
        // Unreal selects what was moved — the top-most of it (StateTreeViewModel.cpp:2560-2566)
        host.document().select(StateTreeEditorOps.topMost(moving).stream().map(state -> state.id).toList());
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

    /** Unreal's context menu ({@code StateTreeView.cpp:697-749}). */
    private void openMenu(UIEvent event) {
        Editor editor = host.getEditor();
        if (editor == null) {
            return;
        }
        StateTreeDocument document = host.document();
        StateTreeEditorState first = document.firstSelected();
        boolean writable = document.writable;
        var menu = TreeBuilder.Menu.start();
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
            if (writable && clipboardStates() != null) {
                menu.branch(Icons.PASTE, "es.state_tree.editor.menu.paste", sub -> {
                    sub.leaf(Icons.PASTE, "es.state_tree.editor.menu.paste_siblings", keepKeys(() -> paste(false)));
                    sub.leaf(Icons.PASTE, "es.state_tree.editor.menu.paste_children", keepKeys(() -> paste(true)));
                });
            }
            if (writable) {
                menu.leaf(Icons.COPY, "es.state_tree.editor.menu.duplicate", keepKeys(this::duplicate));
                menu.leaf(Icons.DELETE, "es.state_tree.editor.menu.delete", keepKeys(this::delete));
                menu.leaf(Icons.EDIT_FILE, "es.state_tree.editor.menu.rename", this::rename);
                // Unreal's tri-state check: a mixed selection is enabled by it
                boolean allEnabled = document.selectedStates().stream().allMatch(s -> s.enabled);
                menu.crossLine();
                menu.leaf(allEnabled ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK,
                        "es.state_tree.editor.menu.state_enabled", keepKeys(() -> setEnabled(!allEnabled)));
            }
        }
        editor.openMenu(event.x, event.y, menu);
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
        if (!host.document().writable || host.document().firstSelected() == null) {
            return;
        }
        if (event.keyCode == GLFW.GLFW_KEY_DELETE) {
            delete();
            event.stopPropagation();
        } else if (event.keyCode == GLFW.GLFW_KEY_F2) {
            rename();
            event.stopPropagation();
        } else if (event.keyCode == GLFW.GLFW_KEY_V && event.isCtrlDown() && event.isShiftDown() && !event.isAltDown()) {
            paste(true);
            event.stopPropagation();
        }
    }
}
