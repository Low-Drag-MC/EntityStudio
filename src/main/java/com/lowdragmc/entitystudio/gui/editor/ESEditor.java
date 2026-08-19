package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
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
    /** Root of the prefab currently being edited; null when no project is open. */
    @Nullable
    private ESObject currentPrefabRoot;
    /** The prefab those panels are currently editing, if any (design doc 17). */
    @Nullable
    private com.lowdragmc.entitystudio.runtime.prefab.PrefabFile openedPrefab;

    @Nullable
    public static ESEditor current() {
        return current == null ? null : current.get();
    }

    @Nullable
    public ESObject prefabRoot() {
        return currentPrefabRoot;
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
        // request a rebuild of the current selection instead of waiting for a re-select
        InspectorRefresh.setHandler(() -> {
            if (lastSelected != null) {
                onObjectSelected(lastSelected);
            }
        });
    }

    /** Hierarchy selection -> inspector shows the object (name/transform/components) + gizmo. */
    public void onObjectSelected(ESObject object) {
        lastSelected = object;
        var proxy = sceneView.adapter.proxyFor(object);
        sceneView.sceneEditor.setTransformGizmoTarget(proxy == null ? null : proxy.transform());
        inspectorView.inspect(new com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector(object, proxy));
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
        fileMenu.addProjectProvider(ESProject.TYPE);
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
        currentPrefabRoot = null;
        if (project instanceof ESProject esProject) {
            currentPrefabRoot = esProject.getPrefabRoot();
            sceneView.showPrefab(esProject.getPrefabRoot());
            hierarchyView.showPrefab(esProject.getPrefabRoot());
        }
        transportView.setTarget(null);
    }

    /**
     * Shows a prefab in the Hierarchy and Scene — "opening" a prefab, in the sense design doc 17
     * settled on: a prefab is a document holding an object tree, and these panels already are that
     * document's editor.
     *
     * <p>One at a time, like Unity's prefab mode. Editing two simultaneously would need two of
     * every panel, which is a cost with no demand behind it yet.
     */
    public void openPrefab(com.lowdragmc.entitystudio.runtime.prefab.PrefabFile prefab, ESObject root) {
        openedPrefab = prefab;
        lastSelected = null;
        // the panel is still showing an object of the tree being replaced, wired to a proxy that is
        // about to be evicted — edits made in it would land on a tree nothing reads any more
        inspectorView.clear();
        currentPrefabRoot = root;
        if (getCurrentProject() instanceof ESProject esProject) {
            esProject.setPrefabRoot(root);
        }
        sceneView.showPrefab(root);
        hierarchyView.showPrefab(root);
        transportView.setTarget(null);
    }

    /** Writes the open prefab back to its file. */
    public boolean savePrefab() {
        if (openedPrefab == null || currentPrefabRoot == null) {
            return false;
        }
        return openedPrefab.write(currentPrefabRoot);
    }

    @Override
    protected void closeCurrentProject() {
        super.closeCurrentProject();
        lastSelected = null;
        currentPrefabRoot = null;
        openedPrefab = null;
        sceneView.showPrefab(null);
        hierarchyView.showPrefab(null);
        transportView.setTarget(null);
    }
}
