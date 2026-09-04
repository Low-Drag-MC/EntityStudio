package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.gui.editor.view.AnimationTransportView;
import com.lowdragmc.entitystudio.gui.editor.view.HierarchyView;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewSceneView;
import com.lowdragmc.lowdraglib2.editor.project.IProject;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import net.minecraft.MethodsReturnNonnullByDefault;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import javax.annotation.ParametersAreNonnullByDefault;
import java.io.File;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;

/**
 * The EntityStudio editor shell — Unity-like layout around a prefab document:
 * Hierarchy (object tree) | Scene (renders the prefab) | Inspector + resource panel.
 * LDLib2's {@link Editor} provides docking, menus, inspector/resource/history views.
 */
@ParametersAreNonnullByDefault
@MethodsReturnNonnullByDefault
public class ESEditor extends Editor {
    public static final ResourceLocation WINDOW_ID =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "editor");

    public final PreviewSceneView sceneView = new PreviewSceneView();
    public final HierarchyView hierarchyView = new HierarchyView();
    public final AnimationTransportView transportView = new AnimationTransportView();

    /** Last object shown in the inspector — what {@link InspectorRefresh} re-inspects. */
    @Nullable
    private ESObject lastSelected;

    /** The most recently constructed editor instance (same process-wide caveat as
     *  {@link InspectorRefresh}: multiple editor instances overwrite each other). */
    @Nullable
    private static java.lang.ref.WeakReference<ESEditor> current;

    @Nullable
    public static ESEditor current() {
        return current == null ? null : current.get();
    }

    /**
     * The open document as a live tree, or null when no prefab is open.
     *
     * <p>The editor's counterpart of a mount on an entity: the same {@link PrefabInstance} an
     * entity's tree is, with the editor's library and the editor's transport instead of a host.
     * Built once in {@link #loadNewProject} — a tree has exactly one owner.
     */
    @Nullable
    private PrefabInstance documentTree;

    @Nullable
    public PrefabInstance documentTree() {
        return documentTree;
    }

    /** The root of the tree being edited, or null when no prefab is open. */
    @Nullable
    public ESObject prefabRoot() {
        return getCurrentProject() instanceof ESPrefabProject prefab ? prefab.getPrefabRoot() : null;
    }

    public ESEditor() {
        current = new java.lang.ref.WeakReference<>(this);
        // The outward half of document-pane confinement. A document editor (blueprint, blend space)
        // filters what may come INTO its own window tree; without this, nothing filtered what may
        // leave, so its preview or outliner could be dropped into the shell — out of the document
        // for good, and leaving an undismissable drop highlight behind. See DocumentPanes.
        this.rootWindow.setViewFilter(view -> !DocumentPanes.isConfined(view));
        this.leftWindow.getLeftTop().addView(hierarchyView);
        this.centerWindow.getLeftTop().addView(sceneView);
        this.bottomWindow.getLeftTop().addView(transportView);
        hierarchyView.setEditor(this);
        // configurators that change the inspector's SHAPE (mesh slots, component add/remove)
        // request a rebuild of the current selection instead of waiting for a re-select.
        //
        // The handler is a process-wide static, so it outlives the editor that installed it: open a
        // second one and the first is still what every component in the game is talking to, holding
        // it alive and rebuilding a panel nobody is looking at. Answering only while this is the
        // current editor is the whole guard.
        InspectorRefresh.setHandler(() -> {
            if (lastSelected != null && current() == this) {
                onObjectSelected(lastSelected);
            }
        });
    }

    /**
     * The pane follows the <b>shape</b> of what it shows: a component whose set of rows has changed
     * under it — a script saved over with a new exposed variable — is rebuilt without anybody
     * re-selecting. Polled here rather than pushed from the component, because the component that
     * changed may have had no rows at all to notice from.
     */
    @Override
    public void screenTick() {
        super.screenTick();
        if (lastSelected != null && current() == this
                && inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                && shown.object() == lastSelected && shown.detailsChanged()) {
            InspectorRefresh.request();
        }
    }

    /**
     * What the Hierarchy, the Inspector and the transform gizmo are all on, or null.
     *
     * <p>One field, read in several places, rather than each of them keeping its own idea of the
     * selection — which is how two of them come to disagree.
     */
    @Nullable
    public ESObject selectedObject() {
        return lastSelected;
    }

    /** Hierarchy selection -> inspector shows the object (name/transform/components) + gizmo. */
    public void onObjectSelected(ESObject object) {
        lastSelected = object;
        sceneView.adapter.setSelected(object);
        var proxy = sceneView.adapter.proxyFor(object);
        // the object's OWN transform, not the proxy's — ESTransform is an ITransform, so the gizmo
        // drags the data directly and there is nothing to copy back
        sceneView.sceneEditor.setTransformGizmoTarget(proxy == null ? null : proxy.data().transform());
        inspectorView.inspect(new ESObjectInspector(object, proxy, this));
        transportView.setTarget(findTransportTarget(object));
    }

    /**
     * The transport-drivable component (Animation or Animation Graph) for the given object:
     * its own, or the nearest ancestor's (a selected bone drives the rig it belongs to);
     * null when none is found.
     */
    @Nullable
    private static com.lowdragmc.entitystudio.runtime.prefab.ITransportTarget findTransportTarget(ESObject object) {
        return object.getComponentInParent(com.lowdragmc.entitystudio.runtime.prefab.ITransportTarget.class);
    }

    @Override
    protected void initMenus() {
        super.initMenus();
        fileMenu.addProjectProvider(ESPrefabProject.TYPE);
        // NOTE: no import menu — importing IS resource management: the Source Model panel's
        // create menu is the single entry point (copies the glb into sources/, parses into
        // cache/<uuid>/, exposes sub-resources read-only per type).
    }

    @Override
    protected Editor createNewEditorInstance() {
        return new ESEditor();
    }

    @Override
    protected void loadNewProject(IProject project, @Nullable File projectFile) {
        super.loadNewProject(project, projectFile);
        lastSelected = null;
        // the panel is still showing an object of the tree being replaced, wired to a proxy that is
        // about to be evicted — edits made in it would land on a tree nothing reads any more
        inspectorView.clear();
        // the tree that was open is finished with: its components are told, and the session's
        // eye toggles are about objects that no longer exist
        if (documentTree != null) {
            documentTree.destroy();
        }
        EditorVisibility.clear();
        ESObjectInspector.forgetFolds();
        ESObject root = project instanceof ESPrefabProject prefab ? prefab.getPrefabRoot() : null;
        // The document is a tree with an owner, exactly like a mount on an entity. Built HERE and
        // nowhere else: a tree has one owner, so a view that adopted the root it was handed would
        // take it from whichever view adopted it first, and the loser's components would go on
        // resolving against a library nothing else was using.
        documentTree = root == null ? null
                : PrefabInstance.forEditor(ESPlayback::isPlaying)
                        .adopt(ESPrefabProject.idOf(projectFile), root);
        sceneView.showPrefab(documentTree);
        hierarchyView.showPrefab(root);
        transportView.setTarget(null);
    }

    /**
     * Writes the open prefab back to its file.
     *
     * <p>Kept as a named method because the tests drive it, but it is now the ordinary project save
     * — {@code File → Save} does exactly this, and there is nothing prefab-specific left in it.
     */
    public boolean savePrefab() {
        if (getCurrentProject() == null || getCurrentProjectFile() == null) {
            return false;
        }
        saveProject(null, false);
        return true;
    }

    /**
     * The save dialog, with the one rule a prefab name has to obey.
     *
     * <p>Overridden rather than left to {@code ProjectType.saveProjectToFile} because LDLib2's
     * {@code saveAsProject} swallows the exception ({@code catch (Exception ignored)}), so a refusal
     * there is a dialog that closes and a file that never appears. The author needs to be told
     * <b>which</b> rule they broke, at the moment they broke it, and put back in the dialog.
     */
    @Override
    public void saveAsProject(@Nullable File defaultSaveFile, @Nullable Runnable onFinish) {
        if (!(getCurrentProject() instanceof ESPrefabProject)) {
            super.saveAsProject(defaultSaveFile, onFinish);
            return;
        }
        var type = ESPrefabProject.TYPE;
        File root = type.getRootSavePath(getCurrentProject(), com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir());
        File initial = defaultSaveFile != null ? defaultSaveFile
                : type.getDefaultSaveFile(getCurrentProject(), com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir());
        com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog.showFileDialog(
                "ldlib.gui.editor.tips.save_as", root, false, initial,
                com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog.suffixFilter(PrefabFile.EXTENSION),
                file -> {
                    if (file == null || file.isDirectory()) {
                        if (onFinish != null) {
                            onFinish.run();
                        }
                        return;
                    }
                    File target = file.getName().endsWith(PrefabFile.EXTENSION) ? file
                            : new File(file.getParentFile(), file.getName() + PrefabFile.EXTENSION);
                    if (PrefabLoader.idFor(target) == null) {
                        com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog.showNotification(
                                "entitystudio.prefab.bad_name",
                                PrefabLoader.NAMING_RULE,
                                () -> saveAsProject(initial, onFinish)).show(getModularUI());
                        return;
                    }
                    try {
                        type.saveProjectToFile(getCurrentProject(), target);
                        currentProjectFile = target;
                    } catch (Exception e) {
                        EntityStudio.LOGGER.error("could not save the prefab {}", target, e);
                    }
                    if (onFinish != null) {
                        onFinish.run();
                    }
                }).show(getModularUI());
    }

    @Override
    protected void closeCurrentProject() {
        super.closeCurrentProject();
        lastSelected = null;
        if (documentTree != null) {
            documentTree.destroy();
        }
        documentTree = null;
        EditorVisibility.clear();
        ESObjectInspector.forgetFolds();
        sceneView.showPrefab(null);
        hierarchyView.showPrefab(null);
        transportView.setTarget(null);
    }
}
