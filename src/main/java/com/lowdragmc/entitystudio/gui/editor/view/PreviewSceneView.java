package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.notify.PreviewPhotonFx;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;

/**
 * The 3D viewport rendering the open prefab's object tree. Wraps LDLib2's {@link SceneEditor}; the
 * scene MUST have a level attached or the world render pass (and our draw hook) never runs. A
 * checkerboard platform below the origin gives orientation and drives camera framing.
 *
 * <p>The tree itself is plain data (design doc 17 §3'.4), so a {@link PrefabSceneAdapter} mirrors it
 * into the scene graph for the gizmo and for uuid lookup, and drives its per-frame updates.
 */
public class PreviewSceneView extends View {
    private static final int PLATFORM_RANGE = 3;

    public final SceneEditor sceneEditor = new SceneEditor();
    public final TrackedDummyWorld level = new TrackedDummyWorld();
    public final PrefabSceneAdapter adapter = new PrefabSceneAdapter(sceneEditor);
    /** What the selected object's components put over the scene — a camera's preview, say. */
    public final ViewportOverlays overlays;
    /** The particle scene an FX Player on the previewed prefab plays into. */
    private final PreviewPhotonFx effects;

    public PreviewSceneView() {
        super("entitystudio.view.preview", Icons.MESH);
        sceneEditor.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        // Photon's particle manager goes onto the level BEFORE createScene, which copies it into the
        // renderer — an FX Player component on the prefab plays into it (PreviewPhotonFx)
        effects = PreviewPhotonFx.attach(level);
        sceneEditor.scene
                .createScene(level)
                .setTickWorld(true)
                .useCacheBuffer();
        buildPlatform();
        // ⚠️ After the gizmos have registered, and that is why it is built here rather than in a
        // field initialiser: the menu's entries ARE the registry, so one built before
        // ESEditorGizmos.register() ran would be permanently empty.
        var gizmos = GizmoOptions.button();
        if (gizmos != null) {
            sceneEditor.topBar.addChild(gizmos);
        }
        // the same, for the overlays: its menu IS the registry
        var overlayOptions = OverlayOptions.button();
        if (overlayOptions != null) {
            sceneEditor.topBar.addChild(overlayOptions);
        }
        overlays = ViewportOverlays.attachTo(sceneEditor, adapter);
        addChild(sceneEditor);
        // structure changes register scene objects, and the scene registers into the very map it
        // iterates while rendering — so the mirror is reconciled on the UI tick, never mid-frame
        addEventListener(UIEvents.TICK, e -> adapter.syncStructure());
    }

    /** Checker platform at y=-1 so a model standing at the origin rests on top of it. */
    private void buildPlatform() {
        int i = 0;
        for (int x = -PLATFORM_RANGE + 1; x < PLATFORM_RANGE; x++) {
            for (int z = -PLATFORM_RANGE + 1; z < PLATFORM_RANGE; z++) {
                var state = (i++ % 2 == 0 ? Blocks.GRAY_CONCRETE : Blocks.LIGHT_GRAY_CONCRETE).defaultBlockState();
                level.setBlockAndUpdate(new BlockPos(x, -1, z), state);
            }
        }
        sceneEditor.scene.setRenderedCore(
                level.getFilledBlocks().longStream().mapToObj(BlockPos::of).toList());
    }

    /**
     * Attaches the document's tree to the scene (replacing the previous one); null clears.
     *
     * <p>Takes the tree rather than its root, and does not build one: a tree has exactly one owner,
     * so if each view adopted the root it was handed, the second would silently take it from the
     * first. {@code ESEditor} builds it once.
     */
    public void showPrefab(@Nullable PrefabInstance tree) {
        if (tree != null) {
            // the tree rides no entity here; its effects go into this viewport's particle scene
            LivePhotonFx.of(tree).bindLevel(level);
        }
        adapter.show(tree);
    }

    /** The particle scene, for a test that counts what is in the air. */
    public PreviewPhotonFx previewPhotonFx() {
        return effects;
    }
}
