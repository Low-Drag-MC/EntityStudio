package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.runtime.prefab.BlueprintJavaUpdates;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The blueprint outliner (design doc 14 §2.3, left-bottom pane): the document's contents as a tree — Basic Settings,
 * Preview Values, the Main Anim Graph, the Event Graph, the layers and the one variable table. Variables are edited
 * here and no graph level has a blackboard, so the "every dive level defines variables, only the root ones work"
 * confusion is gone by construction.
 *
 * <p>Interactions: click a row → inspect it in the right pane; drag a variable onto a graph canvas (or double-click it)
 * → its getter node; right-click → rename / delete; the {@code +} on the Variables row adds a Float, the one on the
 * Layers row a layer.
 */
public class AbpOutlinerPanel extends UIElement {

    private final AnimationBlueprint blueprint;
    private final ABPEditorView host;
    private final ScrollerView scroller = new ScrollerView();
    private final TreeList<AbpTreeNode> treeList = new TreeList<>();
    private final AbpTreeNode root;

    public AbpOutlinerPanel(AnimationBlueprint blueprint, ABPEditorView host) {
        this.blueprint = blueprint;
        this.host = host;
        this.root = new AbpTreeNode(blueprint);
        addClass("es-abp-outliner");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });

        // no title bar: the pane's tab carries the name
        scroller.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        addChild(scroller);
        // right-click anywhere (row or empty space): capture phase, ahead of the row handling
        scroller.addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown, true);

        scroller.addScrollViewChild(treeList.setFlattenRoot(true)
                .setDraggable(true)
                // drag-out only: rows never reorder, the payload just travels to a graph canvas
                .setReorderValidator(request -> false)
                .setDragPayloadFactory(node ->
                        node.variable() == null ? null : new AbpVariableNodes.DraggingAbpVariable(node.variable()))
                .setDoubleClickToExpand(false)
                .setClickToExpand(true)
                .setNodeUISupplier(this::createRow)
                .setOnSelectedChanged(selected -> {
                    if (selected.size() == 1) {
                        onSelected(selected.iterator().next());
                    }
                })
                .setOnDoubleClickNode(this::onDoubleClick)
                .setOnNodeUICreated(this::decorateRow));
        treeList.setRoot(root);
        expandGroup(AbpTreeNode.Kind.LAYERS);
        expandGroup(AbpTreeNode.Kind.VARIABLES);
    }

    /** Row elements in display order — used by the client autotest harness to click real rows. */
    public List<UIElement> rowElements() {
        return List.copyOf(treeList.getChildren());
    }

    /**
     * Drops the row highlight, when the Details pane stops showing what this panel put there (another pane took it
     * over, or it was cleared): a highlighted row whose properties are not on screen is what made sharing one inspector
     * messy.
     */
    public void clearSelection() {
        if (!treeList.getSelected().isEmpty()) {
            treeList.setSelected(List.of(), false);
        }
    }

    // ---- rows

    private UIElement createRow(AbpTreeNode node) {
        UIElement container = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.gapAll(2);
            l.height(10);
            l.flex(1);
        });
        UIElement icon = new UIElement()
                .layout(l -> {
                    l.setAspectRatio(1);
                    l.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(
                        switch (node.kind()) {
                            case MAIN_GRAPH, EVENT_GRAPH, LAYER -> Icons.NODE;
                            case BASIC_SETTINGS -> Icons.SETTINGS;
                            case PREVIEW_VALUES -> Icons.EDIT_FILE;
                            case VARIABLES, LAYERS -> Icons.SETTINGS;
                            default -> Icons.FILE;
                        }));
        VariableDeclarationModelBase variable = node.variable();
        if (variable != null) {
            // polled each tick: the tree list keeps a row for its variable's whole life, so a row made before an update
            // was picked would never learn of it
            BlueprintJavaUpdates.Update[] shown = {null};
            icon.addEventListener(UIEvents.TICK, e -> {
                BlueprintJavaUpdates.Update writer = blueprint.requiredBy(variable);
                if (writer == shown[0]) {
                    return;
                }
                shown[0] = writer;
                icon.style(style -> style.backgroundTexture(writer == null ? Icons.FILE : Icons.LINK)
                        .tooltips(
                                writer == null
                                        ? new Component[0]
                                        : new Component[] {
                                            Component.translatable(
                                                    "es.abp.variable.written_by.tips",
                                                    Component.translatable(writer.translationKey()))
                                        }));
            });
            return container.addChildren(icon, variableName(variable), spacer(), typeChip(variable));
        }
        TextElement label = new TextElement();
        label.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER))
                .setText(rowText(node))
                .layout(l -> {
                    l.heightPercent(100);
                    l.flex(1);
                })
                .setOverflowVisible(false);
        AbpLayer layer = node.layer();
        if (layer != null) {
            // renames land in the inspector; reflect them live
            label.addEventListener(UIEvents.TICK, e -> label.setText(rowText(node)));
            label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
            // a link, as a variable a Java update writes has: the name and inputs are the interface's. Polled now and
            // then, not every tick: asking means looking the interface up in the library
            String[] shown = {""};
            int[] countdown = {0};
            icon.addEventListener(UIEvents.TICK, e -> {
                if (--countdown[0] > 0) {
                    return;
                }
                countdown[0] = 10;
                String from = blueprint.interfaceOf(layer);
                String key = from == null ? "" : from;
                if (key.equals(shown[0])) {
                    return;
                }
                shown[0] = key;
                icon.style(style -> style.backgroundTexture(from == null ? Icons.NODE : Icons.LINK)
                        .tooltips(
                                from == null
                                        ? new Component[0]
                                        : new Component[] {
                                            Component.translatable(
                                                    "es.abp.layer.from_interface.tips",
                                                    InspectorFields.assetName(ESAssetKinds.ANIM_LAYER_INTERFACE, from))
                                        }));
            });
        }
        return container.addChildren(icon, label);
    }

    /**
     * A variable row is {@code name — gap — type}, the type on a background of its own. Both texts size to their
     * content ({@code adaptiveWidth}) and the gap takes the slack, so the types line up against the right edge however
     * long the names are — the type is what an author scans for.
     */
    private UIElement variableName(VariableDeclarationModelBase variable) {
        TextElement name = new TextElement();
        name.textStyle(style -> {
                    style.adaptiveWidth(true);
                    style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER);
                    style.textColor(ColorPattern.LIGHT_GRAY.color);
                })
                .setText(Component.literal(variable.getName()))
                .layout(l -> l.heightPercent(100));
        // renames land in the inspector; reflect them live
        name.addEventListener(UIEvents.TICK, e -> name.setText(Component.literal(variable.getName())));
        return name;
    }

    /** The slack between the name and the type — the only thing in the row that stretches. */
    private UIElement spacer() {
        return new UIElement().layout(l -> l.flex(1));
    }

    private UIElement typeChip(VariableDeclarationModelBase variable) {
        TextElement type = new TextElement();
        type.textStyle(style -> {
                    style.adaptiveWidth(true);
                    style.textAlignVertical(Vertical.CENTER);
                    style.textColor(ColorPattern.WHITE.color);
                })
                .setText(Component.literal(variable.getDataTypeHandle().getFriendlyName()))
                .layout(l -> {
                    l.heightPercent(100);
                    l.paddingHorizontal(2);
                })
                .style(style -> style.backgroundTexture(ColorPattern.T_GRAY.rectTexture()));
        // the type is editable in the inspector too, and a retype must show here without a rebuild
        type.addEventListener(
                UIEvents.TICK,
                e -> type.setText(Component.literal(variable.getDataTypeHandle().getFriendlyName())));
        return type;
    }

    private static Component rowText(AbpTreeNode node) {
        VariableDeclarationModelBase variable = node.variable();
        if (variable != null) {
            // the type's friendly name: a bare "vector" leaves the author guessing at the width, which decides
            // whether their graph compiles. Still one string because this is what the row is called
            // (searching, the tooltip and the UI tests read it); createRow draws the halves separately.
            return Component.literal(
                    variable.getName() + "  (" + variable.getDataTypeHandle().getFriendlyName() + ")");
        }
        AbpLayer layer = node.layer();
        if (layer != null) {
            // the signature on the row: it is what another blueprint has to match to override it
            return Component.literal(layer.name() + "  (" + String.join(", ", layer.inputs()) + ")");
        }
        return switch (node.kind()) {
            case MAIN_GRAPH -> Component.translatable("es.abp.main_graph");
            case EVENT_GRAPH -> Component.translatable("es.abp.event_graph");
            case BASIC_SETTINGS -> Component.translatable("es.abp.basic_settings");
            case PREVIEW_VALUES -> Component.translatable("es.abp.preview_values");
            case VARIABLES -> Component.translatable("es.abp.variables");
            case LAYERS -> Component.translatable("es.abp.layers");
            default -> Component.empty();
        };
    }

    /**
     * A stable id per row, keyed on what the row is rather than where it sits. Row order is not a contract (it shifts
     * whenever the outliner grows), so styling and UI tests address rows by id.
     */
    public static String rowId(AbpTreeNode node) {
        VariableDeclarationModelBase variable = node.variable();
        AbpLayer layer = node.layer();
        String name = variable != null ? variable.getName() : layer != null ? layer.name() : null;
        String suffix = name == null ? "" : "_" + name.replaceAll("[^A-Za-z0-9_]", "_");
        return rowIdFor(node.kind()) + suffix;
    }

    private static String rowIdFor(AbpTreeNode.Kind kind) {
        return "es_row_" + kind.name().toLowerCase(Locale.ROOT);
    }

    /** The Variables and Layers rows carry the {@code +} button (Unreal Persona's placement). */
    private void decorateRow(AbpTreeNode node, UIElement rowUI) {
        rowUI.setId(rowId(node));
        if (!host.isWritable()) {
            return;
        }
        if (node.kind() == AbpTreeNode.Kind.LAYERS) {
            rowUI.addChild(addButton(event -> addLayer()));
            return;
        }
        if (node.kind() != AbpTreeNode.Kind.VARIABLES) {
            return;
        }
        // Adds one straight away rather than opening a type menu: the type list is open (every type the
        // Event Graph carries), hundreds of entries. A new variable is a uniquely numbered Float, selected
        // in the Inspector, whose type row is a search box.
        rowUI.addChild(
                addButton(event -> addVariable(TypeHandles.FLOAT)).setId(addButtonId(AbpTreeNode.Kind.VARIABLES)));
    }

    /**
     * The id of a group row's {@code +}: an id rather than "the Button inside that row", since a descendant query
     * depends on the row's internals, which change.
     */
    public static String addButtonId(AbpTreeNode.Kind kind) {
        return rowIdFor(kind) + "_add";
    }

    private UIElement addButton(Consumer<UIEvent> onClick) {
        UIElement add = new Button()
                .noText()
                .setOnClick(onClick::accept)
                .buttonStyle(style -> style.baseTexture(Icons.ADD))
                .layout(l -> {
                    l.width(7);
                    l.height(7);
                });
        // All three: the tree toggles a group open or shut on CLICK, so stopping only MOUSE_DOWN let
        // pressing + add a variable and close the group it went into, and the author saw nothing happen.
        add.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
        add.addEventListener(UIEvents.MOUSE_UP, UIEvent::stopPropagation);
        add.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
        return add;
    }

    // ---- interactions

    private void onSelected(AbpTreeNode node) {
        VariableDeclarationModelBase variable = node.variable();
        AbpLayer layer = node.layer();
        if (variable != null) {
            host.inspectVariable(variable);
        } else if (layer != null) {
            host.inspectLayer(layer);
        } else if (node.kind() == AbpTreeNode.Kind.BASIC_SETTINGS) {
            host.inspectBasicSettings();
        } else if (node.kind() == AbpTreeNode.Kind.PREVIEW_VALUES) {
            host.inspectPreviewValues();
        } else if (node.kind() == AbpTreeNode.Kind.MAIN_GRAPH || node.kind() == AbpTreeNode.Kind.EVENT_GRAPH) {
            // Selectable though there is nothing to show yet: inspectNothing() below would clear the
            // selection on the same click that made it, and the row would flash back to unselected.
            host.inspectGraph();
        } else {
            host.inspectNothing();
        }
    }

    private void onDoubleClick(AbpTreeNode node) {
        if (node.kind() == AbpTreeNode.Kind.MAIN_GRAPH) {
            host.loadMainGraph();
            return;
        }
        if (node.kind() == AbpTreeNode.Kind.EVENT_GRAPH) {
            host.loadEventGraph();
            return;
        }
        AbpLayer layer = node.layer();
        if (layer != null) {
            host.loadLayerGraph(layer);
            return;
        }
        VariableDeclarationModelBase variable = node.variable();
        if (variable != null) {
            // the drag route is primary; this is the always-available fallback (design doc 14 §2.4)
            host.createGetterAtViewCenter(variable);
        }
    }

    private void onMouseDown(UIEvent event) {
        if (event.button != 1) {
            return;
        }
        AbpTreeNode hovered = treeList.getHoveredNode();
        VariableDeclarationModelBase variable = hovered == null ? null : hovered.variable();
        AbpLayer layer = hovered == null ? null : hovered.layer();
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        if (!host.isWritable()) {
            if (layer != null) {
                menu.leaf("es.abp.open_layer", () -> host.loadLayerGraph(layer));
                openMenu(menu, event.x, event.y);
            }
            event.stopPropagation();
            return;
        }
        if (variable != null && blueprint.requiredBy(variable) != null) {
            // no rename or delete: the picked Java update finds it by name
            event.stopPropagation();
            return;
        } else if (variable != null) {
            menu.leaf("es.abp.rename_variable", () -> renameVariable(variable));
            menu.leaf("es.abp.delete_variable", () -> {
                blueprint.removeVariable(variable);
                host.inspectNothing();
                host.revalidate();
            });
        } else if (layer != null) {
            menu.leaf("es.abp.open_layer", () -> host.loadLayerGraph(layer));
            // an implemented interface's layer keeps its name and is not deleted while the interface is picked
            if (blueprint.interfaceOf(layer) == null) {
                menu.leaf("es.abp.rename_layer", () -> renameLayer(layer));
                menu.leaf("es.abp.delete_layer", () -> {
                    blueprint.removeLayer(layer);
                    host.closeLayerGraph(layer);
                    host.inspectNothing();
                    host.revalidate();
                });
            }
        } else if (hovered != null && hovered.kind() == AbpTreeNode.Kind.LAYERS) {
            menu.leaf("es.abp.add_layer", this::addLayer);
        } else {
            menu.leaf("es.abp.add_variable", () -> addVariable(TypeHandles.FLOAT));
        }
        openMenu(menu, event.x, event.y);
        event.stopPropagation();
    }

    /**
     * Expands the group so the new row is on screen even if the author had collapsed it. The TreeList re-diffs the tree
     * against the document every tick, and {@link AbpTreeNode} equality (kind plus key identity) lets a freshly built
     * group node stand for the one shown, so the order against {@code host.revalidate()} does not matter.
     */
    private void addLayer() {
        AbpLayer layer = blueprint.addLayer();
        layer.graph().passInputThrough();
        host.inspectLayer(layer);
        host.loadLayerGraph(layer);
        host.revalidate();
        expandGroup(AbpTreeNode.Kind.LAYERS);
    }

    private void renameLayer(AbpLayer layer) {
        Dialog.stringEditorDialog(
                        "es.abp.rename_layer", layer.name(), name -> blueprint.canRenameLayer(layer, name), name -> {
                            if (blueprint.renameLayer(layer, name)) {
                                host.inspectLayer(layer);
                                host.revalidate();
                            }
                        })
                .show(getModularUI());
    }

    private void addVariable(TypeHandle type) {
        VariableDeclarationModelBase variable = blueprint.addVariable(type);
        if (variable == null) {
            return;
        }
        // expanded so the new row shows — see addLayer
        host.inspectVariable(variable);
        host.revalidate();
        expandGroup(AbpTreeNode.Kind.VARIABLES);
    }

    private void renameVariable(VariableDeclarationModelBase variable) {
        // the validator must reject duplicates too, or confirm closes the dialog and the rename silently
        // does nothing; show() goes to the UI root, not this narrow pane
        Dialog.stringEditorDialog(
                        "es.abp.rename_variable",
                        variable.getName(),
                        name -> blueprint.canRename(variable, name),
                        name -> {
                            if (blueprint.renameVariable(variable, name)) {
                                host.inspectVariable(variable);
                                host.revalidate();
                            }
                        })
                .show(getModularUI());
    }

    private void expandGroup(AbpTreeNode.Kind kind) {
        for (AbpTreeNode child : root.getChildren()) {
            if (child.kind() == kind) {
                treeList.expandNode(child);
            }
        }
    }

    private void openMenu(TreeBuilder.Menu menu, float x, float y) {
        @Nullable Editor editor = getFirstAncestorOfType(Editor.class);
        if (editor != null && !menu.isEmpty()) {
            editor.openMenu(x, y, menu);
        }
    }
}
