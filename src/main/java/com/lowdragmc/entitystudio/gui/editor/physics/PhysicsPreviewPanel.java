package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimPreviewPanel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.view.GizmoDragBracket;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewCamera;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.ISceneInteractable;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.SceneObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The physics asset editor's viewport: the preview model standing in its bind pose (the skeleton editor's subject), the
 * bodies over it ({@link PhysicsBodyDrawer}) and the joints ({@link PhysicsConstraintDrawer}), a click picking a joint's
 * marker or else the shape under it exactly ({@link ShapeRay}), the transform
 * gizmo on the selected shapes ({@link ShapeHandle}) and handles on one selected shape's sides ({@link SizeHandles}). Every
 * drag is one undo step ({@link GizmoDragBracket}).
 *
 * <p>A real {@link AnimPreviewPanel} running an empty blueprint, so camera, grid, floor and the rig's instantiation are
 * the ones every viewport here has.
 */
public class PhysicsPreviewPanel extends UIElement {

    private final PhysicsAssetEditorState state;
    @Nullable
    private final AnimPreviewPanel preview;
    private final AnimationBlueprint previewBlueprint;
    private final PhysicsBodyDrawer drawer;
    private final PhysicsConstraintDrawer constraintDrawer;
    private final ShapeHandle handle;
    private final ConstraintHandle constraintHandle;
    private final SizeHandles sizeHandles;
    private final LimitHandles limitHandles;
    @Nullable
    private LimitHandles.Handle hoveredLimit;
    /** Bodies the author has hidden, by bone — this tab's, not the asset's (UE keeps them per asset in its render settings) */
    private final Set<String> hidden = new HashSet<>();
    /** The tree the mesh was hidden on, so showing it again reaches the same objects */
    @Nullable
    private ESObject meshHiddenOn;
    @Nullable
    private SizeHandles.Handle hoveredHandle;
    /** The gizmo's mode the author last chose — it is dropped every time the gizmo loses its target */
    private TransformGizmo.Mode gizmoMode = TransformGizmo.Mode.TRANSLATE;
    /** Opens and closes a drag's undo step — the view's; nothing until it is set */
    private Runnable beginEdit = () -> {
    };
    private Consumer<Component> commitEdit = name -> {
    };
    /** Opens the context menu for a right click that did not turn the camera */
    private Consumer<float[]> onContextMenu = at -> {
    };
    private boolean resized;
    private boolean limited;

    public PhysicsPreviewPanel(PhysicsAssetEditorState state) {
        this.state = state;
        this.drawer = new PhysicsBodyDrawer(state);
        this.constraintDrawer = new PhysicsConstraintDrawer(state);
        this.handle = new ShapeHandle(state, this::boneWorld);
        this.constraintHandle = new ConstraintHandle(state, this::boneWorld);
        this.sizeHandles = new SizeHandles(state, this::boneWorld);
        this.sizeHandles.setViewHalfHeight(this::viewHalfHeight);
        this.limitHandles = new LimitHandles(state, this::boneWorld);
        this.limitHandles.setViewHalfHeight(this::viewHalfHeight);
        addClass("es-physics-preview");
        Style.defaultPipeline(getLayout(), l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));
        this.previewBlueprint = new AnimationBlueprint(new AnimGraph(true));
        this.previewBlueprint.setPreviewSubject(state.document.previewSubject());
        // headless guard: the GameTest server constructs views with no client
        if (Minecraft.getInstance() == null) {
            preview = null;
            return;
        }
        preview = new AnimPreviewPanel(previewBlueprint, false, "es_physics_view_options");
        preview.layout(l -> l.widthPercent(100).flex(1));
        preview.setOverlayRenderer(this::drawBodies);
        // a rebuilt preview clears every scene object, the picker with them
        preview.setOnDriverBuilt(driver -> addPicker());
        SceneEditor sceneEditor = preview.sceneEditor();
        if (sceneEditor != null) {
            sceneEditor.topBar.addChild(PreviewOptionsMenu.groupedButton("es_physics_show", "es.physics.show", showMenu()));
            // shapes are edited in place: the gizmo the preview turns off for a body to look at is this editor's tool
            sceneEditor.enableTransformGizmo();
            sceneEditor.scene.addChild(new PhysicsViewportOverlay(this::readout, this::stats));
            new GizmoDragBracket(sceneEditor).listen(new TimelineHost.GizmoDrag() {
                @Override
                public void began() {
                    handle.begin();
                    constraintHandle.begin();
                    resized = false;
                    limited = false;
                    beginEdit.run();
                }

                @Override
                public void ended() {
                    String name = limited ? "es.physics.edit.limit" : resized ? "es.physics.edit.resize" : "es.physics.edit.transform";
                    handle.end();
                    constraintHandle.end();
                    sizeHandles.end();
                    limitHandles.end();
                    commitEdit.accept(Component.translatable(name));
                }
            });
            watchRightClick(sceneEditor);
            // ⚠️ a handle under the cursor takes the press before the transform gizmo: the scene asks the gizmo first, and its
            // arrows and ring cross a joint's limit dots — the dot drawn hot, the press moving the joint. After the bracket's
            // own capture listener, so the drag is still one undo step.
            sceneEditor.addEventListener(UIEvents.MOUSE_DOWN, e -> {
                Ray ray = e.button == 0 && e.target == sceneEditor.scene ? sceneEditor.getMouseRay().orElse(null) : null;
                if (ray != null && grabHandle(ray)) {
                    e.stopPropagation();
                }
            }, true);
        }
        addChild(preview);
        addEventListener(UIEvents.TICK, e -> tick());
    }

    /** Where a drag's undo step opens and closes — the view's bracket. */
    public PhysicsPreviewPanel setEditBracket(Runnable begin, Consumer<Component> commit) {
        this.beginEdit = begin;
        this.commitEdit = commit;
        return this;
    }

    public PhysicsPreviewPanel setOnContextMenu(Consumer<float[]> onContextMenu) {
        this.onContextMenu = onContextMenu;
        return this;
    }

    private void tick() {
        PreviewSubject subject = state.document.previewSubject();
        if (!subject.equals(previewBlueprint.previewSubject())) {
            previewBlueprint.setPreviewSubject(subject);
        }
        ESObject root = previewRoot();
        boolean hideMesh = !PhysicsViewOptions.meshShown();
        if (meshHiddenOn != null && (meshHiddenOn != root || !hideMesh)) {
            EditorVisibility.setHidden(meshHiddenOn, false);
            meshHiddenOn = null;
        }
        if (hideMesh && root != null && meshHiddenOn == null) {
            EditorVisibility.setHidden(root, true);
            meshHiddenOn = root;
        }
        followGizmo();
    }

    /**
     * The gizmo on the selected shapes while there are some, else on the selected joints' frames, while the asset can be
     * written; off otherwise. A joint is not scaled (UE): on one the gizmo moves rather than resizes.
     */
    private void followGizmo() {
        SceneEditor sceneEditor = sceneEditor();
        if (sceneEditor == null) {
            return;
        }
        TransformGizmo gizmo = sceneEditor.getTransformGizmo();
        Object target = !state.writable ? null : handle.hasTarget() ? handle : constraintHandle.hasTarget() ? constraintHandle : null;
        Object current = gizmo.getTargetTransform();
        boolean ours = current == handle || current == constraintHandle;
        if (target != null && current != target) {
            sceneEditor.setTransformGizmoTarget((com.lowdragmc.lowdraglib2.math.ITransform) target);
            sceneEditor.setTransformGizmoMode(modeFor(target));
        } else if (target == null && ours) {
            sceneEditor.setTransformGizmoTarget(null);
        } else if (target != null && gizmo.getMode() != TransformGizmo.Mode.NONE) {
            if (target == constraintHandle && gizmo.getMode() == TransformGizmo.Mode.SCALE) {
                sceneEditor.setTransformGizmoMode(TransformGizmo.Mode.TRANSLATE);
            } else {
                gizmoMode = gizmo.getMode();
            }
        }
    }

    private TransformGizmo.Mode modeFor(Object target) {
        return target == constraintHandle && gizmoMode == TransformGizmo.Mode.SCALE ? TransformGizmo.Mode.TRANSLATE : gizmoMode;
    }

    /** W, E and R (UE's): move, turn, resize. */
    public void setGizmoMode(TransformGizmo.Mode mode) {
        gizmoMode = mode;
        SceneEditor sceneEditor = sceneEditor();
        Object current = sceneEditor == null ? null : sceneEditor.getTransformGizmo().getTargetTransform();
        if (current == handle || current == constraintHandle) {
            sceneEditor.setTransformGizmoMode(modeFor(current));
        }
    }

    /** Whether the camera is being flown — W, E and R belong to it then. */
    public boolean isCameraMoving() {
        SceneEditor sceneEditor = sceneEditor();
        return sceneEditor != null && sceneEditor.isCameraMoving();
    }

    /** A size handle or a limit dot under the ray starts its drag. */
    private boolean grabHandle(Ray ray) {
        SizeHandles.Handle grabbed = sizeHandles.hit(ray.startPos(), direction(ray));
        if (grabbed != null) {
            sizeHandles.begin(grabbed, ray.startPos(), direction(ray));
            return true;
        }
        LimitHandles.Handle limit = limitHandles.hit(ray.startPos(), direction(ray));
        if (limit != null) {
            limitHandles.begin(limit);
            return true;
        }
        return false;
    }

    /**
     * A right click that let go without turning the camera is a request for the menu (UE); one that turned it was the camera.
     * The scene editor takes the right button for flying, so the press and the release are watched from outside it.
     */
    private void watchRightClick(SceneEditor sceneEditor) {
        Vector3f[] pressed = new Vector3f[1];
        sceneEditor.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            var renderer = sceneEditor.scene.getRenderer();
            pressed[0] = e.button == 1 && e.target == sceneEditor.scene && renderer != null
                    ? new Vector3f(renderer.getLookAt()).sub(renderer.getEyePos()).normalize().add(renderer.getEyePos())
                    : null;
        }, true);
        sceneEditor.addEventListener(UIEvents.MOUSE_UP, e -> {
            var renderer = sceneEditor.scene.getRenderer();
            Vector3f before = pressed[0];
            pressed[0] = null;
            if (e.button != 1 || before == null || renderer == null) {
                return;
            }
            Vector3f now = new Vector3f(renderer.getLookAt()).sub(renderer.getEyePos()).normalize().add(renderer.getEyePos());
            if (now.distance(before) < 1e-4f) {
                Ray ray = sceneEditor.getMouseRay().orElse(null);
                PhysicsSelection under = ray == null ? null : pickAt(ray);
                if (under != null && !state.isSelected(under)) {
                    state.select(under);
                }
                onContextMenu.accept(new float[]{e.x, e.y});
            }
        }, true);
    }

    /** The "Show" menu — UE's Physics Rendering: how bodies are drawn, the mesh, the x-ray, the colours. */
    private static List<PreviewOptionsMenu.Group> showMenu() {
        List<PreviewOptionsMenu.Option> bodies = new ArrayList<>();
        for (PhysicsViewOptions.Bodies mode : PhysicsViewOptions.Bodies.values()) {
            bodies.add(new PreviewOptionsMenu.Option("es.physics.show.bodies." + mode.name().toLowerCase(Locale.ROOT),
                    () -> PhysicsViewOptions.bodies() == mode, on -> PhysicsViewOptions.setBodies(mode)));
        }
        List<PreviewOptionsMenu.Option> colors = new ArrayList<>();
        for (PhysicsViewOptions.ColorBy colorBy : PhysicsViewOptions.ColorBy.values()) {
            colors.add(new PreviewOptionsMenu.Option("es.physics.show.color." + colorBy.name().toLowerCase(Locale.ROOT),
                    () -> PhysicsViewOptions.colorBy() == colorBy, on -> PhysicsViewOptions.setColorBy(colorBy)));
        }
        List<PreviewOptionsMenu.Option> constraints = new ArrayList<>();
        for (PhysicsViewOptions.Constraints mode : PhysicsViewOptions.Constraints.values()) {
            constraints.add(new PreviewOptionsMenu.Option("es.physics.show.constraints." + mode.name().toLowerCase(Locale.ROOT),
                    () -> PhysicsViewOptions.constraints() == mode, on -> PhysicsViewOptions.setConstraints(mode)));
        }
        constraints.add(new PreviewOptionsMenu.Option("es.physics.show.constraints.selected_only",
                PhysicsViewOptions::constraintsSelectedOnly, PhysicsViewOptions::setConstraintsSelectedOnly));
        constraints.add(new PreviewOptionsMenu.Option("es.physics.show.constraints.as_points",
                PhysicsViewOptions::constraintsAsPoints, PhysicsViewOptions::setConstraintsAsPoints));
        constraints.add(new PreviewOptionsMenu.Option("es.physics.show.constraints.violated",
                PhysicsViewOptions::violatedLimits, PhysicsViewOptions::setViolatedLimits));
        List<PreviewOptionsMenu.Option> scales = new ArrayList<>();
        for (float scale : PhysicsViewOptions.CONSTRAINT_SCALES) {
            String key = "es.physics.show.constraint_scale." + (scale < 1 ? "half" : Integer.toString((int) scale));
            scales.add(new PreviewOptionsMenu.Option(key, () -> PhysicsViewOptions.constraintScale() == scale,
                    on -> PhysicsViewOptions.setConstraintScale(scale)));
        }
        List<PreviewOptionsMenu.Option> mesh = List.of(
                new PreviewOptionsMenu.Option("es.physics.show.mesh", PhysicsViewOptions::meshShown,
                        PhysicsViewOptions::setMeshShown),
                new PreviewOptionsMenu.Option("es.physics.show.xray", PhysicsViewOptions::xray, PhysicsViewOptions::setXray),
                new PreviewOptionsMenu.Option("es.physics.show.mass_labels", PhysicsViewOptions::massLabels,
                        PhysicsViewOptions::setMassLabels),
                new PreviewOptionsMenu.Option("es.physics.show.center_of_mass", PhysicsViewOptions::centerOfMass,
                        PhysicsViewOptions::setCenterOfMass),
                new PreviewOptionsMenu.Option("es.physics.show.counts", PhysicsViewOptions::counts,
                        PhysicsViewOptions::setCounts));
        return List.of(new PreviewOptionsMenu.Group("es.physics.show.bodies", bodies),
                new PreviewOptionsMenu.Group("es.physics.show.color", colors),
                new PreviewOptionsMenu.Group("es.physics.show.constraints", constraints),
                new PreviewOptionsMenu.Group("es.physics.show.constraint_scale", scales),
                new PreviewOptionsMenu.Group("es.physics.show.model", mesh));
    }

    // ------------------------------------------------------------------ the previewed body

    @Nullable
    public AnimationBlueprintComponent driver() {
        return preview == null ? null : preview.driver();
    }

    @Nullable
    public ESObject previewRoot() {
        return preview == null ? null : preview.previewRoot();
    }

    /** The rig on screen — the preview model's, whose bones the bodies sit on by name. Null while nothing resolves. */
    @Nullable
    public Skeleton previewedSkeleton() {
        AnimationBlueprintComponent driver = driver();
        return driver == null ? null : driver.poseSkeleton();
    }

    @Nullable
    public SceneEditor sceneEditor() {
        return preview == null ? null : preview.sceneEditor();
    }

    /** Every mesh the preview model draws — what generating fits shapes to. */
    public List<Mesh> previewedMeshes() {
        ESObject root = previewRoot();
        if (root == null) {
            return List.of();
        }
        Set<Mesh> meshes = new LinkedHashSet<>();
        for (MeshRendererBase renderer : root.getComponentsInChildren(MeshRendererBase.class, new ArrayList<>())) {
            Mesh mesh = renderer.mesh();
            if (mesh != null) {
                meshes.add(mesh);
            }
        }
        return List.copyOf(meshes);
    }

    /** A bone's matrix in the scene, copied; null where the previewed model has no such bone. */
    @Nullable
    public Matrix4f boneWorld(String bone) {
        AnimationBlueprintComponent driver = driver();
        ESObject root = previewRoot();
        Skeleton shown = previewedSkeleton();
        if (driver == null || root == null || shown == null) {
            return null;
        }
        int joint = shown.indexOf(bone);
        ESObjectRef[] bones = driver.bones();
        if (joint < 0 || joint >= bones.length || bones[joint] == null) {
            return null;
        }
        ESObject object = bones[joint].resolve(root);
        // ⚠️ copied: localToWorld hands back a matrix the transform reuses
        return object == null ? null : new Matrix4f(object.transform().localToWorld());
    }

    public Set<String> hiddenBodies() {
        return hidden;
    }

    public LimitHandles limitHandles() {
        return limitHandles;
    }

    @Nullable
    public LimitHandles.Handle hoveredLimit() {
        return hoveredLimit;
    }

    public SizeHandles sizeHandles() {
        return sizeHandles;
    }

    @Nullable
    public SizeHandles.Handle hoveredHandle() {
        return hoveredHandle;
    }

    public void dispose() {
        if (meshHiddenOn != null) {
            EditorVisibility.setHidden(meshHiddenOn, false);
            meshHiddenOn = null;
        }
        if (preview != null) {
            preview.dispose();
        }
    }

    /** Frames the selected bodies and joints, or the whole model with nothing selected — UE's F. */
    public void focusSelection() {
        SceneEditor sceneEditor = sceneEditor();
        ESObject root = previewRoot();
        if (sceneEditor == null || root == null) {
            return;
        }
        Set<String> bones = state.selectedBodies();
        List<String> joints = state.selectedConstraints();
        if (bones.isEmpty() && joints.isEmpty()) {
            PreviewCamera.frame(sceneEditor.scene, root);
            return;
        }
        Vector3f min = new Vector3f(Float.MAX_VALUE), max = new Vector3f(-Float.MAX_VALUE), p = new Vector3f();
        boolean any = false;
        // a joint as UE frames it: its position, with room for its drawing
        for (String name : joints) {
            var constraint = state.asset().constraint(name);
            PhysicsConstraintDrawer.Frames frames = constraint == null ? null
                    : PhysicsConstraintDrawer.frames(constraint, this::boneWorld);
            if (frames != null) {
                Vector3f joint = frames.joint();
                float reach = PhysicsConstraintDrawer.size(true) * 2;
                min.min(new Vector3f(joint).sub(reach, reach, reach));
                max.max(new Vector3f(joint).add(reach, reach, reach));
                any = true;
            }
        }
        for (String bone : bones) {
            PhysicsBody body = state.asset().body(bone);
            Matrix4f world = boneWorld(bone);
            if (body == null || world == null) {
                continue;
            }
            for (PhysicsShape shape : body.shapes) {
                ShapeTessellation mesh = ShapeTessellation.of(shape);
                for (int i = 0; i < mesh.positions.length; i += 3) {
                    world.transformPosition(mesh.positions[i], mesh.positions[i + 1], mesh.positions[i + 2], p);
                    min.min(p);
                    max.max(p);
                    any = true;
                }
            }
        }
        if (!any) {
            return;
        }
        sceneEditor.scene.setCenter(new Vector3f(min).add(max).mul(0.5f));
        float extent = Math.max(max.x - min.x, Math.max(max.y - min.y, max.z - min.z));
        sceneEditor.scene.setZoom(Math.max(0.6f, extent * 2.4f));
    }

    // ------------------------------------------------------------------ what is written over the viewport

    /** The numbers a drag is changing: the size a handle pulls and the body's mass, or the limit a joint's dot sets. */
    private List<String> readout() {
        List<String> joint = jointReadout();
        if (!joint.isEmpty()) {
            return joint;
        }
        SizeHandles.Handle dragging = sizeHandles.dragging();
        SceneEditor sceneEditor = sceneEditor();
        boolean scaling = sceneEditor != null && sceneEditor.getTransformGizmo().isDragging()
                && sceneEditor.getTransformGizmoMode() == TransformGizmo.Mode.SCALE;
        PhysicsSelection.Shape key = dragging != null ? dragging.shape()
                : scaling && !state.selectedShapes().isEmpty() ? state.selectedShapes().getLast() : null;
        PhysicsBody body = key == null ? null : state.asset().body(key.bone());
        if (body == null || key.index() >= body.shapes.size()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        if (dragging != null) {
            PhysicsShape shape = body.shapes.get(key.index());
            lines.add(switch (dragging.measure()) {
                case RADIUS -> Component.translatable("es.physics.shape.radius").getString()
                        + String.format(Locale.ROOT, " %.3f", shape.radius);
                case LENGTH -> Component.translatable("es.physics.readout.length").getString()
                        + String.format(Locale.ROOT, " %.3f", 2 * (shape.halfHeight + shape.radius));
                case EXTENT -> Component.translatable("es.physics.readout.size").getString()
                        + String.format(Locale.ROOT, " %.3f", 2 * shape.halfExtents.get(dragging.axis()));
            });
        }
        lines.add(Component.translatable("es.physics.readout.mass", PhysicsMasses.format(PhysicsMasses.of(body))).getString());
        return lines;
    }

    /**
     * A joint's: the limit its dot is setting while one is dragged, and while the gizmo is on joints UE's hint of which frame
     * a drag moves ({@code PhysicsAssetEditorEditMode.cpp:725-735}).
     */
    private List<String> jointReadout() {
        LimitHandles.Handle dragging = limitHandles.dragging();
        if (dragging != null) {
            var constraint = state.asset().constraint(dragging.constraint());
            if (constraint == null) {
                return List.of();
            }
            var p = state.shownProfile(constraint);
            return List.of(switch (dragging.kind()) {
                case SWING1 -> Component.translatable("es.physics.readout.swing1", fmt(p.swing1Limit)).getString();
                case SWING2 -> Component.translatable("es.physics.readout.swing2", fmt(p.swing2Limit)).getString();
                case TWIST_LOWER, TWIST_UPPER -> Component.translatable("es.physics.readout.twist", fmt(p.lowerTwistLimit),
                        fmt(p.upperTwistLimit)).getString();
            });
        }
        SceneEditor sceneEditor = sceneEditor();
        if (sceneEditor != null && sceneEditor.getTransformGizmo().getTargetTransform() == constraintHandle
                && sceneEditor.getTransformGizmo().getMode() != TransformGizmo.Mode.NONE) {
            return List.of(Component.translatable("es.physics.readout.joint_moves."
                    + constraintHandle.moves().name().toLowerCase(Locale.ROOT)).getString());
        }
        return List.of();
    }

    private static String fmt(float degrees) {
        return String.format(Locale.ROOT, "%.0f°", degrees);
    }

    /** UE's viewport counts: bodies, shapes by kind, joints, pairs that collide. */
    private List<String> stats() {
        if (!PhysicsViewOptions.counts() || previewedSkeleton() == null) {
            return List.of();
        }
        if (statsVersion != state.document.version()) {
            statsVersion = state.document.version();
            statsLines = PhysicsAssetStats.lines(state.asset());
        }
        return statsLines;
    }

    private int statsVersion = -1;
    private List<String> statsLines = List.of();

    // ------------------------------------------------------------------ drawing and picking

    /** The view's half height in blocks at a point — LDLib2's, right under both projections; what on-screen sizes go by. */
    private float viewHalfHeight(Vector3f at) {
        SceneEditor sceneEditor = sceneEditor();
        var renderer = sceneEditor == null ? null : sceneEditor.scene.getRenderer();
        return renderer == null ? 1f : Math.max(1e-4f, renderer.getViewHalfHeight(renderer.getEyePos().distance(at)));
    }

    private void drawBodies(PoseStack poseStack, MultiBufferSource buffers) {
        SceneEditor sceneEditor = sceneEditor();
        var renderer = sceneEditor == null ? null : sceneEditor.scene.getRenderer();
        if (renderer == null) {
            return;
        }
        // ⚠️ An orthographic camera sits a tenth of a block from what it looks at: sorting and lighting from there would be
        // from inside the model. Every ray is parallel then, so a point far back along the view stands in for the eye.
        Vector3f eye = new Vector3f(renderer.getEyePos());
        if (renderer.isOrtho()) {
            Vector3f view = new Vector3f(renderer.getLookAt()).sub(eye);
            if (view.lengthSquared() > 1e-9f) {
                eye.set(renderer.getLookAt()).sub(view.normalize().mul(1000));
            }
        }
        // a drag let go of outside the viewport sends its release elsewhere: the button is up, so it is over
        if (sizeHandles.isDragging() && !isMouseDown(0)) {
            sizeHandles.end();
        }
        if (limitHandles.isDragging() && !isMouseDown(0)) {
            limitHandles.end();
        }
        // ⚠️ A handle follows the cursor every frame, as the transform gizmo does: a drag event's ray is the frame before's,
        // so a drag driven by the events alone lags a frame, and one that stops moving never catches up
        if (sizeHandles.isDragging() || limitHandles.isDragging()) {
            Ray ray = sceneEditor.getMouseRay().orElse(null);
            if (ray != null && sizeHandles.isDragging()) {
                sizeHandles.drag(ray.startPos(), direction(ray), UIElement.isAltDown());
                resized = true;
            } else if (ray != null) {
                limitHandles.drag(ray.startPos(), direction(ray), UIElement.isAltDown());
                limited = true;
            }
        }
        // what is under the cursor, worked out where the frame is drawn so it keeps up with the mouse
        PhysicsSelection.Shape hovered = null;
        String hoveredJoint = null;
        hoveredHandle = null;
        hoveredLimit = null;
        if (sceneEditor.scene.isHover() && !sceneEditor.getTransformGizmo().isDragging() && !sizeHandles.isDragging()
                && !limitHandles.isDragging()) {
            Ray ray = sceneEditor.getMouseRay().orElse(null);
            if (ray != null) {
                hoveredHandle = sizeHandles.hit(ray.startPos(), direction(ray));
                hoveredLimit = hoveredHandle != null ? null : limitHandles.hit(ray.startPos(), direction(ray));
                boolean onHandle = hoveredHandle != null || hoveredLimit != null;
                hoveredJoint = onHandle ? null : constraintDrawer.pick(this::boneWorld, ray.startPos(), direction(ray),
                        hidden, this::jointReach);
                hovered = onHandle || hoveredJoint != null ? null
                        : drawer.pick(this::boneWorld, ray.startPos(), direction(ray), hidden);
            }
        }
        state.setHovered(hovered);
        state.setHoveredConstraint(hoveredJoint);
        drawer.draw(buffers, this::boneWorld, eye, hidden);
        constraintDrawer.draw(buffers, this::boneWorld, hidden);
        drawHandles(buffers);
        drawLimitHandles(buffers);
        if (PhysicsViewOptions.centerOfMass()) {
            drawCentersOfMass(buffers);
        }
        if (PhysicsViewOptions.massLabels()) {
            PhysicsMassLabels.draw(poseStack, buffers, state.asset(), this::boneWorld, this::viewHalfHeight, hidden);
        }
    }

    /** Each size handle a small diamond, over everything: bright when it is the one under the cursor or being dragged. */
    private void drawHandles(MultiBufferSource buffers) {
        List<SizeHandles.Handle> handles = sizeHandles.handles();
        if (handles.isEmpty() || PhysicsViewOptions.bodies() == PhysicsViewOptions.Bodies.HIDDEN) {
            return;
        }
        VertexConsumer lines = buffers.getBuffer(ESRenderTypes.gizmoLines());
        for (SizeHandles.Handle each : handles) {
            Vector3f at = sizeHandles.worldPoint(each);
            if (at == null) {
                continue;
            }
            boolean hot = each.equals(hoveredHandle) || each.equals(sizeHandles.dragging());
            int color = hot ? 0xFFFFFFFF : 0xFF000000 | PhysicsBodyDrawer.SELECTION;
            diamond(lines, at, sizeHandles.size(at) * (hot ? 1.3f : 1f), color);
        }
    }

    /** The joint's limit dots, in the colour of what each turns — swing or twist — bright when under the cursor or held. */
    private void drawLimitHandles(MultiBufferSource buffers) {
        List<LimitHandles.Handle> handles = limitHandles.handles();
        if (handles.isEmpty()) {
            return;
        }
        VertexConsumer lines = buffers.getBuffer(ESRenderTypes.gizmoLines());
        for (LimitHandles.Handle each : handles) {
            Vector3f at = limitHandles.worldPoint(each);
            if (at == null) {
                continue;
            }
            boolean hot = each.equals(hoveredLimit) || each.equals(limitHandles.dragging());
            int rgb = each.kind() == LimitHandles.Kind.SWING1 || each.kind() == LimitHandles.Kind.SWING2
                    ? PhysicsConstraintDrawer.SWING : PhysicsConstraintDrawer.TWIST;
            diamond(lines, at, limitHandles.size(at) * (hot ? 1.3f : 1f), 0xFF000000 | (hot ? 0xFFFFFF : rgb));
        }
    }

    /** UE's Center of Mass: a cross in the world's three axis colours at each body's, larger on the selected. */
    private void drawCentersOfMass(MultiBufferSource buffers) {
        VertexConsumer lines = buffers.getBuffer(ESRenderTypes.xrayLines());
        Set<String> selected = state.selectedBodies();
        for (PhysicsBody body : state.asset().bodies) {
            Matrix4f world = hidden.contains(body.bone) ? null : boneWorld(body.bone);
            if (world == null || body.shapes.isEmpty()) {
                continue;
            }
            Vector3f at = world.transformPosition(PhysicsMassLabels.centerOfMass(body));
            float r = 0.043f * viewHalfHeight(at) * (selected.contains(body.bone) ? 1.6f : 1f);
            int[] colors = {0xFFFF5050, 0xFF50FF50, 0xFF5080FF};
            for (int axis = 0; axis < 3; axis++) {
                Vector3f d = new Vector3f();
                d.setComponent(axis, r);
                Vector3f a = new Vector3f(at).sub(d), b = new Vector3f(at).add(d);
                Vector3f n = new Vector3f(d).normalize();
                lines.addVertex(a.x, a.y, a.z).setColor(colors[axis]).setNormal(n.x, n.y, n.z);
                lines.addVertex(b.x, b.y, b.z).setColor(colors[axis]).setNormal(n.x, n.y, n.z);
            }
        }
    }

    private static void diamond(VertexConsumer out, Vector3f c, float r, int color) {
        Vector3f[] tips = {new Vector3f(r, 0, 0), new Vector3f(-r, 0, 0), new Vector3f(0, r, 0), new Vector3f(0, -r, 0),
                new Vector3f(0, 0, r), new Vector3f(0, 0, -r)};
        int[][] edges = {{0, 2}, {0, 3}, {0, 4}, {0, 5}, {1, 2}, {1, 3}, {1, 4}, {1, 5}, {2, 4}, {4, 3}, {3, 5}, {5, 2}};
        for (int[] edge : edges) {
            Vector3f a = new Vector3f(c).add(tips[edge[0]]), b = new Vector3f(c).add(tips[edge[1]]);
            Vector3f n = new Vector3f(b).sub(a).normalize();
            out.addVertex(a.x, a.y, a.z).setColor(color).setNormal(n.x, n.y, n.z);
            out.addVertex(b.x, b.y, b.z).setColor(color).setNormal(n.x, n.y, n.z);
        }
    }

    /** ⚠️ The direction, not the segment: the mouse ray ends where the depth buffer was hit — the mesh, over the bodies inside it. */
    private static Vector3f direction(Ray ray) {
        return new Vector3f(ray.endPos()).sub(ray.startPos());
    }

    /** How near a joint's marker a click counts, in blocks at the joint: a little more than a size handle on screen. */
    private float jointReach(Vector3f at) {
        return 1.4f * sizeHandles.size(at);
    }

    /** What a click at the ray would pick: a joint's marker first — it is drawn over the bodies — then the shape under it. */
    @Nullable
    private PhysicsSelection pickAt(Ray ray) {
        String joint = constraintDrawer.pick(this::boneWorld, ray.startPos(), direction(ray), hidden, this::jointReach);
        if (joint != null) {
            return new PhysicsSelection.Constraint(joint);
        }
        return drawer.pick(this::boneWorld, ray.startPos(), direction(ray), hidden);
    }

    private void addPicker() {
        SceneEditor sceneEditor = sceneEditor();
        if (sceneEditor != null) {
            sceneEditor.addSceneObject(new Picker());
        }
    }

    /**
     * Takes the viewport's clicks. Shapeless, so the scene offers it every click nothing nearer took — the transform gizmo is
     * asked first. A size handle under the cursor starts its drag; otherwise the shape under it is picked exactly. A click on
     * nothing clears the selection only when it was a click: a press that became a drag was the camera turning (UE clears on
     * a click, not on the press).
     */
    private final class Picker extends SceneObject implements ISceneInteractable {

        @Nullable
        private Vector3f pressedOnNothing;

        @Override
        public boolean onMouseClick(Ray mouseRay) {
            pressedOnNothing = null;
            if (grabHandle(mouseRay)) {
                return true;
            }
            PhysicsSelection picked = pickAt(mouseRay);
            if (picked == null) {
                pressedOnNothing = direction(mouseRay).normalize();
                return false;
            }
            if (UIElement.isCtrlDown() || UIElement.isShiftDown()) {
                state.toggle(picked);
            } else {
                state.select(picked);
            }
            return true;
        }

        @Override
        public void onMouseRelease(Ray mouseRay) {
            Vector3f pressed = pressedOnNothing;
            pressedOnNothing = null;
            if (pressed != null && direction(mouseRay).normalize().dot(pressed) > 0.99999f
                    && !UIElement.isCtrlDown() && !UIElement.isShiftDown()) {
                state.clearSelection();
            }
        }
    }
}
