package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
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
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The blueprint outliner (design doc 14 §2.3, left-bottom pane): the document's contents as a
 * tree — the Main Anim Graph and the one and only variable table. This is where variables live
 * now that the framework Blackboard is retired; there is exactly one of these per blueprint, so
 * the "every dive level defines variables, only the root ones work" confusion is gone by
 * construction.
 *
 * <p>Interactions: click a variable → inspect it in the right pane; drag it onto any graph
 * canvas (or double-click it) → a getter node prefilled with its name; right-click → rename /
 * delete; the {@code +} on the Variables row adds one per type.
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

        scroller.addScrollViewChild(treeList
                .setFlattenRoot(true)
                .setDraggable(true)
                // drag-out only: rows never reorder, the payload just travels to a graph canvas
                .setReorderValidator(request -> false)
                .setDragPayloadFactory(node -> node.variable() == null ? null
                        : new AbpVariableNodes.DraggingAbpVariable(node.variable()))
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
    public java.util.List<UIElement> rowElements() {
        return java.util.List.copyOf(treeList.getChildren());
    }

    /**
     * Drops the row highlight. Called when the Details pane stops showing what this panel put
     * there (another pane took it over, or it was cleared) — a highlighted row whose properties are
     * no longer on screen is the "messy" part of sharing one inspector.
     */
    public void clearSelection() {
        if (!treeList.getSelected().isEmpty()) {
            treeList.setSelected(java.util.List.of(), false);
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
        UIElement icon = new UIElement().layout(l -> {
            l.setAspectRatio(1);
            l.heightPercent(100);
        }).style(style -> style.backgroundTexture(switch (node.kind()) {
            case MAIN_GRAPH, EVENT_GRAPH, LAYER -> Icons.NODE;
            case BASIC_SETTINGS -> Icons.SETTINGS;
            case PREVIEW_VALUES -> Icons.EDIT_FILE;
            case VARIABLES, LAYERS -> Icons.SETTINGS;
            default -> Icons.FILE;
        }));
        TextElement label = new TextElement();
        label.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER))
                .setText(rowText(node))
                .layout(l -> {
                    l.heightPercent(100);
                    l.flex(1);
                })
                .setOverflowVisible(false);
        VariableDeclarationModelBase variable = node.variable();
        if (variable != null || node.layer() != null) {
            // renames land in the inspector; reflect them live
            label.addEventListener(UIEvents.TICK, e -> label.setText(rowText(node)));
            label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        }
        return container.addChildren(icon, label);
    }

    private static Component rowText(AbpTreeNode node) {
        VariableDeclarationModelBase variable = node.variable();
        if (variable != null) {
            // displayName, not name(): "vector" leaves the author guessing at the width, and the
            // width is what decides whether their graph compiles
            return Component.literal(variable.getName() + "  ("
                    + variable.getDataTypeHandle().getFriendlyName() + ")");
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

    /** The Variables row carries the {@code +} button (Unreal Persona's placement). */
    /**
     * A stable id per row, keyed on what the row <b>is</b> rather than where it sits.
     *
     * <p>Row order is not a contract — adding the Event Graph row shifted every index below it —
     * so anything addressing a row by position breaks the next time the outliner grows. Ids make
     * that impossible to get wrong, and give styling and UI tests the same handle.
     */
    public static String rowId(AbpTreeNode node) {
        VariableDeclarationModelBase variable = node.variable();
        AbpLayer layer = node.layer();
        String name = variable != null ? variable.getName() : layer != null ? layer.name() : null;
        String suffix = name == null ? "" : "_" + name.replaceAll("[^A-Za-z0-9_]", "_");
        return "es_row_" + node.kind().name().toLowerCase(java.util.Locale.ROOT) + suffix;
    }

    private void decorateRow(AbpTreeNode node, UIElement rowUI) {
        rowUI.setId(rowId(node));
        if (node.kind() == AbpTreeNode.Kind.LAYERS) {
            rowUI.addChild(addButton(event -> addLayer()));
            return;
        }
        if (node.kind() != AbpTreeNode.Kind.VARIABLES) {
            return;
        }
        rowUI.addChild(addButton(this::showAddVariableMenu));
    }

    private UIElement addButton(java.util.function.Consumer<UIEvent> onClick) {
        UIElement add = new Button().noText()
                .setOnClick(onClick::accept)
                .buttonStyle(style -> style.baseTexture(Icons.ADD))
                .layout(l -> {
                    l.width(7);
                    l.height(7);
                });
        // a click on the button must not also select/expand the row
        add.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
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
        } else if (node.kind() == AbpTreeNode.Kind.MAIN_GRAPH
                || node.kind() == AbpTreeNode.Kind.EVENT_GRAPH) {
            // Selectable even though there is nothing to show yet. Falling through to
            // inspectNothing() below would clear the tree list's selection on the same click that
            // made it — the row flashed and went straight back to unselected.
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
        if (variable != null) {
            menu.leaf("es.abp.rename_variable", () -> renameVariable(variable));
            menu.leaf("es.abp.delete_variable", () -> {
                blueprint.removeVariable(variable);
                host.inspectNothing();
                host.revalidate();
            });
        } else if (layer != null) {
            menu.leaf("es.abp.open_layer", () -> host.loadLayerGraph(layer));
            menu.leaf("es.abp.rename_layer", () -> renameLayer(layer));
            menu.leaf("es.abp.delete_layer", () -> {
                blueprint.removeLayer(layer);
                host.closeLayerGraph(layer);
                host.inspectNothing();
                host.revalidate();
            });
        } else if (hovered != null && hovered.kind() == AbpTreeNode.Kind.LAYERS) {
            menu.leaf("es.abp.add_layer", this::addLayer);
        } else {
            addVariableEntries(menu);
        }
        openMenu(menu, event.x, event.y);
        event.stopPropagation();
    }

    private void addLayer() {
        AbpLayer layer = blueprint.addLayer();
        expandGroup(AbpTreeNode.Kind.LAYERS);
        host.inspectLayer(layer);
        host.loadLayerGraph(layer);
        host.revalidate();
    }

    private void renameLayer(AbpLayer layer) {
        Dialog.stringEditorDialog("es.abp.rename_layer", layer.name(),
                        name -> blueprint.canRenameLayer(layer, name),
                        name -> {
                            if (blueprint.renameLayer(layer, name)) {
                                host.inspectLayer(layer);
                                host.revalidate();
                            }
                        })
                .show(getModularUI());
    }

    private void showAddVariableMenu(UIEvent event) {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        addVariableEntries(menu);
        openMenu(menu, event.x, event.y);
    }

    private void addVariableEntries(TreeBuilder.Menu menu) {
        menu.branch("es.abp.add_variable", sub -> {
            // Every type the Event Graph carries, which is now the same question as "every type a
            // variable may have" — a mod's type appears here with no change to this menu, and no
            // registration with the animation system either.
            for (TypeHandle type : blueprint.eventGraph().graphModel.getVariableSupportTypes()) {
                sub.leaf(Component.literal(type.getFriendlyName()), () -> addVariable(type));
            }
        });
    }

    private void addVariable(TypeHandle type) {
        VariableDeclarationModelBase variable = blueprint.addVariable(type);
        if (variable == null) {
            return;
        }
        expandGroup(AbpTreeNode.Kind.VARIABLES);
        host.inspectVariable(variable);
        host.revalidate();
    }

    private void renameVariable(VariableDeclarationModelBase variable) {
        // the validator must reject duplicates too, otherwise confirm closes the dialog and the
        // rename silently no-ops; show() goes to the UI root, not this ~22%-wide pane
        Dialog.stringEditorDialog("es.abp.rename_variable", variable.getName(),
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
