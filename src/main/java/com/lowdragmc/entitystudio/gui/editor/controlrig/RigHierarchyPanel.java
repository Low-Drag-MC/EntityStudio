package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigCurveElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchyController;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigNullElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigSocketElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The rig's elements as a tree: its bones, nulls, controls, sockets and curves, each under what it hangs from.
 *
 * <p>A click selects an element, which shows its properties in the Details pane and puts the viewport's handle on
 * it. A right click, on a row or on nothing, offers what can be made and done: a new element under the one clicked,
 * a copy of it, its removal, the bones of the model in the viewport. A row dragged onto another hangs the element
 * under it, where it stands; dragged between two it is put there among them; dragged onto a pin or a property that
 * names an element, it is named there.
 *
 * <p>Every change is one of the rig's own edits ({@link ControlRigDocument#edit}) and is undone where the graph's
 * are.
 */
public class RigHierarchyPanel extends UIElement {

    public static final String SEARCH_ID = "es_rig_hierarchy_search";
    public static final String ADD_ID = "es_rig_hierarchy_add";

    private static final String EDIT = "es.control_rig.edit.";

    private static final int NOT_AUTHORED_COLOR = 0xFF8E9BAB;

    private final ControlRigDocument document;
    private final ControlRigEditorView host;
    private final TextField search = new TextField();
    private final ScrollerView scroller = new ScrollerView();
    private final TreeList<RigElementNode> treeList = new TreeList<>();
    private String queried = "";
    /** True while this pane is itself changing what is selected in the tree: not the author's click. */
    private boolean selecting;

    /** Whether the tree has been opened to its first choice since its rows were last made; see {@link #openTop}. */
    private boolean topOpened;

    public RigHierarchyPanel(ControlRigDocument document, ControlRigEditorView host) {
        this.document = document;
        this.host = host;
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });

        UIElement bar = new UIElement().layout(l -> {
            l.widthPercent(100);
            l.flexDirection(FlexDirection.ROW);
            l.gapAll(2);
            l.paddingAll(1);
            l.flexShrink(0);
        });
        search.setId(SEARCH_ID);
        search.textFieldStyle(style -> style.placeholder(Component.translatable("es.control_rig.hierarchy.search")));
        search.style(style -> style.tooltips(Component.translatable("es.control_rig.hierarchy.search.tips")));
        search.layout(l -> {
            l.flex(1);
            l.minWidth(0);
        });
        bar.addChild(search);
        if (document.writable()) {
            Button add = new Button();
            add.noText()
                    .setOnClick(event -> openMenu(selectedElement(), event.x, event.y))
                    .buttonStyle(style -> style.baseTexture(Icons.ADD))
                    .layout(l -> {
                        l.width(12);
                        l.height(12);
                        l.flexShrink(0);
                    })
                    .style(style -> style.tooltips(Component.translatable("es.control_rig.hierarchy.add.tips")));
            add.setId(ADD_ID);
            bar.addChild(add);
        }
        addChild(bar);

        scroller.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        addChild(scroller);
        // a right click, on a row or on nothing: before the rows see it
        scroller.addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown, true);
        treeList.setFlattenRoot(true)
                .setDoubleClickToExpand(true)
                .setClickToExpand(false)
                .setNodeUISupplier(this::createRow)
                .setOnNodeUICreated(
                        (node, ui) -> ui.setId(node.element() == null ? "es_rig_element_root" : rowId(node.element())))
                .setOnSelectedChanged(selected -> {
                    if (selecting) {
                        return;
                    }
                    RigElementKey key =
                            selected.size() == 1 ? selected.iterator().next().element() : null;
                    host.selectElement(key, this);
                });
        if (document.writable()) {
            treeList.setDraggable(true)
                    .setReorderValidator(this::canDrop)
                    .setOnReorder(this::drop)
                    .setDragPayloadFactory(RigElementNode::element);
        } else {
            // still a source: a row can be dragged onto nothing that would change the rig
            treeList.setDraggable(true)
                    .setReorderValidator(request -> false)
                    .setDragPayloadFactory(RigElementNode::element);
        }
        scroller.addScrollViewChild(treeList);
        showRows("");
        addEventListener(UIEvents.TICK, e -> {
            String query = search.getValue() == null ? "" : search.getValue();
            if (!query.equals(queried)) {
                showRows(query);
            } else if (!topOpened && queried.isBlank()) {
                // the rig the viewport runs comes a few frames after the pane does, and its elements with it
                openTop(new RigElementNode(this::shown, queried));
            }
        });
    }

    /**
     * Opens the tree as far as there is a choice to make: the first level, and on down any chain of only children.
     * A model's bones are often under a root under an armature, and a tree of one closed row says nothing. Once,
     * the first time there is anything to open: after that what is open is the author's to say.
     */
    private void openTop(RigElementNode root) {
        List<RigElementNode> top = root.getChildren();
        if (top.isEmpty()) {
            return;
        }
        topOpened = true;
        for (RigElementNode node : top) {
            for (RigElementNode at = node; at != null && !at.isLeaf(); ) {
                treeList.expandNode(at);
                List<RigElementNode> under = at.getChildren();
                at = under.size() == 1 ? under.getFirst() : null;
            }
        }
    }

    /** What a row is called by a test or a style: for the element it is a row of. */
    public static String rowId(RigElementKey key) {
        return "es_rig_element_" + key.type().name().toLowerCase(Locale.ROOT) + "_"
                + key.name().replaceAll("[^A-Za-z0-9_]", "_");
    }

    /** The rig's elements as they are authored: what an edit here changes. */
    private RigHierarchy hierarchy() {
        return document.asset().hierarchy();
    }

    /**
     * The elements listed: the rig's as it runs in the viewport when it does, which has the bones it took from the
     * model and whatever its construction made as well as what is authored.
     */
    private RigHierarchy shown() {
        return document.hierarchy();
    }

    private void showRows(String query) {
        queried = query;
        selecting = true;
        try {
            RigElementNode root = new RigElementNode(this::shown, query);
            treeList.setRoot(root);
            if (!query.isBlank()) {
                treeList.expandAllNodesIf(root, node -> true);
            } else {
                topOpened = false;
                openTop(root);
            }
        } finally {
            selecting = false;
        }
        RigElementKey selected = host.selectedElement();
        if (selected != null) {
            showSelected(selected);
        }
    }

    /** The element whose row is selected, or null. */
    @Nullable
    private RigElementKey selectedElement() {
        return treeList.getSelected().size() == 1
                ? treeList.getSelected().iterator().next().element()
                : null;
    }

    /** Shows an element as the selected one, opening the tree down to it; null selects nothing. */
    public void showSelected(@Nullable RigElementKey key) {
        selecting = true;
        try {
            RigElementNode node = key == null ? null : nodeOf(key);
            if (node == null) {
                treeList.setSelected(List.of(), false);
            } else {
                treeList.expandNodeAlongPath(node);
                treeList.setSelected(List.of(node), false);
            }
        } finally {
            selecting = false;
        }
    }

    /**
     * Shows an element as selected if the tree does not already: asked every tick, for the row of an element that
     * was not listed yet when it was selected.
     */
    public void followSelection(@Nullable RigElementKey key) {
        RigElementKey shownAs = selectedElement();
        if (key == null ? shownAs != null : !key.equals(shownAs)) {
            // only once its row can be made: until then asking again next tick is all there is to do
            if (key == null || shown().contains(key)) {
                showSelected(key);
            }
        }
    }

    /** The row of an element as the tree would make it now, with the rows above it. */
    @Nullable
    private RigElementNode nodeOf(RigElementKey key) {
        RigElement element = shown().find(key);
        if (element == null) {
            return null;
        }
        List<RigElementKey> path = new ArrayList<>();
        for (RigElement at = element; at != null; ) {
            path.addFirst(at.key());
            at = at instanceof RigTransformElement transform ? transform.firstParent() : null;
        }
        RigElementNode node = new RigElementNode(this::shown, queried);
        for (RigElementKey step : path) {
            RigElementNode next = null;
            for (RigElementNode child : node.getChildren()) {
                if (step.equals(child.element())) {
                    next = child;
                    break;
                }
            }
            if (next == null) {
                return null;
            }
            node = next;
        }
        return node;
    }

    // ----------------------------------------------------------------------------------------------------- rows

    private UIElement createRow(RigElementNode node) {
        RigElementKey key = node.element();
        UIElement row = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.gapAll(2);
            l.height(10);
            l.flex(1);
        });
        if (key == null) {
            return row;
        }
        UIElement icon = new UIElement()
                .layout(l -> {
                    l.setAspectRatio(1);
                    l.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(RigElements.icon(key.type())));
        // dimmer for an element that is not the rig's own to change: the model's bone, something the rig makes
        // when it is put together
        TextElement label = new TextElement();
        label.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER))
                .setText(Component.literal(key.name()))
                .layout(l -> {
                    l.heightPercent(100);
                    l.flex(1);
                    l.minWidth(0);
                })
                .setOverflowVisible(false);
        // Kept in step and not said once: a row stays as long as its element has its name, and whose the element
        // is changes under it (Import Bones makes the model's bones the rig's own).
        boolean[] shownAs = {!document.isAuthored(key)};
        Runnable show = () -> {
            boolean authored = document.isAuthored(key);
            if (authored == shownAs[0]) {
                return;
            }
            shownAs[0] = authored;
            label.textStyle(style -> style.textColor(authored ? ColorPattern.LIGHT_GRAY.color : NOT_AUTHORED_COLOR));
            row.style(style -> style.tooltips(
                    authored
                            ? Tooltips.empty()
                            : Tooltips.of(Component.translatable("es.control_rig.hierarchy.not_authored.tips"))));
        };
        show.run();
        label.addEventListener(UIEvents.TICK, e -> show.run());
        row.addChildren(icon, label);
        return row;
    }

    // ------------------------------------------------------------------------------------------------- dragging

    private boolean canDrop(TreeList.ReorderRequest<RigElementNode> request) {
        RigHierarchy h = hierarchy();
        RigElement target = request.target().element() == null
                ? null
                : h.find(request.target().element());
        if (target == null || request.dragged().size() != 1) {
            return false;
        }
        RigElementKey draggedKey = request.dragged().iterator().next().element();
        RigElement dragged = draggedKey == null ? null : h.find(draggedKey);
        if (dragged == null || dragged == target) {
            return false;
        }
        if (request.mode() == TreeList.DropMode.INTO) {
            return dragged instanceof RigTransformElement child
                    && target instanceof RigTransformElement parent
                    && !h.isParentedTo(parent, child)
                    && mayHangUnder(child, parent);
        }
        // between two rows: among the target's own siblings
        if ((dragged instanceof RigTransformElement) != (target instanceof RigTransformElement)) {
            return false;
        }
        if (dragged instanceof RigTransformElement child && target instanceof RigTransformElement beside) {
            RigTransformElement parent = beside.firstParent();
            if (parent == null) {
                // the top level: anything but an animation channel, which hangs under a control
                return !(child instanceof RigControlElement control && control.isAnimationChannel());
            }
            return !h.isParentedTo(parent, child) && parent != child && mayHangUnder(child, parent);
        }
        return true;
    }

    /** An animation channel hangs under a control, and nothing hangs under an animation channel. */
    private static boolean mayHangUnder(RigTransformElement child, RigTransformElement parent) {
        if (parent instanceof RigControlElement control && control.isAnimationChannel()) {
            return false;
        }
        return !(child instanceof RigControlElement control && control.isAnimationChannel())
                || parent instanceof RigControlElement;
    }

    private void drop(TreeList.ReorderRequest<RigElementNode> request) {
        if (!canDrop(request)) {
            return;
        }
        RigElementKey draggedKey = request.dragged().iterator().next().element();
        RigElementKey targetKey = request.target().element();
        host.edit(EDIT + "move_element", null, () -> {
            RigHierarchy h = hierarchy();
            RigHierarchyController controller = h.controller();
            RigElement dragged = h.find(draggedKey);
            RigElement target = h.find(targetKey);
            if (dragged == null || target == null) {
                return;
            }
            if (request.mode() == TreeList.DropMode.INTO) {
                controller.setParent((RigTransformElement) dragged, (RigTransformElement) target, true);
                return;
            }
            if (dragged instanceof RigTransformElement child && target instanceof RigTransformElement beside) {
                if (child.firstParent() != beside.firstParent()) {
                    controller.setParent(child, beside.firstParent(), true);
                }
            }
            int at = siblingIndex(target);
            int from = siblingIndex(dragged);
            if (request.mode() == TreeList.DropMode.AFTER) {
                at++;
            }
            // taking it out of where it was moves everything after it up one
            if (from >= 0 && from < at) {
                at--;
            }
            controller.reorderElement(dragged, at);
        });
        host.selectElement(draggedKey, null);
    }

    /** Where an element stands among those listed with it. */
    private int siblingIndex(RigElement element) {
        RigTransformElement parent = element instanceof RigTransformElement transform ? transform.firstParent() : null;
        int index = 0;
        RigHierarchy h = hierarchy();
        for (int i = 0; i < h.size(); i++) {
            RigElement other = h.get(i);
            if (other == element) {
                return index;
            }
            RigTransformElement otherParent =
                    other instanceof RigTransformElement transform ? transform.firstParent() : null;
            if (otherParent == parent
                    && (other instanceof RigTransformElement) == (element instanceof RigTransformElement)) {
                index++;
            }
        }
        return -1;
    }

    // ----------------------------------------------------------------------------------------------------- menu

    private void onMouseDown(UIEvent event) {
        if (event.button != 1) {
            return;
        }
        RigElementNode hovered = treeList.getHoveredNode();
        RigElementKey key = hovered == null ? null : hovered.element();
        if (key != null) {
            host.selectElement(key, null);
        }
        openMenu(key, event.x, event.y);
        event.stopPropagation();
    }

    private void openMenu(@Nullable RigElementKey at, float x, float y) {
        Editor editor = getFirstAncestorOfType(Editor.class);
        if (editor == null || !document.writable()) {
            return;
        }
        RigHierarchy h = hierarchy();
        RigElement element = at == null ? null : h.find(at);
        RigTransformElement parent = element instanceof RigTransformElement transform ? transform : null;
        boolean underChannel = parent instanceof RigControlElement control && control.isAnimationChannel();
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.branch(Icons.ADD, "es.control_rig.hierarchy.new", sub -> {
            if (!underChannel) {
                sub.leaf(
                        RigElements.icon(RigElementType.BONE),
                        RigElements.typeKey(RigElementType.BONE),
                        () -> add(RigElementType.BONE, parent));
                sub.leaf(
                        RigElements.icon(RigElementType.NULL),
                        RigElements.typeKey(RigElementType.NULL),
                        () -> add(RigElementType.NULL, parent));
                sub.leaf(
                        RigElements.icon(RigElementType.CONTROL),
                        RigElements.typeKey(RigElementType.CONTROL),
                        () -> add(RigElementType.CONTROL, parent));
                sub.leaf(
                        RigElements.icon(RigElementType.SOCKET),
                        RigElements.typeKey(RigElementType.SOCKET),
                        () -> add(RigElementType.SOCKET, parent));
            }
            if (parent instanceof RigControlElement control && !control.isAnimationChannel()) {
                sub.leaf(
                        RigElements.icon(RigElementType.CONTROL),
                        "es.control_rig.hierarchy.new_channel",
                        () -> addChannel(control.key()));
            }
            sub.leaf(
                    RigElements.icon(RigElementType.CURVE),
                    RigElements.typeKey(RigElementType.CURVE),
                    () -> add(RigElementType.CURVE, null));
        });
        if (at != null && element == null) {
            // the model's bone or something the rig made: nothing can be hung from it until it is the rig's own
            menu.disabledLeaf("es.control_rig.hierarchy.not_authored");
        }
        Skeleton skeleton = host.previewSkeleton();
        if (skeleton != null) {
            menu.leaf(Icons.IMPORT, "es.control_rig.hierarchy.import_bones", () -> importBones(skeleton));
        } else {
            menu.disabledLeaf("es.control_rig.hierarchy.import_bones.none");
        }
        if (element != null) {
            menu.crossLine();
            if (element.type() != RigElementType.REFERENCE && element.type() != RigElementType.CONNECTOR) {
                // the kinds a copy can be made of here
                menu.leaf(Icons.COPY, "es.control_rig.hierarchy.duplicate", () -> duplicate(at));
            }
            if (parent != null && parent.firstParent() != null && !(underChannel)) {
                menu.leaf("es.control_rig.hierarchy.unparent", () -> unparent(at));
            }
            menu.leaf(Icons.DELETE, "es.control_rig.hierarchy.delete", () -> delete(at));
        }
        editor.openMenu(x, y, menu);
    }

    // ---------------------------------------------------------------------------------------------- what they do

    private void add(RigElementType type, @Nullable RigTransformElement under) {
        addElement(type, under == null ? null : under.key());
    }

    /**
     * Adds an element of a kind, under another or at the top, and selects it: what the menu's New does.
     *
     * @return the key it was given, or null when it could not be made
     */
    @Nullable
    public RigElementKey addElement(RigElementType type, @Nullable RigElementKey parent) {
        RigElementKey[] made = new RigElementKey[1];
        host.edit(EDIT + "add_element", null, () -> {
            RigHierarchy h = hierarchy();
            RigHierarchyController controller = h.controller();
            RigTransformElement at = parent == null ? null : h.findTransform(parent);
            String name = controller.safeNewName(type.label(), type);
            RigElement element =
                    switch (type) {
                        case BONE -> controller.addBone(name, at, null);
                        case NULL -> controller.addNull(name, at, null, false);
                        case SOCKET -> controller.addSocket(name, at, null, false);
                        case CONTROL ->
                            controller.addControl(
                                    name, at, new RigControlSettings(RigControlType.EULER_TRANSFORM), null, null, null);
                        case CURVE -> controller.addCurve(name, 0f);
                        default -> null;
                    };
            made[0] = element == null ? null : element.key();
        });
        reveal(made[0]);
        return made[0];
    }

    private void addChannel(RigElementKey under) {
        RigElementKey[] made = new RigElementKey[1];
        host.edit(EDIT + "add_element", null, () -> {
            RigHierarchy h = hierarchy();
            RigControlElement control = h.find(under) instanceof RigControlElement found ? found : null;
            if (control == null) {
                return;
            }
            String name = h.controller().safeNewName("Channel", RigElementType.CONTROL);
            made[0] = h.controller()
                    .addAnimationChannel(name, control, new RigControlSettings(RigControlType.FLOAT))
                    .key();
        });
        reveal(made[0]);
    }

    private void importBones(Skeleton skeleton) {
        host.edit(EDIT + "import_bones", null, () -> hierarchy().controller().importBones(skeleton, false));
    }

    /**
     * Makes the bones of the model in the viewport the rig's own, to be built on: what the menu's Import Bones does.
     *
     * @return false with no model in the viewport to take them from
     */
    public boolean importBonesFromPreview() {
        Skeleton skeleton = host.previewSkeleton();
        if (skeleton == null) {
            return false;
        }
        importBones(skeleton);
        return true;
    }

    private void delete(RigElementKey key) {
        host.edit(EDIT + "delete_element", null, () -> {
            RigElement element = hierarchy().find(key);
            if (element != null) {
                hierarchy().controller().removeElement(element);
            }
        });
        host.selectElement(null, null);
    }

    private void unparent(RigElementKey key) {
        host.edit(EDIT + "move_element", null, () -> {
            if (hierarchy().find(key) instanceof RigTransformElement transform) {
                hierarchy().controller().setParent(transform, null, true);
            }
        });
        reveal(key);
    }

    /**
     * A copy of an element beside it: the same kind under the same parent, where the original rests, a control with
     * the original's settings. What hangs under the original is not copied.
     */
    private void duplicate(RigElementKey key) {
        RigElementKey[] made = new RigElementKey[1];
        host.edit(EDIT + "duplicate_element", null, () -> {
            RigHierarchy h = hierarchy();
            RigHierarchyController controller = h.controller();
            RigElement original = h.find(key);
            if (original == null) {
                return;
            }
            String name = controller.safeNewName(original.name(), original.type());
            RigElement copy = null;
            if (original instanceof RigCurveElement curve) {
                copy = controller.addCurve(name, h.getCurveValue(curve));
            } else if (original instanceof RigTransformElement transform) {
                RigTransformElement parent = transform.firstParent();
                Trs local = h.getInitialLocalTransform(transform, new Trs());
                if (original instanceof RigBoneElement) {
                    copy = controller.addBone(name, parent, local);
                } else if (original instanceof RigNullElement) {
                    copy = controller.addNull(name, parent, local, false);
                } else if (original instanceof RigSocketElement) {
                    copy = controller.addSocket(name, parent, local, false);
                } else if (original instanceof RigControlElement control) {
                    RigControlValue value =
                            h.getControlValue(control, RigControlValueType.INITIAL, new RigControlValue());
                    Trs offset = h.getControlOffsetTransform(control, RigTransformType.INITIAL_LOCAL, new Trs());
                    Trs shape = h.getControlShapeTransform(control, RigTransformType.INITIAL_LOCAL, new Trs());
                    copy = control.isAnimationChannel() && parent instanceof RigControlElement channelHost
                            ? controller.addAnimationChannel(name, channelHost, control.settings())
                            : controller.addControl(name, parent, control.settings(), value, offset, shape);
                }
            }
            made[0] = copy == null ? null : copy.key();
        });
        reveal(made[0]);
    }

    /** Selects an element just made or moved, in the tree and for the rest of the editor. */
    private void reveal(@Nullable RigElementKey key) {
        if (key != null) {
            host.selectElement(key, null);
        }
    }
}
