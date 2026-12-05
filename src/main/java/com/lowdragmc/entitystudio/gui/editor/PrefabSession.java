package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.gui.editor.simulation.PlayButton;
import com.lowdragmc.entitystudio.gui.editor.view.HierarchyView;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewSceneView;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportNavigation;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.editor.ui.browser.AssetBrowser;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.io.File;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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

    @Nullable
    private ESObject selected;

    /** Ticks on screen since the nested prefabs and the file were last checked. */
    private int sinceSourcesChecked;

    /** The file's stamp and content when this session last agreed with it. */
    private long diskStamp;

    @Nullable
    private CompoundTag diskTag;

    private boolean askingReload;
    private boolean closed;

    /** Snapshot captured when a transform gizmo drag starts, turned into one History step on release. */
    @Nullable
    private ESObject gizmoDragObject;

    @Nullable
    private TransformGizmo.Mode gizmoDragMode;

    private final Vector3f gizmoBeforePos = new Vector3f();
    private final Quaternionf gizmoBeforeRot = new Quaternionf();
    private final Vector3f gizmoBeforeScale = new Vector3f(1, 1, 1);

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
        sceneView.setFocus(ViewportNavigation.subtree(() -> selected != null ? selected : tree.root()));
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
        gizmoDragObject = null;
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
        selected = null;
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
     * What the Hierarchy, the Inspector and the transform gizmo are all on, or null. One field rather than each keeping
     * its own, which is how two of them come to disagree.
     */
    @Nullable
    public ESObject selected() {
        return selected;
    }

    /** Hierarchy selection: the Inspector shows the object (name, transform, components) and the gizmo takes it. */
    public void select(ESObject object) {
        selected = object;
        editor.documentHasTheInspector();
        sceneView.adapter.setSelected(object);
        var proxy = sceneView.adapter.proxyFor(object);
        // the object's OWN transform, not the proxy's — ESTransform is an ITransform, so the gizmo
        // drags the data directly and there is nothing to copy back
        sceneView.sceneEditor.setTransformGizmoTarget(
                proxy == null ? null : proxy.data().transform());
        editor.inspectorView.inspect(new ESObjectInspector(object, proxy, this));
    }

    /**
     * A click in the Scene (Unreal's {@code SCSEditorViewportClient::ProcessClick}): what is drawn under it is selected
     * as a click on its Hierarchy row selects it, the row unfolded to and scrolled into view; a click on nothing clears
     * the selection.
     */
    private void picked(@Nullable ESObject object) {
        if (object == null) {
            clearSelection();
        } else {
            hierarchyView.select(object);
        }
    }

    /** Nothing selected: the Hierarchy's rows, the transform gizmo and the Inspector let go of this document's object. */
    public void clearSelection() {
        hierarchyView.clearSelection();
        if (selected == null) {
            return;
        }
        selected = null;
        sceneView.adapter.setSelected(null);
        TransformGizmo gizmo = sceneView.sceneEditor.getTransformGizmo();
        // the tool the author chose stays for the next thing selected: losing its target sets it to none
        TransformGizmo.Mode tool = gizmo.getMode();
        sceneView.sceneEditor.setTransformGizmoTarget(null);
        gizmo.setMode(tool);
        ESObject root = tree.root();
        if (editor.inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                && (shown.object() == root || shown.object().isDescendantOf(root))) {
            editor.inspectorView.clear();
        }
    }

    /** The selection shown in the Inspector again; false when nothing is selected. */
    boolean inspectSelected() {
        if (selected == null) {
            return false;
        }
        select(selected);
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
        ESObject was = selected != null && (selected == old || selected.isDescendantOf(old)) ? selected : null;
        Set<UUID> unfolded = hierarchyView.unfoldedIds();
        sceneView.showPrefab(tree);
        hierarchyView.showPrefab(newRoot);
        hierarchyView.unfold(unfolded);
        if (was != null) {
            ESObject now = newRoot.findByUuid(was.uuid());
            hierarchyView.select(now != null ? now : newRoot);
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
        if (closed || selected == null) {
            gizmoDragObject = null;
            gizmoDragMode = null;
            return;
        }
        TransformGizmo gizmo = sceneView.sceneEditor.getTransformGizmo();
        if (gizmo.getTargetTransform() != selected.transform()) {
            gizmoDragObject = null;
            gizmoDragMode = null;
            return;
        }
        gizmoDragObject = selected;
        gizmoDragMode = gizmo.getMode();
        ESTransform t = selected.transform();
        gizmoBeforePos.set(t.localPosition());
        gizmoBeforeRot.set(t.localRotation());
        gizmoBeforeScale.set(t.localScale());
    }

    private void onGizmoDragEnd(boolean cancelled) {
        ESObject object = gizmoDragObject;
        TransformGizmo.Mode mode = gizmoDragMode;
        gizmoDragObject = null;
        gizmoDragMode = null;
        if (cancelled || closed || object == null) {
            return;
        }
        ESTransform t = object.transform();
        Vector3f beforePos = new Vector3f(gizmoBeforePos);
        Quaternionf beforeRot = new Quaternionf(gizmoBeforeRot);
        Vector3f beforeScale = new Vector3f(gizmoBeforeScale);
        Vector3f afterPos = new Vector3f(t.localPosition());
        Quaternionf afterRot = new Quaternionf(t.localRotation());
        Vector3f afterScale = new Vector3f(t.localScale());
        if (beforePos.equals(afterPos) && beforeRot.equals(afterRot) && beforeScale.equals(afterScale)) {
            return;
        }
        String nameKey =
                switch (mode == null ? TransformGizmo.Mode.TRANSLATE : mode) {
                    case ROTATE -> "transform.rotation";
                    case SCALE -> "transform.scale";
                    case TRANSLATE, NONE -> "transform.position";
                };
        Runnable applyAfter = () -> {
            ESTransform target = object.transform();
            target.localPosition(afterPos);
            target.localRotation(afterRot);
            target.localScale(afterScale);
            onTransformEdited(object);
        };
        Runnable applyBefore = () -> {
            ESTransform target = object.transform();
            target.localPosition(beforePos);
            target.localRotation(beforeRot);
            target.localScale(beforeScale);
            onTransformEdited(object);
        };
        editor.historyView.pushHistory(
                Component.translatable(nameKey), EditAction.of(applyAfter, applyBefore), null, false);
        onTransformEdited(object);
    }

    private void onTransformEdited(ESObject object) {
        prefabs.overridesChanged();
        if (editor.inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                && shown.object() == object) {
            shown.syncKnownState();
        }
    }
}
