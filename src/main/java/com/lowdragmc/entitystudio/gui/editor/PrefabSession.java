package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.gui.editor.prefab.SelectionTransform;
import com.lowdragmc.entitystudio.gui.editor.prefab.TransformSnapshot;
import com.lowdragmc.entitystudio.gui.editor.simulation.PlayButton;
import com.lowdragmc.entitystudio.gui.editor.view.HierarchyView;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewCamera;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewSceneView;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportMenu;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.editor.ui.browser.AssetBrowser;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.math.ITransform;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A prefab open in an editor (doc 65 §10.2): its Hierarchy and Scene, the tree being edited, nested-prefab editing,
 * the selection they share and the watch on its file. Built when the document opens ({@link ESPrefabProject#onLoad})
 * and taken down whole when it closes, so another kind of document brings its own views instead of finding these.
 * The editor keeps only what every document shares: resources, history, the Inspector, the Game view and the
 * simulation.
 */
public final class PrefabSession {

    public final ESEditor editor;
    public final ESPrefabProject project;
    public final PreviewSceneView sceneView = new PreviewSceneView();
    public final HierarchyView hierarchyView;
    /** Nested prefabs: placing, reverting, applying, unpacking — each on the History stack (doc 42 §6). */
    public final NestedPrefabEditing prefabs;

    /**
     * The document as a live tree, with the editor's library and transport instead of a host. One per session: a tree
     * has one owner, so a view that adopted the root itself would take it from whichever adopted it first.
     */
    private final PrefabInstance tree;

    /** Unity's Create Prefab: a Hierarchy row dragged onto a folder of the asset browser. */
    private final AssetBrowser.DropHandler createPrefab = new AssetBrowser.DropHandler() {
        @Override
        public boolean accepts(Object payload, File directory) {
            return payload instanceof ESObject object && prefabs.canCreatePrefab(object, directory);
        }

        @Override
        public void drop(Object payload, File directory) {
            prefabs.createPrefab((ESObject) payload, directory);
        }
    };

    /**
     * What is selected, in the order it was: the last is the active object, as Unreal's last selected actor is — the one
     * the Inspector shows and the transform gizmo stands on. Never holds an object that has left the document.
     */
    private final List<ESObject> selection = new ArrayList<>();

    /** What the gizmo was given for the selection: the object's own transform, or a {@link SelectionTransform}. */
    @Nullable
    private ITransform gizmoTarget;

    /** Ticks on screen since the nested prefabs and the file were last checked. */
    private int sinceSourcesChecked;

    /** The file's stamp and content when this session last agreed with it. */
    private long diskStamp;

    @Nullable
    private CompoundTag diskTag;

    private boolean askingReload;
    private boolean closed;

    /** What a transform gizmo drag moves and where each was when it started, turned into one History step on release. */
    private List<ESObject> gizmoDragObjects = List.of();

    private List<TransformSnapshot> gizmoBefore = List.of();

    @Nullable
    private TransformGizmo.Mode gizmoDragMode;

    PrefabSession(ESEditor editor, ESPrefabProject project) {
        this.editor = editor;
        this.project = project;
        this.hierarchyView = new HierarchyView(this);
        this.prefabs = new NestedPrefabEditing(this);
        // beingEdited: no animation runs and no pose source takes the bone objects over. A bound joint reads its matrix
        // out of the live pose and ignores its own TRS, so with a blueprint on the rig the Hierarchy transforms and the
        // gizmo would do nothing. Playing is not a mode of this tree: a Play Scene button and a global gate to turn the
        // running half off were tried and removed. A viewport that plays animation is a preview with its own tree
        // (PreviewRig) and transport.
        this.tree = PrefabInstance.forEditor(() -> false)
                .beingEdited(true)
                .adopt(ESPrefabProject.idOf(editor.getCurrentProjectFile()), project.getPrefabRoot());
    }

    void open() {
        // Play alone, in the middle of the Scene's bar as in Unreal and Unity; what it starts is set on the Game view's
        var play = PlayButton.create(editor, "es_simulation_play");
        play.layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.leftPercent(50);
            l.topPercent(50);
            l.marginLeft(-PlayButton.SIZE / 2f);
            l.marginTop(-PlayButton.SIZE / 2f);
        });
        sceneView.sceneEditor.topBar.addChild(play);
        // A click in the viewport selects in THIS editor — through the adapter that owns the proxies,
        // because a proxy belongs to one document and the preview panels build adapters of their own.
        sceneView.adapter.setOnPick(this::picked);
        sceneView.setFocus(() -> PreviewCamera.framing(selection.isEmpty() ? List.of(tree.root()) : selectionRoots()));
        sceneView.adapter.setInspectorFocus(component ->
                editor.inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                        ? shown.focusOf(component)
                        : null);
        // the gizmo space from the Game view or an earlier document carries over; the tool stays none until something
        // is selected (showing the tree clears the gizmo's target)
        TransformGizmo gizmo = sceneView.sceneEditor.getTransformGizmo();
        gizmo.setOnDragStart(this::onGizmoDragStart);
        gizmo.setOnDragEnd(this::onGizmoDragEnd);
        editor.handToolsTo(gizmo);
        editor.leftWindow.getLeftTop().addViewAt(hierarchyView, 0);
        editor.centerWindow.getLeftTop().addViewAt(sceneView, 0);
        if (!SimulationState.active()) {
            bringForward();
        }
        editor.resourceView.getAssetBrowser().addDropHandler(createPrefab);
        sceneView.showPrefab(tree);
        hierarchyView.showPrefab(tree.root());
        rememberDisk();
    }

    /**
     * Takes everything this session put into the editor back out: on File &gt; Close, on another document opened in
     * its place, and on the editor's exit (LDLib2 closes the project there too). Safe to call twice.
     */
    void close() {
        if (closed) {
            return;
        }
        closed = true;
        ESObject root = tree.root();
        if (editor.inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                && (shown.object() == root || shown.object().isDescendantOf(root))) {
            editor.inspectorView.clear();
        }
        editor.resourceView.getAssetBrowser().removeDropHandler(createPrefab);
        TransformGizmo gizmo = sceneView.sceneEditor.getTransformGizmo();
        gizmo.setOnDragStart(null);
        gizmo.setOnDragEnd(null);
        gizmoDragObjects = List.of();
        gizmoBefore = List.of();
        gizmoDragMode = null;
        sceneView.showPrefab(null);
        hierarchyView.showPrefab(null);
        // after the target is cleared, which sets the tool to none; the space goes back to the editor
        editor.takeToolsBack(gizmo);
        // the Scene's renderer lets its buffers go as it leaves the tree (Scene#onRemoved)
        hierarchyView.removeSelf();
        sceneView.removeSelf();
        // eye toggles and folds forgotten for this tree's objects only: those two sets are process-wide and another
        // editor may be open
        tree.destroy();
        EditorVisibility.forget(root);
        ESObjectInspector.forgetFolds(root);
        prefabs.reset();
        selection.clear();
        gizmoTarget = null;
        diskTag = null;
    }

    public boolean isClosed() {
        return closed;
    }

    public PrefabInstance tree() {
        return tree;
    }

    public ESObject root() {
        return tree.root();
    }

    /** The id the document loads by; null until it has been saved. */
    @Nullable
    public ResourceLocation id() {
        return ESPrefabProject.idOf(editor.getCurrentProjectFile());
    }

    /**
     * The active object — what the Inspector shows and the transform gizmo stands on — or null. The Hierarchy, the
     * Inspector and the gizmo all read the one {@link #selection} rather than each keeping its own, which is how two of
     * them come to disagree.
     */
    @Nullable
    public ESObject selected() {
        return selection.isEmpty() ? null : selection.getLast();
    }

    /** Everything selected, in the order it was; the last is {@link #selected()}. */
    public List<ESObject> selection() {
        return Collections.unmodifiableList(selection);
    }

    /** Everything selected, in the Hierarchy's order: a copy. */
    public List<ESObject> selectionInOrder() {
        if (selection.size() <= 1) {
            return List.copyOf(selection);
        }
        Set<ESObject> chosen = Collections.newSetFromMap(new IdentityHashMap<>());
        chosen.addAll(selection);
        List<ESObject> out = new ArrayList<>(selection.size());
        tree.root().forEachInSubtree(object -> {
            if (chosen.contains(object)) {
                out.add(object);
            }
        });
        return out;
    }

    /**
     * The selected objects with no selected ancestor, in the Hierarchy's order: what a remove, a duplicate, a copy or a
     * gizmo drag takes, since each carries what hangs under it.
     */
    public List<ESObject> selectionRoots() {
        return roots(selection, tree.root());
    }

    /** Of {@code objects}, those with no ancestor among them, in the order {@code root}'s tree lists them. */
    public static List<ESObject> roots(Collection<ESObject> objects, ESObject root) {
        Set<ESObject> chosen = Collections.newSetFromMap(new IdentityHashMap<>());
        chosen.addAll(objects);
        List<ESObject> roots = new ArrayList<>();
        root.forEachInSubtree(object -> {
            if (!chosen.contains(object)) {
                return;
            }
            for (ESObject above = object.parent(); above != null; above = above.parent()) {
                if (chosen.contains(above)) {
                    return;
                }
            }
            roots.add(object);
        });
        return roots;
    }

    /** One object selected: the Inspector shows it (name, transform, components) and the gizmo takes it. */
    public void select(ESObject object) {
        setSelection(List.of(object));
    }

    /**
     * Selects {@code objects}, the last the active one. Objects not in the document are left out, and nothing left
     * clears the selection.
     */
    public void setSelection(List<ESObject> objects) {
        List<ESObject> kept = new ArrayList<>(objects.size());
        for (ESObject object : objects) {
            if (inDocument(object) && !kept.contains(object)) {
                kept.add(object);
            }
        }
        if (kept.isEmpty()) {
            clearSelection();
            return;
        }
        selection.clear();
        selection.addAll(kept);
        applySelection(true);
    }

    private boolean inDocument(ESObject object) {
        ESObject root = tree.root();
        return object == root || object.isDescendantOf(root);
    }

    /**
     * Brings the Hierarchy's rows, the viewport's outline, the gizmo and the Inspector to {@link #selection}.
     *
     * @param inspect whether the Inspector is built again for the active object
     */
    private void applySelection(boolean inspect) {
        hierarchyView.showSelected(selection);
        sceneView.adapter.setSelection(selection);
        aimGizmo();
        ESObject active = selected();
        if (active == null) {
            ESObject root = tree.root();
            if (editor.inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                    && (shown.object() == root || shown.object().isDescendantOf(root))) {
                editor.inspectorView.clear();
            }
        } else if (inspect) {
            editor.documentHasTheInspector();
            editor.inspectorView.inspect(new ESObjectInspector(active, sceneView.adapter.proxyFor(active), this));
        }
    }

    /**
     * Gives the gizmo what it moves for the selection: one object's own transform — ESTransform is an ITransform, so the
     * gizmo drags the data directly and there is nothing to copy back — or, for several, a {@link SelectionTransform}
     * on the active one. The one it has is kept while it still fits, since a new target ends a drag under way.
     */
    private void aimGizmo() {
        ESObject active = selected();
        ITransform aim;
        if (active == null || sceneView.adapter.proxyFor(active) == null) {
            aim = null;
        } else if (selection.size() == 1) {
            aim = active.transform();
        } else {
            aim = gizmoTarget instanceof SelectionTransform group && group.active() == active
                    ? group
                    : new SelectionTransform(active, this::selectionRoots);
        }
        gizmoTarget = aim;
        TransformGizmo gizmo = sceneView.sceneEditor.getTransformGizmo();
        // the tool the author chose stays for the next thing selected: losing its target sets it to none
        TransformGizmo.Mode tool = gizmo.getMode();
        sceneView.sceneEditor.setTransformGizmoTarget(aim);
        gizmo.setMode(tool);
    }

    /**
     * A click in the Scene (Unreal's {@code SCSEditorViewportClient::ProcessClick}): what is drawn under it is selected
     * as a click on its Hierarchy row selects it, the row unfolded to and scrolled into view; a click on nothing clears
     * the selection. With Ctrl it is added to the selection or taken out of it, as in the Hierarchy; a right click opens
     * the menu of what is under it ({@link ViewportMenu}).
     */
    private void picked(@Nullable ESObject object, PrefabSceneAdapter.Click click, float x, float y) {
        switch (click) {
            case SELECT -> {
                if (object == null) {
                    clearSelection();
                } else {
                    hierarchyView.select(object);
                }
            }
            case TOGGLE -> {
                if (object != null) {
                    List<ESObject> objects = new ArrayList<>(selection);
                    if (!objects.remove(object)) {
                        objects.add(object);
                    }
                    hierarchyView.select(objects);
                }
            }
            case MENU -> ViewportMenu.open(this, object, x, y);
        }
    }

    /** Nothing selected: the Hierarchy's rows, the transform gizmo and the Inspector let go of this document's object. */
    public void clearSelection() {
        hierarchyView.clearSelection();
        if (selection.isEmpty()) {
            return;
        }
        selection.clear();
        applySelection(false);
    }

    /** The selection shown in the Inspector again; false when nothing is selected. */
    boolean inspectSelected() {
        if (selection.isEmpty()) {
            return false;
        }
        applySelection(true);
        return true;
    }

    /**
     * Selects {@code object}, as a click on its Hierarchy row does — and with {@code component}, opens that component's
     * group in the Inspector and scrolls its bar to the top once the Inspector is laid out for it.
     */
    public void reveal(ESObject object, @Nullable ESComponent component) {
        if (component != null) {
            ESObjectInspector.unfold(component);
        }
        hierarchyView.select(object);
        editor.revealInInspector(component);
    }

    /**
     * Makes {@code newRoot} the document's root (a variant's root placed again, or its undo). Selection,
     * folds and eye toggles are carried over by id; the old root is kept whole for the undo.
     */
    public void swapRoot(ESObject newRoot) {
        if (closed || project.getPrefabRoot() == newRoot) {
            return;
        }
        ESObject old = project.getPrefabRoot();
        project.setPrefabRoot(newRoot);
        tree.swapRoot(newRoot);
        old.forEachInSubtree(object -> {
            ESObject now = EditorVisibility.isHidden(object) ? newRoot.findByUuid(object.uuid()) : null;
            if (now != null) {
                EditorVisibility.setHidden(now, true);
            }
        });
        // the old tree is only kept for an undo, which carries the toggles back the same way
        EditorVisibility.forget(old);
        List<ESObject> was = new ArrayList<>(selection);
        Set<UUID> unfolded = hierarchyView.unfoldedIds();
        sceneView.showPrefab(tree);
        hierarchyView.showPrefab(newRoot);
        hierarchyView.unfold(unfolded);
        if (!was.isEmpty()) {
            List<ESObject> now = new ArrayList<>(was.size());
            for (ESObject object : was) {
                ESObject found =
                        object == old || object.isDescendantOf(old) ? newRoot.findByUuid(object.uuid()) : object;
                if (found != null) {
                    now.add(found);
                }
            }
            hierarchyView.select(now.isEmpty() ? List.of(newRoot) : now);
        }
    }

    void bringForward() {
        ESEditor.bringForward(hierarchyView);
        ESEditor.bringForward(sceneView);
    }

    /**
     * Per tick while the editor is on screen. Rebuilds the Inspector when the selected object's rows changed under it
     * (a script saved with a new exposed variable); polled, because the component that changed may have had no rows to
     * notice from. Once a second, checks nested prefabs saved elsewhere and this document's own file.
     */
    void tick() {
        // an undo took a selected object out of the document (a duplicate undone, say): nothing may keep editing it
        List<ESObject> gone = new ArrayList<>();
        for (ESObject object : selection) {
            if (!inDocument(object)) {
                gone.add(object);
            }
        }
        if (!gone.isEmpty()) {
            selection.removeAll(gone);
            // the Inspector lets go of it too: with nothing left selected it is otherwise only cleared of an object
            // still in this document, since another document may have it
            if (editor.inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                    && gone.contains(shown.object())) {
                editor.inspectorView.clear();
            }
            applySelection(true);
        }
        ESObject selected = selected();
        if (selected != null
                && editor.inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                && shown.object() == selected
                && shown.detailsChanged()) {
            InspectorRefresh.request();
        }
        if (++sinceSourcesChecked >= 20) {
            sinceSourcesChecked = 0;
            checkDocumentOnDisk();
            // reloaded just now without asking: this session is closed and its tree destroyed
            if (closed) {
                return;
            }
            prefabs.refreshFromSources();
        }
    }

    private void rememberDisk() {
        File file = editor.getCurrentProjectFile();
        diskStamp = file == null ? 0 : file.lastModified();
        diskTag = PrefabFile.toTag(root());
    }

    /** This session wrote {@code tag} to {@code file}: an edit made right after is not a change on disk. */
    void saved(File file, CompoundTag tag) {
        diskStamp = file.lastModified();
        diskTag = tag;
    }

    /** The file changed on disk (an Apply from another document): reloads, asking first if this one has edits too. */
    private void checkDocumentOnDisk() {
        File file = editor.getCurrentProjectFile();
        if (file == null || askingReload || !file.isFile() || file.lastModified() == diskStamp) {
            return;
        }
        diskStamp = file.lastModified();
        CompoundTag onDisk = new PrefabFile(file).readTag();
        CompoundTag mine = PrefabFile.toTag(root());
        if (onDisk == null || onDisk.equals(mine)) {
            diskTag = mine; // this editor's own save
            return;
        }
        if (mine.equals(diskTag)) {
            reload(file);
            return;
        }
        askingReload = true;
        Dialog.showCheckBox("es.prefab.changed_on_disk", "es.prefab.changed_on_disk.ask", reload -> {
                    askingReload = false;
                    // the editor may have moved on to another document while the dialog was up
                    if (closed) {
                        return;
                    }
                    if (reload) {
                        reload(file);
                    } else {
                        diskTag = onDisk;
                    }
                })
                .show(editor.getModularUI());
    }

    private void reload(File file) {
        try {
            var reloaded = ESPrefabProject.TYPE.loadProjectFromFile(file);
            editor.closeCurrentProject(false, () -> editor.reopen(reloaded, file));
        } catch (Exception e) {
            EntityStudio.LOGGER.error("could not reload the prefab {}", file, e);
        }
    }

    /** The gizmo of this session's Scene, whose tool and space the Game view uses while the document is open. */
    TransformGizmo tools() {
        return sceneView.sceneEditor.getTransformGizmo();
    }

    private void onGizmoDragStart() {
        gizmoDragObjects = List.of();
        gizmoBefore = List.of();
        gizmoDragMode = null;
        TransformGizmo gizmo = sceneView.sceneEditor.getTransformGizmo();
        if (closed || gizmoTarget == null || gizmo.getTargetTransform() != gizmoTarget) {
            return;
        }
        List<ESObject> objects;
        if (gizmoTarget instanceof SelectionTransform group) {
            objects = group.begin();
        } else {
            ESObject active = selected();
            if (active == null) {
                return;
            }
            objects = List.of(active);
        }
        gizmoDragObjects = objects;
        gizmoBefore = snapshots(objects);
        gizmoDragMode = gizmo.getMode();
    }

    /**
     * One History step for the drag, of every object it moved. A cancelled drag (right button, Esc) puts them back as
     * they were to the bit: the gizmo's own undo goes through world space and left them a float off.
     */
    private void onGizmoDragEnd(boolean cancelled) {
        List<ESObject> objects = gizmoDragObjects;
        List<TransformSnapshot> before = gizmoBefore;
        TransformGizmo.Mode mode = gizmoDragMode;
        gizmoDragObjects = List.of();
        gizmoBefore = List.of();
        gizmoDragMode = null;
        if (gizmoTarget instanceof SelectionTransform group) {
            group.end();
        }
        if (closed || objects.isEmpty()) {
            return;
        }
        if (cancelled) {
            place(objects, before);
            return;
        }
        List<TransformSnapshot> after = snapshots(objects);
        if (after.equals(before)) {
            return;
        }
        String nameKey =
                switch (mode == null ? TransformGizmo.Mode.TRANSLATE : mode) {
                    case ROTATE -> "transform.rotation";
                    case SCALE -> "transform.scale";
                    case TRANSLATE, NONE -> "transform.position";
                };
        editor.historyView.pushHistory(
                Component.translatable(nameKey),
                EditAction.of(() -> place(objects, after), () -> place(objects, before)),
                null,
                false);
        onTransformEdited(objects);
    }

    private static List<TransformSnapshot> snapshots(List<ESObject> objects) {
        List<TransformSnapshot> snapshots = new ArrayList<>(objects.size());
        for (ESObject object : objects) {
            snapshots.add(TransformSnapshot.of(object.transform()));
        }
        return snapshots;
    }

    private void place(List<ESObject> objects, List<TransformSnapshot> transforms) {
        for (int i = 0; i < objects.size(); i++) {
            transforms.get(i).applyTo(objects.get(i).transform());
        }
        onTransformEdited(objects);
    }

    private void onTransformEdited(List<ESObject> objects) {
        prefabs.overridesChanged();
        if (editor.inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                && objects.contains(shown.object())) {
            shown.syncKnownState();
        }
    }
}
