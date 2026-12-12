package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewCamera;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewSceneView;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A material's editor: its rows beside a viewport drawing it on a sphere, a cube or a plane, as it is being edited —
 * the working copy, saved or not. Unreal's material instance editor has the same pair ({@code MaterialInstanceEditor}'s
 * preview viewport and its details).
 *
 * <pre>
 * ┌──────────────────────────────┬──────────────┐
 * │  toolbar (Save, status)                     │
 * ├──────────────────────────────┬──────────────┤
 * │  Preview (3D viewport)       │  the rows    │
 * │  the material on a shape     │              │
 * └──────────────────────────────┴──────────────┘
 * </pre>
 *
 * <p>The preview's tree has a library of its own: the shapes, and the working copy under a name no asset can have, so
 * nothing the game reads sees an unsaved edit.
 */
public class MaterialEditorView extends InputAssetEditorView<MaterialDocument> {

    /** The Shape menu's button, for a test. */
    public static final String SHAPE_ID = "es_material_preview_shape";

    /** What the preview's renderer calls the working copy: never an asset's name, which a file cannot have. */
    private static final String WORKING = "<material preview>";

    private final PreviewSceneView viewport = new PreviewSceneView(false);
    private final PrefabInstance tree;
    private final MeshRendererComponent renderer;
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private volatile Material shown;

    private int shownVersion = -1;

    @Nullable
    private MaterialPreviewShapes shownShape;

    /** The shader the preview's defaults were filled from; a graph saved again is a new one. */
    @Nullable
    private ShaderDescription shownShader;

    private boolean released;

    public MaterialEditorView(
            MaterialDocument working, boolean writable, Predicate<MaterialDocument> onSave, Runnable onCreateCopy) {
        super(working, writable, Icons.MATERIAL, onSave, onCreateCopy);
        ESAssets library = ESAssets.of(
                AssetSource.of(ESAssetKinds.MATERIAL, ref -> WORKING.equals(ref) ? shown : null),
                AssetSource.of(ESAssetKinds.MESH, MaterialPreviewShapes::meshOf));
        ESObject root = new ESObject("material");
        tree = PrefabInstance.in(library).editor(true).adopt(root);
        renderer = root.addComponent(new MeshRendererComponent());
        viewport.showPrefab(tree);
        viewport.sceneEditor.topBar.addChild(shapeMenu());
        PreviewCamera.Framing framing = new PreviewCamera.Framing(new Vector3f(0, 0.5f, 0), 2.2f);
        viewport.setFocus(() -> framing);
        viewport.sceneEditor.scene.setCenter(new Vector3f(framing.center()));
        viewport.sceneEditor.scene.setZoom(framing.zoom());
        refresh();
        // the working copy as edited, and the shape as chosen in this preview or another
        addEventListener(UIEvents.TICK, e -> refresh());

        removeChild(inspector());
        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        rootWindow.layout(l -> l.heightAuto().flex(1));
        // only its own panes dock here, or a pane of the surrounding editor would be dropped in and closed with it
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                .splitStyle(style -> style.percentage(55).minPercentage(25).maxPercentage(85))
                .splitNew(YogaEdge.LEFT);
        dock(columns.getFirst().setImmortal(true), viewport);
        View details = new View("editor.view.inspector", Icons.SETTINGS);
        inspector().layout(l -> l.widthPercent(100).heightPercent(100));
        details.addChild(inspector());
        dock(columns.getSecond().setImmortal(true), details);
        addChild(rootWindow);
        // on top of the filter: a drop no inner window claims keeps bubbling, and the shell would take the pane
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view && panes.contains(view)) {
                e.stopPropagation();
            }
        });
    }

    public PreviewSceneView viewport() {
        return viewport;
    }

    public MeshRendererComponent renderer() {
        return renderer;
    }

    /** What the preview draws: the working copy as of the last edit it has seen. */
    @Nullable
    public Material shown() {
        return shown;
    }

    private void refresh() {
        if (released) {
            return;
        }
        MaterialPreviewShapes shape = MaterialPreviewShapes.current();
        if (shape != shownShape) {
            shownShape = shape;
            renderer.setMeshName(shape.ref());
        }
        boolean edited = editVersion() != shownVersion;
        if (edited) {
            shownVersion = editVersion();
            shown = working().toMaterial();
            // the same name, a new object: asked again, the renderer finds the new one
            renderer.setMaterials(new String[] {WORKING});
        }
        ShaderDescription shader = shown instanceof MaterialData data ? data.shader() : null;
        if (edited || shader != shownShader) {
            shownShader = shader;
            // nothing in the preview sets custom primitive data, so it shows the parameters' own values
            renderer.setupDefaultCustomPrimitiveDataFromMaterials();
        }
    }

    private static UIElement shapeMenu() {
        List<PreviewOptionsMenu.Option> options = new ArrayList<>();
        for (MaterialPreviewShapes shape : MaterialPreviewShapes.values()) {
            options.add(new PreviewOptionsMenu.Option(
                    shape.nameKey(),
                    () -> MaterialPreviewShapes.current() == shape,
                    on -> MaterialPreviewShapes.set(shape)));
        }
        return PreviewOptionsMenu.button(SHAPE_ID, "es.material_preview.shape", options);
    }

    private void dock(SplittableWindow window, View view) {
        ViewContainer container = window.getViewContainer();
        if (container != null) {
            container.addView(view);
            panes.add(view);
            DocumentPanes.confine(view);
        }
    }

    @Override
    protected void closeImmediately() {
        if (!released) {
            released = true;
            // destroyed, not dropped: an undestroyed tree's components are never told they are gone
            viewport.showPrefab(null);
            tree.destroy();
            for (View pane : panes) {
                DocumentPanes.release(pane);
            }
        }
        super.closeImmediately();
    }
}
