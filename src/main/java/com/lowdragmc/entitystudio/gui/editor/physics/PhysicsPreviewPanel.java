package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySettings;
import com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimPreviewPanel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RigidBodyEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.view.BoneObjects;
import com.lowdragmc.entitystudio.gui.editor.view.GizmoDragBracket;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewCamera;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu;
import com.lowdragmc.entitystudio.gui.editor.view.TransportBar;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportSnap;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsHandle;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.ISceneInteractable;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.SceneObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.math.ITransform;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.ContactPoints;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * The physics asset editor's viewport: the preview model (the skeleton editor's subject) in its bind pose or playing the
 * preview animation, the bodies over it ({@link PhysicsBodyDrawer}) and the joints ({@link PhysicsConstraintDrawer}), a
 * click picking a joint's marker or else the shape under it exactly ({@link ShapeRay}), the transform gizmo on the
 * selected shapes ({@link ShapeHandle}) or joints ({@link ConstraintHandle}), and handles on one selected shape's sides
 * ({@link SizeHandles}) or one selected joint's limits ({@link LimitHandles}). Every drag is one undo step
 * ({@link GizmoDragBracket}).
 *
 * <p>A real {@link AnimPreviewPanel} running a blueprint of its own — empty but for the preview animation's player — so
 * camera, grid, floor and the rig's instantiation are the ones every viewport here has.
 */
public class PhysicsPreviewPanel extends UIElement {

    private static final int GRAB = 0xFFFF4848;
    private static final int PIN = 0xFF48C8FF;
    private static final int HAND_TARGET = 0xFFFFFFFF;
    private static final int CONTACT = 0xFFFFD040;
    private static final int INSIDE = 0xFFFF3030;
    private static final int VELOCITY = 0xFF48FF98;
    private static final int GHOST = 0x9FD0FF;
    /** How far into something a contact is drawn as inside it — past Box3D's own slop */
    private static final float INSIDE_BY = 0.005f;

    private final PhysicsAssetEditorState state;

    @Nullable
    private final AnimPreviewPanel preview;

    private final AnimationBlueprint previewBlueprint;
    private final CustomGraphModelImpl previewGraph;
    /** The preview blueprint's sequence player while it plays a clip, and the clip */
    @Nullable
    private NodeModel previewPlayer;

    private String playing = "";
    private final PhysicsSimulation simulation;

    @Nullable
    private final SimulationBar simulationBar;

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
    /** What is neither drawn nor picked this frame: those, and with something selected every body off its path */
    private Set<String> hiddenNow = hidden;
    /** The selection's path this frame, by bone ({@link #followSelectionPath}); null while everything shows */
    @Nullable
    private Set<String> path;
    /** The tree the mesh was hidden on, so showing it again reaches the same objects */
    @Nullable
    private ESObject meshHiddenOn;

    @Nullable
    private SizeHandles.Handle hoveredHandle;
    /** With Ctrl held while simulating: the body the hand would take, and the pin a Ctrl + Shift click would let go of */
    @Nullable
    private String handTarget, handPin;
    /** The grab the hand took with the right button, which lets go of it; one taken from code is let go of from code */
    @Nullable
    private PhysicsHandle handGrab;
    /** The gizmo's mode the author last chose — it is dropped every time the gizmo loses its target */
    private TransformGizmo.Mode gizmoMode = TransformGizmo.Mode.TRANSLATE;
    /** Opens and closes a drag's undo step — the view's; nothing until it is set */
    private Runnable beginEdit = () -> {};

    private Consumer<Component> commitEdit = name -> {};
    /** Opens the context menu for a right click that did not turn the camera */
    private Consumer<float[]> onContextMenu = at -> {};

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
        Style.defaultPipeline(
                getLayout(), l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));
        AnimGraph graph = new AnimGraph(true);
        this.previewGraph = (CustomGraphModelImpl) graph.graphModel;
        this.previewBlueprint = new AnimationBlueprint(graph);
        this.previewBlueprint.setPreviewSubject(state.document.previewSubject());
        this.simulation =
                new PhysicsSimulation(state, this::driver, this::setPreviewRate, new PhysicsSimulation.PreviewNode() {
                    @Override
                    public void run(@Nullable RigidBodySettings settings) {
                        runRigidBody(settings);
                    }

                    @Nullable
                    @Override
                    public RigidBodySimulation simulation() {
                        return rigidBody();
                    }

                    @Override
                    public RigidBodySettings settings() {
                        IResourcePath path = assetPath.get();
                        return PreviewRigidBody.settingsFor(
                                state.document.previewSubject(), path == null ? null : path.getPathWithType());
                    }
                });
        // headless guard: the GameTest server constructs views with no client
        if (Minecraft.getInstance() == null) {
            preview = null;
            simulationBar = null;
            return;
        }
        preview = new AnimPreviewPanel(previewBlueprint, false, "es_physics_view_options");
        simulationBar = new SimulationBar(
                simulation,
                animationTransport(),
                () -> !state.document.previewAnimation().isEmpty() && driver() != null);
        preview.layout(l -> l.widthPercent(100).flex(1));
        // the bodies are this editor's to draw, as its Show menu says: the preview's own Rigid Body node, which an RBAN
        // asset simulates in, is no node picked in a graph, so its gizmo is drawn only when the Gizmos menu shows all
        preview.setChainFocus(() -> "");
        preview.setOverlayRenderer(this::drawBodies);
        preview.setAfterFrame(simulation::afterFrame);
        // a rebuilt preview clears every scene object, the picker with them
        preview.setOnDriverBuilt(driver -> addPicker());
        SceneEditor sceneEditor = preview.sceneEditor();
        if (sceneEditor != null) {
            sceneEditor.topBar.addChild(
                    PreviewOptionsMenu.groupedButton("es_physics_show", "es.physics.show", showMenu()));
            Button help = new Button();
            help.setText("?").setOnClick(e -> toggleHelp()).setId("es_physics_help");
            help.style(style -> style.tooltips(Component.translatable("es.physics.help.tips")));
            sceneEditor.topBar.addChild(help);
            sceneEditor.topBar.addChild(ViewportSnap.button("es_physics_snap"));
            // shapes are edited in place: the gizmo the preview turns off for a body to look at is this editor's tool
            sceneEditor.enableTransformGizmo();
            sceneEditor.scene.addChild(new PhysicsViewportOverlay(this::readout, this::stats, this::hints));
            new GizmoDragBracket(sceneEditor).listen(new TimelineHost.GizmoDrag() {
                @Override
                public void began() {
                    handle.begin();
                    constraintHandle.begin();
                    beginEdit.run();
                }

                @Override
                public void ended() {
                    handle.end();
                    constraintHandle.end();
                    commitEdit.accept(Component.translatable("es.physics.edit.transform"));
                }
            });
            watchRightClick(sceneEditor);
            // a handle under the cursor takes the press before the transform gizmo: the scene asks the gizmo first,
            // and its arrows and ring cross a joint's limit dots — the dot drawn hot, the press moving the joint.
            // After the bracket's own capture listener, so the drag is still one undo step.
            sceneEditor.addEventListener(
                    UIEvents.MOUSE_DOWN,
                    e -> {
                        Ray ray = e.button == 0 && e.target == sceneEditor.scene
                                ? sceneEditor.getMouseRay().orElse(null)
                                : null;
                        if (ray != null && grabHandle(ray)) {
                            e.stopPropagation();
                        }
                    },
                    true);
            sceneEditor.addEventListener(
                    UIEvents.MOUSE_UP,
                    e -> {
                        if (e.button == 0 && (sizeHandles.isDragging() || limitHandles.isDragging())) {
                            endCustomHandleDrag();
                        }
                    },
                    true);
            listenForHand(sceneEditor);
        }
        addChild(preview);
        addChild(simulationBar);
        addEventListener(UIEvents.TICK, e -> tick());
    }

    private void setPreviewRate(float rate) {
        if (preview != null) {
            preview.setPlayRate(rate);
        }
    }

    /** The preview animation's transport while nothing simulates: the blueprint preview's own, at the simulation's rate. */
    private TransportBar.Target animationTransport() {
        TransportBar.Target own = preview.transport();
        return new TransportBar.Target() {
            @Override
            public boolean isPlaying() {
                return own.isPlaying();
            }

            @Override
            public void play() {
                own.play();
            }

            @Override
            public void pause() {
                own.pause();
            }

            @Override
            public void toStart() {
                own.toStart();
            }

            @Override
            public float playRate() {
                return simulation.rate();
            }

            @Override
            public void setPlayRate(float rate) {
                simulation.setRate(rate);
            }
        };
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
        String animation = state.document.previewAnimation();
        if (!animation.equals(playing)) {
            playing = animation;
            play(animation);
        }
        ESObject root = previewRoot();
        boolean hideMesh = !PhysicsViewOptions.meshShown(state.isSimulating());
        if (meshHiddenOn != null && (meshHiddenOn != root || !hideMesh)) {
            EditorVisibility.setHidden(meshHiddenOn, false);
            meshHiddenOn = null;
        }
        if (hideMesh && root != null && meshHiddenOn == null) {
            EditorVisibility.setHidden(root, true);
            meshHiddenOn = root;
        }
        // started by the key's press (the view's, which a text field keeps), ended by the key no longer being down
        if (simulation.isPullingBack() && !UIElement.isKeyDown(GLFW.GLFW_KEY_B)) {
            simulation.setPullingBack(false);
        }
        if (simulationBar != null) {
            simulationBar.follow();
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
        Object target = !state.writable
                ? null
                : handle.hasTarget() ? handle : constraintHandle.hasTarget() ? constraintHandle : null;
        Object current = gizmo.getTargetTransform();
        boolean ours = current == handle || current == constraintHandle;
        if (target != null && current != target) {
            sceneEditor.setTransformGizmoTarget((ITransform) target);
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
        return target == constraintHandle && gizmoMode == TransformGizmo.Mode.SCALE
                ? TransformGizmo.Mode.TRANSLATE
                : gizmoMode;
    }

    /** W, E and R (UE's): move, turn, resize. */
    public void setGizmoMode(TransformGizmo.Mode mode) {
        gizmoMode = mode;
        SceneEditor sceneEditor = sceneEditor();
        Object current =
                sceneEditor == null ? null : sceneEditor.getTransformGizmo().getTargetTransform();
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
            resized = false;
            limited = false;
            beginEdit.run();
            sizeHandles.begin(grabbed, ray.startPos(), direction(ray));
            return true;
        }
        LimitHandles.Handle limit = limitHandles.hit(ray.startPos(), direction(ray));
        if (limit != null) {
            resized = false;
            limited = false;
            beginEdit.run();
            limitHandles.begin(limit);
            return true;
        }
        return false;
    }

    private void endCustomHandleDrag() {
        sizeHandles.end();
        limitHandles.end();
        String name = limited ? "es.physics.edit.limit" : "es.physics.edit.resize";
        commitEdit.accept(Component.translatable(name));
    }

    /**
     * UE's hand while simulating ({@code PhysicsAssetSimInteraction.cpp}): Ctrl and a press are the hand's, before the camera,
     * the gizmo and the picker — LDLib2 asks the capture listeners added last first, and these are. Ctrl + left pokes, Ctrl
     * + right holds on a spring while it is down, the wheel pushing the hold away or pulling it near (UE); Ctrl + Shift +
     * left pins a body where it is or lets it go (ours).
     */
    private void listenForHand(SceneEditor sceneEditor) {
        sceneEditor.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.target != sceneEditor.scene || !simulation.isRunning() || !e.isCtrlDown() || e.button > 1) {
                        return;
                    }
                    Ray ray = sceneEditor.getMouseRay().orElse(null);
                    if (ray != null) {
                        hand(ray, e.button, e.isShiftDown());
                    }
                    e.stopImmediatePropagation();
                },
                true);
        sceneEditor.addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    if (e.button == 1 && handHolds()) {
                        simulation.releaseGrab();
                        e.stopImmediatePropagation();
                    }
                },
                true);
        sceneEditor.addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    Ray ray = handHolds() && e.deltaY != 0
                            ? sceneEditor.getMouseRay().orElse(null)
                            : null;
                    if (ray != null) {
                        simulation.pushGrab(
                                e.deltaY > 0 ? 1 : -1,
                                ray.startPos(),
                                direction(ray).normalize());
                        e.stopImmediatePropagation();
                    }
                },
                true);
    }

    /** What the hand does with the body under the ray, if it is within reach — nothing while looking back: that is only a picture. */
    private void hand(Ray ray, int button, boolean shift) {
        if (simulation.reviewing() != null) {
            return;
        }
        Vector3f direction = direction(ray).normalize();
        if (button == 0 && shift) {
            String pinned = pinUnder(ray.startPos(), direction);
            if (pinned != null) {
                simulation.togglePin(pinned);
                return;
            }
        }
        PhysicsBodyDrawer.Hit hit = handHit(ray, direction);
        if (hit == null) {
            return;
        }
        Vector3f start = ray.startPos();
        String bone = hit.shape().bone();
        Vector3d at = new Vector3d(direction).mul(hit.t()).add(start.x, start.y, start.z);
        if (button == 1) {
            simulation.grab(bone, at, direction, Math.max(0, fromEye(ray, direction, hit.t())));
            handGrab = simulation.grabHandle();
        } else if (shift) {
            simulation.togglePin(bone);
        } else {
            simulation.poke(bone, at, direction);
        }
    }

    private boolean handHolds() {
        return simulation.isGrabbing() && simulation.grabHandle() == handGrab;
    }

    /**
     * The body the hand takes under the ray, within reach. Ours: it looks past the bodies following the animation — UE's hand
     * stops at the first body, and a thigh in front of a skirt panel took the click and did nothing with it.
     */
    @Nullable
    private PhysicsBodyDrawer.Hit handHit(Ray ray, Vector3f direction) {
        PhysicsBodyDrawer.Hit hit = drawer.hit(this::boneWorld, ray.startPos(), direction, notSimulating());
        return hit == null || fromEye(ray, direction, hit.t()) > PhysicsSimulation.OPTIONS.interactionDistance
                ? null
                : hit;
    }

    /** How far from the eye, not from the ray's start: an orthographic ray starts 256 blocks back. */
    private float fromEye(Ray ray, Vector3f direction, float t) {
        SceneEditor sceneEditor = sceneEditor();
        var renderer = sceneEditor == null ? null : sceneEditor.scene.getRenderer();
        return renderer == null
                ? t
                : t
                        - Math.max(
                                0,
                                new Vector3f(renderer.getEyePos())
                                        .sub(ray.startPos())
                                        .dot(direction));
    }

    /** The bodies following the animation now, by bone: the hand looks past them. */
    private Set<String> notSimulating() {
        // nor what is not drawn
        Set<String> out = new HashSet<>(hiddenNow);
        boolean running = simulation.withBodies(bodies -> {
            for (int i = 0; i < bodies.bodyCount(); i++) {
                if (!bodies.isSimulating(i)) {
                    out.add(bodies.bodySource(i).bone);
                }
            }
        });
        return running ? out : hiddenNow;
    }

    /** The pin whose mark the ray passes through, nearest first — let go of whatever body is in front of it. */
    @Nullable
    private String pinUnder(Vector3f origin, Vector3f direction) {
        String[] best = {null};
        float[] nearest = {Float.MAX_VALUE};
        float partial = simulation.partialTick();
        simulation.withBodies(bodies -> {
            for (String bone : simulation.pinned()) {
                if (hiddenNow.contains(bone)) {
                    continue;
                }
                PhysicsHandle pin = simulation.pin(bone);
                Vector3d held = pin == null ? null : pin.heldPoint(partial, new Vector3d());
                if (held == null) {
                    continue;
                }
                Vector3f at = new Vector3f((float) held.x, (float) held.y, (float) held.z);
                Vector3f to = new Vector3f(at).sub(origin);
                float along = to.dot(direction);
                // within the diamond drawn there and a little more, as much of the screen however far away
                if (along > 0
                        && along < nearest[0]
                        && to.sub(new Vector3f(direction).mul(along)).length() <= sizeHandles.size(at) * 2) {
                    nearest[0] = along;
                    best[0] = bone;
                }
            }
        });
        return best[0];
    }

    /**
     * A right click that let go without turning the camera is a request for the menu (UE); one that turned it was the camera.
     * The scene editor takes the right button for flying, so the press and the release are watched from outside it.
     */
    private void watchRightClick(SceneEditor sceneEditor) {
        Vector3f[] pressed = new Vector3f[1];
        sceneEditor.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    var renderer = sceneEditor.scene.getRenderer();
                    pressed[0] = e.button == 1 && e.target == sceneEditor.scene && renderer != null
                            ? new Vector3f(renderer.getLookAt())
                                    .sub(renderer.getEyePos())
                                    .normalize()
                                    .add(renderer.getEyePos())
                            : null;
                },
                true);
        sceneEditor.addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    var renderer = sceneEditor.scene.getRenderer();
                    Vector3f before = pressed[0];
                    pressed[0] = null;
                    if (e.button != 1 || before == null || renderer == null) {
                        return;
                    }
                    Vector3f now = new Vector3f(renderer.getLookAt())
                            .sub(renderer.getEyePos())
                            .normalize()
                            .add(renderer.getEyePos());
                    if (now.distance(before) < 1e-4f) {
                        Ray ray = sceneEditor.getMouseRay().orElse(null);
                        PhysicsSelection under = ray == null ? null : pickAt(ray);
                        if (under != null && !state.isSelected(under)) {
                            state.select(under);
                        }
                        onContextMenu.accept(new float[] {e.x, e.y});
                    }
                },
                true);
    }

    /** The "Show" menu — UE's Physics Rendering: how bodies are drawn, the mesh, the x-ray, the colours. */
    private static List<PreviewOptionsMenu.Group> showMenu() {
        List<PreviewOptionsMenu.Option> bodies = new ArrayList<>();
        for (PhysicsViewOptions.Bodies mode : PhysicsViewOptions.Bodies.values()) {
            bodies.add(new PreviewOptionsMenu.Option(
                    "es.physics.show.bodies." + mode.name().toLowerCase(Locale.ROOT),
                    () -> PhysicsViewOptions.bodies() == mode,
                    on -> PhysicsViewOptions.setBodies(mode)));
        }
        bodies.add(new PreviewOptionsMenu.Option(
                "es.physics.show.selection_path",
                PhysicsViewOptions::selectionPathOnly,
                PhysicsViewOptions::setSelectionPathOnly));
        List<PreviewOptionsMenu.Option> colors = new ArrayList<>();
        for (PhysicsViewOptions.ColorBy colorBy : PhysicsViewOptions.ColorBy.values()) {
            colors.add(new PreviewOptionsMenu.Option(
                    "es.physics.show.color." + colorBy.name().toLowerCase(Locale.ROOT),
                    () -> PhysicsViewOptions.colorBy() == colorBy,
                    on -> PhysicsViewOptions.setColorBy(colorBy)));
        }
        List<PreviewOptionsMenu.Option> constraints = new ArrayList<>();
        for (PhysicsViewOptions.Constraints mode : PhysicsViewOptions.Constraints.values()) {
            constraints.add(new PreviewOptionsMenu.Option(
                    "es.physics.show.constraints." + mode.name().toLowerCase(Locale.ROOT),
                    () -> PhysicsViewOptions.constraints() == mode,
                    on -> PhysicsViewOptions.setConstraints(mode)));
        }
        constraints.add(new PreviewOptionsMenu.Option(
                "es.physics.show.constraints.selected_only",
                PhysicsViewOptions::constraintsSelectedOnly,
                PhysicsViewOptions::setConstraintsSelectedOnly));
        constraints.add(new PreviewOptionsMenu.Option(
                "es.physics.show.constraints.as_points",
                PhysicsViewOptions::constraintsAsPoints,
                PhysicsViewOptions::setConstraintsAsPoints));
        constraints.add(new PreviewOptionsMenu.Option(
                "es.physics.show.constraints.violated",
                PhysicsViewOptions::violatedLimits,
                PhysicsViewOptions::setViolatedLimits));
        List<PreviewOptionsMenu.Option> scales = new ArrayList<>();
        for (float scale : PhysicsViewOptions.CONSTRAINT_SCALES) {
            String key = "es.physics.show.constraint_scale." + (scale < 1 ? "half" : Integer.toString((int) scale));
            scales.add(new PreviewOptionsMenu.Option(
                    key,
                    () -> PhysicsViewOptions.constraintScale() == scale,
                    on -> PhysicsViewOptions.setConstraintScale(scale)));
        }
        List<PreviewOptionsMenu.Option> mesh = List.of(
                new PreviewOptionsMenu.Option(
                        "es.physics.show.mesh", PhysicsViewOptions::meshShown, PhysicsViewOptions::setMeshShown),
                new PreviewOptionsMenu.Option(
                        "es.physics.show.xray", PhysicsViewOptions::xray, PhysicsViewOptions::setXray),
                new PreviewOptionsMenu.Option(
                        "es.physics.show.mass_labels",
                        PhysicsViewOptions::massLabels,
                        PhysicsViewOptions::setMassLabels),
                new PreviewOptionsMenu.Option(
                        "es.physics.show.center_of_mass",
                        PhysicsViewOptions::centerOfMass,
                        PhysicsViewOptions::setCenterOfMass),
                new PreviewOptionsMenu.Option(
                        "es.physics.show.counts", PhysicsViewOptions::counts, PhysicsViewOptions::setCounts));
        // UE keeps a second set of view modes for while it simulates (EditorOptions' Simulation*ViewMode); ours add
        // what the simulation is doing
        List<PreviewOptionsMenu.Option> simulatingBodies = new ArrayList<>();
        for (PhysicsViewOptions.Bodies mode : PhysicsViewOptions.Bodies.values()) {
            simulatingBodies.add(new PreviewOptionsMenu.Option(
                    "es.physics.show.bodies." + mode.name().toLowerCase(Locale.ROOT),
                    () -> PhysicsViewOptions.bodies(true) == mode,
                    on -> PhysicsViewOptions.setBodies(true, mode)));
        }
        List<PreviewOptionsMenu.Option> simulatingConstraints = new ArrayList<>();
        for (PhysicsViewOptions.Constraints mode : PhysicsViewOptions.Constraints.values()) {
            simulatingConstraints.add(new PreviewOptionsMenu.Option(
                    "es.physics.show.constraints." + mode.name().toLowerCase(Locale.ROOT),
                    () -> PhysicsViewOptions.constraints(true) == mode,
                    on -> PhysicsViewOptions.setConstraints(true, mode)));
        }
        List<PreviewOptionsMenu.Option> simulating = List.of(
                new PreviewOptionsMenu.Option(
                        "es.physics.show.mesh",
                        () -> PhysicsViewOptions.meshShown(true),
                        on -> PhysicsViewOptions.setMeshShown(true, on)),
                new PreviewOptionsMenu.Option(
                        "es.physics.show.center_of_mass",
                        () -> PhysicsViewOptions.centerOfMass(true),
                        on -> PhysicsViewOptions.setCenterOfMass(true, on)),
                new PreviewOptionsMenu.Option(
                        "es.physics.show.contacts", PhysicsViewOptions::contacts, PhysicsViewOptions::setContacts),
                new PreviewOptionsMenu.Option(
                        "es.physics.show.velocities",
                        PhysicsViewOptions::velocities,
                        PhysicsViewOptions::setVelocities),
                new PreviewOptionsMenu.Option(
                        "es.physics.show.animation_target",
                        PhysicsViewOptions::animationTarget,
                        PhysicsViewOptions::setAnimationTarget));
        return List.of(
                new PreviewOptionsMenu.Group("es.physics.show.bodies", bodies),
                new PreviewOptionsMenu.Group("es.physics.show.color", colors),
                new PreviewOptionsMenu.Group("es.physics.show.constraints", constraints),
                new PreviewOptionsMenu.Group("es.physics.show.constraint_scale", scales),
                new PreviewOptionsMenu.Group("es.physics.show.model", mesh),
                new PreviewOptionsMenu.Group("es.physics.show.simulating.bodies", simulatingBodies),
                new PreviewOptionsMenu.Group("es.physics.show.simulating.constraints", simulatingConstraints),
                new PreviewOptionsMenu.Group("es.physics.show.simulating", simulating));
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
        ESObject object = boneObjects.get(driver.bones(), shown.indexOf(bone), root);
        // copied: localToWorld hands back a matrix the transform reuses
        return object == null ? null : new Matrix4f(object.transform().localToWorld());
    }

    /** The drawing and picking ask for every body's and joint's bones each frame */
    private final BoneObjects boneObjects = new BoneObjects();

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
        simulation.stop();
        drawer.release();
        constraintDrawer.release();
        if (meshHiddenOn != null) {
            EditorVisibility.setHidden(meshHiddenOn, false);
            meshHiddenOn = null;
        }
        if (preview != null) {
            preview.dispose();
        }
    }

    /** The preview model's simulation — UE's Simulate. */
    public PhysicsSimulation simulation() {
        return simulation;
    }

    /**
     * UE's preview animation: one sequence player into the preview blueprint's output, looping; with none, nothing but the
     * output — the reference pose. A sequence player with no clip does not compile, so it is there only with one. While
     * an RBAN asset simulates, the Rigid Body node between them ({@link #runRigidBody}).
     */
    private void play(String clipRef) {
        playing = clipRef;
        rebuildPreviewGraph();
    }

    /**
     * UE's editor preview instance's Rigid Body node, between the preview animation and the output, on {@code settings};
     * none for null. Its asset is the pose source's — the one being edited ({@code PhysicsSimulation}).
     */
    private void runRigidBody(@Nullable RigidBodySettings settings) {
        rigidBodySettings = settings;
        rebuildPreviewGraph();
    }

    @Nullable
    private RigidBodySettings rigidBodySettings;

    @Nullable
    private NodeModel previewRigidBody;

    /** The preview graph made again from what it is to hold: wires into the output are one, so each node goes first. */
    private void rebuildPreviewGraph() {
        for (NodeModel node : new NodeModel[] {previewPlayer, previewRigidBody}) {
            if (node != null) {
                previewGraph.deleteNode(node, true, false);
            }
        }
        previewPlayer = null;
        previewRigidBody = null;
        NodeModel output = GraphAuthoring.require(previewGraph, OutputPoseEditorNode.class);
        NodeModel into = output;
        String port = "result";
        if (rigidBodySettings != null) {
            previewRigidBody = GraphAuthoring.addNode(previewGraph, RigidBodyEditorNode.class);
            PreviewRigidBody.write(rigidBodySettings, previewRigidBody);
            GraphAuthoring.wire(previewGraph, previewRigidBody, "pose", output, "result");
            into = previewRigidBody;
            port = "source";
        }
        if (!playing.isEmpty()) {
            previewPlayer = GraphAuthoring.addNode(previewGraph, SequencePlayerEditorNode.class);
            GraphAuthoring.setOption(previewPlayer, "clip", playing);
            GraphAuthoring.setOption(previewPlayer, "loop", SequencePlayerEditorNode.LOOP_FORCED);
            GraphAuthoring.wire(previewGraph, previewPlayer, "pose", into, port);
        }
        // taken now: an edit of the graph reaches the driver only once in 20 frames, and a Rigid Body node left
        // running that long after Stop makes its bodies again from the saved asset
        AnimationBlueprintComponent driver = driver();
        if (driver != null) {
            driver.invalidate();
        }
    }

    /** The preview's Rigid Body node's simulation, or null while none runs or before it is first evaluated. */
    @Nullable
    private RigidBodySimulation rigidBody() {
        AnimationBlueprintComponent driver = driver();
        // a node left in the graph a frame after Stop is not the simulation's
        AnimGraphInstance instance = driver == null || previewRigidBody == null ? null : driver.instance();
        if (instance == null) {
            return null;
        }
        for (RigidBodyNode node : instance.nodesOf(RigidBodyNode.class)) {
            if (node.solver(instance) instanceof RigidBodySimulation running) {
                return running;
            }
        }
        return null;
    }

    private Supplier<@Nullable IResourcePath> assetPath = () -> null;

    /** Where the asset being edited is: what the preview prefab's blueprint names it by. */
    public PhysicsPreviewPanel setAssetPath(Supplier<@Nullable IResourcePath> assetPath) {
        this.assetPath = assetPath;
        return this;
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
            PhysicsConstraintDrawer.Frames frames =
                    constraint == null ? null : PhysicsConstraintDrawer.frames(constraint, this::boneWorld);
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
        boolean scaling = sceneEditor != null
                && sceneEditor.getTransformGizmo().isDragging()
                && sceneEditor.getTransformGizmoMode() == TransformGizmo.Mode.SCALE;
        PhysicsSelection.Shape key = dragging != null
                ? dragging.shape()
                : scaling && !state.selectedShapes().isEmpty()
                        ? state.selectedShapes().getLast()
                        : null;
        PhysicsBody body = key == null ? null : state.asset().body(key.bone());
        if (body == null || key.index() >= body.shapes.size()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        if (dragging != null) {
            PhysicsShape shape = body.shapes.get(key.index());
            lines.add(
                    switch (dragging.measure()) {
                        case RADIUS ->
                            Component.translatable("es.physics.shape.radius").getString()
                                    + String.format(Locale.ROOT, " %.3f", shape.radius);
                        case LENGTH ->
                            Component.translatable("es.physics.readout.length").getString()
                                    + String.format(
                                            Locale.ROOT,
                                            " %.3f",
                                            shape.kind == PhysicsShape.Kind.TAPERED_CAPSULE
                                                    ? 2 * shape.halfHeight + shape.radius + shape.bottomRadius
                                                    : 2 * (shape.halfHeight + shape.radius));
                        case EXTENT ->
                            Component.translatable("es.physics.readout.size").getString()
                                    + String.format(Locale.ROOT, " %.3f", 2 * shape.halfExtents.get(dragging.axis()));
                        case TOP_RADIUS ->
                            Component.translatable("es.physics.shape.top_radius")
                                            .getString()
                                    + String.format(Locale.ROOT, " %.3f", shape.radius);
                        case BOTTOM_RADIUS ->
                            Component.translatable("es.physics.shape.bottom_radius")
                                            .getString()
                                    + String.format(Locale.ROOT, " %.3f", shape.bottomRadius);
                        case WIDTH ->
                            Component.translatable("es.physics.shape.half_width")
                                            .getString()
                                    + String.format(Locale.ROOT, " %.3f", shape.halfWidth);
                    });
        }
        lines.add(Component.translatable("es.physics.readout.mass", PhysicsMasses.format(PhysicsMasses.of(body)))
                .getString());
        return lines;
    }

    /**
     * A joint's: the limit its dot is setting while one is dragged, and while the gizmo is on joints UE's hint of which frame
     * a drag moves (its edit mode's {@code DrawHUD}).
     */
    private List<String> jointReadout() {
        LimitHandles.Handle dragging = limitHandles.dragging();
        if (dragging != null) {
            var constraint = state.asset().constraint(dragging.constraint());
            if (constraint == null) {
                return List.of();
            }
            var p = state.shownProfile(constraint);
            return List.of(
                    switch (dragging.kind()) {
                        case SWING1 ->
                            Component.translatable("es.physics.readout.swing1", fmt(p.swing1Limit))
                                    .getString();
                        case SWING2 ->
                            Component.translatable("es.physics.readout.swing2", fmt(p.swing2Limit))
                                    .getString();
                        case TWIST_LOWER, TWIST_UPPER ->
                            Component.translatable(
                                            "es.physics.readout.twist", fmt(p.lowerTwistLimit), fmt(p.upperTwistLimit))
                                    .getString();
                    });
        }
        SceneEditor sceneEditor = sceneEditor();
        if (sceneEditor != null
                && sceneEditor.getTransformGizmo().getTargetTransform() == constraintHandle
                && sceneEditor.getTransformGizmo().getMode() != TransformGizmo.Mode.NONE) {
            return List.of(Component.translatable("es.physics.readout.joint_moves."
                            + constraintHandle.moves().name().toLowerCase(Locale.ROOT))
                    .getString());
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
        List<String> lines = new ArrayList<>(statsLines);
        if (simulation.isRunning()) {
            lines.add(Component.translatable(
                            "es.physics.stats.step_ms", String.format(Locale.ROOT, "%.2f", simulation.stepMillis()))
                    .getString());
        }
        // the Physics Asset page lists them; seen here whatever is selected
        int warned = warnings().size();
        if (warned > 0) {
            lines.add("§e"
                    + PhysicsText.counted("es.physics.stats.warnings", warned).getString());
        }
        return lines;
    }

    private List<PhysicsWarnings.Warning> warnings = List.of();
    private int warningsVersion = -1;

    @Nullable
    private Skeleton warningsRig;

    /** What may shake or fly apart, found again only when the asset or the rig shown changes: overlaps cost a pass. */
    List<PhysicsWarnings.Warning> warnings() {
        Skeleton rig = previewedSkeleton();
        if (warningsVersion != state.document.version() || warningsRig != rig) {
            warningsVersion = state.document.version();
            warningsRig = rig;
            warnings = PhysicsWarnings.of(state.asset(), rig, PhysicsMasses::of);
        }
        return warnings;
    }

    private int statsVersion = -1;
    private List<String> statsLines = List.of();

    /**
     * While simulating, what the hand can do — in a corner, as Blender writes a tool's keys in its status bar — and for a few
     * seconds a notice, as UE's toasts (a Mirror that found nothing across).
     */
    private List<String> hints() {
        List<String> lines = new ArrayList<>();
        // yellow (the font's colour code): what is on, or just happened
        if (PhysicsViewOptions.symmetry()) {
            lines.add("§e"
                    + Component.translatable(
                                    previewedSkeleton() != null
                                            ? "es.physics.symmetry.badge"
                                            : "es.physics.symmetry.badge_no_model")
                            .getString());
        }
        if (System.currentTimeMillis() < noticeUntil) {
            notice.forEach(line -> lines.add("§e" + line));
        }
        if (helpShown) {
            for (int i = 1; i <= HELP_LINES; i++) {
                lines.add(Component.translatable("es.physics.help." + i).getString());
            }
            return lines;
        }
        if (simulation.isRunning()) {
            lines.add(Component.translatable("es.physics.simulate.hint.hand").getString());
            lines.add(Component.translatable("es.physics.simulate.hint.more").getString());
        }
        return lines;
    }

    private List<String> notice = List.of();
    private long noticeUntil;
    /** Ours: the editor's keys in the corner, F1 or the viewport's ? */
    private static final int HELP_LINES = 16;

    private boolean helpShown;

    public void toggleHelp() {
        helpShown = !helpShown;
    }

    public boolean helpShown() {
        return helpShown;
    }

    /** {@code lines} in the viewport's corner for a few seconds. */
    public void notice(List<Component> lines) {
        notice = lines.stream().map(Component::getString).toList();
        noticeUntil = System.currentTimeMillis() + 6000;
    }

    // ------------------------------------------------------------------ drawing and picking

    /** The view's half height in blocks at a point — LDLib2's, right under both projections; what on-screen sizes go by. */
    private float viewHalfHeight(Vector3f at) {
        SceneEditor sceneEditor = sceneEditor();
        var renderer = sceneEditor == null ? null : sceneEditor.scene.getRenderer();
        return renderer == null
                ? 1f
                : Math.max(
                        1e-4f, renderer.getViewHalfHeight(renderer.getEyePos().distance(at)));
    }

    private void drawBodies(PoseStack poseStack, MultiBufferSource buffers) {
        SceneEditor sceneEditor = sceneEditor();
        var renderer = sceneEditor == null ? null : sceneEditor.scene.getRenderer();
        if (renderer == null) {
            return;
        }
        // An orthographic camera sits a tenth of a block from what it looks at:
        // sorting and lighting from there would be from inside the model. Every ray is parallel then,
        // so a point far back along the view stands in for the eye.
        Vector3f eye = new Vector3f(renderer.getEyePos());
        if (renderer.isOrtho()) {
            Vector3f view = new Vector3f(renderer.getLookAt()).sub(eye);
            if (view.lengthSquared() > 1e-9f) {
                eye.set(renderer.getLookAt()).sub(view.normalize().mul(1000));
            }
        }
        followSelectionPath();
        // a drag let go of outside the viewport sends its release elsewhere: the button is up, so it is over
        if ((sizeHandles.isDragging() || limitHandles.isDragging()) && !isMouseDown(0)) {
            endCustomHandleDrag();
        }
        // A handle follows the cursor every frame, as the transform gizmo does: a drag event's ray is the frame
        // before's, so a drag driven by the events alone lags a frame, and one that stops moving never catches up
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
        // the grab too, and let go of with the button wherever that was
        if (handHolds()) {
            Ray ray = isMouseDown(1) ? sceneEditor.getMouseRay().orElse(null) : null;
            if (ray == null) {
                simulation.releaseGrab();
            } else {
                simulation.dragGrab(ray.startPos(), direction(ray).normalize());
            }
        }
        // what is under the cursor, worked out where the frame is drawn so it keeps up with the mouse
        PhysicsSelection.Shape hovered = null;
        String hoveredJoint = null;
        hoveredHandle = null;
        hoveredLimit = null;
        handTarget = null;
        handPin = null;
        // Ctrl held while simulating: the hand's, and what it would take shown before the click
        boolean hand = simulation.isRunning()
                && simulation.reviewing() == null
                && UIElement.isCtrlDown()
                && sceneEditor.scene.isHover()
                && !simulation.isGrabbing();
        if (hand) {
            Ray ray = sceneEditor.getMouseRay().orElse(null);
            if (ray != null) {
                Vector3f direction = direction(ray).normalize();
                handPin = UIElement.isShiftDown() ? pinUnder(ray.startPos(), direction) : null;
                PhysicsBodyDrawer.Hit hit = handPin == null ? handHit(ray, direction) : null;
                handTarget = hit == null ? null : hit.shape().bone();
            }
        } else if (sceneEditor.scene.isHover()
                && !sceneEditor.getTransformGizmo().isDragging()
                && !sizeHandles.isDragging()
                && !limitHandles.isDragging()) {
            Ray ray = sceneEditor.getMouseRay().orElse(null);
            if (ray != null) {
                hoveredHandle = sizeHandles.hit(ray.startPos(), direction(ray));
                hoveredLimit = hoveredHandle != null ? null : limitHandles.hit(ray.startPos(), direction(ray));
                boolean onHandle = hoveredHandle != null || hoveredLimit != null;
                hoveredJoint = onHandle
                        ? null
                        : constraintDrawer.pick(
                                this::boneWorld, ray.startPos(), direction(ray), hiddenNow, path, this::jointReach);
                hovered = onHandle || hoveredJoint != null
                        ? null
                        : drawer.pick(this::boneWorld, ray.startPos(), direction(ray), hiddenNow);
            }
        }
        state.setHovered(hovered);
        state.setHoveredConstraint(hoveredJoint);
        drawer.draw(buffers, this::boneWorld, eye, hiddenNow);
        if (handTarget != null) {
            drawer.drawTarget(buffers, this::boneWorld, eye, handTarget, UIElement.isShiftDown() ? PIN : HAND_TARGET);
        }
        constraintDrawer.draw(buffers, this::boneWorld, hiddenNow, path);
        drawHandles(buffers);
        drawLimitHandles(buffers);
        drawHand(buffers);
        drawSimulation(buffers, eye);
        if (PhysicsViewOptions.centerOfMass(state.isSimulating())) {
            drawCentersOfMass(buffers);
        }
        if (PhysicsViewOptions.massLabels()) {
            PhysicsMassLabels.draw(poseStack, buffers, state.asset(), this::boneWorld, this::viewHalfHeight, hiddenNow);
        }
    }

    /** Each size handle a small diamond, over everything: bright when it is the one under the cursor or being dragged. */
    private void drawHandles(MultiBufferSource buffers) {
        List<SizeHandles.Handle> handles = sizeHandles.handles();
        if (handles.isEmpty() || PhysicsViewOptions.bodies(state.isSimulating()) == PhysicsViewOptions.Bodies.HIDDEN) {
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
                    ? PhysicsConstraintDrawer.SWING
                    : PhysicsConstraintDrawer.TWIST;
            diamond(lines, at, limitHandles.size(at) * (hot ? 1.3f : 1f), 0xFF000000 | (hot ? 0xFFFFFF : rgb));
        }
    }

    /**
     * The hand's marks, over everything: a grab's line from the point held to where it is pulled, that point a red diamond
     * (UE draws a red point there), and each pinned body's a blue one.
     */
    private void drawHand(MultiBufferSource buffers) {
        if (simulation.isRunning()) {
            simulation.withBodies(bodies -> drawHand(buffers, simulation.partialTick()));
        }
    }

    private void drawHand(MultiBufferSource buffers, float partial) {
        VertexConsumer lines = buffers.getBuffer(ESRenderTypes.gizmoLines());
        PhysicsHandle grab = simulation.grabHandle();
        if (grab != null) {
            Vector3d target = grab.targetLocation(new Vector3d());
            Vector3f to = new Vector3f((float) target.x, (float) target.y, (float) target.z);
            Vector3d held = grab.heldPoint(partial, new Vector3d());
            if (held != null) {
                Vector3f from = new Vector3f((float) held.x, (float) held.y, (float) held.z);
                Vector3f n = new Vector3f(to).sub(from);
                if (n.lengthSquared() > 1e-10f) {
                    n.normalize();
                    lines.addVertex(from.x, from.y, from.z).setColor(GRAB).setNormal(n.x, n.y, n.z);
                    lines.addVertex(to.x, to.y, to.z).setColor(GRAB).setNormal(n.x, n.y, n.z);
                }
            }
            diamond(lines, to, sizeHandles.size(to), GRAB);
        }
        for (String bone : simulation.pinned()) {
            // a pin on a body not drawn is not drawn either: it could not be clicked
            PhysicsHandle pin = hiddenNow.contains(bone) ? null : simulation.pin(bone);
            Vector3d held = pin == null ? null : pin.heldPoint(partial, new Vector3d());
            if (held != null) {
                Vector3f at = new Vector3f((float) held.x, (float) held.y, (float) held.z);
                // the one a Ctrl + Shift click would let go of: bigger and white
                boolean letGo = bone.equals(handPin);
                diamond(lines, at, sizeHandles.size(at) * (letGo ? 1.8f : 1.2f), letGo ? HAND_TARGET : PIN);
            }
        }
    }

    /**
     * Ours, while simulating live (the Show menu's Simulating group): where each body touches something — a cross, red where
     * it is inside, its normal a short line; how fast each simulated body goes — an arrow a tenth of a second long; and the
     * animation's target — every body where the animation has it, faint.
     */
    private void drawSimulation(MultiBufferSource buffers, Vector3f eye) {
        AnimationBlueprintComponent driver = driver();
        if (driver == null || simulation.reviewing() != null || !simulation.isRunning()) {
            return;
        }
        simulation.withBodies(running -> drawSimulation(buffers, eye, driver, running));
    }

    private void drawSimulation(
            MultiBufferSource buffers, Vector3f eye, AnimationBlueprintComponent driver, PhysicsAssetInstance running) {
        VertexConsumer lines = buffers.getBuffer(ESRenderTypes.xrayLines());
        Vector3d center = new Vector3d();
        if (PhysicsViewOptions.contacts()) {
            ContactPoints points = new ContactPoints();
            Vector3f anchor = new Vector3f(), normal = new Vector3f();
            for (int i = 0; i < running.bodyCount(); i++) {
                if (hiddenNow.contains(running.bodySource(i).bone)) {
                    continue;
                }
                Body body = running.body(i);
                int count = body.contactPoints(points);
                body.worldCenter(center);
                for (int p = 0; p < count; p++) {
                    points.anchor(p, anchor);
                    Vector3f at = new Vector3f((float) center.x, (float) center.y, (float) center.z).add(anchor);
                    int color = points.separation(p) < -INSIDE_BY ? INSIDE : CONTACT;
                    float r = 0.5f * sizeHandles.size(at);
                    cross(lines, at, r, color);
                    line(lines, at, points.normal(p, normal).mul(4 * r).add(at), color);
                }
            }
        }
        if (PhysicsViewOptions.velocities()) {
            Vector3f velocity = new Vector3f();
            for (int i = 0; i < running.bodyCount(); i++) {
                if (!running.isSimulating(i) || hiddenNow.contains(running.bodySource(i).bone)) {
                    continue;
                }
                Body body = running.body(i);
                body.linearVelocity(velocity);
                if (velocity.lengthSquared() < 1e-4f) {
                    continue;
                }
                body.worldCenter(center);
                Vector3f from = new Vector3f((float) center.x, (float) center.y, (float) center.z);
                arrow(lines, from, new Vector3f(velocity).mul(0.1f).add(from), VELOCITY);
            }
        }
        if (PhysicsViewOptions.animationTarget()) {
            ModelPose target = simulation.animationTarget();
            Skeleton skeleton = driver.poseSkeleton();
            ESObject poseRoot = driver.poseRoot();
            if (target != null && skeleton != null && poseRoot != null) {
                Matrix4f rootWorld = new Matrix4f(poseRoot.transform().localToWorld());
                drawer.drawGhost(
                        buffers,
                        bone -> {
                            int joint = skeleton.indexOf(bone);
                            return joint < 0 ? null : new Matrix4f(rootWorld).mul(target.matrix(joint));
                        },
                        eye,
                        hiddenNow,
                        GHOST);
            }
        }
    }

    private static void line(VertexConsumer out, Vector3f a, Vector3f b, int color) {
        Vector3f n = new Vector3f(b).sub(a);
        if (n.lengthSquared() < 1e-12f) {
            return;
        }
        n.normalize();
        out.addVertex(a.x, a.y, a.z).setColor(color).setNormal(n.x, n.y, n.z);
        out.addVertex(b.x, b.y, b.z).setColor(color).setNormal(n.x, n.y, n.z);
    }

    private static void cross(VertexConsumer out, Vector3f c, float r, int color) {
        line(out, new Vector3f(c).sub(r, 0, 0), new Vector3f(c).add(r, 0, 0), color);
        line(out, new Vector3f(c).sub(0, r, 0), new Vector3f(c).add(0, r, 0), color);
        line(out, new Vector3f(c).sub(0, 0, r), new Vector3f(c).add(0, 0, r), color);
    }

    /** A line with a head a fifth of its length, its two barbs across the line in whichever plane is free. */
    private static void arrow(VertexConsumer out, Vector3f from, Vector3f to, int color) {
        line(out, from, to, color);
        Vector3f along = new Vector3f(to).sub(from);
        float length = along.length();
        along.normalize();
        Vector3f side = new Vector3f(along)
                .cross(Math.abs(along.y) < 0.9f ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0))
                .normalize()
                .mul(length * 0.08f);
        Vector3f back = new Vector3f(to).sub(new Vector3f(along).mul(length * 0.2f));
        line(out, to, new Vector3f(back).add(side), color);
        line(out, to, new Vector3f(back).sub(side), color);
    }

    /** UE's Center of Mass: a cross in the world's three axis colours at each body's, larger on the selected. */
    private void drawCentersOfMass(MultiBufferSource buffers) {
        VertexConsumer lines = buffers.getBuffer(ESRenderTypes.xrayLines());
        Set<String> selected = state.selectedBodies();
        for (PhysicsBody body : state.asset().bodies) {
            Matrix4f world = hiddenNow.contains(body.bone) ? null : boneWorld(body.bone);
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
        Vector3f[] tips = {
            new Vector3f(r, 0, 0),
            new Vector3f(-r, 0, 0),
            new Vector3f(0, r, 0),
            new Vector3f(0, -r, 0),
            new Vector3f(0, 0, r),
            new Vector3f(0, 0, -r)
        };
        int[][] edges = {{0, 2}, {0, 3}, {0, 4}, {0, 5}, {1, 2}, {1, 3}, {1, 4}, {1, 5}, {2, 4}, {4, 3}, {3, 5}, {5, 2}
        };
        for (int[] edge : edges) {
            Vector3f a = new Vector3f(c).add(tips[edge[0]]), b = new Vector3f(c).add(tips[edge[1]]);
            Vector3f n = new Vector3f(b).sub(a).normalize();
            out.addVertex(a.x, a.y, a.z).setColor(color).setNormal(n.x, n.y, n.z);
            out.addVertex(b.x, b.y, b.z).setColor(color).setNormal(n.x, n.y, n.z);
        }
    }

    /**
     * The direction, not the segment: the mouse ray ends where the depth buffer was hit — the mesh, over the bodies
     * inside it.
     */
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
        String joint = constraintDrawer.pick(
                this::boneWorld, ray.startPos(), direction(ray), hiddenNow, path, this::jointReach);
        if (joint != null) {
            return new PhysicsSelection.Constraint(joint);
        }
        return drawer.pick(this::boneWorld, ray.startPos(), direction(ray), hiddenNow);
    }

    /**
     * Ours, for assets of hundreds of bodies: with something selected only the bodies on its bones' path — every bone above
     * them up to the root and every one below — are drawn and taken by a click; with nothing selected, all of them (the
     * Show menu turns it off). A joint stands for its child bone.
     */
    private void followSelectionPath() {
        path = PhysicsViewOptions.selectionPathOnly() ? selectionPath() : null;
        if (path == null) {
            hiddenNow = hidden;
            return;
        }
        Set<String> off = new HashSet<>(hidden);
        // what symmetry changes with the selection is shown with it
        Set<String> following = this.following.get();
        for (PhysicsBody body : state.asset().bodies) {
            if (!path.contains(body.bone) && !following.contains(body.bone)) {
                off.add(body.bone);
            }
        }
        hiddenNow = off;
    }

    private Supplier<Set<String>> following = Set::of;

    /** With symmetry on, the bodies across from the selected: drawn as following it, and kept in view with it. */
    public PhysicsPreviewPanel setFollowing(Supplier<Set<String>> following) {
        this.following = following;
        drawer.setFollowing(following);
        return this;
    }

    @Nullable
    private Set<String> selectionPath() {
        Skeleton skeleton = previewedSkeleton();
        if (skeleton == null || state.selection().isEmpty()) {
            return null;
        }
        // a picked bone brings what is above and below it; a joint's parent body, which may be on another branch
        // (Ctrl+Y joins any two), only what is above it
        boolean[] picked = new boolean[skeleton.jointCount()];
        boolean[] above = new boolean[skeleton.jointCount()];
        boolean any = false;
        for (PhysicsSelection item : state.selection()) {
            String bone =
                    switch (item) {
                        case PhysicsSelection.Bone b -> b.bone();
                        case PhysicsSelection.Body b -> b.bone();
                        case PhysicsSelection.Shape s -> s.bone();
                        case PhysicsSelection.Constraint c -> {
                            PhysicsConstraint constraint = state.asset().constraint(c.name());
                            int parent = constraint == null ? -1 : skeleton.indexOf(constraint.parentBone);
                            if (parent >= 0) {
                                above[parent] = true;
                            }
                            yield constraint == null ? null : constraint.childBone;
                        }
                    };
            int joint = bone == null ? -1 : skeleton.indexOf(bone);
            if (joint >= 0) {
                picked[joint] = true;
                any = true;
            }
        }
        if (!any) {
            return null;
        }
        Set<String> out = new HashSet<>();
        for (int j = 0; j < skeleton.jointCount(); j++) {
            // at or below a picked bone
            for (int k = j; k >= 0; k = skeleton.joint(k).parent()) {
                if (picked[k]) {
                    out.add(skeleton.joint(j).name());
                    break;
                }
            }
            if (picked[j] || above[j]) {
                for (int k = j; k >= 0; k = skeleton.joint(k).parent()) {
                    out.add(skeleton.joint(k).name());
                }
            }
        }
        return out;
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
            if (pressed != null
                    && direction(mouseRay).normalize().dot(pressed) > 0.99999f
                    && !UIElement.isCtrlDown()
                    && !UIElement.isShiftDown()) {
                state.clearSelection();
            }
        }
    }
}
