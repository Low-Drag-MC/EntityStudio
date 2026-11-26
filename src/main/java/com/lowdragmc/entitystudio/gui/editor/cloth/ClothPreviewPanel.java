package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.client.render.ClothDebugLines;
import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimPreviewPanel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewCamera;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The cloth editor's viewport (doc 72 §5): the cloth's mesh on a preview body — the model or prefab chosen, else the
 * model the mesh was imported with, else the mesh alone on a skeleton that has its bones — playing the preview
 * animation, the same {@link AnimPreviewPanel} every animation editor here has, so camera, floor, transport and the rig
 * are theirs.
 *
 * <p>The renderers in it that draw the cloth's mesh wear the tab's own copy of the cloth while it simulates, through the
 * renderer and its cloth stage exactly as in the game; while it is painted they wear none and the {@link ClothPainter}
 * draws the layer on the posed mesh instead. A cloth whose mesh the body does not draw (a cape on a character) is put on
 * it as an object of its own, its bones bound to the body's by name — how a cape is worn in the game.
 */
public class ClothPreviewPanel extends UIElement {

    private final ClothEditorState state;

    @Nullable
    private final AnimPreviewPanel preview;

    private final AnimationBlueprint previewBlueprint;
    private final CustomGraphModelImpl previewGraph;

    @Nullable
    private NodeModel previewPlayer;

    @Nullable
    private String playing;

    private final ClothPainter painter;

    // ---- the renderers wearing the cloth, found again when the tree's shape changes ----
    private final List<SkinnedMeshRendererComponent> renderers = new ArrayList<>();

    @Nullable
    private ESObject foundIn;

    private int foundEpoch;
    private String foundFor = "";
    /** The object put on the body to wear a mesh it does not draw */
    @Nullable
    private ESObject added;
    /** Objects hidden for Only Cloth, to show again */
    private final Set<ESObject> hidden = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

    private final Map<SkinnedMeshRendererComponent, Object> pushedTo = new IdentityHashMap<>();
    private boolean suspended;
    private final Vector3f wind = new Vector3f();

    public ClothPreviewPanel(ClothEditorState state, ClothPainter.Edits edits) {
        this.state = state;
        this.painter = new ClothPainter(state, edits);
        addClass("es-cloth-preview");
        Style.defaultPipeline(
                getLayout(), l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));
        AnimGraph graph = new AnimGraph(true);
        this.previewGraph = (CustomGraphModelImpl) graph.graphModel;
        this.previewBlueprint = new AnimationBlueprint(graph);
        followSubject();
        // headless guard: the GameTest server constructs views with no client
        if (Minecraft.getInstance() == null) {
            preview = null;
            return;
        }
        preview = new AnimPreviewPanel(previewBlueprint, true, "es_cloth_view_options");
        preview.layout(l -> l.widthPercent(100).flex(1));
        preview.setOverlayRenderer(this::drawOverlay);
        preview.setOnDriverBuilt(driver -> {
            driver.setPreviewGravity(() -> 32.0 * state.gravityScale());
            driver.setPreviewWind(() -> state.wind(wind));
            foundIn = null;
        });
        SceneEditor sceneEditor = preview.sceneEditor();
        if (sceneEditor != null) {
            sceneEditor.topBar.addChild(PreviewOptionsMenu.groupedButton("es_cloth_show", "es.cloth.show", showMenu()));
            listenForPainting(sceneEditor);
        }
        addChild(preview);
        addEventListener(UIEvents.TICK, e -> tick());
    }

    // ------------------------------------------------------------------ the body

    /** The subject and skeleton the blueprint previews on, as the document has them now. */
    private void followSubject() {
        PreviewSubject subject = state.document.previewSubject();
        if (!subject.equals(previewBlueprint.previewSubject())) {
            previewBlueprint.setPreviewSubject(subject);
        }
        String skeleton = subject.isEmpty() ? state.document.previewSkeleton() : "";
        if (!skeleton.equals(previewBlueprint.targetSkeleton())) {
            previewBlueprint.setTargetSkeleton(skeleton);
        }
    }

    private void tick() {
        followSubject();
        String animation = state.document.previewAnimation();
        if (!animation.equals(playing)) {
            playing = animation;
            rebuildPreviewGraph();
        }
        findRenderers();
        // after the viewport's own framing, which it does again every time the tree grows (its bones appear once the
        // pose resolves): so again here, each time, a few ticks later
        ESObject root = previewRoot();
        int[] count = {0};
        if (root != null) {
            root.forEachInSubtree(object -> count[0]++);
        }
        if (count[0] != framedCount) {
            framedCount = count[0];
            framePending = root == null ? 0 : 6;
            // and once more a second later: the viewport frames on its own schedule, which a tree still resolving
            // can put after the first
            frameAgain = root == null ? 0 : 20;
        }
        if (frameAgain > 0 && --frameAgain == 0) {
            frame();
        }
        if (framePending > 0 && --framePending == 0) {
            frame();
        }
        wear();
        showSections();
        pauseWithAnimation();
        pushConfig();
    }

    /** The preview animation: one sequence player into the output, looping; none, the reference pose. */
    private void rebuildPreviewGraph() {
        if (previewPlayer != null) {
            previewGraph.deleteNode(previewPlayer, true, false);
            previewPlayer = null;
        }
        NodeModel output = GraphAuthoring.require(previewGraph, OutputPoseEditorNode.class);
        if (playing != null && !playing.isEmpty()) {
            previewPlayer = GraphAuthoring.addNode(previewGraph, SequencePlayerEditorNode.class);
            GraphAuthoring.setOption(previewPlayer, "clip", playing);
            GraphAuthoring.setOption(previewPlayer, "loop", SequencePlayerEditorNode.LOOP_FORCED);
            GraphAuthoring.wire(previewGraph, previewPlayer, "pose", output, "result");
        }
        AnimationBlueprintComponent driver = driver();
        if (driver != null) {
            driver.invalidate();
        }
    }

    /**
     * The renderers drawing the cloth's mesh. None in the body: the mesh put on it as an object of its own, under the
     * object the animation sits on, its bones found by name among the body's.
     */
    private void findRenderers() {
        ESObject root = previewRoot();
        ClothAsset asset = state.asset();
        if (root == foundIn && root != null && root.structureEpoch() == foundEpoch && asset.mesh.equals(foundFor)) {
            return;
        }
        for (SkinnedMeshRendererComponent renderer : renderers) {
            renderer.wearCloth(null);
        }
        renderers.clear();
        pushedTo.clear();
        // one put on a tree the viewport has since built again, or for the mesh the cloth was on before
        if (added != null && (root == null || added.root() != root || !asset.mesh.equals(foundFor))) {
            if (added.parent() != null) {
                added.setParent(null, false);
            }
            added = null;
        }
        foundIn = root;
        foundFor = asset.mesh;
        if (root == null) {
            return;
        }
        List<SkinnedMeshRendererComponent> all =
                root.getComponentsInChildren(SkinnedMeshRendererComponent.class, new ArrayList<>());
        for (SkinnedMeshRendererComponent renderer : all) {
            if (ClothParts.sameMesh(renderer.meshName(), asset.mesh)) {
                renderers.add(renderer);
            }
        }
        if (renderers.isEmpty() && added == null && !asset.mesh.isEmpty()) {
            ESObject host = preview == null ? null : preview.host();
            ESObject wearer = new ESObject("Cloth");
            (host == null ? root : host).addChild(wearer);
            SkinnedMeshRendererComponent renderer = wearer.addComponent(new SkinnedMeshRendererComponent());
            renderer.setMeshName(asset.mesh);
            renderer.setRootBone(root);
            added = wearer;
            renderers.add(renderer);
        }
        foundEpoch = root.structureEpoch();
        // what it wore from the library is not what is being edited
        for (SkinnedMeshRendererComponent renderer : renderers) {
            renderer.setCloth("");
        }
    }

    /** Simulating, the renderers wear the tab's cloth; painting, none, so the part is drawn as the animation has it. */
    private void wear() {
        ClothAsset worn = state.painting() ? null : state.asset();
        for (SkinnedMeshRendererComponent renderer : renderers) {
            renderer.wearCloth(worn);
        }
    }

    private void showSections() {
        ClothViewOptions.Sections sections = state.painting() ? ClothViewOptions.Sections.ALL : state.sections();
        ClothAsset asset = state.asset();
        Set<ESObject> wanted = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        ESObject root = previewRoot();
        if (sections == ClothViewOptions.Sections.ONLY_CLOTH && root != null) {
            Set<ESObject> keep = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            for (SkinnedMeshRendererComponent renderer : renderers) {
                if (renderer.owner() != null) {
                    keep.add(renderer.owner());
                }
            }
            for (MeshRendererBase other : root.getComponentsInChildren(MeshRendererBase.class, new ArrayList<>())) {
                if (other.owner() != null && !keep.contains(other.owner())) {
                    wanted.add(other.owner());
                }
            }
        }
        for (ESObject object : List.copyOf(hidden)) {
            if (!wanted.contains(object)) {
                EditorVisibility.setHidden(object, false);
                hidden.remove(object);
            }
        }
        for (ESObject object : wanted) {
            if (hidden.add(object)) {
                EditorVisibility.setHidden(object, true);
            }
        }
        for (SkinnedMeshRendererComponent renderer : renderers) {
            Mesh mesh = renderer.mesh();
            int count = mesh == null ? 0 : mesh.submeshCount();
            for (int s = 0; s < count; s++) {
                boolean cloth = s == asset.renderSubmesh || s == asset.simSubmeshIndex();
                renderer.showSection(
                        s,
                        switch (sections) {
                            case ALL -> true;
                            case ONLY_CLOTH -> cloth;
                            case HIDE_CLOTH -> !cloth;
                        });
            }
        }
    }

    /** Pause With Animation: the cloth holds still while the preview's transport is paused. */
    private void pauseWithAnimation() {
        AnimationBlueprintComponent driver = driver();
        boolean hold = state.pauseWithAnimation() && driver != null && !driver.isPlaying() && !state.painting();
        if (hold == suspended) {
            return;
        }
        suspended = hold;
        for (SkinnedMeshRendererComponent renderer : renderers) {
            if (hold) {
                renderer.suspendClothingSimulation();
            } else {
                renderer.resumeClothingSimulation();
            }
        }
    }

    /**
     * A simulation that started since the last change was made — the cloth built again — is handed the tab's
     * parameters, which a build may have copied before they were typed.
     */
    private void pushConfig() {
        for (SkinnedMeshRendererComponent renderer : renderers) {
            ClothInstance instance = renderer.clothInstance();
            Object running = instance == null ? null : instance.simulation();
            if (running != null && pushedTo.get(renderer) != running) {
                pushedTo.put(renderer, running);
                instance.simulation().config().set(state.asset().config);
            }
        }
    }

    /** The parameters as typed, into the simulations running now: no rebuild, no restart. */
    public void configChanged() {
        for (SkinnedMeshRendererComponent renderer : renderers) {
            ClothInstance instance = renderer.clothInstance();
            if (instance != null && instance.simulation() != null) {
                instance.simulation().config().set(state.asset().config);
            }
        }
    }

    /** Every renderer's cloth back to the animation's pose, at rest — the Reset button. */
    public void resetSimulation() {
        for (SkinnedMeshRendererComponent renderer : renderers) {
            renderer.forceClothNextUpdateTeleportAndReset();
        }
    }

    /** The renderers wearing the cloth now: the first is the one painted on. */
    public List<SkinnedMeshRendererComponent> renderers() {
        return renderers;
    }

    @Nullable
    public ClothInstance instance() {
        for (SkinnedMeshRendererComponent renderer : renderers) {
            if (renderer.clothInstance() != null) {
                return renderer.clothInstance();
            }
        }
        return null;
    }

    public ClothPainter painter() {
        return painter;
    }

    @Nullable
    public AnimationBlueprintComponent driver() {
        return preview == null ? null : preview.driver();
    }

    @Nullable
    public ESObject previewRoot() {
        return preview == null ? null : preview.previewRoot();
    }

    @Nullable
    public SceneEditor sceneEditor() {
        return preview == null ? null : preview.sceneEditor();
    }

    @Nullable
    public AnimPreviewPanel animPreview() {
        return preview;
    }

    /**
     * Frames the body and the cloth — F. The viewport's own framing measures the bones alone, which on a short rig is a
     * view of the middle of the body; here every renderer's mesh is taken in too, as it stands at rest.
     */
    public void frame() {
        SceneEditor sceneEditor = sceneEditor();
        ESObject root = previewRoot();
        if (sceneEditor == null || root == null) {
            return;
        }
        float[] box = {
            Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE
        };
        root.forEachInSubtree(object -> grow(box, object.transform().worldPosition()));
        for (MeshRendererBase renderer : root.getComponentsInChildren(MeshRendererBase.class, new ArrayList<>())) {
            Mesh mesh = renderer.mesh();
            if (mesh != null) {
                float[] b = mesh.bounds();
                grow(box, new Vector3f(b[0], b[1], b[2]));
                grow(box, new Vector3f(b[3], b[4], b[5]));
            }
        }
        if (box[0] > box[3]) {
            PreviewCamera.frame(sceneEditor.scene, root);
            return;
        }
        sceneEditor.scene.setCenter(new Vector3f((box[0] + box[3]) / 2, (box[1] + box[4]) / 2, (box[2] + box[5]) / 2));
        float extent = Math.max(box[4] - box[1], Math.max(box[3] - box[0], box[5] - box[2]));
        sceneEditor.scene.setZoom(Math.max(1.5f, extent * 1.5f));
        // from the side the cloth faces, which for a cape is behind the body: the way the scene first looks is at the
        // front of a character, where a cape is only an edge
        Vector3f facing = facing();
        if (facing != null) {
            // a little off square, so its folds show as depth rather than as shading alone
            sceneEditor.scene.setCameraYawAndPitch((float) Math.toDegrees(Math.atan2(facing.z, facing.x)) + 25f, 15f);
        }
    }

    /**
     * Which way the simulated part faces as a whole, flat on the ground, or null for one that faces no way in particular
     * — a skirt all round the body, a flag edge on.
     */
    @Nullable
    private Vector3f facing() {
        ClothAsset asset = state.asset();
        Mesh mesh = ClothParts.mesh(asset.mesh);
        int part = asset.simSubmeshIndex();
        if (mesh == null || part < 0 || part >= mesh.submeshCount()) {
            return null;
        }
        float[] normals = mesh.submesh(part).normals();
        Vector3f sum = new Vector3f();
        for (int i = 0; i + 2 < normals.length; i += 3) {
            sum.add(normals[i], 0, normals[i + 2]);
        }
        int count = normals.length / 3;
        return count == 0 || sum.length() < 0.5f * count ? null : sum.normalize();
    }

    private static void grow(float[] box, Vector3f p) {
        box[0] = Math.min(box[0], p.x);
        box[1] = Math.min(box[1], p.y);
        box[2] = Math.min(box[2], p.z);
        box[3] = Math.max(box[3], p.x);
        box[4] = Math.max(box[4], p.y);
        box[5] = Math.max(box[5], p.z);
    }

    /** UI ticks until the body is framed: after the viewport's own framing, which waits three */
    private int framePending;

    private int framedCount = -1;
    private int frameAgain;

    public void dispose() {
        for (ESObject object : hidden) {
            EditorVisibility.setHidden(object, false);
        }
        hidden.clear();
        for (SkinnedMeshRendererComponent renderer : renderers) {
            renderer.wearCloth(null);
        }
        renderers.clear();
        if (preview != null) {
            preview.dispose();
        }
    }

    // ------------------------------------------------------------------ painting

    /**
     * A left press on the cloth in paint mode is the painter's, before the scene picks anything: a capture listener, as
     * the physics asset editor's handles are. Off the cloth it is the scene's.
     */
    private void listenForPainting(SceneEditor sceneEditor) {
        sceneEditor.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button != 0 || e.target != sceneEditor.scene || !state.painting()) {
                        return;
                    }
                    aim(sceneEditor);
                    if (painter.press(e.isShiftDown(), e.isCtrlDown())) {
                        e.stopPropagation();
                    }
                },
                true);
        sceneEditor.addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    if (e.button == 0 && painter.stroking()) {
                        painter.release();
                    }
                },
                true);
    }

    /** The cursor's ray onto the posed cloth. */
    private void aim(SceneEditor sceneEditor) {
        Ray ray = sceneEditor.scene.isHover() || painter.stroking()
                ? sceneEditor.getMouseRay().orElse(null)
                : null;
        if (ray == null) {
            painter.hover(null, null);
            return;
        }
        Vector3f origin = ray.startPos();
        Vector3f direction = new Vector3f(ray.endPos()).sub(origin);
        if (direction.lengthSquared() < 1.0e-12f) {
            painter.hover(null, null);
            return;
        }
        painter.hover(origin, direction.normalize());
    }

    private void drawOverlay(PoseStack poseStack, MultiBufferSource buffers) {
        SceneEditor sceneEditor = sceneEditor();
        var camera = sceneEditor == null ? null : sceneEditor.scene.getRenderer();
        if (camera == null) {
            return;
        }
        if (state.painting()) {
            painter.pose(renderers.isEmpty() ? null : renderers.getFirst());
            aim(sceneEditor);
            painter.drag(isMouseDown(0));
            Vector3f eye = new Vector3f(camera.getEyePos());
            if (camera.isOrtho()) {
                Vector3f view = new Vector3f(camera.getLookAt()).sub(eye);
                if (view.lengthSquared() > 1e-9f) {
                    eye.set(camera.getLookAt()).sub(view.normalize().mul(1000));
                }
            }
            painter.draw(buffers, eye);
            return;
        }
        painter.hover(null, null);
        ClothInstance instance = instance();
        int views = ClothViewOptions.debugViews();
        ClothSimulation simulation = instance == null ? null : instance.simulation();
        if (views != 0 && simulation != null && instance.hasResult()) {
            // the preview's tree stands at the scene's origin: its root space is what the viewport draws in
            debugLines.draw(
                    buffers.getBuffer(ESRenderTypes.thinLines(false)), instance, simulation.simToModel(), views);
        }
    }

    /** The debug views' drawing, the one F3+B draws with in the world */
    private final ClothDebugLines debugLines = new ClothDebugLines();

    // ------------------------------------------------------------------ the Show menu

    /** The debug views, one switch each, and what of the body is drawn while it simulates. */
    private List<PreviewOptionsMenu.Group> showMenu() {
        List<PreviewOptionsMenu.Option> debug = new ArrayList<>();
        for (ClothDebugLines.View view : ClothDebugLines.View.values()) {
            debug.add(new PreviewOptionsMenu.Option(
                    "es.cloth.show.debug." + view.name().toLowerCase(Locale.ROOT),
                    () -> ClothViewOptions.debug(view),
                    on -> ClothViewOptions.setDebug(view, on)));
        }
        List<PreviewOptionsMenu.Option> sections = new ArrayList<>();
        for (ClothViewOptions.Sections mode : ClothViewOptions.Sections.values()) {
            sections.add(new PreviewOptionsMenu.Option(
                    "es.cloth.show.sections." + mode.name().toLowerCase(Locale.ROOT),
                    () -> state.sections() == mode,
                    on -> state.setSections(mode)));
        }
        return List.of(
                new PreviewOptionsMenu.Group("es.cloth.show.debug", debug),
                new PreviewOptionsMenu.Group("es.cloth.show.sections", sections));
    }

    /** Whether the renderers found now wear what the document holds — for a test. */
    public boolean wearing() {
        for (SkinnedMeshRendererComponent renderer : renderers) {
            if (!Objects.equals(renderer.wornCloth(), state.painting() ? null : state.asset())) {
                return false;
            }
        }
        return !renderers.isEmpty();
    }
}
