package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigDropNodes;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The rig editor's left pane: what the rig is made of besides its elements. Its settings, its main graph, its
 * functions and its variables, a row each.
 *
 * <p>A click shows a row's properties in the Details pane; a double click on a graph opens it. The Functions and
 * Variables rows carry a {@code +} that adds one; a right click on a function or a variable offers to remove it.
 */
public class RigOutlinerPanel extends UIElement {

    private final ControlRigDocument document;
    private final ControlRigEditorView host;
    private final ScrollerView scroller = new ScrollerView();
    private final TreeList<RigOutlinerNode> treeList = new TreeList<>();

    public RigOutlinerPanel(ControlRigDocument document, ControlRigEditorView host) {
        this.document = document;
        this.host = host;
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });
        scroller.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        addChild(scroller);
        // a right click, on a row or on nothing: before the rows see it
        scroller.addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown, true);
        scroller.addScrollViewChild(treeList.setFlattenRoot(true)
                // drag-out only: the rows keep their order, and what is dragged is for a graph to make a node of
                .setDraggable(true)
                .setReorderValidator(request -> false)
                .setDragPayloadFactory(this::dragged)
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
        RigOutlinerNode root = new RigOutlinerNode(document);
        treeList.setRoot(root);
        for (RigOutlinerNode child : root.getChildren()) {
            if (!child.isLeaf()) {
                treeList.expandNode(child);
            }
        }
    }

    /** The rows as they are shown, in order: for a test to click real ones. */
    public List<UIElement> rowElements() {
        return List.copyOf(treeList.getChildren());
    }

    /** Takes the highlight off, when the Details pane stops showing what a row here put there. */
    public void clearSelection() {
        if (!treeList.getSelected().isEmpty()) {
            treeList.setSelected(List.of(), false);
        }
    }

    // ----------------------------------------------------------------------------------------------------- rows

    private UIElement createRow(RigOutlinerNode node) {
        UIElement row = new UIElement().layout(l -> {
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
                            case SETTINGS -> Icons.SETTINGS;
                            case MAIN_GRAPH, FUNCTION -> Icons.NODE;
                            case FUNCTIONS, VARIABLES -> Icons.FOLDER;
                            case VARIABLE -> Icons.FILE;
                            default -> ESIcons.CONTROL_RIG;
                        }));
        TextElement label = new TextElement();
        label.textStyle(style -> {
                    style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER);
                    style.textColor(ColorPattern.LIGHT_GRAY.color);
                })
                .setText(rowText(node))
                .layout(l -> {
                    l.heightPercent(100);
                    l.flex(1);
                    l.minWidth(0);
                })
                .setOverflowVisible(false);
        // a rename is made in the Details pane, and shows here as it is made
        label.addEventListener(UIEvents.TICK, e -> label.setText(rowText(node)));
        row.addChildren(icon, label);
        if (node.kind() == RigOutlinerNode.Kind.VARIABLE) {
            row.addChild(typeChip(node.variable()));
        }
        return row;
    }

    /** A variable's type, against the right edge on a background of its own: what is looked down the list for. */
    private UIElement typeChip(int index) {
        TextElement type = new TextElement();
        type.textStyle(style -> {
                    style.adaptiveWidth(true);
                    style.textAlignVertical(Vertical.CENTER);
                    style.textColor(ColorPattern.WHITE.color);
                })
                .setText(typeText(index))
                .layout(l -> {
                    l.heightPercent(100);
                    l.paddingHorizontal(2);
                    l.flexShrink(0);
                })
                .style(style -> style.backgroundTexture(ColorPattern.T_GRAY.rectTexture()));
        type.addEventListener(UIEvents.TICK, e -> type.setText(typeText(index)));
        return type;
    }

    private Component typeText(int index) {
        if (index < 0 || index >= document.variables().size()) {
            return Component.empty();
        }
        return RigTypeHandles.label(document.variables().get(index).type());
    }

    private Component rowText(RigOutlinerNode node) {
        ControlRigDocument.FunctionDocument function = node.function();
        if (function != null) {
            return Component.literal(function.name());
        }
        int variable = node.variable();
        if (variable >= 0) {
            return variable < document.variables().size()
                    ? Component.literal(document.variables().get(variable).name())
                    : Component.empty();
        }
        return Component.translatable(
                "es.control_rig.outliner." + node.kind().name().toLowerCase(Locale.ROOT));
    }

    /** The ids of the two {@code +} buttons: for a test to press, and a style to find. */
    public static final String ADD_FUNCTION_ID = "es_rig_row_functions_add";

    public static final String ADD_VARIABLE_ID = "es_rig_row_variables_add";

    /** What a row is called by a test or a style: for what it is a row of, not for where it stands. */
    private static String rowId(RigOutlinerNode.Kind kind) {
        return "es_rig_row_" + kind.name().toLowerCase(Locale.ROOT);
    }

    private void decorateRow(RigOutlinerNode node, UIElement rowUI) {
        ControlRigDocument.FunctionDocument function = node.function();
        String suffix = function != null
                ? "_" + function.name().replaceAll("[^A-Za-z0-9_]", "_")
                : node.variable() >= 0 ? "_" + node.variable() : "";
        rowUI.setId(rowId(node.kind()) + suffix);
        if (!document.writable()) {
            return;
        }
        if (node.kind() == RigOutlinerNode.Kind.FUNCTIONS) {
            rowUI.addChild(addButton(event -> addFunction()).setId(ADD_FUNCTION_ID));
        } else if (node.kind() == RigOutlinerNode.Kind.VARIABLES) {
            rowUI.addChild(addButton(event -> addVariable()).setId(ADD_VARIABLE_ID));
        }
    }

    private UIElement addButton(Consumer<UIEvent> onClick) {
        UIElement add = new Button()
                .noText()
                .setOnClick(onClick::accept)
                .buttonStyle(style -> style.baseTexture(Icons.ADD))
                .layout(l -> {
                    l.width(7);
                    l.height(7);
                    l.flexShrink(0);
                });
        // all three: the tree opens or shuts a group on a click, and a press that reached it would add a row to a
        // group it had just shut
        add.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
        add.addEventListener(UIEvents.MOUSE_UP, UIEvent::stopPropagation);
        add.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
        return add;
    }

    // ---------------------------------------------------------------------------------------------- what they do

    private void addFunction() {
        ControlRigDocument.FunctionDocument[] made = new ControlRigDocument.FunctionDocument[1];
        host.edit(RigDetails.EDIT + "add_function", null, () -> made[0] = document.addFunction("Function", false));
        if (made[0] != null) {
            host.showFunction(made[0]);
            host.inspect(RigDetails.function(host, made[0]));
        }
    }

    private void addVariable() {
        int[] index = {-1};
        host.edit(RigDetails.EDIT + "add_variable", null, () -> index[0] = document.addVariable());
        if (index[0] >= 0) {
            host.inspect(RigDetails.variable(host, index[0]));
        }
    }

    private void onSelected(RigOutlinerNode node) {
        ControlRigDocument.FunctionDocument function = node.function();
        if (function != null) {
            host.inspect(RigDetails.function(host, function));
        } else if (node.variable() >= 0) {
            host.inspect(RigDetails.variable(host, node.variable()));
        } else if (node.kind() == RigOutlinerNode.Kind.SETTINGS) {
            host.inspect(RigDetails.settings(host));
        } else if (node.kind() == RigOutlinerNode.Kind.MAIN_GRAPH) {
            // nothing of its own to show, and still a row that can be selected
            host.inspect(IConfigurable.create(group -> {}));
        } else {
            host.inspectNothing();
        }
    }

    /**
     * What a row dragged out of the list is, for a graph it is let go over: a variable, to be read or set there; a
     * function, to be called there. Null for the rows that are neither, which are not dragged anywhere.
     */
    @Nullable
    private Object dragged(RigOutlinerNode node) {
        if (node.function() != null) {
            return new RigDropNodes.DraggedFunction(node.function().name());
        }
        int variable = node.variable();
        if (variable >= 0 && variable < document.variables().size()) {
            return new RigDropNodes.DraggedVariable(
                    document.variables().get(variable).name());
        }
        return null;
    }

    private void onDoubleClick(RigOutlinerNode node) {
        if (node.kind() == RigOutlinerNode.Kind.MAIN_GRAPH) {
            host.showMainGraph();
        } else if (node.function() != null) {
            host.showFunction(node.function());
        }
    }

    private void onMouseDown(UIEvent event) {
        if (event.button != 1 || !document.writable()) {
            return;
        }
        RigOutlinerNode hovered = treeList.getHoveredNode();
        if (hovered == null) {
            return;
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        ControlRigDocument.FunctionDocument function = hovered.function();
        int variable = hovered.variable();
        if (function != null) {
            menu.leaf("es.control_rig.outliner.open_function", () -> host.showFunction(function));
            menu.leaf("es.control_rig.outliner.delete_function", () -> {
                host.closeFunction(function);
                host.edit(RigDetails.EDIT + "delete_function", null, () -> {
                    document.removeFunction(function);
                    document.redefineNodes();
                });
                host.inspectNothing();
            });
        } else if (variable >= 0) {
            menu.leaf("es.control_rig.outliner.delete_variable", () -> {
                host.edit(RigDetails.EDIT + "delete_variable", null, () -> document.removeVariable(variable));
                host.inspectNothing();
            });
        } else {
            return;
        }
        Editor editor = getFirstAncestorOfType(Editor.class);
        if (editor != null) {
            editor.openMenu(event.x, event.y, menu);
            event.stopPropagation();
        }
    }
}
