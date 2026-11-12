package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The Find tab</b> — Unreal's {@code SFindInAsset} ({@code ue-editor-tabs.md} §3): a box whose Enter looks through the tree
 * (an empty one clears what was found), what was found as a tree — the asset, its states nested, their nodes, the
 * {@code Name = Value} lines — all open, the query lit in them; a double-click goes there
 * ({@link StateTreeEditorView#focusFound}); its menu (and Ctrl+A / Ctrl+C) Select All and Copy — a line a row, a tab a level.
 * What was found stays as it was until the next search, as Unreal's.
 */
final class StateTreeFindPanel extends UIElement {

    private final StateTreeEditorView host;
    private final TextField search = new TextField();
    private final ScrollerView scroller = new ScrollerView();
    private final TreeList<StateTreeFindSearch.Row> tree = new TreeList<>();
    /** What the results light: the query they were found for. */
    private String found = "";

    StateTreeFindPanel(StateTreeEditorView host) {
        this.host = host;
        setId("es_st_find");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });
        search.setId("es_st_find_search");
        // LDLib2's field height, as the outliner's search: at 12 the theme's padding left the text no room
        search.layout(l -> {
            l.height(14);
            l.marginAll(2);
        });
        search.textFieldStyle(style -> style.placeholder(Component.translatable("es.state_tree.find.hint")));
        search.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                run(search.getValue());
                e.stopPropagation();
            }
        });
        addChild(search);
        scroller.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        addChild(scroller);
        scroller.addScrollViewChild(tree.setFlattenRoot(true)
                .setStaticTree(true)
                .setSupportMultipleSelection(true)
                .setDoubleClickToExpand(false)
                .setNodeUISupplier(this::rowUi)
                .setOnDoubleClickNode(row -> host.focusFound(row.treeRef, row.stateId, row.nodeId)));
        setFocusable(true);
        scroller.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button == 1) {
                        // a right click picks the row under it first, unless it is picked already (STableRow.h:610-636)
                        StateTreeFindSearch.Row hovered = tree.getHoveredNode();
                        if (hovered != null && !tree.getSelected().contains(hovered)) {
                            tree.setSelected(List.of(hovered), true);
                        }
                        openMenu(e);
                        e.stopPropagation();
                    }
                },
                true);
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
    }

    /**
     * Unreal's {@code MakeQuery}: the old results gone, then — for a query that says something — the new ones, all open; the
     * trees it links read as saved, from the editor's library.
     */
    void run(String query) {
        found = query;
        StateTreeFindSearch.Row root = query.isEmpty()
                ? StateTreeFindSearch.empty()
                : StateTreeFindSearch.search(
                        host.document().data(),
                        assetName(),
                        host.assetPath() == null ? null : host.assetPath().getPathWithType(),
                        query,
                        ref -> {
                            CompoundTag payload = ESAssets.client().get(ESAssetKinds.STATE_TREE, ref);
                            return payload == null ? null : StateTreeCodec.read(payload);
                        });
        tree.setRoot(root);
        tree.reloadList();
        tree.expandAllNodesIf(root, row -> true);
    }

    private String assetName() {
        return host.assetPath() == null
                ? Component.translatable("es.state_tree.editor.title").getString()
                : AssetLookup.displayName(host.assetPath());
    }

    private UIElement rowUi(StateTreeFindSearch.Row row) {
        Label label = new Label();
        label.setId("es_st_find_" + row.kind.name().toLowerCase(Locale.ROOT) + "_" + row.getKey());
        label.addClass("es-st-find-row");
        MutableComponent text = Component.empty();
        switch (row.kind) {
            case STATE -> {
                if (!row.icon.isEmpty()) {
                    text.append(Component.literal(row.icon + " "));
                }
                text.append(StateTreeOutlinerPanel.lit(row.text, found));
            }
            case NODE -> {
                if (!row.icon.isEmpty()) {
                    text.append(Component.literal(row.icon + " ").withColor(row.iconColor & 0xFFFFFF));
                }
                text.append(StateTreeOutlinerPanel.lit(row.text, found));
            }
            case VALUE -> text.append(StateTreeOutlinerPanel.lit(row.text, found));
            default -> text.append(Component.literal(row.text));
        }
        label.setText(text);
        // a path or "Name = Value": clipped where the pane ends, rolling on hover — and the outliner's row height
        StateTreeWidgets.fit(label);
        label.textStyle(style -> style.textAlignVertical(Vertical.CENTER));
        label.layout(l -> l.height(11));
        return label;
    }

    // ------------------------------------------------------------------ menu and keys

    /** Unreal's ({@code SStateTreeFind.cpp:601-613}): Select All, Copy. */
    private void openMenu(UIEvent event) {
        Editor editor = host.getEditor();
        if (editor == null) {
            return;
        }
        var menu = TreeBuilder.Menu.start();
        menu.leaf(Icons.CHECK, "es.state_tree.find.select_all", keepKeys(this::selectAll));
        menu.leaf(Icons.COPY, "es.state_tree.editor.menu.copy", keepKeys(this::copySelection));
        editor.openMenu(event.x, event.y, menu);
    }

    /** As in the States view: a menu entry done, the keys come back here. */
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
        if (CommandEvents.COPY.equals(event.command)) {
            return this::copySelection;
        }
        return null;
    }

    /** Every row, folded ones too ({@code SStateTreeFind.cpp:242-259}). */
    void selectAll() {
        StateTreeFindSearch.Row root = tree.getRoot();
        if (root == null) {
            return;
        }
        List<StateTreeFindSearch.Row> rows = new ArrayList<>();
        for (StateTreeFindSearch.Row child : root.getChildren()) {
            rows.addAll(child.all());
        }
        tree.setSelected(rows, true);
    }

    /**
     * Unreal's Copy ({@code SStateTreeFind.cpp:261-303}): a line a selected row, a tab for each row above it — a tree by its
     * asset's path, a state or a node by its name, a value as {@code Name = Value}.
     */
    void copySelection() {
        StringBuilder out = new StringBuilder();
        for (StateTreeFindSearch.Row row : tree.getSelected()) {
            out.append("\t".repeat(Math.max(0, row.getDimension() - 1)));
            boolean asset = row.kind == StateTreeFindSearch.Kind.ASSET;
            out.append(
                    asset && row.treeRef != null
                            ? row.treeRef
                            : asset && host.assetPath() != null
                                    ? host.assetPath().getPathWithType()
                                    : row.text);
            out.append(System.lineSeparator());
        }
        if (!out.isEmpty()) {
            Minecraft.getInstance().keyboardHandler.setClipboard(out.toString());
        }
    }
}
