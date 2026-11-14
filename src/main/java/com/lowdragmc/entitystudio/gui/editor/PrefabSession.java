package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.gui.editor.simulation.PlayButton;
import com.lowdragmc.entitystudio.gui.editor.view.HierarchyView;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewSceneView;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.editor.ui.browser.AssetBrowser;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.io.File;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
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
     * The document as a live tree: the same {@link PrefabInstance} an entity's tree is, with the editor's library and
     * transport instead of a host. One per session — a tree has exactly one owner, so a view that adopted the root it
     * was handed would take it from whichever adopted it first.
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

    /** What the Hierarchy, the Inspector and the transform gizmo are all on. */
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

    PrefabSession(ESEditor editor, ESPrefabProject project) {
        this.editor = editor;
        this.project = project;
        this.hierarchyView = new HierarchyView(this);
        this.prefabs = new NestedPrefabEditing(this);
        // beingEdited: the document is edited, not simulated. No animation runs and, above all, no pose source takes
        // the bone objects over: a bound joint reads its matrix out of the live pose and ignores its own TRS, so with a
        // blueprint on the rig every Hierarchy transform was read-only and the gizmo did nothing. A Play Scene button
        // and a global gate to turn the running half off were removed: showing the asset and letting it be edited is
        // not a mode. A viewport that plays animation is a preview, with its own tree (PreviewRig) and transport.
        this.tree = PrefabInstance.forEditor(() -> false)
                .beingEdited(true)
                .adopt(ESPrefabProject.idOf(editor.getCurrentProjectFile()), project.getPrefabRoot());
    }

    void open() {
        // Play alone on the Scene's bar, in its middle as Unreal's and Unity's toolbars have it; what it starts is
        // set on the Game view's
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
        sceneView.adapter.setOnSelect(this::select);
        sceneView.adapter.setInspectorFocus(component ->
                editor.inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                        ? shown.focusOf(component)
                        : null);
        // the gizmo space the author had, in the Game view or an earlier document, carried into this Scene; its tool
        // is none until something is selected (showing the tree clears the gizmo's target), as when the editor had
        // one Scene for every document
        editor.handToolsTo(sceneView.sceneEditor.getTransformGizmo());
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
        sceneView.showPrefab(null);
        hierarchyView.showPrefab(null);
        // after the target is cleared, which sets the tool to none: the space goes back to the editor, as it stayed
        // with the one Scene there used to be
        editor.takeToolsBack(sceneView.sceneEditor.getTransformGizmo());
        // the Scene's renderer lets its buffers go as it leaves the tree (Scene#onRemoved)
        hierarchyView.removeSelf();
        sceneView.removeSelf();
        // its components are told, and the eye toggles and folds for its objects forgotten. Its objects only: another
        // editor may be open, and those two sets are process-wide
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
     * What the Hierarchy, the Inspector and the transform gizmo are all on, or null.
     *
     * <p>One field, read in several places, rather than each of them keeping its own idea of the
     * selection — which is how two of them come to disagree.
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

    /** The Hierarchy and the Scene in front of their panes. */
    void bringForward() {
        ESEditor.bringForward(hierarchyView);
        ESEditor.bringForward(sceneView);
    }

    /**
     * Per tick while the editor is on screen. The pane follows the shape of what it shows: a component whose set of
     * rows has changed under it — a script saved over with a new exposed variable — is rebuilt without anybody
     * re-selecting. Polled rather than pushed from the component, because the component that changed may have had no
     * rows at all to notice from. And once a second, nested prefabs saved elsewhere and this document's own file.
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
            // read again just now, unasked: this session is closed and its tree destroyed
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
}
