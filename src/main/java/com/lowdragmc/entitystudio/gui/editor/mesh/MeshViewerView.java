package com.lowdragmc.entitystudio.gui.editor.mesh;

import com.lowdragmc.entitystudio.client.render.mesh.MeshLevels;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.DetailsRows;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewCamera;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewSceneView;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A mesh, looked at: Unreal's Static Mesh editor without the editing. The viewport every preview has, the mesh in it
 * shaded, as a wireframe or both (its Show menu), and beside it what the mesh is (its vertices, triangles, slots,
 * bounds) and a material for each slot to see it in.
 *
 * <p>The materials are the viewer's, never written anywhere: a mesh is geometry and keeps none (a renderer assigns
 * them). They start as what the mesh is drawn with where it came from: the built-in player's, or what its import gave
 * it; a slot with nothing draws as unassigned, as it would in the game.
 *
 * <pre>
 * ┌────────────────────────────┬──────────────┐
 * │   Preview  (3D viewport)   │   Details    │
 * │   the mesh, at its bind    │  numbers,    │
 * │   pose                     │  a material  │
 * │                            │  per slot    │
 * └────────────────────────────┴──────────────┘
 * </pre>
 */
public class MeshViewerView extends View {

    /** The Show menu's button, for a test. */
    public static final String SHOW_ID = "es_mesh_viewer_show";
    /** The choice of the level of detail shown, for a test. */
    public static final String LEVEL_ID = "es_mesh_viewer_level";
    /** The wireframe's colour, shaded under it or not. */
    public static final int WIRE_COLOR = 0xFF5FD3F3;
    /** The level of detail the game would draw at this size, for {@link #showLevel}. */
    public static final int AUTO = -1;

    /** How the mesh is drawn: kept per user, so every viewer and the next session agree. */
    public enum Display {
        SHADED,
        WIREFRAME,
        SHADED_AND_WIREFRAME;

        private static final String KEY = "mesh_viewer.display";

        public static Display current() {
            return EditorPrefs.choice(KEY, SHADED);
        }

        public static void set(Display display) {
            EditorPrefs.setChoice(KEY, display);
        }

        public boolean shaded() {
            return this != WIREFRAME;
        }

        public boolean wire() {
            return this != SHADED;
        }
    }

    /** Open viewers by the mesh they show: a second double-click raises the first. */
    private static final Map<IResourcePath, MeshViewerView> OPEN = new HashMap<>();

    private final IResourcePath path;
    private final Mesh mesh;
    private final PreviewSceneView viewport = new PreviewSceneView(false);
    private final PrefabInstance tree;
    private final MeshRendererComponent renderer;
    private final String[] materials;
    /** By level, once first shown: the mesh of that level alone, and its edges. */
    private final Mesh[] levels;

    private final MeshWireframe[] wireframes;
    /** The level looked at, or {@link #AUTO}. */
    private int level = AUTO;

    private final Inspector inspector = new Inspector();
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    private MeshViewerView(IResourcePath path, Mesh mesh) {
        super("es.mesh_viewer.title", Icons.MESH);
        this.path = path;
        this.mesh = mesh;
        String ref = path.getPathWithType();
        this.materials = PrefabBuilder.startingMaterials(ref, mesh);
        this.levels = new Mesh[1 + mesh.lodCount()];
        this.wireframes = new MeshWireframe[levels.length];

        // the vertices as they are, a skinned mesh in its bind pose: a plain renderer draws no deformation
        ESObject root = new ESObject(mesh.name());
        tree = PrefabInstance.forEditor(() -> false).adopt(root);
        renderer = root.addComponent(new MeshRendererComponent() {
            @Nullable
            @Override
            public Mesh mesh() {
                return level == AUTO ? super.mesh() : alone(level);
            }
        });
        renderer.setMeshName(ref);
        renderer.setMaterials(materials.clone());
        viewport.showPrefab(tree);
        viewport.adapter.setOverlay((poseStack, buffers) -> {
            if (Display.current().wire()) {
                int drawn =
                        level == AUTO ? MeshLevels.pick(mesh, poseStack.last().pose(), null) : level;
                if (wireframes[drawn] == null) {
                    wireframes[drawn] = new MeshWireframe(alone(drawn));
                }
                wireframes[drawn].draw(poseStack, buffers, WIRE_COLOR);
            }
        });
        viewport.sceneEditor.topBar.addChild(showMenu());
        // the setting is every viewer's: one changed in another tab is taken here too
        addEventListener(
                UIEvents.TICK, e -> renderer.setEnabled(Display.current().shaded()));
        renderer.setEnabled(Display.current().shaded());
        PreviewCamera.Framing framing = framing(mesh);
        viewport.setFocus(() -> framing);
        viewport.sceneEditor.scene.setCenter(new Vector3f(framing.center()));
        viewport.sceneEditor.scene.setZoom(framing.zoom());

        addChild(statusRow());
        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        rootWindow.layout(l -> l.heightAuto().flex(1));
        // only its own panes dock here, or a pane of the surrounding editor would be dropped in and closed with it
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                .splitStyle(style -> style.percentage(70).minPercentage(30).maxPercentage(90))
                .splitNew(YogaEdge.LEFT);
        dock(columns.getFirst().setImmortal(true), viewport);
        View details = new View("editor.view.inspector", Icons.SETTINGS);
        inspector.layout(l -> l.widthPercent(100).heightPercent(100));
        details.addChild(inspector);
        dock(columns.getSecond().setImmortal(true), details);
        addChild(rootWindow);
        // on top of the filter: a drop no inner window claims keeps bubbling, and the shell would take the pane
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view && panes.contains(view)) {
                e.stopPropagation();
            }
        });
        setDynamicName(() -> Component.literal(AssetLookup.displayName(path)));
        inspector.inspect(IConfigurable.create(father -> {
            father.addConfigurator(infoGroup());
            if (mesh.lodCount() > 0) {
                father.addConfigurator(levelsGroup());
            }
            father.addConfigurator(materialsGroup());
        }));
    }

    /** Opens {@code path}'s mesh in a viewer tab, or brings the one already showing it to the front. */
    public static void open(Editor editor, IResourcePath path, Mesh mesh) {
        MeshViewerView open = OPEN.get(path);
        if (open != null && open.getViewContainer() != null) {
            bringToFront(open);
            return;
        }
        MeshViewerView view = new MeshViewerView(path, mesh);
        view.addEventListener(UIEvents.ADDED, e -> OPEN.put(path, view));
        view.addEventListener(UIEvents.REMOVED, e -> OPEN.remove(path, view));
        view.setCanRemove(true);
        view.setIcon(Icons.MESH);
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        bringToFront(view);
    }

    /** The viewer showing {@code path}, or null: for a test. */
    @Nullable
    public static MeshViewerView opened(IResourcePath path) {
        MeshViewerView open = OPEN.get(path);
        return open != null && open.getViewContainer() != null ? open : null;
    }

    public PreviewSceneView viewport() {
        return viewport;
    }

    public MeshRendererComponent renderer() {
        return renderer;
    }

    public Mesh mesh() {
        return mesh;
    }

    /** Draws the mesh at one level of detail whatever its size, 0 for the mesh itself, or as the game does. */
    public void showLevel(int level) {
        this.level = level;
    }

    private Mesh alone(int level) {
        if (levels[level] == null) {
            levels[level] = mesh.atLevel(level);
        }
        return levels[level];
    }

    /** Shaded, wireframe, or both: one ticked at a time. */
    private static UIElement showMenu() {
        List<PreviewOptionsMenu.Option> options = new ArrayList<>();
        for (Display display : Display.values()) {
            options.add(new PreviewOptionsMenu.Option(
                    "es.mesh_viewer.show." + display.name().toLowerCase(Locale.ROOT),
                    () -> Display.current() == display,
                    on -> Display.set(display)));
        }
        return PreviewOptionsMenu.button(SHOW_ID, "es.mesh_viewer.show", options);
    }

    private static void bringToFront(MeshViewerView view) {
        var host = view.getViewContainer();
        if (host != null) {
            host.selectView(view);
        }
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
    protected void onClose() {
        // destroyed, not dropped: an undestroyed tree's components are never told they are gone
        viewport.showPrefab(null);
        tree.destroy();
        for (View pane : panes) {
            DocumentPanes.release(pane);
        }
        closeImmediately();
    }

    private UIElement statusRow() {
        UIElement row = new UIElement();
        row.layout(l -> {
            l.widthPercent(100);
            l.height(18);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.paddingHorizontal(3);
        });
        Label status = new Label();
        status.setText("es.mesh_viewer.read_only", true).setId("es_mesh_viewer_status");
        status.textStyle(style -> style.textColor(ColorPattern.YELLOW.color).textAlignVertical(Vertical.CENTER));
        status.layout(l -> l.flex(1).heightPercent(100));
        row.addChild(status);
        return row;
    }

    private ConfiguratorGroup infoGroup() {
        ConfiguratorGroup group = new ConfiguratorGroup("es.mesh_viewer.info", false);
        int vertices = 0;
        int morphs = 0;
        Mesh finest = mesh.finest();
        for (int s = 0; s < mesh.submeshCount(); s++) {
            vertices += finest.submesh(s).vertexCount();
            morphs = Math.max(morphs, mesh.submesh(s).morphTargetCount());
        }
        int vertexCount = vertices;
        int triangleCount = mesh.triangleCount(0);
        int morphCount = morphs;
        float[] box = mesh.bounds();
        group.addConfigurators(
                DetailsRows.readOnlyRow("es.mesh_viewer.vertices", () -> String.valueOf(vertexCount)),
                DetailsRows.readOnlyRow("es.mesh_viewer.triangles", () -> String.valueOf(triangleCount)),
                DetailsRows.readOnlyRow("es.mesh_viewer.submeshes", () -> String.valueOf(mesh.submeshCount())),
                DetailsRows.readOnlyRow("es.mesh_viewer.slots", () -> String.valueOf(mesh.materialSlotCount())),
                DetailsRows.readOnlyRow(
                        "es.mesh_viewer.joints",
                        () -> mesh.isSkinned()
                                ? String.valueOf(mesh.skinJointCount())
                                : Component.translatable("es.mesh_viewer.not_skinned")
                                        .getString()),
                DetailsRows.readOnlyRow("es.mesh_viewer.morphs", () -> String.valueOf(morphCount)),
                DetailsRows.readOnlyRow(
                        "es.mesh_viewer.size",
                        () -> String.format(
                                Locale.ROOT, "%.2f × %.2f × %.2f", box[3] - box[0], box[4] - box[1], box[5] - box[2])));
        return group;
    }

    private ConfiguratorGroup levelsGroup() {
        ConfiguratorGroup group = new ConfiguratorGroup("es.mesh_viewer.lods", false);
        group.setTips("es.mesh_viewer.lods.tips");
        List<Integer> choices = new ArrayList<>(List.of(AUTO));
        for (int k = 0; k <= mesh.lodCount(); k++) {
            choices.add(k);
        }
        var shown = new SelectorConfigurator<>(
                "es.mesh_viewer.lods.shown",
                () -> level,
                this::showLevel,
                AUTO,
                true,
                choices,
                k -> k == AUTO
                        ? "es.mesh_viewer.lods.auto"
                        : Component.translatable("es.mesh_viewer.lod", k).getString());
        shown.setTips("es.mesh_viewer.lods.shown.tips");
        shown.setId(LEVEL_ID);
        group.addConfigurator(shown);
        for (int k = 0; k <= mesh.lodCount(); k++) {
            int of = k;
            var row = DetailsRows.readOnlyRow("", () -> (of == 0
                            ? Component.translatable("es.mesh_viewer.lod.triangles", mesh.triangleCount(0))
                            : Component.translatable(
                                    "es.mesh_viewer.lod.triangles_from",
                                    mesh.triangleCount(of),
                                    Math.round(MeshLevels.from(mesh, of))))
                    .getString());
            row.setLabel(Component.translatable("es.mesh_viewer.lod", k));
            row.setTips("es.mesh_viewer.lod.tips");
            group.addConfigurator(row);
        }
        return group;
    }

    private ConfiguratorGroup materialsGroup() {
        ConfiguratorGroup group = new ConfiguratorGroup("es.mesh_viewer.materials", false);
        group.setTips("es.mesh_viewer.materials.tips");
        for (int slot = 0; slot < materials.length; slot++) {
            int index = slot;
            var row = AssetPickers.row("", ESAssetKinds.MATERIAL, () -> materials[index], value -> {
                materials[index] = value == null ? "" : value;
                renderer.setMaterials(materials.clone());
            });
            row.setLabel(Component.translatable("es.mesh_viewer.slot", slot));
            group.addConfigurators(row);
        }
        return group;
    }

    /** The mesh's own box, as the resource tile frames it, with the headroom every preview gives. */
    static PreviewCamera.Framing framing(Mesh mesh) {
        float[] box = mesh.bounds();
        if (box[0] > box[3]) {
            return new PreviewCamera.Framing(new Vector3f(), PreviewCamera.CLOSEST);
        }
        Vector3f center = new Vector3f((box[0] + box[3]) / 2f, (box[1] + box[4]) / 2f, (box[2] + box[5]) / 2f);
        float extent = Math.max(box[4] - box[1], Math.max(box[3] - box[0], box[5] - box[2]));
        return new PreviewCamera.Framing(center, Math.max(PreviewCamera.CLOSEST, extent * 1.9f));
    }
}
