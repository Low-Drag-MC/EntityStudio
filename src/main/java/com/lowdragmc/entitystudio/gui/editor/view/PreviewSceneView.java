package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.notify.PreviewPhotonFx;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * The 3D viewport rendering the open prefab's object tree. Wraps LDLib2's {@link SceneEditor}; the
 * scene MUST have a level attached or the world render pass (and our draw hook) never runs. It is
 * dressed as every other preview viewport here is: the {@link PreviewGrid} floor, {@link ViewAxes}
 * bottom-left ({@link ViewportNavigation}) and {@link PreviewStatsOverlay} top-left.
 *
 * <p>The tree itself is plain data (design doc 17 §3'.4), so a {@link PrefabSceneAdapter} mirrors it
 * into the scene graph for the gizmo and for uuid lookup, and drives its per-frame updates.
 */
public class PreviewSceneView extends View {
    /** The View menu's button, for a test. */
    public static final String VIEW_OPTIONS_ID = "es_prefab_view_options";
    /** The snap steps' button, for a test. */
    public static final String SNAP_ID = "es_prefab_snap";
    /**
     * Left as air: the world renderer skips its whole pass when nothing is registered, and that pass
     * is what draws and advances every scene object — see ClipPreviewPanel.
     */
    private static final BlockPos INVISIBLE_CORE = new BlockPos(0, -1, 0);
    /** The distance Scene's auto camera framed the 5-block platform this viewport used to stand on. */
    private static final float FRAMING_ZOOM = (float) (3.5 * Math.sqrt(5));

    public final SceneEditor sceneEditor = new SceneEditor();
    public final TrackedDummyWorld level = new TrackedDummyWorld();
    public final PrefabSceneAdapter adapter = new PrefabSceneAdapter(sceneEditor);
    /** What the selected object's components put over the scene — a camera's preview, say. */
    public final ViewportOverlays overlays;
    /** The particle scene an FX Player on the previewed prefab plays into. */
    private final PreviewPhotonFx effects;

    @Nullable
    private PrefabInstance tree;
    /** What F frames; the whole tree until the document says what is selected. */
    private Supplier<PreviewCamera.@Nullable Framing> focus = ViewportNavigation.subtree(this::root);

    public PreviewSceneView() {
        this(true);
    }

    /**
     * @param editing whether what it shows is edited here: the gizmo menu and the snap steps; a viewport that only
     *                shows something (a mesh) has neither
     */
    public PreviewSceneView(boolean editing) {
        super("es.view.preview", Icons.MESH);
        sceneEditor.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        // Photon's particle manager goes onto the level BEFORE createScene, which copies it into the
        // renderer — an FX Player component on the prefab plays into it (PreviewPhotonFx)
        effects = PreviewPhotonFx.attach(level);
        sceneEditor.scene.createScene(level).setTickWorld(true).useCacheBuffer();
        // before, never after: Scene.createScene has claimed the after-slot for the pass that draws and
        // advances every scene object (see ClipPreviewPanel for what taking it costs)
        sceneEditor.scene.setBeforeWorldRender(scene -> drawGrid());
        sceneEditor.scene.setRenderedCore(List.of(INVISIBLE_CORE));
        sceneEditor.scene.setZoom(FRAMING_ZOOM);
        // built here, not in a field initialiser: the menu's entries are the registry, so one built before
        // ESEditorGizmos.register() ran would be permanently empty
        var gizmos = editing ? GizmoOptions.button() : null;
        if (gizmos != null) {
            sceneEditor.topBar.addChild(gizmos);
        }
        List<PreviewOptionsMenu.Option> viewOptions = new ArrayList<>();
        viewOptions.add(PreviewStatsOverlay.option());
        viewOptions.addAll(OverlayOptions.options());
        sceneEditor.topBar.addChild(PreviewOptionsMenu.button(VIEW_OPTIONS_ID, "es.preview.options", viewOptions));
        if (editing) {
            sceneEditor.topBar.addChild(ViewportSnap.button(SNAP_ID));
        } else {
            sceneEditor.disableTransformGizmo();
        }
        // before the overlays, so a component's frame — a camera's picture — is drawn over them
        ViewportNavigation.install(sceneEditor, () -> focus.get());
        PreviewStats.Rigs rigs = new PreviewStats.Rigs();
        PreviewStatsOverlay.attachTo(
                sceneEditor,
                PreviewStatsOverlay.of(adapter, this::root, () -> rigs.bones(root()), () -> effects),
                PreviewStatsOverlay::isShown);
        overlays = ViewportOverlays.attachTo(sceneEditor, adapter);
        addChild(sceneEditor);
        // structure changes register scene objects, and the scene registers into the very map it
        // iterates while rendering — so the mirror is reconciled on the UI tick, never mid-frame
        addEventListener(UIEvents.TICK, e -> adapter.syncStructure());
    }

    private void drawGrid() {
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        PreviewGrid.draw(new PoseStack(), buffers, sceneEditor.scene);
    }

    @Nullable
    private ESObject root() {
        PrefabInstance current = tree;
        return current == null ? null : current.root();
    }

    /**
     * Attaches the document's tree to the scene (replacing the previous one); null clears.
     *
     * <p>Takes the tree rather than its root, and does not build one: a tree has exactly one owner, so a second view
     * adopting the root would silently take it from the first. {@code ESEditor} builds it once.
     */
    public void showPrefab(@Nullable PrefabInstance tree) {
        if (tree != null) {
            // the tree rides no entity here; its effects go into this viewport's particle scene
            LivePhotonFx.of(tree).bindLevel(level);
        }
        this.tree = tree;
        adapter.show(tree);
    }

    /** What F frames: the selection, say, or the whole tree when nothing is selected. */
    public void setFocus(Supplier<PreviewCamera.@Nullable Framing> focus) {
        this.focus = focus;
    }

    /** The particle scene, for a test that counts what is in the air. */
    public PreviewPhotonFx previewPhotonFx() {
        return effects;
    }
}
