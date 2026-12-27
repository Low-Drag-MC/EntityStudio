package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.PrefabSession;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.gui.editor.prefab.TransformSnapshot;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.ConvertToPrefabInstanceSettings;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverridesOption;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.browser.AssetBrowser;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.photon.gui.editor.FXDocuments;
import com.lowdragmc.photon.gui.editor.FXFileType;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The prefab object hierarchy — Unity Hierarchy analog, built on LDLib2's {@link TreeList}
 * (the Photon FXHierarchyView pattern):
 * <ul>
 *   <li>expand/collapse arrows per branch, click = select ({@link PrefabSession#select}); Ctrl, Shift and Ctrl+A
 *       select several ({@link PrefabSession#selection})</li>
 *   <li>drag rows to reorder / reparent objects (multi-selection drags together, undoable)</li>
 *   <li>per-row eye toggle = this session's {@link EditorVisibility} (hidden parents hide subtrees)</li>
 *   <li>right-click = context menu: add, remove, duplicate, copy, paste, and Unity's Prefab submenu</li>
 *   <li>drop a Source Model tile, a skeleton, a mesh, a prefab or an effect on a row = place an occurrence of it
 *       under that object (or under the prefab root when dropped on empty space)</li>
 * </ul>
 */
public class HierarchyView extends View {

    private final TextField search = new TextField();
    public final ScrollerView scroller = new ScrollerView();
    public final TreeList<ESObjectTreeNode> treeList = new TreeList<>();

    /** What the rows are filtered by; empty for none — see {@link #applyFilter}. */
    private TreeSearch query = TreeSearch.of("");
    /** Whether a row may be hidden by the filter now, so clearing it has rows to show again. */
    private boolean filtering;

    /** The prefab this shows, open in {@link #editor}. */
    private final PrefabSession session;

    private final ESEditor editor;

    @Nullable
    private ESObject root;

    @Nullable
    private ESObjectTreeNode rootNode;

    public HierarchyView(PrefabSession session) {
        super("es.view.hierarchy", Icons.MODEL);
        this.session = session;
        this.editor = session.editor;
        getLayout().widthPercent(100);
        getLayout().heightPercent(100);
        // the Runtime pane's search, for the prefab's objects
        search.setId("es_hierarchy_search");
        search.setTextResponder(text -> setFilter(text == null ? "" : text));
        search.textFieldStyle(style -> style.placeholder(Component.translatable("es.hierarchy.search")));
        search.layout(l -> l.height(14).flexShrink(0));
        search.style(style -> style.tooltips(Component.translatable("es.hierarchy.search.tips")))
                .moveInlineAsDefault();
        scroller.layout(layout -> {
            layout.widthPercent(100);
            layout.flex(1);
            layout.minHeight(0);
        });
        addChildren(search, scroller);
        // rows are made again whenever the tree changes, and come shown
        addEventListener(UIEvents.TICK, e -> {
            applyFilter();
            keepSelectionShown();
        });
        // right-click anywhere (row or empty space) opens the context menu; capture phase so we
        // see it before the TreeList's own row handling.
        scroller.addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown, true);
        // Ctrl+D/C/V act on the selected object, and Ctrl+A selects every row shown, when no text field has focus
        addEventListener(UIEvents.VALIDATE_COMMAND, this::onValidateCommand);
        addEventListener(UIEvents.EXECUTE_COMMAND, this::onExecuteCommand);
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (root == null || isStandIn(root)) {
                return; // a variant whose base could not be read: nothing added to it would be saved
            }
            if (e.dragHandler.getDraggingObject() instanceof SourceModel source) {
                instantiate(root, source);
            } else if (e.dragHandler.getDraggingObject() instanceof DraggedAsset asset
                    && asset.value() instanceof Skeleton skeleton) {
                instantiate(root, skeleton, asset.path().getResourceName());
            } else if (e.dragHandler.getDraggingObject() instanceof DraggedAsset asset
                    && asset.value() instanceof Mesh mesh) {
                session.prefabs.instantiate(root, mesh, asset.path());
            } else {
                dropFiles(root, e.dragHandler.getDraggingObject());
            }
        });
        scroller.addScrollViewChild(treeList.setSupportMultipleSelection(true)
                .setDraggable(true)
                .setReorderValidator(req -> {
                    ESObject target = req.target().getKey();
                    // BEFORE/AFTER need a real parent (can't become a sibling of the root)
                    if (req.mode() != TreeList.DropMode.INTO && target.parent() == null) {
                        return false;
                    }
                    // a nested prefab's objects cannot be moved (Unity's "Cannot restructure Prefab instance")
                    if (req.mode() != TreeList.DropMode.INTO && isSourceObject(target)) {
                        return false; // among the source's own children, whose order is the source's
                    }
                    if (req.mode() == TreeList.DropMode.INTO && isStandIn(target)) {
                        return false; // a nested prefab that could not be read saves what it read, nothing more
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
                // external drop targets receive the ESObject itself: plain prefab data, not a scene object
                // (doc 17 §3'.4)
                .setDragPayloadFactory(node -> node.getKey())
                .setNodeUISupplier(node -> {
                    UIElement container = new UIElement().layout(layout -> {
                        layout.flexDirection(FlexDirection.ROW);
                        layout.gapAll(2);
                        layout.height(10);
                        layout.flex(1);
                    });
                    // the row's icon is its first component's, which the author changes by moving one to the top
                    // of the Inspector, rather than a check for the one component class the Hierarchy knew of
                    UIElement icon = new UIElement()
                            .layout(layout -> {
                                layout.setAspectRatio(1);
                                layout.heightPercent(100);
                            })
                            .style(style -> style.backgroundTexture(DynamicTexture.of(() -> {
                                if (PrefabUtility.isOutermostInstanceRoot(node.getKey())) {
                                    return ESIcons.PREFAB;
                                }
                                var componentIcon = ComponentIcons.ofFirstComponent(node.getKey());
                                return componentIcon == null ? Icons.MODEL : componentIcon;
                            })));
                    TextElement label = new TextElement();
                    label.textStyle(style -> {
                                style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER);
                            })
                            .setText(node.getKey().name(), false)
                            .layout(layout -> {
                                layout.heightPercent(100);
                                layout.flex(1);
                            })
                            .setOverflowVisible(false)
                            .addEventListener(UIEvents.TICK, e -> {
                                // name edits in the inspector + visibility state reflect live
                                label.setText(rowText(node.getKey()));
                                // greyed for any of the three reasons it is not on screen, because a row
                                // that reads normal while the object is switched off is the whole problem
                                boolean showing = node.getKey().isEnabledInTree()
                                        && node.getKey().isVisibleInTree()
                                        && !EditorVisibility.isHiddenInTree(node.getKey());
                                label.getTextStyle()
                                        .textColor(showing ? rowColor(node.getKey()) : ColorPattern.LIGHT_GRAY.color);
                            });
                    return container.addChildren(icon, label);
                })
                .setOnSelectedChanged(this::rowsSelected)
                // a double-click renames, so it no longer unfolds: the arrow does that
                .setDoubleClickToExpand(false)
                .setOnDoubleClickNode(node -> {
                    if (!isStandIn(node.getKey())) {
                        rename(node.getKey());
                    }
                })
                .setOnNodeUICreated((node, nodeUI) -> {
                    // the eye is THIS SESSION's, not the asset's — see EditorVisibility. The
                    // object's own saved switches are rows in the inspector, where a change that
                    // ends up in the .esprefab is a change you meant to make
                    BooleanSupplier shown = () -> !EditorVisibility.isHidden(node.getKey());
                    var eyeButton = new Button()
                            .noText()
                            .setOnClick(e -> {
                                EditorVisibility.toggle(node.getKey());
                            })
                            .buttonStyle(style -> {
                                style.baseTexture(
                                        DynamicTexture.of(() -> shown.getAsBoolean() ? Icons.EYE : Icons.EYE_OFF));
                                style.hoverTexture(
                                        DynamicTexture.of(() -> (shown.getAsBoolean() ? Icons.EYE : Icons.EYE_OFF)
                                                .copy()
                                                .setColor(ColorPattern.LIGHT_GRAY.color)));
                                style.pressedTexture(
                                        DynamicTexture.of(() -> (shown.getAsBoolean() ? Icons.EYE : Icons.EYE_OFF)
                                                .copy()
                                                .setColor(ColorPattern.LIGHT_GRAY.color)));
                            })
                            .layout(layout -> {
                                layout.width(7);
                                layout.height(7);
                            });
                    // addressable, so a UI test presses the actual button rather than calling what it should be
                    // wired to, which would still pass if it were rewired back to the saved flag
                    eyeButton.setId("es_eye_" + node.getKey().name().replaceAll("[^A-Za-z0-9_]", "_"));
                    // toggling visibility must not select the row (as in Unity)
                    eyeButton.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
                    eyeButton.addEventListener(UIEvents.DOUBLE_CLICK, UIEvent::stopPropagation);
                    nodeUI.addChildAt(eyeButton, 0);
                    // for UI tests, by the name at creation
                    nodeUI.setId("es_hier_" + node.getKey().name().replaceAll("[^A-Za-z0-9_]", "_"));
                    nodeUI.addEventListener(UIEvents.DRAG_PERFORM, e -> {
                        Object payload = e.dragHandler.getDraggingObject();
                        Skeleton skeleton =
                                payload instanceof DraggedAsset asset && asset.value() instanceof Skeleton dropped
                                        ? dropped
                                        : null;
                        Mesh mesh = payload instanceof DraggedAsset asset && asset.value() instanceof Mesh dropped
                                ? dropped
                                : null;
                        if (isStandIn(node.getKey())
                                && (payload instanceof SourceModel
                                        || skeleton != null
                                        || mesh != null
                                        || carriesPlaceable(payload))) {
                            // a stand-in takes nothing, and the drop must not fall through to the root
                            e.stopPropagation();
                            return;
                        }
                        ResourceLocation single = e.isCtrlDown() ? singlePrefab(payload) : null;
                        if (payload instanceof SourceModel source) {
                            instantiate(node.getKey(), source);
                            e.stopPropagation();
                        } else if (skeleton != null) {
                            instantiate(
                                    node.getKey(),
                                    skeleton,
                                    ((DraggedAsset) payload).path().getResourceName());
                            e.stopPropagation();
                        } else if (mesh != null) {
                            session.prefabs.instantiate(node.getKey(), mesh, ((DraggedAsset) payload).path());
                            e.stopPropagation();
                        } else if (single != null) {
                            // Ctrl: Unity's drop menu
                            openDropMenu(node.getKey(), single, e);
                            e.stopPropagation();
                        } else if (dropFiles(node.getKey(), payload)) {
                            e.stopPropagation();
                        }
                    });
                }));
    }

    // ------------------------------------------------------------------ nested prefabs (doc 42 §6.1)

    /** Unity's prefab blue, and red for a missing prefab. */
    private static final int PREFAB_COLOR = 0xFF8CB4FF;

    private static final int MISSING_PREFAB_COLOR = 0xFFFF6B6B;

    /** A row's name, with "+" before an added object. */
    private Component rowText(ESObject object) {
        Component text = Component.literal(object.name());
        // "added" is decided by the occurrence it hangs in, not the one it may itself be the top of
        ESObject parent = object.parent();
        PrefabOverrides around = parent == null ? null : session.prefabs.overridesOf(parent);
        return around != null && around.isAdded(object)
                ? Component.literal("+ ").append(text)
                : text;
    }

    private static int rowColor(ESObject object) {
        var link = object.prefabLink();
        if (link == null) {
            return ColorPattern.WHITE.color;
        }
        return link.instance().isPlaced() ? PREFAB_COLOR : MISSING_PREFAB_COLOR;
    }

    /** The prefab a drag carries and nothing else to place, or null (Unity's rule for its drop menu). */
    @Nullable
    private static ResourceLocation singlePrefab(@Nullable Object payload) {
        if (!(payload instanceof AssetBrowser.DraggedAssets assets)) {
            return null;
        }
        ResourceLocation found = null;
        for (File file : assets.files()) {
            if (!isPlaceable(file)) {
                continue;
            }
            ResourceLocation prefab = PrefabLoader.idFor(file);
            if (prefab == null || found != null) {
                return null;
            }
            found = prefab;
        }
        return found;
    }

    private static boolean isPlaceable(File file) {
        return PrefabLoader.idFor(file) != null || FXDocuments.typeOf(file) == FXFileType.INSTANCE;
    }

    private static boolean carriesPlaceable(@Nullable Object payload) {
        return payload instanceof AssetBrowser.DraggedAssets assets
                && assets.files().stream().anyMatch(HierarchyView::isPlaceable);
    }

    /** @return whether the drag carried any prefab or effect */
    private boolean dropFiles(ESObject parent, @Nullable Object payload) {
        if (!(payload instanceof AssetBrowser.DraggedAssets assets)) {
            return false;
        }
        boolean any = false;
        ESObject last = null;
        for (File file : assets.files()) {
            if (!isPlaceable(file)) {
                continue;
            }
            any = true;
            ResourceLocation prefab = PrefabLoader.idFor(file);
            ESObject placed = prefab != null
                    ? session.prefabs.instantiate(parent, prefab)
                    : session.prefabs.instantiateFx(parent, file);
            if (placed != null) {
                last = placed;
            }
        }
        if (last != null) {
            select(last);
        }
        return any;
    }

    /** A nested prefab's object other than an occurrence top (tops move freely). */
    static boolean isSourceObject(ESObject object) {
        var link = object.prefabLink();
        return link != null && !link.isRootOf(object);
    }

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
            unfoldFound(rootNode);
        }
    }

    // ------------------------------------------------------------------ search

    /**
     * Shows only the objects {@code text} finds by name ({@link TreeSearch}) — with everything under them and the
     * objects above them — and unfolds the way to each; "" shows all. As the Runtime pane's search does.
     */
    public void setFilter(String text) {
        query = TreeSearch.of(text);
        if (rootNode != null) {
            unfoldFound(rootNode);
        }
        applyFilter();
    }

    /** Once per new text or tree, not every tick: a row folded while searching stays folded. */
    private void unfoldFound(ESObjectTreeNode node) {
        query.run(node, ESObjectTreeNode::getChildren, row -> row.getKey().name())
                .found()
                .forEach(treeList::expandNodeAlongPath);
    }

    /**
     * Hides the rows the filter leaves out: shown are the objects it finds, everything under them, the objects above
     * them — where they are — and the root. Hidden, not taken out of the tree, so selection and folds stay.
     */
    private void applyFilter() {
        if (query.isEmpty() && !filtering) {
            return;
        }
        filtering = !query.isEmpty();
        shown = filtering && root != null
                ? query.run(root, ESObject::childObjects, ESObject::name).kept()
                : Set.of();
        for (var row : treeList.getNodeUIs().entrySet()) {
            // set every time, as the Runtime pane does: isDisplayed answers from the last layout
            row.getValue().setDisplay(!hiddenBySearch(row.getKey().getKey()));
        }
    }

    /** What the search kept the last time it was applied; empty while not searching. */
    private Set<ESObject> shown = Set.of();

    private boolean hiddenBySearch(ESObject object) {
        return filtering && object != root && !shown.contains(object);
    }

    /** Ids of unfolded rows, so {@link #unfold} can restore folds after a subtree is placed again. */
    public Set<UUID> unfoldedIds() {
        Set<UUID> ids = new HashSet<>();
        if (rootNode != null) {
            collectUnfolded(rootNode, ids);
        }
        return ids;
    }

    private void collectUnfolded(ESObjectTreeNode node, Set<UUID> into) {
        if (treeList.isNodeExpanded(node)) {
            into.add(node.getKey().uuid());
            for (ESObjectTreeNode child : node.getChildren()) {
                collectUnfolded(child, into);
            }
        }
    }

    /** Unfolds exactly the rows whose ids are in {@code ids}; the root stays open. */
    public void unfold(Set<UUID> ids) {
        if (rootNode != null) {
            treeList.expandAllNodesIf(
                    rootNode,
                    node -> node.equals(rootNode) || ids.contains(node.getKey().uuid()));
        }
    }

    // ------------------------------------------------------------------ drag reorder

    /**
     * Performs a drag-reorder requested by the {@link TreeList}: moves all dragged objects
     * before/into/after the target as one undoable step. Nodes that are descendants of another
     * dragged node are skipped (moving a parent carries its children).
     */
    private void reparent(TreeList.ReorderRequest<ESObjectTreeNode> req) {
        ESObject target = req.target().getKey();
        var dragged = new ArrayList<>(req.dragged());
        var moving = dragged.stream()
                .filter(n -> dragged.stream()
                        .noneMatch(o ->
                                o != n && n.getKey() != o.getKey() && n.getKey().isDescendantOf(o.getKey())))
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
        // the moved objects' own TRS as it was, put back as it was: worked out again from where they stand in the
        // world it came back a float off, and the Inspector showed 0.99999994 where the author had typed 1
        var locals = new IdentityHashMap<ESObject, TransformSnapshot>();
        for (var moved : moving) {
            locals.put(moved, TransformSnapshot.of(moved.transform()));
        }
        editor.historyView.pushHistory(
                Component.translatable("es.hierarchy.move"),
                EditAction.of(() -> applyReparent(moving, target, newParent, req.mode()), () -> {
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
                    locals.forEach((moved, local) -> local.applyTo(moved.transform()));
                }));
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
            int insertPos = (targetIndex < 0)
                    ? rest.size()
                    : (mode == TreeList.DropMode.BEFORE ? targetIndex : targetIndex + 1);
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
        session.prefabs.instantiate(parent, source);
    }

    private void instantiate(ESObject parent, Skeleton skeleton, String name) {
        session.prefabs.instantiate(parent, skeleton, name);
    }

    /** Expands down to, selects (in the session) and scrolls to the given object's row. */
    public void select(ESObject object) {
        select(List.of(object));
    }

    /** Expands down to each, selects them in the session — the last the active one — and scrolls to the last's row. */
    public void select(List<ESObject> objects) {
        ESObjectTreeNode last = null;
        for (ESObject object : objects) {
            var node = findNode(rootNode, object);
            if (node != null) {
                treeList.expandNodeAlongPath(node);
                last = node;
            }
        }
        session.setSelection(objects);
        if (last != null) {
            // a row the expansion just made is laid out a frame later; the delayed scroll waits for it
            scroller.scrollToChildDelayed(treeList.getNodeUIs().get(last));
        }
    }

    /** No row selected, the session not told: it is the one clearing. */
    public void clearSelection() {
        treeList.setSelected(List.of(), false);
        rememberRows();
    }

    /**
     * Marks the session's selection on the rows, the session not told: it is the one choosing. A row folded away is
     * still marked, so it shows selected when it is unfolded.
     */
    public void showSelected(List<ESObject> objects) {
        List<ESObjectTreeNode> nodes = new ArrayList<>(objects.size());
        for (ESObject object : objects) {
            var node = findNode(rootNode, object);
            if (node != null) {
                nodes.add(node);
            }
        }
        treeList.setSelected(nodes, false);
        rememberRows();
    }

    /** The rows' selection as last seen, and which of those rows were on screen then: see {@link #rowsSelected}. */
    private Set<ESObjectTreeNode> lastSelectedRows = Set.of();

    private Set<ESObjectTreeNode> lastShownRows = Set.of();

    private void rememberRows() {
        lastSelectedRows = new HashSet<>(treeList.getSelected());
        Set<ESObjectTreeNode> shown = new HashSet<>();
        for (ESObjectTreeNode node : lastSelectedRows) {
            if (treeList.getNodeUIs().containsKey(node)) {
                shown.add(node);
            }
        }
        lastShownRows = shown;
    }

    /**
     * The rows' selection changed: the session follows, unless all that happened is that selected rows went away from
     * the screen — a fold, a row made again after a move. The objects are still selected then, as in Unity, and marked
     * again on the next tick ({@link #keepSelectionShown}); one taken out of the document leaves the selection by the
     * session's own check. A click that drops a selected object whose row was already folded away does deselect it.
     */
    private void rowsSelected(Set<ESObjectTreeNode> rows) {
        if (rows.size() < lastSelectedRows.size() && lastSelectedRows.containsAll(rows)) {
            boolean onlyRowsGone = true;
            for (ESObjectTreeNode node : lastSelectedRows) {
                if (!rows.contains(node)
                        && (!lastShownRows.contains(node)
                                || treeList.getNodeUIs().containsKey(node))) {
                    onlyRowsGone = false;
                    break;
                }
            }
            if (onlyRowsGone) {
                rememberRows();
                return;
            }
        }
        List<ESObject> objects = new ArrayList<>(rows.size());
        for (ESObjectTreeNode row : rows) {
            // a Shift-click runs over every row between the two it is from, those the search hides too, which were
            // never seen picked; one selected before the search hid it stays selected
            if (lastSelectedRows.contains(row) || !hiddenBySearch(row.getKey())) {
                objects.add(row.getKey());
            }
        }
        if (objects.isEmpty()) {
            session.clearSelection();
        } else {
            session.setSelection(objects);
        }
        rememberRows();
    }

    /** Marks the session's selection again where the rows dropped some of it: see {@link #rowsSelected}. */
    private void keepSelectionShown() {
        if (treeList.getSelected().size() != session.selection().size()) {
            showSelected(session.selection());
        } else if (!session.selection().isEmpty()) {
            // a fold opened since: those rows are on screen now
            rememberRows();
        }
    }

    /** The row of {@code object} under {@code from}, made by walking down its parents: no search of the whole tree. */
    @Nullable
    private ESObjectTreeNode findNode(@Nullable ESObjectTreeNode from, ESObject object) {
        if (from == null) {
            return null;
        }
        List<ESObject> path = new ArrayList<>();
        for (ESObject at = object; at != null; at = at.parent()) {
            path.add(at);
            if (at == from.getKey()) {
                break;
            }
        }
        if (path.getLast() != from.getKey()) {
            return null;
        }
        ESObjectTreeNode node = from;
        for (int i = path.size() - 2; i >= 0; i--) {
            ESObject next = path.get(i);
            ESObjectTreeNode child = null;
            for (ESObjectTreeNode candidate : node.getChildren()) {
                if (candidate.getKey() == next) {
                    child = candidate;
                    break;
                }
            }
            if (child == null) {
                return null;
            }
            node = child;
        }
        return node;
    }

    // ------------------------------------------------------------------ commands

    /** The action for a duplicate/copy/paste command here, or null; used both to validate and to run. */
    @Nullable
    private Runnable commandFor(UIEvent event) {
        // the search field takes its own text commands but not Duplicate, which would copy the selected object
        if (search.isFocused()) {
            return null;
        }
        if (CommandEvents.DUPLICATE.equals(event.command)) {
            return duplicateCommand();
        }
        if (CommandEvents.COPY.equals(event.command)) {
            return copyCommand();
        }
        if (CommandEvents.PASTE.equals(event.command)) {
            return pasteCommand();
        }
        if (CommandEvents.SELECT_ALL.equals(event.command)) {
            return selectAllCommand();
        }
        return null;
    }

    // The editor's keymap runs these too (ESEditor's hierarchy actions), so they work after a click on a row, which
    // leaves the focus on an ancestor the command events never reach this view from. Null when there is nothing to do.

    /**
     * What a remove, a duplicate or a copy takes: every selected object but the document's root, less those under
     * another of them, which go along with it.
     */
    private List<ESObject> editable() {
        if (root == null) {
            return List.of();
        }
        List<ESObject> objects = new ArrayList<>(session.selection());
        objects.removeIf(object -> object.parent() == null);
        return PrefabSession.roots(objects, root);
    }

    @Nullable
    public Runnable duplicateCommand() {
        List<ESObject> objects = editable();
        return objects.isEmpty() ? null : () -> session.prefabs.duplicate(objects);
    }

    @Nullable
    public Runnable copyCommand() {
        List<ESObject> objects = editable();
        return objects.isEmpty() ? null : () -> session.prefabs.copy(objects);
    }

    @Nullable
    public Runnable pasteCommand() {
        if (root == null || !NestedPrefabEditing.hasCopied()) {
            return null;
        }
        ESObject selected = session.selected();
        // a sibling of the selection (last under its parent); into the root when it is selected
        ESObject into = selected == null ? root : selected.parent() != null ? selected.parent() : selected;
        return isStandIn(into) ? null : () -> session.prefabs.pasteInto(into);
    }

    @Nullable
    public Runnable deleteCommand() {
        List<ESObject> objects = editable();
        return objects.isEmpty() ? null : () -> session.prefabs.remove(objects);
    }

    @Nullable
    public Runnable renameCommand() {
        ESObject selected = session.selected();
        return root == null || selected == null || isStandIn(selected) ? null : () -> rename(selected);
    }

    /**
     * Every row the search shows, the root's aside: what a search such as {@code -grass} leaves, picked up in one go. A
     * row inside a folded one is not among them, as a click could not pick it either. The active object stays when it
     * is among them; otherwise the last of them is: it may be one the search hides, and Delete would take away what
     * cannot be seen.
     */
    @Nullable
    public Runnable selectAllCommand() {
        if (root == null) {
            return null;
        }
        Set<ESObject> shownRows = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ESObjectTreeNode row : treeList.getNodeUIs().keySet()) {
            ESObject object = row.getKey();
            if (object != root && !hiddenBySearch(object)) {
                shownRows.add(object);
            }
        }
        if (shownRows.isEmpty()) {
            return null;
        }
        return () -> {
            List<ESObject> objects = new ArrayList<>(shownRows.size());
            root.forEachInSubtree(object -> {
                if (shownRows.contains(object)) {
                    objects.add(object);
                }
            });
            ESObject active = session.selected();
            if (objects.remove(active)) {
                objects.add(active);
            }
            session.setSelection(objects);
        };
    }

    /** Asks for a new name, as the Inspector's Name row would take it. */
    private void rename(ESObject object) {
        Dialog.stringEditorDialog(
                        "es.hierarchy.rename",
                        object.name(),
                        name -> name != null && !name.isBlank(),
                        name -> session.prefabs.rename(object, name.trim()))
                .show(editor);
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

    /**
     * A right click on a row selects it first unless it is selected already, as in Unity, so the menu's Remove,
     * Duplicate and Copy take what is selected; on empty space the menu is the root's and the selection stays.
     */
    private void onMouseDown(UIEvent event) {
        if (event.button == 1 && root != null) {
            var hovered = treeList.getHoveredNode();
            if (hovered != null && !session.selection().contains(hovered.getKey())) {
                select(hovered.getKey());
            }
            ESObject object = hovered != null ? hovered.getKey() : root;
            editor.openMenu(event.x, event.y, objectMenu(object));
            event.stopPropagation();
        }
    }

    /**
     * The menu of {@code object}, the Hierarchy's and the viewport's: adding, renaming and pasting are of {@code
     * object}; removing, duplicating and copying are of the selection, which a right click on an object has made hold it.
     */
    public TreeBuilder.Menu objectMenu(ESObject object) {
        // no component menu here: components are added and removed in the Inspector, as in Unity (the header's
        // "..." menu, and the "Add Component" row). See ESObjectInspector
        NestedPrefabEditing nested = session.prefabs;
        var menu = TreeBuilder.Menu.start();
        if (!isStandIn(object)) {
            menu.leaf(Icons.ADD_FILE, "es.hierarchy.add_child", () -> {
                nested.addChild(object);
                var node = findNode(rootNode, object);
                if (node != null) {
                    treeList.expandNodeAlongPath(node);
                    treeList.expandNode(node);
                }
            });
        }
        if (!isStandIn(object)) {
            menu.leaf(Icons.EDIT_FILE, "es.hierarchy.rename", () -> rename(object));
        }
        List<ESObject> selected = editable();
        if (object != root && !selected.isEmpty()) {
            // the TreeList's child sync drops the rows (and their selection) next tick
            menu.leaf(Icons.REMOVE_FILE, "es.hierarchy.remove", () -> nested.remove(selected));
            menu.leaf(Icons.COPY, "es.hierarchy.duplicate", () -> nested.duplicate(selected));
            menu.leaf(Icons.COPY, "es.hierarchy.copy", () -> nested.copy(selected));
        }
        if (NestedPrefabEditing.hasCopied() && !isStandIn(object)) {
            menu.leaf(Icons.PASTE, "es.hierarchy.paste", () -> {
                nested.pasteInto(object);
                var node = findNode(rootNode, object);
                if (node != null) {
                    treeList.expandNode(node);
                }
            });
        }
        addStaticBatchingMenu(menu, object);
        addPrefabMenu(menu, object);
        return menu;
    }

    /**
     * Static Batching on or off for every mesh renderer of the selection and under it, each offered when it changes
     * some; of {@code object} alone when it is not selected (the root's menu, opened on empty space).
     */
    private void addStaticBatchingMenu(TreeBuilder.Menu menu, ESObject object) {
        List<ESObject> targets = session.selection().contains(object)
                ? PrefabSession.roots(new ArrayList<>(session.selection()), root)
                : List.of(object);
        boolean anyOff = NestedPrefabEditing.anyStaticBatching(targets, false);
        boolean anyOn = NestedPrefabEditing.anyStaticBatching(targets, true);
        if (!anyOff && !anyOn) {
            return;
        }
        menu.crossLine();
        if (anyOff) {
            menu.leaf("es.hierarchy.static_batching_on", () -> session.prefabs.setStaticBatching(targets, true));
        }
        if (anyOn) {
            menu.leaf("es.hierarchy.static_batching_off", () -> session.prefabs.setStaticBatching(targets, false));
        }
    }

    /** Unity's Prefab submenu for an occurrence top, a source object, an added object or a plain object. */
    private void addPrefabMenu(TreeBuilder.Menu menu, ESObject object) {
        var nested = session.prefabs;
        PrefabOverrides overrides = nested.overridesOf(object);
        List<ResourceLocation> levels = PrefabUtility.applyTargets(object);
        if (isStandIn(object)) {
            ResourceLocation prefab = object.prefabLink().instance().prefab();
            menu.crossLine();
            menu.branch(
                    ESIcons.PREFAB,
                    "es.prefab.menu",
                    sub -> sub.disabledLeaf(
                            Component.translatable("es.prefab.open", PrefabLoader.displayName(prefab))));
            return;
        }
        if (PrefabUtility.isOutermostInstanceRoot(object)) {
            ResourceLocation prefab = PrefabUtility.instanceOf(object).prefab();
            boolean changed = overrides != null && overrides.hasAnyOverrides(false);
            menu.crossLine();
            menu.branch(ESIcons.PREFAB, "es.prefab.menu", sub -> {
                sub.leaf(
                        Component.translatable("es.prefab.open", PrefabLoader.displayName(prefab)),
                        () -> editor.openPrefab(prefab));
                if (object != root) {
                    // a variant's root cannot replace its base from inside (Unity refuses too)
                    addReplaceEntries(sub, object, changed);
                }
                if (changed) {
                    sub.crossLine();
                    sub.leaf("es.prefab.revert_all", () -> nested.revertAll(object));
                    sub.leaf(
                            Component.translatable("es.prefab.apply_all", PrefabLoader.displayName(prefab)),
                            () -> nested.applyAll(object));
                }
                if (overrides != null && overrides.hasUnused()) {
                    sub.leaf("es.prefab.remove_unused", () -> nested.removeUnused(object));
                }
                sub.crossLine();
                sub.leaf("es.prefab.unpack", () -> nested.unpack(object, false));
                sub.leaf("es.prefab.unpack_completely", () -> nested.unpack(object, true));
            });
        } else if (object.prefabLink() != null && overrides != null) {
            if (!overrides.isOverridden(object, true)) {
                return;
            }
            menu.crossLine();
            menu.branch(ESIcons.PREFAB, "es.prefab.menu", sub -> {
                sub.leaf("es.prefab.revert", () -> nested.revertObject(object));
                for (int level = 0; level < levels.size(); level++) {
                    int at = level;
                    sub.leaf(applyLabel(levels, level), () -> nested.applyObject(object, at));
                }
            });
        } else if (object.prefabLink() == null) {
            menu.crossLine();
            menu.branch(ESIcons.PREFAB, "es.prefab.menu", sub -> {
                if (overrides != null && overrides.isAdded(object)) {
                    for (int level = 0; level < levels.size(); level++) {
                        int at = level;
                        sub.leaf(
                                applyLabel("es.prefab.apply_added", "es.prefab.apply_added.override", levels, level),
                                () -> nested.applyAddedObject(object, at));
                    }
                    sub.leaf("es.prefab.revert_added", () -> nested.revertAddedObject(object));
                    sub.crossLine();
                }
                addConvertEntries(sub, object);
            });
        }
    }

    /** Unity's {@code PrefabReplaceUtility} entries: Replace… clears overrides, Replace and Keep Overrides… keeps them. */
    private void addReplaceEntries(TreeBuilder.Menu sub, ESObject object, boolean changed) {
        var nested = session.prefabs;
        if (changed) {
            sub.leaf(
                    "es.prefab.replace",
                    () -> pickPrefab(prefab ->
                            nested.replace(object, prefab, PrefabOverridesOption.clearAllNonDefaultOverrides())));
            sub.leaf(
                    "es.prefab.replace_keep_overrides",
                    () -> pickPrefab(prefab ->
                            nested.replace(object, prefab, PrefabOverridesOption.keepAllPossibleOverrides())));
        } else {
            sub.leaf(
                    "es.prefab.replace",
                    () -> pickPrefab(prefab ->
                            nested.replace(object, prefab, PrefabOverridesOption.keepAllPossibleOverrides())));
            sub.disabledLeaf("es.prefab.replace_keep_overrides");
        }
    }

    /** Replace… (prefab's values) and Reconnect Prefab… (keeps everything as overrides) on a plain object. */
    private void addConvertEntries(TreeBuilder.Menu sub, ESObject object) {
        var nested = session.prefabs;
        sub.leaf(
                "es.prefab.replace",
                () -> pickPrefab(prefab -> nested.convert(object, prefab, ConvertToPrefabInstanceSettings.DEFAULT)));
        sub.leaf(
                "es.prefab.reconnect",
                () -> pickPrefab(prefab -> nested.convert(object, prefab, ConvertToPrefabInstanceSettings.RECONNECT)));
    }

    private void pickPrefab(Consumer<ResourceLocation> picked) {
        session.prefabs.pickPrefab(picked);
    }

    /** Unity's Ctrl-drop menu: replace the row with the prefab, or add it as a child. */
    private void openDropMenu(ESObject target, ResourceLocation prefab, UIEvent event) {
        var nested = session.prefabs;
        var menu = TreeBuilder.Menu.start();
        if (PrefabUtility.isOutermostInstanceRoot(target) && target != root) {
            PrefabOverrides overrides = nested.overridesOf(target);
            if (overrides != null && overrides.hasAnyOverrides(false)) {
                menu.leaf(
                        "es.prefab.replace",
                        () -> nested.replace(target, prefab, PrefabOverridesOption.clearAllNonDefaultOverrides()));
                menu.leaf(
                        "es.prefab.replace_keep_overrides",
                        () -> nested.replace(target, prefab, PrefabOverridesOption.keepAllPossibleOverrides()));
            } else {
                menu.leaf(
                        "es.prefab.replace",
                        () -> nested.replace(target, prefab, PrefabOverridesOption.keepAllPossibleOverrides()));
                menu.disabledLeaf("es.prefab.replace_keep_overrides");
            }
        } else if (target.prefabLink() == null) {
            menu.leaf(
                    "es.prefab.replace", () -> nested.convert(target, prefab, ConvertToPrefabInstanceSettings.DEFAULT));
            menu.leaf(
                    "es.prefab.reconnect",
                    () -> nested.convert(target, prefab, ConvertToPrefabInstanceSettings.RECONNECT));
        }
        menu.crossLine();
        menu.leaf("es.prefab.drop.add_child", () -> {
            ESObject placed = nested.instantiate(target, prefab);
            if (placed != null) {
                select(placed);
            }
        });
        menu.crossLine();
        menu.leaf("es.prefab.drop.cancel", () -> {});
        editor.openMenu(event.x, event.y, menu);
    }

    /** "Apply to Prefab" for the innermost level, "Apply as Override in Prefab" for the outer ones (Unity's wording). */
    public static Component applyLabel(List<ResourceLocation> levels, int level) {
        return applyLabel("es.prefab.apply", "es.prefab.apply.override", levels, level);
    }

    /** Keys passed as literals so the lang coverage check sees them. */
    public static Component applyLabel(String toPrefab, String asOverride, List<ResourceLocation> levels, int level) {
        return Component.translatable(
                level == levels.size() - 1 ? toPrefab : asOverride, PrefabLoader.displayName(levels.get(level)));
    }
}
