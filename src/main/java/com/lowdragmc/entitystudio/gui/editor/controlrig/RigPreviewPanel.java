package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.ControlRigBindings;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ControlRigNode;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigDrawInterface;
import com.lowdragmc.entitystudio.core.controlrig.RigDrawing;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigSelectedDrawing;
import com.lowdragmc.entitystudio.core.controlrig.RigShapeLibrary;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigNullElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigSocketElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimPreviewPanel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ControlRigEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.view.GizmoDragBracket;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportSnap;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.client.shader.LDLibRenderTypes;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.ISceneInteractable;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.SceneObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.math.ITransform;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * The rig editor's viewport: the rig run on a model, with its elements drawn through the body and a handle on the one
 * selected.
 *
 * <p>The rig is run the way a character runs it: a blueprint of one Control Rig node in a real
 * {@link AnimPreviewPanel}, the node handed the rig as it stands in the editor, unsaved
 * ({@link AnimationBlueprintComponent#setLiveControlRigs}). So what is seen is what the game does with the rig, and
 * framing, the ground and the model's building are the ones every other viewport has.
 *
 * <p>Four ways of running it, chosen on the viewport's bar:
 * <ul>
 *   <li><b>Run</b>: the rig solves every frame. A control dragged is posed, for trying the rig out; nothing of it is
 *       kept.
 *   <li><b>Setup</b>: the rig is only put together, every frame anew, and stands as it is authored. An element
 *       dragged is moved in the rig itself: a bone, a null or a socket to where it rests, a control to where it
 *       rests with its value untouched. One drag is one undo.
 *   <li><b>Backwards</b>: only the rig's backwards solve runs, the one that works the controls out from where the
 *       bones are: for seeing that the controls land where the pose has the bones.
 *   <li><b>Backwards, then forwards</b>: both, one after the other, every frame: a rig whose two solves agree
 *       stands as the pose that came in does, and where they disagree it shows.
 * </ul>
 *
 * <p>A click picks the element under the cursor, a control's shape before anything else; a click on nothing lets go.
 *
 * @implNote The four event queues of Unreal's rig editor ({@code ControlRigEditor.cpp:144-147}): forwards solve,
 *     construction, backwards solve, and backwards and forwards.
 */
public class RigPreviewPanel extends UIElement {

    /** How the viewport runs the rig: which of its events, every frame. */
    public enum Mode {
        /** The solve: what a blueprint's node runs when it is told nothing. */
        RUN(List.of()),
        SETUP(List.of(RigEvents.CONSTRUCTION)),
        BACKWARDS(List.of(RigEvents.BACKWARDS_SOLVE)),
        BACKWARDS_AND_FORWARDS(List.of(RigEvents.BACKWARDS_SOLVE, RigEvents.FORWARDS_SOLVE));

        /** The events the preview's node is told to run; none for its own default. */
        private final List<String> queue;

        Mode(List<String> queue) {
            this.queue = queue;
        }
    }

    public static final String MODE_ID = "es_rig_preview_mode";
    public static final String MOVEMENT_ID = "es_rig_preview_movement";

    /**
     * How the viewport takes the body for a walk while the rig runs. A rig that answers to where its body is going
     * (one that steps its feet after it) does nothing on a body that stands still, and a viewport is nowhere to
     * drive a body about: so the viewport moves it, the camera goes with it, and the floor passes under.
     */
    public enum Movement {
        STILL(0f, 0f, 0f),
        FORWARDS(0f, 1f, 0f),
        BACKWARDS(0f, -1f, 0f),
        SIDEWAYS(1f, 0f, 0f),
        /** Forwards while it turns: round a circle of {@link #CIRCLE_RADIUS}. */
        CIRCLE(0f, 1f, 1f),
        /** Turning where it stands. */
        TURN(0f, 0f, 1f);

        /** How much of the speed goes sideways and forwards, in the body's own space; and whether it turns. */
        private final float sideways;

        private final float forwards;
        private final float turning;

        Movement(float sideways, float forwards, float turning) {
            this.sideways = sideways;
            this.forwards = forwards;
            this.turning = turning;
        }
    }

    /** The circle a body walks round, in blocks: turning is the speed over this, in radians a second. */
    private static final float CIRCLE_RADIUS = 2.5f;

    /** The longest a frame is taken to have lasted: a viewport that was hidden does not jump the body on. */
    private static final float MAX_FRAME_SECONDS = 0.1f;

    /** Names the rig being edited to the preview's one node; no asset is called this. */
    private static final String LIVE_REF = "__live_control_rig__";

    private static final int NULL_COLOR = 0xFF4E9FCC;
    private static final int SOCKET_COLOR = 0xFFE278B8;
    private static final int SELECTED_COLOR = 0xFFFFE066;
    private static final int HOVER_COLOR = 0xFFFFFFFF;

    private final ControlRigDocument document;
    private final ControlRigEditorView host;
    private final AnimationBlueprint previewBlueprint;

    @Nullable
    private NodeModel rigNode;

    @Nullable
    private final AnimPreviewPanel preview;

    private final Handle handle = new Handle();
    private Mode mode = Mode.RUN;

    @Nullable
    private Selector<Mode> modeSelector;

    @Nullable
    private AnimationBlueprintComponent attachedTo;

    @Nullable
    private RigElementKey hovered;

    private TransformGizmo.Mode gizmoMode = TransformGizmo.Mode.TRANSLATE;
    private boolean dragging;

    /** What the node selected in the graph draws, made anew each frame: the rig's own drawing is the rig's. */
    private final RigDrawInterface selectedDrawing = new RigDrawInterface();

    private Movement movement = Movement.STILL;
    /** How fast the body is walked about, in blocks a second. */
    private float moveSpeed = 1.5f;
    /** When the body was last moved, in nanoseconds; 0 before it has been. */
    private long movedAt;

    public RigPreviewPanel(ControlRigDocument document, ControlRigEditorView host) {
        this.document = document;
        this.host = host;
        addClass("es-rig-preview");
        Style.defaultPipeline(
                getLayout(), l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));
        this.previewBlueprint = buildPreviewBlueprint();

        // headless guard: the GameTest server constructs views with no client
        if (Minecraft.getInstance() == null) {
            preview = null;
            return;
        }
        // its own View button id: a blueprint's preview can be open behind this one
        preview = new AnimPreviewPanel(previewBlueprint, false, "es_rig_view_options");
        preview.layout(l -> l.widthPercent(100).flex(1));
        preview.setOverlayRenderer(this::draw);
        // a rebuilt preview clears every scene object, the picker with them
        preview.setOnDriverBuilt(driver -> {
            attach(driver);
            SceneEditor scene = preview.sceneEditor();
            if (scene != null) {
                scene.addSceneObject(new Picker());
            }
        });
        SceneEditor sceneEditor = preview.sceneEditor();
        if (sceneEditor != null) {
            sceneEditor.topBar.addChild(modeSelector());
            sceneEditor.topBar.addChild(ViewportSnap.button("es_rig_snap"));
            // elements are moved in place: the handle the preview turns off for a body to look at is this
            // editor's tool
            sceneEditor.enableTransformGizmo();
            new GizmoDragBracket(sceneEditor).listen(new TimelineHost.GizmoDrag() {
                @Override
                public void began() {
                    dragBegan();
                }

                @Override
                public void ended() {
                    dragEnded();
                }
            });
        }
        addChild(preview);
        addChild(movementRows());
        addEventListener(UIEvents.TICK, e -> tick());
    }

    // ----------------------------------------------------------------------------------------- walking the body

    public Movement movement() {
        return movement;
    }

    public void setMovement(Movement movement) {
        this.movement = movement;
    }

    public float moveSpeed() {
        return moveSpeed;
    }

    public void setMoveSpeed(float blocksASecond) {
        moveSpeed = Math.max(0f, blocksASecond);
    }

    /** The object the previewed body stands as, which the viewport walks about; null while there is none: for a test. */
    @Nullable
    public ESObject bodyForTests() {
        return preview == null ? null : preview.host();
    }

    /** Under the viewport: how the body is walked about, and how fast. */
    private UIElement movementRows() {
        SelectorConfigurator<Movement> how = new SelectorConfigurator<>(
                "es.control_rig.preview.movement",
                () -> movement,
                this::setMovement,
                Movement.STILL,
                true,
                List.of(Movement.values()),
                each -> "es.control_rig.preview.movement." + each.name().toLowerCase(Locale.ROOT));
        how.setTips("es.control_rig.preview.movement.tips");
        how.setId(MOVEMENT_ID);
        NumberConfigurator speed = new NumberConfigurator(
                        "es.control_rig.preview.speed",
                        () -> moveSpeed,
                        value -> setMoveSpeed(value.floatValue()),
                        1.5f,
                        true)
                .setRange(0f, 20f)
                .setWheel(0.1f);
        speed.setTips("es.control_rig.preview.speed.tips");
        UIElement rows = new UIElement();
        rows.layout(l -> l.widthPercent(100).flexShrink(0).paddingAll(1));
        rows.addChildren(how, speed);
        return rows;
    }

    /**
     * Moves the body on by a frame, and the camera with it. Only while the rig is solving: a body being put
     * together is one to work on where it stands.
     */
    private void walkBody(SceneEditor sceneEditor) {
        long now = System.nanoTime();
        float seconds = movedAt == 0 ? 0f : Math.min(MAX_FRAME_SECONDS, (now - movedAt) / 1e9f);
        movedAt = now;
        ESObject body = preview == null ? null : preview.host();
        if (body == null || movement == Movement.STILL || mode != Mode.RUN || moveSpeed <= 0f || seconds <= 0f) {
            return;
        }
        Quaternionf facing = new Quaternionf(body.transform().localRotation());
        if (movement.turning != 0f) {
            facing.rotateLocalY(movement.turning * moveSpeed / CIRCLE_RADIUS * seconds);
            body.transform().localRotation(facing);
        }
        // a body's own forwards is +Z here, as an entity's is
        Vector3f step = facing.transform(new Vector3f(movement.sideways, 0f, movement.forwards))
                .mul(moveSpeed * seconds);
        if (step.lengthSquared() > 0f) {
            body.transform().localPosition(new Vector3f(body.transform().localPosition()).add(step));
            // the camera with it: the body stays where it was in the view, and the floor is what moves
            sceneEditor.scene.setCenter(new Vector3f(sceneEditor.scene.getCenter()).add(step));
        }
    }

    // ------------------------------------------------------------------------------------- the blueprint it runs

    /** One Control Rig node into the output: the smallest graph that runs the rig. */
    private AnimationBlueprint buildPreviewBlueprint() {
        AnimGraph graph = new AnimGraph(true);
        CustomGraphModelImpl model = (CustomGraphModelImpl) graph.graphModel;
        NodeModel node = GraphAuthoring.addNode(model, ControlRigEditorNode.class, new Vector2f(-240f, 0f));
        GraphAuthoring.setOption(node, ControlRigEditorNode.OPTION_RIG, LIVE_REF);
        NodeModel output = GraphAuthoring.find(model, OutputPoseEditorNode.class);
        if (output != null) {
            GraphAuthoring.wire(model, node, "pose", output, "result");
        }
        rigNode = node;
        previewGraph = model;
        AnimationBlueprint blueprint = new AnimationBlueprint(graph);
        blueprint.setPreviewSubject(document.previewSubject());
        return blueprint;
    }

    // ------------------------------------------------------------------------------- the animation under the rig

    @Nullable
    private CustomGraphModelImpl previewGraph;

    /** The node that plays the preview animation into the rig node, or null while there is none. */
    @Nullable
    private NodeModel animationNode;

    /** The animation the viewport last put under the rig, by reference; empty for none. */
    private String appliedAnimation = "";

    /**
     * Plays the document's preview animation under the rig: a clip player into the rig node's pose, as a blueprint
     * would have one, put in, changed or taken out as the setting changes. With none the rig works on the model's
     * reference pose.
     *
     * @implNote Unreal's rig editor plays its preview scene's animation into the rig the same way: the preview mesh's
     *     anim instance is a layer whose source is the Persona preview instance ({@code ControlRigEditor.cpp:3363}),
     *     set to Reference Pose or a specific animation ({@code PersonaPreviewSceneAnimationController.h:12}).
     */
    private void followPreviewAnimation() {
        String wanted = document.previewAnimation();
        CustomGraphModelImpl model = previewGraph;
        if (wanted.equals(appliedAnimation) || model == null || rigNode == null) {
            return;
        }
        appliedAnimation = wanted;
        if (wanted.isEmpty()) {
            if (animationNode != null) {
                model.deleteElements(List.of(animationNode));
                animationNode = null;
            }
            return;
        }
        if (animationNode == null) {
            animationNode = GraphAuthoring.addNode(model, SequencePlayerEditorNode.class, new Vector2f(-520f, 0f));
            GraphAuthoring.setOption(animationNode, "loop", SequencePlayerEditorNode.LOOP_FORCED);
            GraphAuthoring.wire(model, animationNode, "pose", rigNode, "source");
        }
        GraphAuthoring.setOption(animationNode, "clip", wanted);
    }

    private void attach(AnimationBlueprintComponent driver) {
        attachedTo = driver;
        // on this thread: the panes beside the viewport read the running rig, and a drag writes to it
        driver.setParallelPoseGraph(false);
        driver.setLiveControlRigs(ref -> LIVE_REF.equals(ref) ? document.definition() : null);
    }

    private void tick() {
        followPreviewAnimation();
        PreviewSubject subject = document.previewSubject();
        if (!subject.equals(previewBlueprint.previewSubject())) {
            previewBlueprint.setPreviewSubject(subject); // the preview polls this
        }
        AnimationBlueprintComponent driver = preview == null ? null : preview.driver();
        if (driver != null && attachedTo != driver) {
            attach(driver);
        }
        followGizmo();
    }

    public Mode mode() {
        return mode;
    }

    /**
     * Runs the rig another way. The preview's node is told through its event queue, as a blueprint's would be: the
     * rig is not run any other way here than it is in the game.
     */
    public void setMode(Mode mode) {
        if (mode == this.mode || rigNode == null) {
            return;
        }
        this.mode = mode;
        if (modeSelector != null && modeSelector.getValue() != mode) {
            // set from somewhere other than the bar: the bar says what is so
            modeSelector.setValue(mode, false);
        }
        GraphAuthoring.setOption(
                rigNode,
                ControlRigBindings.OPTION_EVENT_QUEUE,
                mode.queue.isEmpty() ? "" : ControlRigBindings.writeEventQueue(mode.queue));
    }

    private UIElement modeSelector() {
        Selector<Mode> selector = new Selector<>();
        modeSelector = selector;
        return selector.setCandidates(List.of(Mode.values()))
                .setValue(mode, false)
                .setOnValueChanged(this::setMode)
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style ->
                                style.textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER))
                        .setText(
                                candidate == null
                                        ? "---"
                                        : "es.control_rig.preview.mode."
                                                + candidate.name().toLowerCase(Locale.ROOT)))
                .setId(MODE_ID)
                .layout(l -> l.width(78).height(14))
                .style(style -> style.tooltips(Component.translatable("es.control_rig.preview.mode.tips")))
                .moveInlineAsDefault();
    }

    // ------------------------------------------------------------------------------------------ the running rig

    /** The rig as the viewport is running it, or null while nothing runs: no model chosen, a rig that will not make. */
    @Nullable
    public ControlRig liveRig() {
        AnimationBlueprintComponent driver = preview == null ? null : preview.driver();
        AnimGraphInstance instance = driver == null ? null : driver.instance();
        if (instance == null) {
            return null;
        }
        List<ControlRigNode> nodes = instance.nodesOf(ControlRigNode.class);
        return nodes.isEmpty() ? null : nodes.get(0).rig(instance);
    }

    /** The skeleton of the model in the viewport, for its bones to be brought into the rig; null for none. */
    @Nullable
    public Skeleton previewedSkeleton() {
        return preview == null ? null : preview.previewedSkeleton();
    }

    /** Hands the viewport's own tree back when the document closes. */
    public void dispose() {
        if (preview != null) {
            preview.dispose();
        }
    }

    // ------------------------------------------------------------------------------------------------- the handle

    /** Which of the rig's two sets of elements a drag in this mode moves, and whether it may. */
    private boolean canDrag(@Nullable RigElementKey key) {
        if (key == null) {
            return false;
        }
        if (mode == Mode.SETUP) {
            return document.writable()
                    && document.asset().hierarchy().find(key) instanceof RigTransformElement element
                    && !(element instanceof RigControlElement control && control.isAnimationChannel());
        }
        if (mode != Mode.RUN) {
            // a backwards solve works every control out from the bones each frame: one dragged would be put back
            // before it was seen to move
            return false;
        }
        ControlRig rig = liveRig();
        return rig != null
                && rig.hierarchy().find(key) instanceof RigControlElement control
                && !control.isAnimationChannel();
    }

    private void followGizmo() {
        SceneEditor sceneEditor = preview == null ? null : preview.sceneEditor();
        if (sceneEditor == null) {
            return;
        }
        TransformGizmo gizmo = sceneEditor.getTransformGizmo();
        boolean wanted = canDrag(host.selectedElement()) && liveRig() != null;
        Object current = gizmo.getTargetTransform();
        if (wanted && current != handle) {
            sceneEditor.setTransformGizmoTarget(handle);
            sceneEditor.setTransformGizmoMode(gizmoMode);
        } else if (!wanted && current == handle) {
            sceneEditor.setTransformGizmoTarget((ITransform) null);
        } else if (wanted && gizmo.getMode() != TransformGizmo.Mode.NONE) {
            // the mode the author last chose: it is dropped every time the handle loses its target
            gizmoMode = gizmo.getMode();
        }
    }

    private void dragBegan() {
        if (!canDrag(host.selectedElement())) {
            return;
        }
        dragging = true;
        if (mode == Mode.SETUP) {
            document.beginEdit();
        } else {
            ControlRig rig = liveRig();
            if (rig != null) {
                rig.beginInteraction();
            }
        }
    }

    private void dragEnded() {
        if (!dragging) {
            return;
        }
        dragging = false;
        if (mode == Mode.SETUP) {
            document.commitEdit(RigDetails.EDIT + "move_element_in_view");
        } else {
            ControlRig rig = liveRig();
            if (rig != null) {
                rig.endInteraction();
            }
        }
    }

    /**
     * What the transform handle drags: the selected element. It is read and written in the world of the viewport,
     * which is the rig's own space put where the running rig stands.
     *
     * <p>In Run the element is the running rig's control. In Setup it is the element as authored, read from the rig
     * being edited and not from the one running, so the handle is where the last write put it and not a frame
     * behind.
     */
    private final class Handle implements ITransform {

        private final Trs scratch = new Trs();
        private final Trs world = new Trs();

        @Nullable
        private RigHierarchy hierarchy() {
            if (mode != Mode.SETUP) {
                ControlRig rig = liveRig();
                return rig == null ? null : rig.hierarchy();
            }
            return document.asset().hierarchy();
        }

        @Nullable
        private RigTransformElement element() {
            RigHierarchy h = hierarchy();
            RigElementKey key = host.selectedElement();
            return h == null || key == null ? null : h.findTransform(key);
        }

        /** Where the element is in the viewport's world, or null for nothing to hold. */
        @Nullable
        private Trs now() {
            RigHierarchy h = hierarchy();
            RigTransformElement element = element();
            ControlRig rig = liveRig();
            if (h == null || element == null || rig == null) {
                return null;
            }
            h.getGlobalTransform(element, scratch);
            return rig.context().toWorld(scratch, world);
        }

        private void write(Trs inWorld) {
            RigHierarchy h = hierarchy();
            RigTransformElement element = element();
            ControlRig rig = liveRig();
            if (h == null || element == null || rig == null) {
                return;
            }
            Trs inRig = rig.context().toRig(inWorld, new Trs());
            if (mode != Mode.SETUP) {
                if (mode == Mode.RUN && element instanceof RigControlElement control) {
                    rig.setControlGlobalTransform(control, inRig, null);
                }
                return;
            }
            if (element instanceof RigControlElement control) {
                moveControlRest(h, control, inRig);
            } else {
                h.setInitialGlobalTransform(element, inRig, true);
                h.setGlobalTransform(element, inRig, true);
            }
            document.touch();
        }

        @Override
        public Vector3f position() {
            Trs at = now();
            return at == null ? new Vector3f() : new Vector3f(at.translation);
        }

        @Override
        public Quaternionf rotation() {
            Trs at = now();
            return at == null ? new Quaternionf() : new Quaternionf(at.rotation);
        }

        @Override
        public Vector3f localPosition() {
            return position();
        }

        @Override
        public Quaternionf localRotation() {
            return rotation();
        }

        @Override
        public Vector3f localScale() {
            Trs at = now();
            return at == null ? new Vector3f(1f) : new Vector3f(at.scale);
        }

        @Override
        public void position(Vector3f position) {
            Trs at = now();
            if (at != null) {
                Trs moved = new Trs().set(at);
                moved.translation.set(position);
                write(moved);
            }
        }

        @Override
        public void rotation(Quaternionf rotation) {
            Trs at = now();
            if (at != null) {
                Trs turned = new Trs().set(at);
                turned.rotation.set(rotation);
                write(turned);
            }
        }

        @Override
        public void localScale(Vector3f scale) {
            Trs at = now();
            if (at != null) {
                Trs sized = new Trs().set(at);
                sized.scale.set(scale);
                write(sized);
            }
        }

        @Override
        public void localPosition(Vector3f localPosition) {
            position(localPosition);
        }

        @Override
        public void localRotation(Quaternionf localRotation) {
            rotation(localRotation);
        }
    }

    /**
     * Moves where a control rests so that the control itself comes to {@code wanted}, its value untouched: where it
     * rests is where it would be with its value taken off again.
     */
    private static void moveControlRest(RigHierarchy h, RigControlElement control, Trs wanted) {
        RigControlValue value = h.getControlValue(control, RigControlValueType.INITIAL, new RigControlValue());
        Trs local = value.toTransform(
                control.settings().controlType,
                control.settings().primaryAxis,
                control.settings().rotationOrder(),
                new Trs());
        Matrix4f rest = wanted.toMatrix(new Matrix4f())
                .mul(local.toMatrix(new Matrix4f()).invert());
        h.setControlOffsetTransform(control, RigTransformType.INITIAL_GLOBAL, new Trs().set(rest), true);
        h.setControlOffsetTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs().set(rest), true);
    }

    // ------------------------------------------------------------------------------------------------- drawing

    private void draw(PoseStack poseStack, MultiBufferSource buffers) {
        // a drag moved the rig as authored: the viewport runs what it now is, this frame and not next tick
        document.compileIfTouched();
        // the rig has been evaluated for this frame: whoever watches it takes the frame in
        host.debug().frame();
        ControlRig rig = liveRig();
        SceneEditor sceneEditor = preview == null ? null : preview.sceneEditor();
        if (rig == null || sceneEditor == null) {
            hovered = null;
            return;
        }
        // for the next frame: this one has been evaluated and is being drawn
        walkBody(sceneEditor);
        RigHierarchy h = rig.hierarchy();
        RigContext context = rig.context();
        hovered = null;
        if (sceneEditor.scene.isHover() && !sceneEditor.getTransformGizmo().isDragging()) {
            Ray ray = sceneEditor.getMouseRay().orElse(null);
            if (ray != null) {
                hovered = pick(h, context, ray);
            }
        }
        RigElementKey selected = host.selectedElement();
        PoseStack.Pose pose = poseStack.last();
        // two passes, the second buffer asked for only when the first is finished with: see PreviewSkeletonLines
        VertexConsumer thin = buffers.getBuffer(LDLibRenderTypes.noDepthLines());
        drawElements(thin, pose, h, context, selected, false);
        // what the rig's own nodes asked to have drawn this frame: a marker at a foot, a line to an aim
        RigDrawing.drawn(rig, new RigDrawing.Sink() {
            @Override
            public void segment(Vector3f from, Vector3f to, int argb) {
                PreviewSkeletonLines.segment(thin, pose, from, to, argb);
            }

            @Override
            public void point(Vector3f at, float size, int argb) {
                PreviewSkeletonLines.marker(thin, pose, at, argb);
            }
        });
        VertexConsumer thick = buffers.getBuffer(ESRenderTypes.thickNoDepthLines());
        drawElements(thick, pose, h, context, selected, true);
        drawSelectedNode(thick, pose, context);
    }

    /**
     * What the one node selected in the graph did on this frame's run, where its state can say
     * ({@link RigSelectedDrawing}): a Full Body IK node, how far each limited joint may turn. Nothing for a node that
     * did not run on this frame, and nothing with none or several selected.
     */
    private void drawSelectedNode(VertexConsumer consumer, PoseStack.Pose pose, RigContext context) {
        selectedDrawing.reset();
        UUID node = host.selectedNode();
        if (node == null || !host.debug().drawSelected(node, selectedDrawing)) {
            return;
        }
        RigDrawing.drawn(context, selectedDrawing, new RigDrawing.Sink() {
            @Override
            public void segment(Vector3f from, Vector3f to, int argb) {
                PreviewSkeletonLines.segment(consumer, pose, from, to, argb);
            }

            @Override
            public void point(Vector3f at, float size, int argb) {
                PreviewSkeletonLines.marker(consumer, pose, at, argb);
            }
        });
    }

    /** What the selected node drew on the frame last drawn, in the rig's space: for a test to read. */
    public RigDrawInterface selectedDrawingForTests() {
        return selectedDrawing;
    }

    /** One line width's worth of the rig: the selected and hovered elements in the heavy one, the rest in the thin. */
    private void drawElements(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            RigHierarchy h,
            RigContext context,
            @Nullable RigElementKey selected,
            boolean emphasised) {
        Trs scratch = new Trs();
        Trs world = new Trs();
        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        for (int i = 0; i < h.size(); i++) {
            RigElement each = h.get(i);
            if (!(each instanceof RigTransformElement element)) {
                continue;
            }
            boolean isSelected = element.key().equals(selected);
            boolean isHovered = element.key().equals(hovered);
            if ((isSelected || isHovered) != emphasised) {
                continue;
            }
            int marked = isSelected ? SELECTED_COLOR : isHovered ? HOVER_COLOR : 0;
            if (element instanceof RigControlElement control) {
                if (!control.settings().isVisible()) {
                    continue;
                }
                h.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, scratch);
                context.toWorld(scratch, world);
                int color = marked != 0 ? marked : control.settings().shapeColor | 0xFF000000;
                float[] lines =
                        RigShapeLibrary.get(control.settings().shapeName).lines();
                for (int at = 0; at + 5 < lines.length; at += 6) {
                    world.transformPosition(from.set(lines[at], lines[at + 1], lines[at + 2]));
                    world.transformPosition(to.set(lines[at + 3], lines[at + 4], lines[at + 5]));
                    PreviewSkeletonLines.segment(consumer, pose, from, to, color);
                }
                continue;
            }
            h.getGlobalTransform(element, scratch);
            context.toWorld(scratch, world);
            to.set(world.translation);
            if (element instanceof RigBoneElement) {
                int color = marked != 0 ? marked : PreviewSkeletonLines.BONE_COLOR;
                PreviewSkeletonLines.marker(consumer, pose, to, color);
                if (element.firstParent() instanceof RigBoneElement parent) {
                    h.getGlobalTransform(parent, scratch);
                    context.toWorld(scratch, world);
                    from.set(world.translation);
                    PreviewSkeletonLines.segment(consumer, pose, from, to, color);
                }
            } else if (element instanceof RigNullElement) {
                PreviewSkeletonLines.marker(consumer, pose, to, marked != 0 ? marked : NULL_COLOR);
            } else if (element instanceof RigSocketElement) {
                PreviewSkeletonLines.marker(consumer, pose, to, marked != 0 ? marked : SOCKET_COLOR);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------- picking

    /**
     * The element under a ray: a control whose shape the ray passes close by before anything else, since a control
     * is what is there to be taken hold of; else the bone, null or socket whose place it passes closest.
     */
    @Nullable
    private RigElementKey pick(RigHierarchy h, RigContext context, Ray ray) {
        Vector3f origin = ray.startPos();
        Vector3f direction = new Vector3f(ray.endPos()).sub(origin);
        if (direction.lengthSquared() < 1e-12f) {
            return null;
        }
        direction.normalize();
        Trs scratch = new Trs();
        Trs world = new Trs();
        Vector3f a = new Vector3f();
        Vector3f b = new Vector3f();
        RigElementKey best = null;
        float bestScore = Float.MAX_VALUE;
        boolean bestIsControl = false;
        for (int i = 0; i < h.size(); i++) {
            RigElement each = h.get(i);
            if (!(each instanceof RigTransformElement element)) {
                continue;
            }
            float score;
            boolean isControl = false;
            if (element instanceof RigControlElement control) {
                if (!control.settings().isVisible()) {
                    continue;
                }
                isControl = true;
                h.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, scratch);
                context.toWorld(scratch, world);
                float[] lines =
                        RigShapeLibrary.get(control.settings().shapeName).lines();
                score = Float.MAX_VALUE;
                for (int at = 0; at + 5 < lines.length; at += 6) {
                    world.transformPosition(a.set(lines[at], lines[at + 1], lines[at + 2]));
                    world.transformPosition(b.set(lines[at + 3], lines[at + 4], lines[at + 5]));
                    score = Math.min(score, reach(origin, direction, a, b));
                }
            } else {
                h.getGlobalTransform(element, scratch);
                context.toWorld(scratch, world);
                a.set(world.translation);
                score = reach(origin, direction, a, a);
            }
            if (score > 1f) {
                continue;
            }
            // a control before anything that is not one; among equals, the nearer miss
            if (best == null || (isControl && !bestIsControl) || (isControl == bestIsControl && score < bestScore)) {
                best = element.key();
                bestScore = score;
                bestIsControl = isControl;
            }
        }
        return best;
    }

    /**
     * How close a ray passes a segment, as a part of how close counts as on it: under one is a hit. What counts
     * grows with the distance from the eye, so it is the same few pixels wherever the segment is.
     */
    private float reach(Vector3f origin, Vector3f direction, Vector3f a, Vector3f b) {
        Vector3f ab = new Vector3f(b).sub(a);
        Vector3f ao = new Vector3f(origin).sub(a);
        float abab = ab.dot(ab);
        float abd = ab.dot(direction);
        float denominator = abab - abd * abd;
        // where on the segment the ray comes closest
        float s = denominator < 1e-9f ? 0f : (ab.dot(ao) - abd * direction.dot(ao)) / denominator;
        s = Math.max(0f, Math.min(1f, s));
        Vector3f onSegment = new Vector3f(ab).mul(s).add(a);
        float along = new Vector3f(onSegment).sub(origin).dot(direction);
        if (along < 0f) {
            return Float.MAX_VALUE;
        }
        Vector3f onRay = new Vector3f(direction).mul(along).add(origin);
        return onRay.distance(onSegment) / (0.012f * viewHalfHeight(onSegment));
    }

    /** The view's half height at a point, in world units: what sizes on screen go by under both projections. */
    private float viewHalfHeight(Vector3f at) {
        SceneEditor sceneEditor = preview == null ? null : preview.sceneEditor();
        var renderer = sceneEditor == null ? null : sceneEditor.scene.getRenderer();
        return renderer == null
                ? 1f
                : Math.max(
                        1e-4f, renderer.getViewHalfHeight(renderer.getEyePos().distance(at)));
    }

    /**
     * Takes the viewport's clicks. Shapeless, so the scene offers it every click nothing nearer took: the transform
     * handle is asked first. A click on nothing lets go of the selection only when it was a click, since a press
     * that became a drag was the camera turning.
     */
    private final class Picker extends SceneObject implements ISceneInteractable {

        @Nullable
        private Vector3f pressedOnNothing;

        @Override
        public boolean onMouseClick(Ray mouseRay) {
            pressedOnNothing = null;
            ControlRig rig = liveRig();
            RigElementKey picked = rig == null ? null : pick(rig.hierarchy(), rig.context(), mouseRay);
            if (picked == null) {
                pressedOnNothing =
                        new Vector3f(mouseRay.endPos()).sub(mouseRay.startPos()).normalize();
                return false;
            }
            host.selectElement(picked, null);
            return true;
        }

        @Override
        public void onMouseRelease(Ray mouseRay) {
            Vector3f pressed = pressedOnNothing;
            pressedOnNothing = null;
            if (pressed != null
                    && new Vector3f(mouseRay.endPos())
                                    .sub(mouseRay.startPos())
                                    .normalize()
                                    .dot(pressed)
                            > 0.99999f) {
                host.selectElement(null, null);
            }
        }
    }
}
