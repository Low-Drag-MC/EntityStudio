package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImporter;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.ConvertToPrefabInstanceSettings;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverridesOption;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.browser.AssetBrowser;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;

/**
 * The prefab object hierarchy — Unity Hierarchy analog, built on LDLib2's {@link TreeList}
 * (the Photon FXHierarchyView pattern):
 * <ul>
 *   <li>expand/collapse arrows per branch, click = select ({@link ESEditor#onObjectSelected})</li>
 *   <li>drag rows to reorder / reparent objects (multi-selection drags together, undoable)</li>
 *   <li>per-row eye toggle = editor visibility ({@link ESObject#setVisible}; hidden parents hide subtrees)</li>
 *   <li>right-click = context menu: add child object, remove (components live in the Inspector)</li>
 *   <li>drop a Source Model tile on a row = instantiate its object tree under that object
 *       (or under the prefab root when dropped on empty space)</li>
 * </ul>
 */
public class HierarchyView extends View {

    public final ScrollerView scroller = new ScrollerView();
    public final TreeList<ESObjectTreeNode> treeList = new TreeList<>();

    @Nullable
    private ESEditor editor;
    @Nullable
    private ESObject root;
    @Nullable
    private ESObjectTreeNode rootNode;

    public HierarchyView() {
        super("entitystudio.view.hierarchy", Icons.MODEL);
        getLayout().widthPercent(100);
        getLayout().heightPercent(100);
        scroller.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        addChild(scroller);
        // right-click anywhere (row or empty space) opens the context menu; capture phase so we
        // see it before the TreeList's own row handling.
        scroller.addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown, true);
        // Ctrl+D, Ctrl+C and Ctrl+V are the editor's own commands — LDLib2 binds them and sends them
        // to whatever has the focus, a text field included. With none in the way, they are about
        // the object selected here, as Unity's are
        addEventListener(UIEvents.VALIDATE_COMMAND, this::onValidateCommand);
        addEventListener(UIEvents.EXECUTE_COMMAND, this::onExecuteCommand);
        // drop a Source Model on empty space -> instantiate under the prefab root; a prefab from the
        // asset browser -> an occurrence of it under the root (doc 42 §6.1)
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (root == null || isStandIn(root)) {
                return;   // a variant whose base could not be read: nothing added to it would be saved
            }
            if (e.dragHandler.getDraggingObject() instanceof SourceModel source) {
                instantiate(root, source);
            } else {
                dropPrefabs(root, e.dragHandler.getDraggingObject());
            }
        });
        scroller.addScrollViewChild(treeList
                .setSupportMultipleSelection(true)
                .setDraggable(true)
                .setReorderValidator(req -> {
                    ESObject target = req.target().getKey();
                    // BEFORE/AFTER need a real parent (can't become a sibling of the root)
                    if (req.mode() != TreeList.DropMode.INTO && target.parent() == null) {
                        return false;
                    }
                    // A nested prefab's own objects stay where their prefab put them (doc 42 §6.1,
                    // Unity's "Cannot restructure Prefab instance"): an occurrence can only say
                    // what it changed, not that one of its source's objects moved. Asked of the
                    // link, which every object an occurrence placed carries however deep it is —
                    // the old rule looked two levels up and let a drop three levels in through,
                    // to vanish on the next save.
                    if (req.mode() != TreeList.DropMode.INTO && isSourceObject(target)) {
                        return false;   // among the source's own children, whose order is the source's
                    }
                    if (req.mode() == TreeList.DropMode.INTO && isStandIn(target)) {
                        return false;   // a nested prefab that could not be read saves what it read, nothing more
                    }
                    for (var dragged : req.dragged()) {
                        if (isSourceObject(dragged.getKey())) {
                            return false;
                        }
                        // can't drop onto self, nor into a node's own subtree
                        if (target.isDescendantOf(dragged.getKey())) {
                            return false;
                        }
                    }
                    return true;
                })
                .setOnReorder(this::reparent)
                // external drop targets receive the ESObject itself — plain prefab data now, not a
                // scene object (design doc 17 §3'.4)
                .setDragPayloadFactory(node -> node.getKey())
                .setNodeUISupplier(node -> {
                    UIElement container = new UIElement().layout(layout -> {
                        layout.flexDirection(FlexDirection.ROW);
                        layout.gapAll(2);
                        layout.height(10);
                        layout.flex(1);
                    });
                    // the row's icon is its first component's, which is a thing the author can now
                    // change by moving one to the top of the Inspector. It used to be
                    // `getComponent(SkinnedMeshRendererComponent.class) != null ? MESH : MODEL` — a
                    // hard-coded class check, i.e. one kind of component the Hierarchy had heard of
                    UIElement icon = new UIElement().layout(layout -> {
                        layout.setAspectRatio(1);
                        layout.heightPercent(100);
                    }).style(style -> style.backgroundTexture(DynamicTexture.of(() -> {
                        // the top of a nested prefab reads as the prefab it is, as Unity's does
                        if (PrefabUtility.isOutermostInstanceRoot(node.getKey())) {
                            return ESIcons.PREFAB;
                        }
                        var componentIcon = ComponentIcons.ofFirstComponent(node.getKey());
                        return componentIcon == null ? Icons.MODEL : componentIcon;
                    })));
                    TextElement label = new TextElement();
                    label.textStyle(style -> {
                        style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER);
                    }).setText(node.getKey().name(), false).layout(layout -> {
                        layout.heightPercent(100);
                        layout.flex(1);
                    }).setOverflowVisible(false).addEventListener(UIEvents.TICK, e -> {
                        // name edits in the inspector + visibility state reflect live
                        label.setText(rowText(node.getKey()));
                        // greyed for any of the three reasons it is not on screen, because a row
                        // that reads normal while the object is switched off is the whole problem
                        boolean showing = node.getKey().isEnabledInTree()
                                && node.getKey().isVisibleInTree()
                                && !EditorVisibility.isHiddenInTree(node.getKey());
                        label.getTextStyle().textColor(showing ? rowColor(node.getKey()) : ColorPattern.LIGHT_GRAY.color);
                    });
                    return container.addChildren(icon, label);
                })
                .setOnSelectedChanged(selected -> {
                    if (editor != null && selected.size() == 1) {
                        editor.onObjectSelected(selected.iterator().next().getKey());
                    }
                })
                .setOnNodeUICreated((node, nodeUI) -> {
                    // the eye is THIS SESSION's, not the asset's — see EditorVisibility. The
                    // object's own saved switches are rows in the inspector, where a change that
                    // ends up in the .esprefab is a change you meant to make
                    java.util.function.BooleanSupplier shown =
                            () -> !EditorVisibility.isHidden(node.getKey());
                    var eyeButton = new Button().noText().setOnClick(e -> {
                        EditorVisibility.toggle(node.getKey());
                    }).buttonStyle(style -> {
                        style.baseTexture(DynamicTexture.of(() -> shown.getAsBoolean() ? Icons.EYE : Icons.EYE_OFF));
                        style.hoverTexture(DynamicTexture.of(() -> (shown.getAsBoolean() ? Icons.EYE : Icons.EYE_OFF)
                                .copy().setColor(ColorPattern.LIGHT_GRAY.color)));
                        style.pressedTexture(DynamicTexture.of(() -> (shown.getAsBoolean() ? Icons.EYE : Icons.EYE_OFF)
                                .copy().setColor(ColorPattern.LIGHT_GRAY.color)));
                    }).layout(layout -> {
                        layout.width(7);
                        layout.height(7);
                    });
                    // addressable, so a UI test can press the ACTUAL button rather than call what
                    // it is supposed to be wired to — which would pass just as happily if somebody
                    // rewired it back to the saved flag
                    eyeButton.setId("es_eye_" + node.getKey().name().replaceAll("[^A-Za-z0-9_]", "_"));
                    // hiding a row is not choosing it: the row selects on the click this would bubble into
                    // (Unity's visibility toggle leaves the selection as it is)
                    eyeButton.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
                    eyeButton.addEventListener(UIEvents.DOUBLE_CLICK, UIEvent::stopPropagation);
                    nodeUI.addChildAt(eyeButton, 0);
                    // the row itself, by the name it had when it was made — what a UI test clicks,
                    // right-clicks and drops onto, the way an author does
                    nodeUI.setId("es_hier_" + node.getKey().name().replaceAll("[^A-Za-z0-9_]", "_"));
                    // drop a Source Model on a row -> instantiate under that object; a prefab ->
                    // an occurrence of it under that object
                    nodeUI.addEventListener(UIEvents.DRAG_PERFORM, e -> {
                        Object payload = e.dragHandler.getDraggingObject();
                        if (isStandIn(node.getKey()) && (payload instanceof SourceModel || carriesPrefab(payload))) {
                            // a nested prefab that could not be read saves what it read and nothing more —
                            // and a drop refused here is not the empty space's to take either
                            e.stopPropagation();
                            return;
                        }
                        ResourceLocation single = e.isCtrlDown() ? singlePrefab(payload) : null;
                        if (payload instanceof SourceModel source) {
                            instantiate(node.getKey(), source);
                            e.stopPropagation();
                        } else if (single != null) {
                            // Ctrl: Unity's drop menu — replace the row with it, or add it as a child
                            openDropMenu(node.getKey(), single, e);
                            e.stopPropagation();
                        } else if (dropPrefabs(node.getKey(), payload)) {
                            e.stopPropagation();
                        }
                    });
                }));
    }

    // ------------------------------------------------------------------ nested prefabs (doc 42 §6.1)

    /** The blue Unity draws a prefab occurrence's objects in, and the red of one it cannot find. */
    private static final int PREFAB_COLOR = 0xFF8CB4FF;
    private static final int MISSING_PREFAB_COLOR = 0xFFFF6B6B;

    /** A row's name: bold when the object differs from its source, "+" in front of an added one. */
    private Component rowText(ESObject object) {
        MutableComponent text = Component.literal(object.name());
        if (editor == null) {
            return text;
        }
        if (object.prefabLink() != null) {
            PrefabOverrides own = editor.prefabs.overridesOf(object);
            if (own != null && own.isOverridden(object, false)) {
                text = text.withStyle(ChatFormatting.BOLD);
            }
        }
        // added is a question for the occurrence it hangs in, which for the top of another prefab
        // added in there is not its own
        ESObject parent = object.parent();
        PrefabOverrides around = parent == null ? null : editor.prefabs.overridesOf(parent);
        return around != null && around.isAdded(object) ? Component.literal("+ ").append(text) : text;
    }

    private static int rowColor(ESObject object) {
        var link = object.prefabLink();
        if (link == null) {
            return ColorPattern.WHITE.color;
        }
        return link.instance().isPlaced() ? PREFAB_COLOR : MISSING_PREFAB_COLOR;
    }

    /** The one prefab a drag from the asset browser carries, or null when it carries none or several — Unity's rule for its drop menu. */
    @Nullable
    private static ResourceLocation singlePrefab(@Nullable Object payload) {
        if (!(payload instanceof AssetBrowser.DraggedAssets assets)) {
            return null;
        }
        ResourceLocation found = null;
        for (java.io.File file : assets.files()) {
            ResourceLocation prefab = PrefabLoader.idFor(file);
            if (prefab != null) {
                if (found != null) {
                    return null;
                }
                found = prefab;
            }
        }
        return found;
    }

    /** Whether a drag from the asset browser carries any prefab. */
    private static boolean carriesPrefab(@Nullable Object payload) {
        if (payload instanceof AssetBrowser.DraggedAssets assets) {
            for (java.io.File file : assets.files()) {
                if (PrefabLoader.idFor(file) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Places an occurrence of every prefab a drag from the asset browser carries under {@code parent}.
     *
     * @return whether the drag carried any prefab at all
     */
    private boolean dropPrefabs(ESObject parent, @Nullable Object payload) {
        if (editor == null || !(payload instanceof AssetBrowser.DraggedAssets assets)) {
            return false;
        }
        boolean any = false;
        ESObject last = null;
        for (java.io.File file : assets.files()) {
            ResourceLocation prefab = PrefabLoader.idFor(file);
            if (prefab == null) {
                continue;
            }
            any = true;
            ESObject placed = editor.prefabs.instantiate(parent, prefab);
            if (placed != null) {
                last = placed;
            }
        }
        if (last != null) {
            select(last);
        }
        return any;
    }

    public void setEditor(@Nullable ESEditor editor) {
        this.editor = editor;
    }

    /**
     * One of a nested prefab's own objects, other than the top of an occurrence — the top is where
     * this prefab put the occurrence, so it moves like anything of this prefab's.
     */
    static boolean isSourceObject(ESObject object) {
        var link = object.prefabLink();
        return link != null && !link.isRootOf(object);
    }

    /** The stand-in for a nested prefab that could not be read. */
    static boolean isStandIn(ESObject object) {
        var link = object.prefabLink();
        return link != null && !link.instance().isPlaced();
    }

    public void showPrefab(@Nullable ESObject root) {
        this.root = root;
        this.rootNode = root == null ? null : new ESObjectTreeNode(root);
        treeList.setRoot(rootNode);
        if (rootNode != null) {
            treeList.expandNode(rootNode);
        }
    }

    /**
     * The ids of the objects whose rows are unfolded. A row's fold belongs to its object, so a subtree
     * placed again — other objects, answering to the same ids — would come up folded; this is what
     * unfolds it as it was ({@link #unfold}), as Unity's Hierarchy keeps its folds when a prefab changes
     * under it.
     */
    public java.util.Set<java.util.UUID> unfoldedIds() {
        java.util.Set<java.util.UUID> ids = new java.util.HashSet<>();
        if (rootNode != null) {
            collectUnfolded(rootNode, ids);
        }
        return ids;
    }

    private void collectUnfolded(ESObjectTreeNode node, java.util.Set<java.util.UUID> into) {
        if (treeList.isNodeExpanded(node)) {
            into.add(node.getKey().uuid());
            for (ESObjectTreeNode child : node.getChildren()) {
                collectUnfolded(child, into);
            }
        }
    }

    /** Unfolds the rows of the objects answering to {@code ids} and folds the others — the root always open. */
    public void unfold(java.util.Set<java.util.UUID> ids) {
        if (rootNode != null) {
            treeList.expandAllNodesIf(rootNode, node -> node.equals(rootNode) || ids.contains(node.getKey().uuid()));
        }
    }

    // ------------------------------------------------------------------ drag reorder

    /**
     * Performs a drag-reorder requested by the {@link TreeList}: moves all dragged objects
     * before/into/after the target as one undoable step. Nodes that are descendants of another
     * dragged node are skipped (moving a parent carries its children).
     */
    private void reparent(TreeList.ReorderRequest<ESObjectTreeNode> req) {
        if (editor == null) {
            return;
        }
        ESObject target = req.target().getKey();
        var dragged = new ArrayList<>(req.dragged());
        var moving = dragged.stream()
                .filter(n -> dragged.stream().noneMatch(o -> o != n
                        && n.getKey() != o.getKey() && n.getKey().isDescendantOf(o.getKey())))
                .sorted(Comparator.comparingInt(n -> n.getKey().siblingIndex()))
                .map(ESObjectTreeNode::getKey)
                .toList();
        if (moving.isEmpty()) {
            return;
        }
        ESObject newParent = req.mode() == TreeList.DropMode.INTO ? target : target.parent();
        if (newParent == null) {
            return;
        }
        // Snapshot every affected parent's ordered children so undo restores the exact arrangement.
        var affected = new LinkedHashSet<ESObject>();
        affected.add(newParent);
        for (var moved : moving) {
            var parent = moved.parent();
            if (parent != null) {
                affected.add(parent);
            }
        }
        var snapshot = new LinkedHashMap<ESObject, List<ESObject>>();
        for (var parent : affected) {
            snapshot.put(parent, new ArrayList<>(parent.childObjects()));
        }
        editor.historyView.pushHistory(Component.translatable("entitystudio.hierarchy.move"), EditAction.of(
                () -> applyReparent(moving, target, newParent, req.mode()),
                () -> {
                    snapshot.forEach((parent, order) -> {
                        for (var child : order) {
                            child.setParent(parent, true);
                        }
                    });
                    snapshot.forEach((parent, order) -> {
                        for (int i = 0; i < order.size(); i++) {
                            order.get(i).setSiblingIndex(i);
                        }
                    });
                }
        ));
    }

    private void applyReparent(List<ESObject> moving, ESObject target, ESObject newParent, TreeList.DropMode mode) {
        for (var moved : moving) {
            moved.setParent(newParent, true);
        }
        var rest = new ArrayList<>(newParent.childObjects());
        rest.removeAll(moving);
        // Build the desired child order, then a left-to-right setSiblingIndex pass realizes it exactly.
        List<ESObject> desired = new ArrayList<>();
        if (mode == TreeList.DropMode.INTO) {
            desired.addAll(rest);
            desired.addAll(moving);
        } else {
            int targetIndex = rest.indexOf(target);
            int insertPos = (targetIndex < 0) ? rest.size() : (mode == TreeList.DropMode.BEFORE ? targetIndex : targetIndex + 1);
            insertPos = Math.max(0, Math.min(insertPos, rest.size()));
            desired.addAll(rest.subList(0, insertPos));
            desired.addAll(moving);
            desired.addAll(rest.subList(insertPos, rest.size()));
        }
        for (int i = 0; i < desired.size(); i++) {
            desired.get(i).setSiblingIndex(i);
        }
    }

    // ------------------------------------------------------------------ source model drop

    private void instantiate(ESObject parent, SourceModel source) {
        // the model's own prefab, placed — an occurrence of it, which follows the model through every
        // re-import (doc 42 §8), where a copy of its tree would be frozen as it was the day it was dropped
        String base = PrefabLoader.nameFrom(ModelImporter.baseName(source.fileName()));
        if (editor != null && base != null) {
            ResourceLocation model = SourceCache.modelPrefabId(base);
            // a source imported before there were model prefabs has none until it is made
            if (PrefabLoader.fileFor(model).isFile() || SourceCache.ensureModelPrefab(source)) {
                editor.prefabs.instantiate(parent, model);
                return;
            }
        }
        // no model prefab: a source whose name no prefab can have, which the import said as it skipped it
        ESObject created = PrefabBuilder.instantiate(parent, source);
        if (created != null) {
            select(created);
        }
    }

    /** Expands down to and selects the given object (notifying the editor). */
    public void select(ESObject object) {
        var node = findNode(rootNode, object);
        if (node != null) {
            treeList.expandNodeAlongPath(node);
            treeList.setSelected(List.of(node), true);
        } else if (editor != null) {
            editor.onObjectSelected(object);
        }
    }

    @Nullable
    private ESObjectTreeNode findNode(@Nullable ESObjectTreeNode from, ESObject object) {
        if (from == null) {
            return null;
        }
        if (from.getKey() == object) {
            return from;
        }
        for (var child : from.getChildren()) {
            var found = findNode(child, object);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ commands

    /** Which of the three a command is about here, if any — the same answer validating and doing. */
    @Nullable
    private Runnable commandFor(UIEvent event) {
        if (editor == null || root == null) {
            return null;
        }
        ESEditor owner = editor;
        ESObject selected = owner.selectedObject();
        if (CommandEvents.DUPLICATE.equals(event.command) && selected != null && selected.parent() != null) {
            return () -> owner.prefabs.duplicate(selected);
        }
        if (CommandEvents.COPY.equals(event.command) && selected != null && selected.parent() != null) {
            return () -> owner.prefabs.copy(selected);
        }
        if (CommandEvents.PASTE.equals(event.command)
                && com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing.hasCopied()) {
            // beside the selection, as Unity pastes; into the root when that is what is selected
            ESObject into = selected == null ? root : selected.parent() != null ? selected.parent() : selected;
            return isStandIn(into) ? null : () -> owner.prefabs.pasteInto(into);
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

    // ------------------------------------------------------------------ context menu

    private void onMouseDown(UIEvent event) {
        if (event.button == 1 && editor != null && root != null) {
            var hovered = treeList.getHoveredNode();
            openNodeMenu(hovered != null ? hovered : rootNode, event);
            event.stopPropagation();
        }
    }

    private void openNodeMenu(@Nullable ESObjectTreeNode node, UIEvent event) {
        if (editor == null || node == null) {
            return;
        }
        var object = node.getKey();
        // NOTE: no component menu here — components are added and removed in the Inspector, on the
        // component's own header bar (Unity-style: the "..." menu, and the "Add Component" row that
        // opens the searchable library). See ESObjectInspector.
        ESEditor owner = editor;
        var menu = TreeBuilder.Menu.start();
        if (!isStandIn(object)) {
            // under one of a nested prefab's own objects, that is an object the occurrence adds
            menu.leaf(Icons.ADD_FILE, "entitystudio.hierarchy.add_child", () -> {
                owner.prefabs.addChild(object);
                treeList.expandNodeAlongPath(node);
                treeList.expandNode(node);
            });
        }
        if (object != root) {
            // one of a nested prefab's own objects taken out is one the occurrence leaves out (Unity
            // 2022.2+); the top of one taken out is the whole occurrence gone. The TreeList's live
            // child sync drops the rows (and their selection) next tick
            menu.leaf(Icons.REMOVE_FILE, "entitystudio.hierarchy.remove", () -> owner.prefabs.remove(object));
            // a copy of the top of a nested prefab is another occurrence of it, and a copy of
            // anything holding one holds another — see PrefabUtility.duplicate
            menu.leaf(Icons.COPY, "entitystudio.hierarchy.duplicate", () -> owner.prefabs.duplicate(object));
            menu.leaf(Icons.COPY, "entitystudio.hierarchy.copy", () -> owner.prefabs.copy(object));
        }
        if (com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing.hasCopied() && !isStandIn(object)) {
            menu.leaf(Icons.PASTE, "entitystudio.hierarchy.paste", () -> {
                owner.prefabs.pasteInto(object);
                treeList.expandNode(node);
            });
        }
        addPrefabMenu(menu, object);
        editor.openMenu(event.x, event.y, menu);
    }

    /**
     * The Prefab entries for {@code object} — Unity's, by what the row is: the top of an occurrence
     * (open it, replace it, revert or apply everything, unpack it), one of its objects (revert it,
     * apply it to a level), one it added (apply it to a level, or take it out), or an object of the
     * document's own (make it an occurrence: Replace…, Reconnect Prefab…).
     *
     * <p>An Apply to a model prefab is shown and cannot be picked, as in Unity: the entry saying it
     * exists matters as much as the entry being off.
     */
    private void addPrefabMenu(TreeBuilder.Menu menu, ESObject object) {
        if (editor == null) {
            return;
        }
        ESEditor owner = editor;
        var nested = owner.prefabs;
        PrefabOverrides overrides = nested.overridesOf(object);
        List<ResourceLocation> levels = PrefabUtility.applyTargets(object);
        if (PrefabUtility.isOutermostInstanceRoot(object)) {
            ResourceLocation prefab = PrefabUtility.instanceOf(object).prefab();
            boolean model = NestedPrefabEditing.isModel(prefab);
            boolean changed = overrides != null && overrides.hasAnyOverrides(false);
            menu.crossLine();
            menu.branch(ESIcons.PREFAB, "entitystudio.prefab.menu", sub -> {
                if (model) {
                    sub.leaf("entitystudio.prefab.open_model", () -> owner.prefabs.openModelOf(prefab));
                } else {
                    sub.leaf(Component.translatable("entitystudio.prefab.open", prefab.toString()),
                            () -> owner.openPrefab(prefab));
                }
                if (object != root) {
                    // not the root of a variant being edited: what it is a variant of is not replaced
                    // from inside it (Unity refuses the same)
                    addReplaceEntries(sub, object, changed);
                }
                if (changed) {
                    sub.crossLine();
                    sub.leaf("entitystudio.prefab.revert_all", () -> nested.revertAll(object));
                    Component applyAll = Component.translatable("entitystudio.prefab.apply_all", prefab.toString());
                    if (model) {
                        sub.disabledLeaf(applyAll);
                    } else {
                        sub.leaf(applyAll, () -> nested.applyAll(object));
                    }
                }
                if (overrides != null && overrides.hasUnused()) {
                    sub.leaf("entitystudio.prefab.remove_unused", () -> nested.removeUnused(object));
                }
                sub.crossLine();
                sub.leaf("entitystudio.prefab.unpack", () -> nested.unpack(object, false));
                sub.leaf("entitystudio.prefab.unpack_completely", () -> nested.unpack(object, true));
            });
        } else if (object.prefabLink() != null && overrides != null) {
            if (!overrides.isOverridden(object, true)) {
                return;
            }
            menu.crossLine();
            menu.branch(ESIcons.PREFAB, "entitystudio.prefab.menu", sub -> {
                sub.leaf("entitystudio.prefab.revert", () -> nested.revertObject(object));
                for (int level = 0; level < levels.size(); level++) {
                    int at = level;
                    addApply(sub, levels.get(level), applyLabel(levels, level), () -> nested.applyObject(object, at));
                }
            });
        } else if (object.prefabLink() == null) {
            menu.crossLine();
            menu.branch(ESIcons.PREFAB, "entitystudio.prefab.menu", sub -> {
                if (overrides != null && overrides.isAdded(object)) {
                    for (int level = 0; level < levels.size(); level++) {
                        int at = level;
                        addApply(sub, levels.get(level), applyLabel("entitystudio.prefab.apply_added",
                                        "entitystudio.prefab.apply_added.override", levels, level),
                                () -> nested.applyAddedObject(object, at));
                    }
                    sub.leaf("entitystudio.prefab.revert_added", () -> nested.revertAddedObject(object));
                    sub.crossLine();
                }
                addConvertEntries(sub, object);
            });
        }
    }

    /** An Apply entry — shown and off when the level is a model prefab (Unity: "Applying to a Model Prefab is not possible."). */
    private static void addApply(TreeBuilder.Menu sub, ResourceLocation level, Component label, Runnable apply) {
        if (NestedPrefabEditing.isModel(level)) {
            sub.disabledLeaf(label);
        } else {
            sub.leaf(label, apply);
        }
    }

    /**
     * Unity's Replace entries on the top of an occurrence ({@code PrefabReplaceUtility}): with
     * overrides, "Replace…" clears them and "Replace and Keep Overrides…" keeps what it can; with
     * none, "Replace…" alone, the other shown and off.
     */
    private void addReplaceEntries(TreeBuilder.Menu sub, ESObject object, boolean changed) {
        if (editor == null) {
            return;
        }
        var nested = editor.prefabs;
        if (changed) {
            sub.leaf("entitystudio.prefab.replace", () -> pickPrefab(prefab ->
                    nested.replace(object, prefab, PrefabOverridesOption.clearAllNonDefaultOverrides())));
            sub.leaf("entitystudio.prefab.replace_keep_overrides", () -> pickPrefab(prefab ->
                    nested.replace(object, prefab, PrefabOverridesOption.keepAllPossibleOverrides())));
        } else {
            sub.leaf("entitystudio.prefab.replace", () -> pickPrefab(prefab ->
                    nested.replace(object, prefab, PrefabOverridesOption.keepAllPossibleOverrides())));
            sub.disabledLeaf("entitystudio.prefab.replace_keep_overrides");
        }
    }

    /**
     * Unity's entries on an object of no prefab's: "Replace…" makes it an occurrence with the prefab's
     * values and nothing the prefab lacks; "Reconnect Prefab…" keeps everything it says as overrides.
     */
    private void addConvertEntries(TreeBuilder.Menu sub, ESObject object) {
        if (editor == null) {
            return;
        }
        var nested = editor.prefabs;
        sub.leaf("entitystudio.prefab.replace", () -> pickPrefab(prefab ->
                nested.convert(object, prefab, ConvertToPrefabInstanceSettings.DEFAULT)));
        sub.leaf("entitystudio.prefab.reconnect", () -> pickPrefab(prefab ->
                nested.convert(object, prefab, ConvertToPrefabInstanceSettings.RECONNECT)));
    }

    /** Unity's object picker, for a prefab: the file dialog, in the prefab folder, taking prefabs only. */
    private void pickPrefab(java.util.function.Consumer<ResourceLocation> picked) {
        if (editor == null || editor.getModularUI() == null) {
            return;
        }
        com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog.showFileDialog("entitystudio.prefab.replace.pick",
                PrefabLoader.assetsRoot(), true,
                com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog.suffixFilter(com.lowdragmc.entitystudio.runtime.prefab.PrefabFile.EXTENSION),
                file -> {
                    ResourceLocation prefab = file == null ? null : PrefabLoader.idFor(file);
                    if (prefab != null) {
                        picked.accept(prefab);
                    }
                }).show(editor.getModularUI());
    }

    /**
     * A prefab dropped on a row with Ctrl held: Unity's menu for it — replace the row with the prefab
     * (the same entries as the Prefab menu), or add it as a child after all.
     */
    private void openDropMenu(ESObject target, ResourceLocation prefab, UIEvent event) {
        if (editor == null) {
            return;
        }
        var nested = editor.prefabs;
        var menu = TreeBuilder.Menu.start();
        if (PrefabUtility.isOutermostInstanceRoot(target) && target != root) {
            PrefabOverrides overrides = nested.overridesOf(target);
            if (overrides != null && overrides.hasAnyOverrides(false)) {
                menu.leaf("entitystudio.prefab.replace", () ->
                        nested.replace(target, prefab, PrefabOverridesOption.clearAllNonDefaultOverrides()));
                menu.leaf("entitystudio.prefab.replace_keep_overrides", () ->
                        nested.replace(target, prefab, PrefabOverridesOption.keepAllPossibleOverrides()));
            } else {
                menu.leaf("entitystudio.prefab.replace", () ->
                        nested.replace(target, prefab, PrefabOverridesOption.keepAllPossibleOverrides()));
                menu.disabledLeaf("entitystudio.prefab.replace_keep_overrides");
            }
        } else if (target.prefabLink() == null) {
            menu.leaf("entitystudio.prefab.replace", () -> nested.convert(target, prefab, ConvertToPrefabInstanceSettings.DEFAULT));
            menu.leaf("entitystudio.prefab.reconnect", () -> nested.convert(target, prefab, ConvertToPrefabInstanceSettings.RECONNECT));
        }
        menu.crossLine();
        menu.leaf("entitystudio.prefab.drop.add_child", () -> {
            ESObject placed = nested.instantiate(target, prefab);
            if (placed != null) {
                select(placed);
            }
        });
        menu.crossLine();
        menu.leaf("entitystudio.prefab.drop.cancel", () -> {
        });
        editor.openMenu(event.x, event.y, menu);
    }

    /**
     * Unity's two wordings: "Apply to Prefab 'x'" for the prefab the object comes from — the
     * innermost level — and "Apply as Override in Prefab 'x'" for each prefab around that one, where
     * applying writes an override of the inner prefab rather than the inner prefab itself.
     */
    public static Component applyLabel(List<ResourceLocation> levels, int level) {
        return applyLabel("entitystudio.prefab.apply", "entitystudio.prefab.apply.override", levels, level);
    }

    /** The same, with the two wordings given — each a literal key, so the lang coverage check can see it. */
    public static Component applyLabel(String toPrefab, String asOverride, List<ResourceLocation> levels, int level) {
        return Component.translatable(level == levels.size() - 1 ? toPrefab : asOverride, levels.get(level).toString());
    }
}
