package com.lowdragmc.entitystudio.runtime.controlrig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigPoseMapping;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigNullElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.collision.BlockColumnProbe;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRetry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector2fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Runs a Control Rig on its own, with no Animation Blueprint: every frame, or when a script asks.
 *
 * <p><b>What it drives.</b> With a skeleton stated, it is the pose source of its object's bones, as a clip player or a
 * blueprint is: the rig's bones go to the bones of the same names, and the bones the rig has not got stand in their
 * reference pose. So one model takes its pose from a blueprint or from one of these, not both; a model that wants a rig
 * and its animation runs the rig as a node of its blueprint. Its mappings ({@link RigMapping}) tie other objects to the
 * rig's elements as well: an output puts an object where an element is (a sword held by a control), an input hands an
 * element where an object is (a target the rig aims at). With neither a skeleton nor an output it moves nothing, and
 * a script still reads the rig.
 *
 * <p><b>A frame.</b> On the render thread: the rig made if it is due, its construction run if that is due (its two
 * events from inside it: Pre once it is back as authored and before its logic builds anything, so initial transforms
 * set then are what it builds from), the inputs read, and, unless lazy evaluation finds them where they were, the Pre
 * Forwards Solve event. A construction the rig's own logic asks for in the middle of a solve runs on the worker, and
 * says nothing.
 * Then on a worker, as every pose is: the bones back to their initial transforms, the inputs set, the rig solved, its
 * bones into the pose and its elements into the outputs. Back on the render thread after the frame's poses are joined:
 * what the rig said, to the log, and the Post Forwards Solve event. An object an output moves is bound to this
 * component's pose for it, as a bone is, so it is drawn where the rig put it on the frame it put it there.
 *
 * <p><b>Where.</b> Clients and previews only: a server runs no rig and its copy of this does nothing but bind the bones
 * and the output objects, so that what hangs off them is not taken to be where their own transforms say (as with every
 * pose source a server does not pose). So what a script sets on the rig is the client's to set — the setters are
 * cosmetic — and anything the game decides reaches a client's rig through what the client already knows, a replicated
 * variable of a script, say.
 *
 * <p>Everything a script calls here is there for Java under the same name; {@link #controlRig()} is the running rig
 * itself, for everything else ({@link ControlRig}), with {@link #requestEvaluation()} after changing it directly while
 * lazy evaluation is on.
 *
 * @implNote Unreal's {@code UControlRigComponent}. Not here: Update In Editor (a prefab being edited runs no animation,
 *     so that its bones stay editable; its Play runs the component), Reset Initials Before Construction (a construction
 *     always starts from the rig as authored, with the skeleton's initial transforms in it once they were asked for),
 *     the mappings' space (see {@link RigMapping}), and the mapping of curves to a mesh (a model's curves are its
 *     blueprint's). Where Unreal's is broken this is not: Set Bone Transform's weight blends (Unreal's computes the
 *     blend and writes the unblended transform), Get Space Transform finds the null (Unreal's looks it up as a
 *     control), and a lazy rig solves again after a script sets something on it (Unreal's compares the inputs alone)
 *     and measures its inputs from where they were when it last solved (Unreal's from the frame before, so an input
 *     creeping by less than a threshold a frame is never followed).
 */
public class ControlRigComponent extends PoseSourceComponent {

    public static final String TYPE = "control_rig";

    /** Where a script's transform is measured. */
    public enum Space {
        /** In the level. */
        WORLD,
        /** From the prefab's root: where the body is, without where it is in the level. */
        PREFAB,
        /** In the rig's own space, which is this component's object's. */
        RIG,
        /** From the element's parent. */
        LOCAL
    }

    /**
     * A transform handed to a script: where, which way, how big.
     *
     * @param location where
     * @param rotation which way, degrees: x pitch, y yaw, z roll, as every rotation a script sees
     * @param scale    how big
     */
    @ScriptStruct
    public record ElementTransform(
            @ScriptProperty Vector3f location, @ScriptProperty Vector3f rotation, @ScriptProperty Vector3f scale) {

        static ElementTransform of(Trs trs) {
            return new ElementTransform(
                    new Vector3f(trs.translation), ESTransform.degrees(trs.rotation), new Vector3f(trs.scale));
        }

        static final ElementTransform IDENTITY = of(new Trs());
    }

    // ------------------------------------------------------------------------------------------------ events

    /** Before the rig is made or started over. */
    public static final ESEvent<ControlRigComponent, ControlRigComponent> ON_PRE_INITIALIZE =
            event("pre_initialize", c -> c.preInitialize);
    /** After the rig was made or started over: where mappings are added that need the rig to be there. */
    public static final ESEvent<ControlRigComponent, ControlRigComponent> ON_POST_INITIALIZE =
            event("post_initialize", c -> c.postInitialize);
    /** Before the rig builds itself, back as authored: initial transforms set here are what it builds from. */
    public static final ESEvent<ControlRigComponent, ControlRigComponent> ON_PRE_CONSTRUCTION =
            event("pre_construction", c -> c.preConstruction);
    /** After the rig built itself: every element it makes is there. */
    public static final ESEvent<ControlRigComponent, ControlRigComponent> ON_POST_CONSTRUCTION =
            event("post_construction", c -> c.postConstruction);
    /** Before the rig solves a frame: where a script sets its controls for the frame. */
    public static final ESEvent<ControlRigComponent, ControlRigComponent> ON_PRE_FORWARDS_SOLVE =
            event("pre_forwards_solve", c -> c.preForwardsSolve);
    /** After the rig solved a frame: where a script reads what it came to. */
    public static final ESEvent<ControlRigComponent, ControlRigComponent> ON_POST_FORWARDS_SOLVE =
            event("post_forwards_solve", c -> c.postForwardsSolve);

    private static ESEvent<ControlRigComponent, ControlRigComponent> event(
            String name, Function<ControlRigComponent, MulticastDelegate<ControlRigComponent>> delegate) {
        return ESEvent.builder(
                        "es:control_rig/" + name,
                        "es.event.control_rig." + name,
                        ControlRigComponent.class,
                        ControlRigComponent.class)
                .docs("es.event.control_rig." + name)
                .category("es.event.category.animation")
                .providedBy("es.event.provider.control_rig")
                .side(ESEvent.Side.CLIENT)
                .delegate(delegate)
                .locator(ESEventLocators.inTree(ControlRigComponent.class))
                .build();
    }

    public static List<ESEvent<ControlRigComponent, ControlRigComponent>> events() {
        return List.of(
                ON_PRE_INITIALIZE,
                ON_POST_INITIALIZE,
                ON_PRE_CONSTRUCTION,
                ON_POST_CONSTRUCTION,
                ON_PRE_FORWARDS_SOLVE,
                ON_POST_FORWARDS_SOLVE);
    }

    private final transient MulticastDelegate<ControlRigComponent> preInitialize = new MulticastDelegate<>();
    private final transient MulticastDelegate<ControlRigComponent> postInitialize = new MulticastDelegate<>();
    private final transient MulticastDelegate<ControlRigComponent> preConstruction = new MulticastDelegate<>();
    private final transient MulticastDelegate<ControlRigComponent> postConstruction = new MulticastDelegate<>();
    private final transient MulticastDelegate<ControlRigComponent> preForwardsSolve = new MulticastDelegate<>();
    private final transient MulticastDelegate<ControlRigComponent> postForwardsSolve = new MulticastDelegate<>();

    // ---------------------------------------------------------------------------------------------- settings

    @Configurable(name = "es.control_rig_component.rig", tips = "es.control_rig_component.rig.tips")
    @ESAssetRef(ESAssetKinds.CONTROL_RIG_ID)
    private AssetRef controlRig = AssetRef.EMPTY;

    @Configurable(name = "es.control_rig_component.skeleton", tips = "es.control_rig_component.skeleton.tips")
    @ESAssetRef(ESAssetKinds.SKELETON_ID)
    private AssetRef skeleton = AssetRef.EMPTY;

    @Configurable(
            name = "es.control_rig_component.mappings",
            tips = "es.control_rig_component.mappings.tips",
            collapse = false)
    @ConfigList(configuratorMethod = "mappingRow", addDefaultMethod = "newMapping")
    private List<RigMapping> mappings = new ArrayList<>();

    /**
     * Whether the rig solves every frame; off, only when a script calls Update.
     *
     * @implNote Unreal's {@code bUpdateRigOnTick}.
     */
    @Configurable(
            name = "es.control_rig_component.update_rig_on_tick",
            tips = "es.control_rig_component.update_rig_on_tick.tips")
    @ScriptProperty(
            displayName = "Update Every Frame",
            getter = "updatesRigOnTick",
            setter = "setUpdateRigOnTick",
            category = CATEGORY)
    private boolean updateRigOnTick = true;

    /** @implNote Unreal's {@code bResetTransformBeforeTick}. */
    @Configurable(
            name = "es.control_rig_component.reset_transform_before_tick",
            tips = "es.control_rig_component.reset_transform_before_tick.tips")
    private boolean resetTransformBeforeTick = true;

    /** @implNote What Unreal's {@code SetBoneInitialTransformsFromSkeletalMesh} leaves the component doing. */
    @Configurable(
            name = "es.control_rig_component.initial_transforms_from_skeleton",
            tips = "es.control_rig_component.initial_transforms_from_skeleton.tips")
    private boolean initialTransformsFromSkeleton;

    /** @implNote Unreal's {@code bEnableLazyEvaluation}. */
    @Configurable(
            name = "es.control_rig_component.lazy_evaluation",
            tips = "es.control_rig_component.lazy_evaluation.tips")
    private boolean lazyEvaluation;

    /** In blocks; 0 does not compare positions. Unreal's 0.1 is centimetres. */
    @Configurable(
            name = "es.control_rig_component.lazy_position_threshold",
            tips = "es.control_rig_component.lazy_position_threshold.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.001)
    private float lazyEvaluationPositionThreshold = 0.001f;

    /** In degrees; 0 does not compare rotations. */
    @Configurable(
            name = "es.control_rig_component.lazy_rotation_threshold",
            tips = "es.control_rig_component.lazy_rotation_threshold.tips")
    @ConfigNumber(
            range = {0, 180},
            wheel = 0.1)
    private float lazyEvaluationRotationThreshold = 0.5f;

    /** 0 does not compare scales. */
    @Configurable(
            name = "es.control_rig_component.lazy_scale_threshold",
            tips = "es.control_rig_component.lazy_scale_threshold.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.01)
    private float lazyEvaluationScaleThreshold = 0.01f;

    /**
     * Off by default, where Unreal's is on: there the bones are drawn by an editor's viewport; here it would be every
     * body in the game drawing its bones for everybody.
     *
     * @implNote Unreal's {@code bDrawBones}.
     */
    @Configurable(name = "es.control_rig_component.draw_bones", tips = "es.control_rig_component.draw_bones.tips")
    private boolean drawBones;

    /** @implNote Unreal's {@code bShowDebugDrawing}. */
    @Configurable(
            name = "es.control_rig_component.show_debug_drawing",
            tips = "es.control_rig_component.show_debug_drawing.tips")
    private boolean showDebugDrawing;

    static final String CATEGORY = "es_control_rig";

    // --------------------------------------------------------------------------------------------- the rig

    @Nullable
    private transient ControlRig rig;

    @Nullable
    private transient ControlRigDefinition definition;

    private final transient AssetRetry rigRetry = new AssetRetry();
    private transient String rigMissing = "";

    @Nullable
    private transient Skeleton resolvedSkeleton;

    @Nullable
    private transient String skeletonFor;

    private final transient AssetRetry skeletonRetry = new AssetRetry();

    @Nullable
    private transient LocalPose pose;

    @Nullable
    private transient ModelPose modelPose;

    private transient int poseVersion;
    private final transient RigPoseMapping poseMapping = new RigPoseMapping();

    private transient int messagesSeen;

    // ---- the frame, between its halves
    private transient boolean solving;
    private transient boolean solved;
    private transient float solveSeconds;
    private transient boolean evaluationRequested = true;
    private transient boolean everSolved;

    private final transient Trs rigToWorld = new Trs();
    private final transient Matrix4f matrix = new Matrix4f();
    private final transient Matrix4f ownerInTree = new Matrix4f();
    private final transient Matrix4f treeToOwner = new Matrix4f();
    private final transient Matrix4f offsetMatrix = new Matrix4f();
    private final transient Trs scratch = new Trs();
    private final transient Trs scratch2 = new Trs();

    @Nullable
    private transient GroundProbe groundProbe;

    @Nullable
    private transient Object groundProbeHost;

    private transient RigWorld world = RigWorld.NONE;

    // ---- the mappings, as bound: one array a direction, rebuilt when the rows or the tree change
    private transient RigMapping[] inputs = new RigMapping[0];
    private transient ESObject[] inputObjects = new ESObject[0];
    private transient RigTransformElement[] inputElements = new RigTransformElement[0];
    private transient Trs[] inputValues = new Trs[0];
    /** The inputs as they were when the rig last solved: what lazy evaluation measures from. */
    private transient Trs[] lastInputValues = new Trs[0];

    private transient RigMapping[] outputs = new RigMapping[0];
    private transient ESObject[] outputObjects = new ESObject[0];
    private transient RigTransformElement[] outputElements = new RigTransformElement[0];
    /** Where each output's object is without the rig, in the rig's space: what a weight under one blends from. */
    private transient Trs[] outputOwn = new Trs[0];

    private final transient OutputPose outputPose = new OutputPose();

    @Nullable
    private transient ControlRig elementsFor;

    private transient int elementsTopology = -1;
    /** Counts the rows' elements being found again: what a frame's inputs were written to, or not. */
    private transient int elementsVersion;

    private transient int boundMappings;
    private transient int boundStructure = Integer.MIN_VALUE;
    private final transient Set<String> said = new HashSet<>();

    /**
     * The objects the outputs move, as joints of a pose of their own: each one's place in the rig's space, which
     * {@link ESTransform#localToWorld()} takes off this component's object as it takes a bone's.
     */
    private final class OutputPose implements IPoseSource {

        @Nullable
        ModelPose pose;

        boolean posed;
        int version;

        @Nullable
        @Override
        public Skeleton poseSkeleton() {
            return null;
        }

        @Nullable
        @Override
        public ModelPose modelPose() {
            return posed ? pose : null;
        }

        @Nullable
        @Override
        public ESObject poseRoot() {
            return owner;
        }

        @Override
        public int poseVersion() {
            return version;
        }
    }

    @Override
    public String type() {
        return TYPE;
    }

    // -------------------------------------------------------------------------------------- IPoseSource

    @Nullable
    @Override
    public Skeleton poseSkeleton() {
        return resolvedSkeleton;
    }

    @Nullable
    @Override
    public ModelPose modelPose() {
        return modelPose;
    }

    @Override
    public int poseVersion() {
        return poseVersion;
    }

    @Nullable
    @Override
    public LocalPose animationPose() {
        return layeredOr(pose);
    }

    @Override
    protected void onPhysicsPose() {
        poseVersion++;
    }

    // ------------------------------------------------------------------------------------- the settings

    public AssetRef controlRigRef() {
        return controlRig;
    }

    @ConfigSetter(field = "controlRig")
    public void setControlRigRef(@Nullable AssetRef ref) {
        AssetRef next = ref == null ? AssetRef.EMPTY : ref;
        if (next.equals(controlRig)) {
            return;
        }
        controlRig = next;
        rigRetry.reset();
        rigMissing = "";
        InspectorRefresh.request();
    }

    /**
     * Which rig this runs, none for none.
     *
     * @implNote Unreal's {@code ControlRigAssetReference}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    @ScriptPin(kind = "asset:" + ESAssetKinds.CONTROL_RIG_ID)
    public String getControlRigAsset() {
        return controlRig.ref();
    }

    /**
     * Runs another rig from the next frame on, made new: what was set on the one before goes with it.
     *
     * @param rig the rig; none runs none
     * @implNote Unreal's {@code SetControlRigAssetReference}.
     */
    @ScriptCallable(category = CATEGORY)
    public void setControlRigAsset(@ScriptPin(kind = "asset:" + ESAssetKinds.CONTROL_RIG_ID) String rig) {
        setControlRigRef(AssetRef.of(rig == null ? "" : rig.strip()));
    }

    @Override
    public String skeletonRef() {
        return skeleton.ref();
    }

    public void setSkeletonRef(String ref) {
        setSkeleton(AssetRef.of(ref));
    }

    /** A skeleton swapped binds the bones again: they are found by the new one's joint names under the root bone. */
    @ConfigSetter(field = "skeleton")
    public void setSkeleton(@Nullable AssetRef ref) {
        AssetRef next = ref == null ? AssetRef.EMPTY : ref;
        if (next.equals(skeleton)) {
            return;
        }
        skeleton = next;
        skeletonFor = null;
        skeletonRetry.reset();
        rebindByName();
        bindBones();
        InspectorRefresh.request();
    }

    /**
     * The skeleton as the reference names it now, looked up now: re-deriving the bones is an authoring action, and
     * the one resolved for the frame may still be the skeleton this replaced.
     */
    @Override
    public void rebindByName() {
        rebindByName(skeleton.isEmpty() ? null : assets().get(ESAssetKinds.SKELETON, skeleton.ref()));
    }

    public boolean updatesRigOnTick() {
        return updateRigOnTick;
    }

    public void setUpdateRigOnTick(boolean update) {
        updateRigOnTick = update;
    }

    public boolean resetsTransformBeforeTick() {
        return resetTransformBeforeTick;
    }

    public void setResetTransformBeforeTick(boolean reset) {
        resetTransformBeforeTick = reset;
        evaluationRequested = true;
    }

    public boolean initialTransformsFromSkeleton() {
        return initialTransformsFromSkeleton;
    }

    /** Takes effect when the rig is next made; {@link #setBoneInitialTransformsFromSkeleton} applies it at once. */
    public void setInitialTransformsFromSkeleton(boolean fromSkeleton) {
        initialTransformsFromSkeleton = fromSkeleton;
    }

    public boolean lazyEvaluation() {
        return lazyEvaluation;
    }

    public void setLazyEvaluation(boolean lazy) {
        lazyEvaluation = lazy;
        evaluationRequested = true;
    }

    /**
     * How far an input may move, turn and grow before a lazy rig solves again: blocks, degrees, a factor; 0 leaves that
     * one out.
     */
    public void setLazyEvaluationThresholds(float position, float rotationDegrees, float scale) {
        lazyEvaluationPositionThreshold = Math.max(0f, position);
        lazyEvaluationRotationThreshold = Math.max(0f, rotationDegrees);
        lazyEvaluationScaleThreshold = Math.max(0f, scale);
    }

    public boolean drawsBones() {
        return drawBones;
    }

    public void setDrawBones(boolean draw) {
        drawBones = draw;
    }

    public boolean showsDebugDrawing() {
        return showDebugDrawing;
    }

    public void setShowDebugDrawing(boolean show) {
        showDebugDrawing = show;
    }

    // ---------------------------------------------------------------------------------------- mappings

    /** The rows as they stand, not to be changed through this: {@link #setMappings}, {@link #addMapping}. */
    public List<RigMapping> mappings() {
        return Collections.unmodifiableList(mappings);
    }

    /** Replaces the rows; the outputs are bound again at once. */
    public void setMappings(List<RigMapping> rows) {
        mappings = new ArrayList<>();
        for (RigMapping row : rows) {
            if (row != null) {
                mappings.add(row);
            }
        }
        rebindMappings();
    }

    public void addMapping(RigMapping row) {
        if (row != null) {
            mappings.add(row);
            rebindMappings();
        }
    }

    /**
     * Ties no object to the rig any more: what the outputs moved goes back to where its own transform puts it.
     *
     * @implNote Unreal's {@code ClearMappedElements}.
     */
    @ScriptCallable(category = CATEGORY)
    public void clearMappedElements() {
        mappings = new ArrayList<>();
        rebindMappings();
    }

    /**
     * Ties an object to an element of the rig. An output puts the object where the element is after the rig solves,
     * shifted by the offset in the element's frame and blended by the weight from where the object would be; an input
     * hands the element where the object is, shifted by the offset in the object's frame, before the rig solves.
     *
     * @param object         the object
     * @param elementName    the element's name
     * @param elementType    what the element is: a bone, a control, a null…
     * @param direction      which way the place goes
     * @param offsetLocation the offset's position
     * @param offsetRotation the offset's rotation, degrees
     * @param offsetScale    the offset's scale
     * @param weight         how much of the element's place an output takes, 0 to 1
     * @implNote Unreal's {@code AddMappedElements}, one at a time.
     */
    @ScriptCallable(category = CATEGORY)
    public void addMappedElement(
            ESObject object,
            String elementName,
            @ScriptPin(defaultValue = "CONTROL") RigElementType elementType,
            @ScriptPin(defaultValue = "OUTPUT") RigMapping.Direction direction,
            Vector3fc offsetLocation,
            Vector3fc offsetRotation,
            @ScriptPin(defaultValue = "1, 1, 1") Vector3fc offsetScale,
            @ScriptPin(defaultValue = "1") float weight) {
        if (elementName == null || elementName.isBlank() || elementType == null || !elementType.hasTransform()) {
            return;
        }
        RigMapping row = new RigMapping(object, new RigElementKey(elementType, elementName.strip()), direction)
                .setOffset(
                        offsetLocation == null ? new Vector3f() : offsetLocation,
                        offsetRotation == null ? new Quaternionf() : ESTransform.fromDegrees(offsetRotation),
                        offsetScale == null ? new Vector3f(1f, 1f, 1f) : offsetScale)
                .setWeight(weight);
        addMapping(row);
    }

    private Configurator mappingRow(Supplier<RigMapping> getter, Consumer<RigMapping> setter) {
        return RigMapping.configurator(getter, () -> owner == null ? null : owner.root(), this::pickableHierarchy);
    }

    private RigMapping newMapping() {
        return new RigMapping();
    }

    /**
     * The elements an Inspector row picks from: the rig as it would run on this body, built once for the rig and the
     * skeleton the component names now, construction and all, so an element the construction makes is there to pick.
     * The running rig is never handed out for this: a picker reads it while it may be solving.
     */
    @Nullable
    private RigHierarchy pickableHierarchy() {
        ControlRigDefinition def =
                controlRig.isEmpty() ? null : assets().get(ESAssetKinds.CONTROL_RIG, controlRig.ref());
        Skeleton bones = skeleton.isEmpty() ? null : assets().get(ESAssetKinds.SKELETON, skeleton.ref());
        if (def == null) {
            pickable = null;
            return null;
        }
        if (pickable == null || pickableFor != def || pickableSkeleton != bones) {
            pickableFor = def;
            pickableSkeleton = bones;
            ControlRig built = new ControlRig(def);
            if (bones != null) {
                built.bind(bones);
                if (initialTransformsFromSkeleton) {
                    built.setInitialTransformsFromSkeleton(bones);
                }
            }
            built.context().setWorld(RigWorld.NONE);
            built.constructIfRequired();
            pickable = built.hierarchy();
        }
        return pickable;
    }

    @Nullable
    private transient RigHierarchy pickable;

    @Nullable
    private transient ControlRigDefinition pickableFor;

    @Nullable
    private transient Skeleton pickableSkeleton;

    // --------------------------------------------------------------------------------------------- binding

    @Override
    protected void bindBones() {
        super.bindBones();
        bindMappings();
    }

    @Override
    protected void releaseBones() {
        releaseOutputs();
        super.releaseBones();
    }

    private void rebindMappings() {
        releaseOutputs();
        bindMappings();
    }

    /**
     * Finds the objects of the rows and binds those the outputs move. Refused, and said once: an object that is this
     * one or above it (its place is what the rig's space is measured from), and one something else already poses (a
     * bone of this or another pose source, or an object a row above already moves).
     */
    private void bindMappings() {
        boundMappings = bindingHash();
        ESObject self = owner;
        boundStructure = self == null ? Integer.MIN_VALUE : self.root().structureEpoch();
        elementsFor = null;
        evaluationRequested = true;
        List<RigMapping> in = new ArrayList<>();
        List<ESObject> inObjects = new ArrayList<>();
        List<RigMapping> out = new ArrayList<>();
        List<ESObject> outObjects = new ArrayList<>();
        PrefabInstance tree = self == null ? null : self.tree();
        boolean editing = tree != null && tree.beingEdited();
        ESObject root = self == null ? null : self.root();
        for (RigMapping row : mappings) {
            ESObject object = root == null ? null : row.object().resolve(root);
            if (object == null || !row.element().isValid()) {
                continue;
            }
            if (row.direction() == RigMapping.Direction.INPUT) {
                in.add(row);
                inObjects.add(object);
                continue;
            }
            if (self.isDescendantOf(object)) {
                sayOnce("the rig cannot move '" + object.name() + "': the rig stands on it");
                continue;
            }
            if (object.transform().isBoundToJoint() || outObjects.contains(object)) {
                sayOnce("the rig cannot move '" + object.name() + "': something else already poses it");
                continue;
            }
            out.add(row);
            outObjects.add(object);
        }
        inputs = in.toArray(RigMapping[]::new);
        inputObjects = inObjects.toArray(ESObject[]::new);
        inputElements = new RigTransformElement[inputs.length];
        inputValues = fresh(inputs.length);
        lastInputValues = fresh(inputs.length);
        outputs = out.toArray(RigMapping[]::new);
        outputObjects = outObjects.toArray(ESObject[]::new);
        outputElements = new RigTransformElement[outputs.length];
        outputOwn = fresh(outputs.length);
        outputPose.pose = outputs.length == 0 ? null : new ModelPose(outputs.length);
        outputPose.posed = false;
        for (ESObject object : inputObjects) {
            for (ESObject moved : outputObjects) {
                if (object == moved) {
                    sayOnce("'" + object.name() + "' is both an input and an output: the rig reads where it put it");
                }
            }
        }
        if (editing) {
            // as the bones on a tree being edited: its transforms stay the ones authored
            outputs = new RigMapping[0];
            outputObjects = new ESObject[0];
            outputElements = new RigTransformElement[0];
            outputPose.pose = null;
            return;
        }
        for (int slot = 0; slot < outputObjects.length; slot++) {
            outputObjects[slot].transform().bindToJoint(outputPose, slot);
        }
    }

    /** Hands the output objects back their own transforms; one somebody else took over since is left to them. */
    private void releaseOutputs() {
        for (ESObject object : outputObjects) {
            if (object != null && object.transform().jointSource() == outputPose) {
                object.transform().bindToJoint(null, -1);
            }
        }
        outputObjects = new ESObject[0];
        outputs = new RigMapping[0];
        outputElements = new RigTransformElement[0];
        outputPose.pose = null;
        outputPose.posed = false;
    }

    private int bindingHash() {
        int hash = mappings.size();
        for (RigMapping row : mappings) {
            hash = hash * 31 + row.bindingHash();
        }
        return hash;
    }

    private static Trs[] fresh(int count) {
        Trs[] made = new Trs[count];
        for (int i = 0; i < count; i++) {
            made[i] = new Trs();
        }
        return made;
    }

    private void sayOnce(String text) {
        if (said.add(text)) {
            EntityStudio.LOGGER.warn("control rig component on '{}': {}", owner == null ? "?" : owner.name(), text);
        }
    }

    /** The elements the rows name, found in the rig as it is now; one it has not got is said and left out. */
    private void resolveElements(ControlRig running) {
        RigHierarchy hierarchy = running.hierarchy();
        elementsFor = running;
        elementsTopology = hierarchy.topologyVersion();
        elementsVersion++;
        for (int i = 0; i < inputs.length; i++) {
            inputElements[i] = element(running, inputs[i]);
        }
        for (int i = 0; i < outputs.length; i++) {
            outputElements[i] = element(running, outputs[i]);
        }
    }

    @Nullable
    private static RigTransformElement element(ControlRig running, RigMapping row) {
        RigTransformElement found = running.hierarchy().findTransform(row.element());
        if (found == null) {
            running.context()
                    .report(
                            RigContext.Severity.WARNING,
                            "no element " + row.element() + " for a mapping of this component to point at");
        }
        return found;
    }

    // ------------------------------------------------------------------------------------------- the rig

    /** Whether rigs run where this copy is: on a client, or in no level at all (a preview). */
    private boolean runsRigs() {
        Level level = level();
        return level == null || level.isClientSide();
    }

    /**
     * The rig this runs, as it is now, made if it was due — null on a server, which runs none, and while it names
     * none or one this client has not got.
     *
     * @implNote Unreal's {@code GetControlRig}, which makes it as well.
     */
    @Nullable
    public ControlRig controlRig() {
        if (rig == null && !runsRigs()) {
            return null;
        }
        resolve();
        return rig;
    }

    /**
     * The rig as it is, nothing made or looked up: for whoever only looks (a debugger, a renderer), on the render
     * thread with the frame's poses joined.
     */
    @Nullable
    public ControlRig currentRig() {
        return rig;
    }

    /**
     * Has the rig solve on the next frame even with nothing it is given having moved: after changing it directly,
     * while lazy evaluation is on. Everything this component sets on it asks for this itself.
     */
    public void requestEvaluation() {
        evaluationRequested = true;
    }

    @Override
    protected void rigLayersChanged() {
        layersChanged = true;
    }

    /**
     * Whether the rig has solved at least once since it was made; stays true when a later solve fails. For a
     * debugger or a test waiting for the first pose.
     */
    public boolean hasSolved() {
        return everSolved;
    }

    /** The rig and the skeleton as the references name them now: either changed makes the rig anew. */
    private void resolve() {
        Skeleton bones = resolveSkeleton();
        ControlRigDefinition def = resolveDefinition();
        if (def != definition || (rig != null && rig.skeleton() != bones)) {
            make(def, bones);
        }
    }

    @Nullable
    private Skeleton resolveSkeleton() {
        String ref = skeleton.ref();
        boolean same = ref.equals(skeletonFor);
        if (same && (resolvedSkeleton != null || skeleton.isEmpty() || skeletonRetry.waiting())) {
            return resolvedSkeleton;
        }
        skeletonFor = ref;
        Skeleton found = skeleton.isEmpty() ? null : assets().get(ESAssetKinds.SKELETON, ref);
        if (found == null && !skeleton.isEmpty()) {
            skeletonRetry.failed();
        } else {
            skeletonRetry.resolved();
        }
        if (found != resolvedSkeleton) {
            rebindSkeleton(found);
        }
        return found;
    }

    /** New pose buffers for a new skeleton, in its reference pose until the rig first solves, and the bones bound. */
    private void rebindSkeleton(@Nullable Skeleton bones) {
        resolvedSkeleton = bones;
        if (bones == null) {
            pose = null;
            modelPose = null;
        } else {
            pose = new LocalPose(bones.jointCount());
            modelPose = new ModelPose(bones.jointCount());
            bones.copyBindPoseTo(pose);
            modelPose.computeFrom(bones, pose);
        }
        poseVersion++;
        bindBones();
    }

    @Nullable
    private ControlRigDefinition resolveDefinition() {
        if (controlRig.isEmpty()) {
            return null;
        }
        if (definition == null && rigRetry.waiting()) {
            return null;
        }
        String ref = controlRig.ref();
        ControlRigDefinition found = assets().get(ESAssetKinds.CONTROL_RIG, ref);
        if (found == null) {
            rigRetry.failed();
            if (!ref.equals(rigMissing)) {
                // once per name: a component whose rig is not there moves nothing, and nothing else says why
                rigMissing = ref;
                EntityStudio.LOGGER.warn(
                        "control rig '{}' is not registered; the component naming it does nothing", ref);
            }
        } else {
            rigRetry.resolved();
        }
        return found;
    }

    /**
     * The rig made anew, between the two initialize events. Settled as made before the first one goes out: a handler
     * that asks for the rig is answered (with none yet, in the first) rather than having it made again under it.
     */
    private void make(@Nullable ControlRigDefinition def, @Nullable Skeleton bones) {
        definition = def;
        rig = null;
        elementsFor = null;
        messagesSeen = 0;
        everSolved = false;
        evaluationRequested = true;
        if (def == null) {
            rest();
        }
        initializing++;
        try {
            preInitialize.broadcast(this);
            if (def != null) {
                ControlRig made = new ControlRig(def);
                if (bones != null) {
                    made.bind(bones);
                    if (initialTransformsFromSkeleton) {
                        made.setInitialTransformsFromSkeleton(bones);
                    }
                }
                // What is set on the rig from outside, a control's value by a script above all, is not the
                // construction's to take back.
                made.setKeepCurrentTransformsThroughConstruction(true);
                made.setConstructionListener(constructionEvents);
                rig = made;
            }
            postInitialize.broadcast(this);
        } finally {
            initializing--;
        }
    }

    /**
     * With no rig, what it posed goes back: the bones to the reference pose, the output objects to where their own
     * transforms put them. Left as the last solve had them, they would stand frozen there with nothing to say why.
     */
    private void rest() {
        Skeleton bones = resolvedSkeleton;
        if (bones != null && pose != null && modelPose != null) {
            bones.copyBindPoseTo(pose);
            modelPose.computeFrom(bones, pose);
            poseVersion++;
        }
        outputPose.posed = false;
    }

    /** Inside an initialize event: Initialize again would go round for ever. */
    private transient int initializing;

    /** Inside Update or a frame's solve events: Update again would go round for ever. */
    private transient int updating;

    /** Set while this component builds its rig on its own thread: a construction on a worker says nothing. */
    private transient boolean constructingHere;

    /** The construction events, from inside the construction: before its logic builds anything, and after. */
    private final transient ControlRig.ConstructionListener constructionEvents = new ControlRig.ConstructionListener() {
        @Override
        public void preConstruction(ControlRig constructed) {
            if (constructingHere) {
                preConstruction.broadcast(ControlRigComponent.this);
            }
        }

        @Override
        public void postConstruction(ControlRig constructed) {
            if (constructingHere) {
                postConstruction.broadcast(ControlRigComponent.this);
            }
        }
    };

    /**
     * Starts the rig over: its own variables back to what they start at, everything it remembered gone, and its
     * construction run again before it next solves. Refused from inside its own initialize events.
     *
     * @implNote Unreal's {@code Initialize}.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void initialize() {
        if (initializing > 0) {
            sayOnce("Initialize was called from inside an initialize event, and refused");
            return;
        }
        ControlRig before = rig;
        ControlRig running = controlRig();
        if (running == null || running != before) {
            // none, or made just now: being made sent the two events already
            return;
        }
        initializing++;
        try {
            preInitialize.broadcast(this);
            running.hierarchy().resetPoseToInitial(RigElementType.ALL);
            running.requestInit();
            evaluationRequested = true;
            postInitialize.broadcast(this);
        } finally {
            initializing--;
        }
    }

    /**
     * Takes the initial transform of every bone the skeleton also has from the skeleton, in place of the rig's own,
     * from now on: for a rig authored on one body and run on another.
     *
     * @implNote Unreal's {@code SetBoneInitialTransformsFromSkeletalMesh}, with this component's skeleton.
     */
    @ScriptCallable(category = CATEGORY)
    public void setBoneInitialTransformsFromSkeleton() {
        initialTransformsFromSkeleton = true;
        ControlRig running = controlRig();
        Skeleton bones = resolvedSkeleton;
        if (running != null && bones != null) {
            running.setInitialTransformsFromSkeleton(bones);
            evaluationRequested = true;
        }
    }

    /**
     * How long the rig has run, in seconds, by its own clock.
     *
     * @implNote Unreal's {@code GetAbsoluteTime}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public float getAbsoluteTime() {
        ControlRig running = rig;
        return running == null ? 0f : running.absoluteTime();
    }

    // -------------------------------------------------------------------------------------------- a frame

    /** Where the rig stands and what it may ask the world, for this frame. */
    private void place(ControlRig running, float partialTicks) {
        ESObject self = owner;
        if (self == null) {
            return;
        }
        rigToWorld.set(self.levelMatrix(matrix, partialTicks));
        running.context().setToWorldTransform(rigToWorld);
        running.context().setWorld(world());
    }

    /**
     * What the rig asks the world: the blocks where it stands on a client, a flat floor at zero in a preview, nothing
     * on a server (whose chunks cannot be read off its thread). One per host, kept.
     */
    private RigWorld world() {
        PrefabInstance tree = tree();
        Level level = tree == null ? null : tree.level();
        if (level == null) {
            if (groundProbeHost != PREVIEW) {
                groundProbeHost = PREVIEW;
                groundProbe = GroundProbe.flat(0f);
                world = RigWorld.of(groundProbe);
            }
            return world;
        }
        if (!level.isClientSide()) {
            return RigWorld.NONE;
        }
        Entity host = tree.host();
        Object by = host != null ? host : level;
        if (groundProbeHost != by) {
            groundProbeHost = by;
            groundProbe =
                    host != null ? new BlockColumnProbe(host) : new BlockColumnProbe(level, () -> tree.levelOrigin(1f));
            world = RigWorld.of(groundProbe);
        }
        if (groundProbe instanceof BlockColumnProbe blocks) {
            blocks.seeShips(FrameTime.partialTicks());
        }
        return world;
    }

    private static final Object PREVIEW = new Object();

    /**
     * The rig ready to solve: made, built, in place and with the rows found in it; null for none. One that stopped is
     * handed out too, for a script to read or to set before it starts it over: it solves no more until it is
     * initialized again or another rig is named.
     *
     * <p>Not gated by side: the frame pass is a client's alone, and what calls this from anywhere else
     * ({@link #built}) asks first.
     */
    @Nullable
    private ControlRig ready(float partialTicks) {
        resolve();
        ControlRig running = rig;
        if (running == null) {
            return null;
        }
        ESObject self = owner;
        if (self != null
                && (boundMappings != bindingHash()
                        || boundStructure != self.root().structureEpoch())) {
            rebindMappings();
        }
        place(running, partialTicks);
        if (running.isConstructionRequired() && !running.hasFailed()) {
            // On this thread, so that its two events go out (constructionEvents): a handler of either may read or set
            // the rig, and reaches this again, past here, as the construction is no longer due once it has begun.
            boolean outer = constructingHere;
            constructingHere = true;
            try {
                running.constructIfRequired();
            } finally {
                constructingHere = outer;
            }
            evaluationRequested = true;
        }
        if (elementsFor != running || elementsTopology != running.hierarchy().topologyVersion()) {
            resolveElements(running);
        }
        return running;
    }

    /**
     * The render thread's half: whether the rig solves this frame, and everything it needs for it — the bones reset
     * and the inputs written into the rig, the outputs' objects where they would be. The Pre Forwards Solve event goes
     * out here, when it does, after the reset and the inputs: what a handler sets is what the rig solves from.
     *
     * @implNote Unreal's {@code Update} resets the bones and transfers the inputs before it evaluates, inside which
     *     the event goes out (ControlRigComponent.cpp:513-532).
     */
    private boolean prepare(float deltaSeconds, float partialTicks) {
        ControlRig running = ready(partialTicks);
        if (running == null || running.hasFailed()) {
            return false;
        }
        readInputs();
        boolean needed = !lazyEvaluation || evaluationRequested || !everSolved || inputsMoved();
        if (!needed) {
            return false;
        }
        keepInputs();
        RigHierarchy hierarchy = running.hierarchy();
        if (resetTransformBeforeTick) {
            hierarchy.resetPoseToInitial(RigElementType.BONE.mask);
        }
        int elements = elementsVersion;
        writeInputs(hierarchy);
        updating++;
        try {
            preForwardsSolve.broadcast(this);
        } finally {
            updating--;
        }
        if (rig != running) {
            // a handler named another rig: that one is made new and solves from the next frame
            return false;
        }
        // What a handler did is for this solve: what it set needs no solve of its own after this one, a member it
        // called put the rig back where the last tick had it, and rows it changed are found again.
        evaluationRequested = false;
        place(running, partialTicks);
        if (elementsFor != running || elementsTopology != hierarchy.topologyVersion()) {
            resolveElements(running);
        }
        if (elementsVersion != elements) {
            // the rows or the rig's elements changed under the handler: the inputs go to the elements found now
            readInputs();
            keepInputs();
            writeInputs(hierarchy);
        }
        readOutputsOwn();
        solveSeconds = deltaSeconds;
        if (drawBones || showDebugDrawing) {
            DRAWN.put(this, System.nanoTime());
        }
        return true;
    }

    /** Each input's place in the rig's space, its offset added in its own frame. */
    private void readInputs() {
        if (inputs.length == 0 || owner == null) {
            return;
        }
        AffineInverse.of(ownerInTree.set(owner.transform().localToWorld()), treeToOwner);
        for (int i = 0; i < inputs.length; i++) {
            RigMapping row = inputs[i];
            offsetMatrix.translationRotateScale(row.offsetPosition(), row.offsetRotation(), row.offsetScale());
            matrix.set(treeToOwner)
                    .mul(inputObjects[i].transform().localToWorld())
                    .mul(offsetMatrix);
            inputValues[i].set(matrix);
        }
    }

    /**
     * Whether an input moved past a threshold since the rig last solved. Measured from the last solve, not the last
     * frame: an input creeping by less than a threshold a frame gets there in the end.
     */
    private boolean inputsMoved() {
        for (int i = 0; i < inputs.length; i++) {
            if (differs(inputValues[i], lastInputValues[i])) {
                return true;
            }
        }
        return false;
    }

    private void keepInputs() {
        for (int i = 0; i < inputs.length; i++) {
            lastInputValues[i].set(inputValues[i]);
        }
    }

    private void writeInputs(RigHierarchy hierarchy) {
        for (int i = 0; i < inputs.length; i++) {
            RigTransformElement element = inputElements[i];
            if (element != null) {
                hierarchy.setGlobalTransform(element, inputValues[i], true);
            }
        }
    }

    /** Unreal's {@code AreTransformsEqual} over the three thresholds, each 0 leaving its part out. */
    private boolean differs(Trs a, Trs b) {
        float position = lazyEvaluationPositionThreshold;
        if (position > 0f
                && (Math.abs(a.translation.x - b.translation.x) >= position
                        || Math.abs(a.translation.y - b.translation.y) >= position
                        || Math.abs(a.translation.z - b.translation.z) >= position)) {
            return true;
        }
        float size = lazyEvaluationScaleThreshold;
        if (size > 0f
                && (Math.abs(a.scale.x - b.scale.x) >= size
                        || Math.abs(a.scale.y - b.scale.y) >= size
                        || Math.abs(a.scale.z - b.scale.z) >= size)) {
            return true;
        }
        float turn = lazyEvaluationRotationThreshold;
        if (turn > 0f) {
            float dot = Math.min(1f, Math.abs(a.rotation.dot(b.rotation)));
            return Math.toDegrees(2.0 * Math.acos(dot)) >= turn;
        }
        return false;
    }

    /**
     * Where each output's object would be without the rig, in the rig's space: for those a weight blends, and those
     * whose element the rig has not got, which stay there.
     */
    private void readOutputsOwn() {
        if (outputs.length == 0 || owner == null) {
            return;
        }
        boolean inverted = false;
        for (int i = 0; i < outputs.length; i++) {
            if (outputs[i].weight() >= 1f - 1e-6f && outputElements[i] != null) {
                continue;
            }
            if (!inverted) {
                AffineInverse.of(ownerInTree.set(owner.transform().localToWorld()), treeToOwner);
                inverted = true;
            }
            ESTransform transform = outputObjects[i].transform();
            matrix.set(treeToOwner).mul(transform.parentSpace(offsetMatrix)).mul(transform.localMatrix());
            outputOwn[i].set(matrix);
        }
    }

    /**
     * The worker's half: the rig solved, its bones into the pose and its elements into the outputs. Touches nothing
     * but this component's own: the rig, the pose and the outputs' pose.
     */
    private void solve() {
        ControlRig running = rig;
        if (running == null) {
            return;
        }
        RigHierarchy hierarchy = running.hierarchy();
        running.setDeltaTime(solveSeconds);
        running.evaluate();
        solved = true;
        if (running.hasFailed()) {
            // a rig that broke partway has its bones half moved: the pose and the outputs stay as they were
            return;
        }
        everSolved = true;
        if (hierarchy.topologyVersion() != elementsTopology) {
            resolveElements(running);
        }
        writePose(hierarchy);
        writeOutputs(hierarchy);
    }

    /** The rig's bones into the skeleton's pose: the joints it has not got in their reference pose. */
    private void writePose(RigHierarchy hierarchy) {
        Skeleton bones = resolvedSkeleton;
        LocalPose local = pose;
        ModelPose model = modelPose;
        if (bones == null || local == null || model == null) {
            return;
        }
        if (poseMapping.isStale(hierarchy, bones)) {
            poseMapping.rebuild(hierarchy, bones);
        }
        bones.copyBindPoseTo(local);
        poseMapping.output(local);
        model.computeFrom(bones, local);
        applyRigLayers(bones, local, model);
        physics().blend();
        poseVersion++;
    }

    /** Each output's element, its offset added in the element's frame, blended from the object's own by the weight. */
    private void writeOutputs(RigHierarchy hierarchy) {
        ModelPose slots = outputPose.pose;
        if (slots == null) {
            return;
        }
        for (int i = 0; i < outputs.length; i++) {
            RigTransformElement element = outputElements[i];
            if (element == null) {
                // an element the rig has not got: the object stays where it would be, and follows once it has
                outputOwn[i].toMatrix(slots.matrix(i));
                continue;
            }
            RigMapping row = outputs[i];
            hierarchy.getGlobalTransform(element, scratch);
            scratch2.translation.set(row.offsetPosition());
            scratch2.rotation.set(row.offsetRotation());
            scratch2.scale.set(row.offsetScale());
            scratch.mul(scratch, scratch2);
            if (row.weight() < 1f - 1e-6f) {
                scratch.lerp(outputOwn[i], scratch, row.weight());
            }
            scratch.toMatrix(slots.matrix(i));
        }
        outputPose.posed = true;
        outputPose.version++;
    }

    /** The render thread's end of it: what the rig said, to the log, and the Post Forwards Solve event. */
    private void finish() {
        ControlRig running = rig;
        if (running == null) {
            return;
        }
        List<RigContext.Message> messages = running.context().messages();
        if (messagesSeen > messages.size()) {
            messagesSeen = 0; // the rig started over and cleared them
        }
        while (messagesSeen < messages.size()) {
            RigContext.Message message = messages.get(messagesSeen++);
            if (message.severity() == RigContext.Severity.INFO) {
                EntityStudio.LOGGER.info("control rig '{}': {}", controlRig.ref(), message.text());
            } else {
                EntityStudio.LOGGER.warn("control rig '{}': {}", controlRig.ref(), message.text());
            }
        }
        if (!running.hasFailed()) {
            updating++;
            try {
                postForwardsSolve.broadcast(this);
            } finally {
                updating--;
            }
        }
    }

    @Override
    public void updateFrame(float deltaSeconds) {
        solving = false;
        if (updateRigOnTick) {
            PrefabInstance tree = tree();
            // a preview standing still still solves, with no time passing: a script's control shows at once
            float seconds = tree != null && tree.isPlaying() ? deltaSeconds : 0f;
            solving = prepare(seconds, FrameTime.partialTicks());
        }
        // a rig that rests (lazy, or not updated every frame) still has the rigs laid over its pose to run, whose keys
        // go on changing, or the last of them taken off
        relayering = !solving && everSolved && (hasRigLayers() || layersChanged);
        layersChanged = false;
        PrefabInstance tree = tree();
        preparePostPose(tree != null && tree.isPlaying() ? deltaSeconds : 0f);
    }

    private transient boolean layersChanged;

    /** Whether this frame lays the rigs laid over the pose on it again, the rig itself not solved. */
    private transient boolean relayering;

    @Override
    public void evaluateFrame() {
        evaluatePose();
        // the pose final: what runs over it, on this worker (doc 72 §4.3)
        runPostPose();
    }

    private void evaluatePose() {
        if (solving) {
            solving = false;
            solve();
        } else if (relayering) {
            relayering = false;
            Skeleton bones = resolvedSkeleton;
            if (bones != null && pose != null && modelPose != null) {
                if (!hasRigLayers()) {
                    modelPose.computeFrom(bones, pose);
                }
                applyRigLayers(bones, pose, modelPose);
                physics().blend();
                poseVersion++;
            }
        }
    }

    @Override
    public void afterFrame(float deltaSeconds) {
        endPostPoseFrame();
        if (solved) {
            solved = false;
            finish();
        }
    }

    /**
     * Solves the rig now, the time given passing for it: for a rig that does not update every frame, or to have it
     * solve again at once. Solve Only When Moved does not hold this one back. Refused from inside the solve events
     * and from inside another Update, which would go round for ever.
     *
     * @param deltaTime how much time passes for the rig
     * @implNote Unreal's {@code Update}.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void update(@ScriptPin(defaultValue = "0") float deltaTime) {
        if (rig == null && !runsRigs()) {
            return;
        }
        if (updating > 0) {
            sayOnce("Update was called from inside a solve event or another Update, and refused");
            return;
        }
        updating++;
        try {
            evaluationRequested = true;
            if (prepare(Math.max(0f, deltaTime), 1f)) {
                solve();
                solved = false;
                finish();
            }
        } finally {
            updating--;
        }
    }

    @Override
    public void onDisable() {
        solving = false;
        solved = false;
        DRAWN.remove(this);
        super.onDisable();
    }

    @Override
    public void onDestroy() {
        DRAWN.remove(this);
        rig = null;
        definition = null;
        pickable = null;
        super.onDestroy();
    }

    @Override
    public void afterDeserialize() {
        super.afterDeserialize();
        skeletonFor = null;
        skeletonRetry.reset();
        rigRetry.reset();
        said.clear();
        boundMappings = Integer.MIN_VALUE;
    }

    // ------------------------------------------------------------------------------- the debug drawing

    /**
     * The components asking for their rig to be drawn, and when they last solved. Filled when a solve is prepared and
     * read by {@link #drawnWithin} on the render thread; {@link #onDisable} and {@link #onDestroy} remove from it on
     * whichever side they run, a server copy's included.
     */
    private static final Map<ControlRigComponent, Long> DRAWN = new WeakHashMap<>();

    /**
     * Each component that asked for its bones or its rig's own drawing to be shown and solved within the last
     * {@code withinNanos}: for whoever draws them (the client's renderer), on the render thread.
     */
    public static List<ControlRigComponent> drawnWithin(long withinNanos) {
        long now = System.nanoTime();
        List<ControlRigComponent> shown = new ArrayList<>();
        DRAWN.entrySet().removeIf(entry -> now - entry.getValue() > withinNanos);
        for (ControlRigComponent component : DRAWN.keySet()) {
            if (component.rig != null && (component.drawBones || component.showDebugDrawing)) {
                shown.add(component);
            }
        }
        return shown;
    }

    // ------------------------------------------------------------------------------------- the elements

    /**
     * The rig, made and built if it was due, for a script or Java to read or set; null where none runs. A server
     * makes none of its own: it has one only where something ran its frame pass (a test).
     */
    @Nullable
    private ControlRig built() {
        return rig == null && !runsRigs() ? null : ready(1f);
    }

    /**
     * The names of the rig's elements of one kind, as it is built now.
     *
     * @param elementType which kind: bones, controls, nulls…
     * @implNote Unreal's {@code GetElementNames}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public List<String> getElementNames(@ScriptPin(defaultValue = "BONE") RigElementType elementType) {
        ControlRig running = built();
        if (running == null || elementType == null) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (RigElement element : running.hierarchy().elementsOfType(elementType)) {
            names.add(element.key().name());
        }
        return names;
    }

    /**
     * Whether the rig, as it is built now, has an element of that name and kind.
     *
     * @param name        the element's name
     * @param elementType what it is: a bone, a control, a null…
     * @implNote Unreal's {@code DoesElementExist}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public boolean doesElementExist(String name, @ScriptPin(defaultValue = "BONE") RigElementType elementType) {
        ControlRig running = built();
        return running != null
                && name != null
                && elementType != null
                && running.hierarchy().contains(new RigElementKey(elementType, name));
    }

    // ---- spaces

    /** Where the rig's space sits in {@code space}: the rig's own object in the level, in its prefab, or nothing. */
    private Trs frameOf(Space space, Trs dest) {
        ESObject self = owner;
        if (self == null) {
            return dest.identity();
        }
        return switch (space) {
            case WORLD -> dest.set(self.levelMatrix(matrix, 1f));
            case PREFAB -> dest.set(self.transform().localToWorld());
            default -> dest.identity();
        };
    }

    /** A rig-space transform as {@code space} has it (not for {@link Space#LOCAL}, which the caller reads itself). */
    private Trs fromRig(Trs rigSpace, Space space, Trs dest) {
        Trs frame = frameOf(space, new Trs());
        return dest.mul(frame, rigSpace);
    }

    private Trs toRig(Trs value, Space space, Trs dest) {
        Trs frame = frameOf(space, new Trs());
        return dest.relativeTo(value, frame);
    }

    private static Space orRig(@Nullable Space space) {
        return space == null ? Space.RIG : space;
    }

    private static Trs trs(@Nullable Vector3fc location, @Nullable Vector3fc rotation, @Nullable Vector3fc scale) {
        Trs value = new Trs();
        if (location != null) {
            value.translation.set(location);
        }
        if (rotation != null) {
            value.rotation.set(ESTransform.fromDegrees(rotation));
        }
        if (scale != null) {
            value.scale.set(scale);
        }
        return value;
    }

    /** An element's current or initial transform, local or as {@code space} has it; null for no such element. */
    @Nullable
    private Trs read(RigElementKey key, boolean initial, Space space) {
        ControlRig running = built();
        RigTransformElement element =
                running == null ? null : running.hierarchy().findTransform(key);
        if (element == null) {
            return null;
        }
        RigHierarchy hierarchy = running.hierarchy();
        Trs value = new Trs();
        if (space == Space.LOCAL) {
            return initial
                    ? hierarchy.getInitialLocalTransform(element, value)
                    : hierarchy.getLocalTransform(element, value);
        }
        if (initial) {
            hierarchy.getInitialGlobalTransform(element, value);
        } else {
            hierarchy.getGlobalTransform(element, value);
        }
        return fromRig(value, space, value);
    }

    private ElementTransform readOut(RigElementKey key, boolean initial, @Nullable Space space) {
        Trs value = read(key, initial, orRig(space));
        return value == null ? ElementTransform.IDENTITY : ElementTransform.of(value);
    }

    // ---- bones

    /**
     * Where a bone of the rig is now.
     *
     * @param boneName the bone
     * @param space    where it is measured: Local is from its parent
     * @implNote Unreal's {@code GetBoneTransform}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    @ScriptPin(split = true)
    public ElementTransform getBoneTransform(String boneName, @ScriptPin(defaultValue = "RIG") Space space) {
        return readOut(RigElementKey.bone(nonNull(boneName)), false, space);
    }

    /**
     * Where a bone of the rig starts out.
     *
     * @param boneName the bone
     * @param space    where it is measured: Local is from its parent
     * @implNote Unreal's {@code GetInitialBoneTransform}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    @ScriptPin(split = true)
    public ElementTransform getInitialBoneTransform(String boneName, @ScriptPin(defaultValue = "RIG") Space space) {
        return readOut(RigElementKey.bone(nonNull(boneName)), true, space);
    }

    /**
     * Puts a bone of the rig somewhere, for the rig to solve from: before it solves (Pre Forwards Solve), or on a rig
     * that does not reset its bones every frame.
     *
     * @param boneName            the bone
     * @param location            where
     * @param rotation            which way, degrees
     * @param scale               how big
     * @param space               where that is measured: Local is from its parent
     * @param weight              how far from where it is to there, 0 to 1
     * @param propagateToChildren whether the bones under it go along
     * @implNote Unreal's {@code SetBoneTransform}, whose weight is not applied.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setBoneTransform(
            String boneName,
            Vector3fc location,
            Vector3fc rotation,
            @ScriptPin(defaultValue = "1, 1, 1") Vector3fc scale,
            @ScriptPin(defaultValue = "RIG") Space space,
            @ScriptPin(defaultValue = "1") float weight,
            @ScriptPin(defaultValue = "true") boolean propagateToChildren) {
        if (weight <= 1e-6f) {
            return;
        }
        ControlRig running = built();
        RigTransformElement bone = running == null ? null : running.hierarchy().findBone(nonNull(boneName));
        if (bone == null) {
            return;
        }
        Space in = orRig(space);
        RigHierarchy hierarchy = running.hierarchy();
        Trs value = trs(location, rotation, scale);
        if (in == Space.LOCAL) {
            if (weight < 1f) {
                value.lerp(hierarchy.getLocalTransform(bone, new Trs()), value, weight);
            }
            hierarchy.setLocalTransform(bone, value, propagateToChildren);
        } else {
            toRig(value, in, value);
            if (weight < 1f) {
                value.lerp(hierarchy.getGlobalTransform(bone, new Trs()), value, weight);
            }
            hierarchy.setGlobalTransform(bone, value, propagateToChildren);
        }
        evaluationRequested = true;
    }

    /**
     * Changes where a bone of the rig starts out, until the rig next builds itself: in the construction events, to
     * build from there.
     *
     * @param boneName            the bone
     * @param location            where
     * @param rotation            which way, degrees
     * @param scale               how big
     * @param space               where that is measured: Local is from its parent
     * @param propagateToChildren whether the bones under it go along
     * @implNote Unreal's {@code SetInitialBoneTransform}, which may only be called in the construction events.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setInitialBoneTransform(
            String boneName,
            Vector3fc location,
            Vector3fc rotation,
            @ScriptPin(defaultValue = "1, 1, 1") Vector3fc scale,
            @ScriptPin(defaultValue = "RIG") Space space,
            boolean propagateToChildren) {
        ControlRig running = built();
        RigTransformElement bone = running == null ? null : running.hierarchy().findBone(nonNull(boneName));
        if (bone == null) {
            return;
        }
        Space in = orRig(space);
        Trs value = trs(location, rotation, scale);
        RigHierarchy hierarchy = running.hierarchy();
        if (in == Space.LOCAL) {
            hierarchy.setInitialLocalTransform(bone, value, propagateToChildren);
        } else {
            hierarchy.setInitialGlobalTransform(bone, toRig(value, in, value), propagateToChildren);
        }
        evaluationRequested = true;
    }

    // ---- controls

    @Nullable
    private RigControlElement control(String name) {
        ControlRig running = built();
        return running == null ? null : running.hierarchy().findControl(nonNull(name));
    }

    private RigControlValue value(RigControlElement control) {
        return rig.getControlValue(control, new RigControlValue());
    }

    /**
     * A bool control's value; false for any other.
     *
     * @param controlName the control
     * @implNote Unreal's {@code GetControlBool}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public boolean getControlBool(String controlName) {
        RigControlElement control = control(controlName);
        return control != null
                && control.settings().controlType == RigControlType.BOOL
                && value(control).getBool();
    }

    /**
     * A float control's value; 0 for any other.
     *
     * @param controlName the control
     * @implNote Unreal's {@code GetControlFloat}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public float getControlFloat(String controlName) {
        RigControlElement control = control(controlName);
        RigControlType type = control == null ? null : control.settings().controlType;
        return type == RigControlType.FLOAT || type == RigControlType.SCALE_FLOAT
                ? value(control).getFloat()
                : 0f;
    }

    /**
     * An integer control's value; 0 for any other.
     *
     * @param controlName the control
     * @implNote Unreal's {@code GetControlInt}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public int getControlInt(String controlName) {
        RigControlElement control = control(controlName);
        return control != null && control.settings().controlType == RigControlType.INTEGER
                ? value(control).getInt()
                : 0;
    }

    /**
     * A 2D control's value; nothing for any other.
     *
     * @param controlName the control
     * @implNote Unreal's {@code GetControlVector2D}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public Vector2f getControlVector2D(String controlName) {
        RigControlElement control = control(controlName);
        if (control == null || control.settings().controlType != RigControlType.VECTOR2D) {
            return new Vector2f();
        }
        RigControlValue value = value(control);
        return new Vector2f(value.values[0], value.values[1]);
    }

    /**
     * Where a control is.
     *
     * @param controlName the control
     * @param space       where it is measured: Local is from where it rests under its parent
     * @implNote Unreal's {@code GetControlPosition}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public Vector3f getControlPosition(String controlName, @ScriptPin(defaultValue = "LOCAL") Space space) {
        Trs value = read(RigElementKey.control(nonNull(controlName)), false, orLocal(space));
        return value == null ? new Vector3f() : new Vector3f(value.translation);
    }

    /**
     * Which way a control faces, degrees.
     *
     * @param controlName the control
     * @param space       where it is measured: Local is from where it rests under its parent
     * @implNote Unreal's {@code GetControlRotator}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public Vector3f getControlRotator(String controlName, @ScriptPin(defaultValue = "LOCAL") Space space) {
        Trs value = read(RigElementKey.control(nonNull(controlName)), false, orLocal(space));
        return value == null ? new Vector3f() : ESTransform.degrees(value.rotation);
    }

    /**
     * How big a control is.
     *
     * @param controlName the control
     * @param space       where it is measured: Local is from where it rests under its parent
     * @implNote Unreal's {@code GetControlScale}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public Vector3f getControlScale(String controlName, @ScriptPin(defaultValue = "LOCAL") Space space) {
        Trs value = read(RigElementKey.control(nonNull(controlName)), false, orLocal(space));
        return value == null ? new Vector3f(1f, 1f, 1f) : new Vector3f(value.scale);
    }

    /**
     * Where a control is, which way it faces and how big it is.
     *
     * @param controlName the control
     * @param space       where it is measured: Local is from where it rests under its parent
     * @implNote Unreal's {@code GetControlTransform}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    @ScriptPin(split = true)
    public ElementTransform getControlTransform(String controlName, @ScriptPin(defaultValue = "RIG") Space space) {
        return readOut(RigElementKey.control(nonNull(controlName)), false, space);
    }

    private static Space orLocal(@Nullable Space space) {
        return space == null ? Space.LOCAL : space;
    }

    private void setValue(String controlName, Consumer<RigControlValue> set) {
        RigControlElement control = control(controlName);
        if (control == null) {
            return;
        }
        RigControlValue value = value(control);
        set.accept(value);
        rig.setControlValue(control, value, null);
        evaluationRequested = true;
    }

    /**
     * Sets a bool control.
     *
     * @param controlName the control
     * @param value       on or off
     * @implNote Unreal's {@code SetControlBool}.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setControlBool(String controlName, boolean value) {
        if (isOf(controlName, RigControlType.BOOL)) {
            setValue(controlName, v -> v.setBool(value));
        }
    }

    /**
     * Sets a float control, within its limits.
     *
     * @param controlName the control
     * @param value       the number
     * @implNote Unreal's {@code SetControlFloat}.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setControlFloat(String controlName, float value) {
        if (isOf(controlName, RigControlType.FLOAT) || isOf(controlName, RigControlType.SCALE_FLOAT)) {
            setValue(controlName, v -> v.setFloat(value));
        }
    }

    /**
     * Sets an integer control, within its limits.
     *
     * @param controlName the control
     * @param value       the whole number
     * @implNote Unreal's {@code SetControlInt}.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setControlInt(String controlName, int value) {
        if (isOf(controlName, RigControlType.INTEGER)) {
            setValue(controlName, v -> v.setInt(value));
        }
    }

    /**
     * Sets a 2D control, within its limits.
     *
     * @param controlName the control
     * @param value       the two numbers
     * @implNote Unreal's {@code SetControlVector2D}.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setControlVector2D(String controlName, Vector2fc value) {
        if (isOf(controlName, RigControlType.VECTOR2D) && value != null) {
            setValue(controlName, v -> v.setVector(value.x(), value.y(), 0f));
        }
    }

    private boolean isOf(String controlName, RigControlType type) {
        RigControlElement control = control(controlName);
        return control != null && control.settings().controlType == type;
    }

    /**
     * Moves a control, its turn and size kept.
     *
     * @param controlName the control
     * @param value       where to
     * @param space       where that is measured: Local is from where it rests under its parent
     * @implNote Unreal's {@code SetControlPosition}.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setControlPosition(
            String controlName, Vector3fc value, @ScriptPin(defaultValue = "LOCAL") Space space) {
        if (value != null) {
            Trs given = new Trs();
            given.translation.set(value);
            setControlPart(controlName, orLocal(space), given, Part.LOCATION);
        }
    }

    /**
     * Turns a control, its place and size kept.
     *
     * @param controlName the control
     * @param value       which way, degrees
     * @param space       where that is measured: Local is from where it rests under its parent
     * @implNote Unreal's {@code SetControlRotator}.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setControlRotator(String controlName, Vector3fc value, @ScriptPin(defaultValue = "LOCAL") Space space) {
        if (value != null) {
            Trs given = new Trs();
            given.rotation.set(ESTransform.fromDegrees(value));
            setControlPart(controlName, orLocal(space), given, Part.ROTATION);
        }
    }

    /**
     * Sizes a control, its place and turn kept.
     *
     * @param controlName the control
     * @param value       how big
     * @param space       where that is measured: Local is from where it rests under its parent
     * @implNote Unreal's {@code SetControlScale}.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setControlScale(String controlName, Vector3fc value, @ScriptPin(defaultValue = "LOCAL") Space space) {
        if (value != null) {
            Trs given = new Trs();
            given.scale.set(value);
            setControlPart(controlName, orLocal(space), given, Part.SCALE);
        }
    }

    private enum Part {
        LOCATION,
        ROTATION,
        SCALE
    }

    /**
     * Sets one part of a control's transform, as {@code space} has it, the other two as they are in the rig's space
     * (or locally). The part is handed over in a transform that is otherwise nothing, brought into the rig's space,
     * and taken from that: as Unreal brings the one part over.
     */
    private void setControlPart(String controlName, Space space, Trs given, Part part) {
        RigControlElement control = control(controlName);
        if (control == null) {
            return;
        }
        RigHierarchy hierarchy = rig.hierarchy();
        Trs now = space == Space.LOCAL
                ? hierarchy.getLocalTransform(control, new Trs())
                : hierarchy.getGlobalTransform(control, new Trs());
        if (space != Space.LOCAL) {
            toRig(given, space, given);
        }
        switch (part) {
            case LOCATION -> now.translation.set(given.translation);
            case ROTATION -> now.rotation.set(given.rotation);
            case SCALE -> now.scale.set(given.scale);
        }
        writeControl(control, now, space);
    }

    private void writeControl(RigControlElement control, Trs value, Space space) {
        RigHierarchy hierarchy = rig.hierarchy();
        if (space == Space.LOCAL) {
            hierarchy.setLocalTransform(control, value, true);
        } else {
            hierarchy.setGlobalTransform(control, value, true);
        }
        evaluationRequested = true;
    }

    /**
     * Puts a control somewhere, facing some way, at some size, as far as its limits let it.
     *
     * @param controlName the control
     * @param location where
     * @param rotation which way, degrees
     * @param scale    how big
     * @param space    where that is measured: Local is from where it rests under its parent
     * @implNote Unreal's {@code SetControlTransform}.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setControlTransform(
            String controlName,
            Vector3fc location,
            Vector3fc rotation,
            @ScriptPin(defaultValue = "1, 1, 1") Vector3fc scale,
            @ScriptPin(defaultValue = "RIG") Space space) {
        RigControlElement control = control(controlName);
        if (control == null) {
            return;
        }
        Space in = orRig(space);
        Trs value = trs(location, rotation, scale);
        writeControl(control, in == Space.LOCAL ? value : toRig(value, in, value), in);
    }

    /**
     * Where a control rests: the frame its value is measured from.
     *
     * @param controlName the control
     * @param space       where it is measured: Local is from its parent
     * @implNote Unreal's {@code GetControlOffset}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    @ScriptPin(split = true)
    public ElementTransform getControlOffset(String controlName, @ScriptPin(defaultValue = "RIG") Space space) {
        RigControlElement control = control(controlName);
        if (control == null) {
            return ElementTransform.IDENTITY;
        }
        Space in = orRig(space);
        Trs value = new Trs();
        if (in == Space.LOCAL) {
            rig.hierarchy().getControlOffsetTransform(control, RigTransformType.CURRENT_LOCAL, value);
        } else {
            rig.hierarchy().getControlOffsetTransform(control, RigTransformType.CURRENT_GLOBAL, value);
            fromRig(value, in, value);
        }
        return ElementTransform.of(value);
    }

    /**
     * Moves where a control rests, the control moving with it.
     *
     * @param controlName the control
     * @param location where
     * @param rotation which way, degrees
     * @param scale    how big
     * @param space    where that is measured: Local is from its parent
     * @implNote Unreal's {@code SetControlOffset}.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setControlOffset(
            String controlName,
            Vector3fc location,
            Vector3fc rotation,
            @ScriptPin(defaultValue = "1, 1, 1") Vector3fc scale,
            @ScriptPin(defaultValue = "RIG") Space space) {
        RigControlElement control = control(controlName);
        if (control == null) {
            return;
        }
        Space in = orRig(space);
        Trs value = trs(location, rotation, scale);
        rig.hierarchy()
                .setControlOffsetTransform(
                        control,
                        in == Space.LOCAL ? RigTransformType.CURRENT_LOCAL : RigTransformType.CURRENT_GLOBAL,
                        in == Space.LOCAL ? value : toRig(value, in, value),
                        true);
        evaluationRequested = true;
    }

    // ---- nulls

    /**
     * Where a null of the rig is now.
     *
     * @param spaceName the null
     * @param space     where it is measured: Local is from its parent
     * @implNote Unreal's {@code GetSpaceTransform}, which looks the null up as a control and so finds none.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    @ScriptPin(split = true)
    public ElementTransform getSpaceTransform(String spaceName, @ScriptPin(defaultValue = "RIG") Space space) {
        return readOut(RigElementKey.nul(nonNull(spaceName)), false, space);
    }

    /**
     * Where a null of the rig starts out.
     *
     * @param spaceName the null
     * @param space     where it is measured: Local is from its parent
     * @implNote Unreal's {@code GetInitialSpaceTransform}.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    @ScriptPin(split = true)
    public ElementTransform getInitialSpaceTransform(String spaceName, @ScriptPin(defaultValue = "RIG") Space space) {
        return readOut(RigElementKey.nul(nonNull(spaceName)), true, space);
    }

    /**
     * Changes where a null of the rig starts out.
     *
     * @param spaceName the null
     * @param location  where
     * @param rotation  which way, degrees
     * @param scale     how big
     * @param space     where that is measured: Local is from its parent
     * @implNote Unreal's {@code SetInitialSpaceTransform}.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setInitialSpaceTransform(
            String spaceName,
            Vector3fc location,
            Vector3fc rotation,
            @ScriptPin(defaultValue = "1, 1, 1") Vector3fc scale,
            @ScriptPin(defaultValue = "RIG") Space space) {
        ControlRig running = built();
        RigNullElement element = running == null ? null : running.hierarchy().findNull(nonNull(spaceName));
        if (element == null) {
            return;
        }
        Space in = orRig(space);
        Trs value = trs(location, rotation, scale);
        if (in == Space.LOCAL) {
            running.hierarchy().setInitialLocalTransform(element, value, true);
        } else {
            running.hierarchy().setInitialGlobalTransform(element, toRig(value, in, value), true);
        }
        evaluationRequested = true;
    }

    // ---- variables

    /** A public variable's index, or -1; {@code writable} also wants it not read-only. */
    private int variable(String name, boolean writable, RigType<?>... types) {
        ControlRig running = built();
        if (running == null || name == null) {
            return -1;
        }
        RigVariables variables = running.variables();
        int index = variables.index(name);
        if (index < 0) {
            return -1;
        }
        RigVariables.Variable declared = variables.layout().variables().get(index);
        if (!declared.isPublic() || (writable && declared.readOnly())) {
            return -1;
        }
        for (RigType<?> type : types) {
            if (declared.type() == type) {
                return index;
            }
        }
        return -1;
    }

    /**
     * A number variable of the rig, an input or an output; 0 for none. A rig's own variables are not read from
     * outside.
     *
     * @param variableName the variable
     * @implNote What Unreal's blueprint does on the rig object {@code Get Control Rig} hands it.
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public float getVariableFloat(String variableName) {
        int index = variable(variableName, false, RigType.FLOAT);
        return index < 0 ? 0f : rig.variables().getFloat(index);
    }

    /**
     * An integer variable of the rig, an input or an output; 0 for none.
     *
     * @param variableName the variable
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public int getVariableInt(String variableName) {
        int index = variable(variableName, false, RigType.INT);
        return index < 0 ? 0 : rig.variables().getInt(index);
    }

    /**
     * A bool variable of the rig, an input or an output; false for none.
     *
     * @param variableName the variable
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public boolean getVariableBool(String variableName) {
        int index = variable(variableName, false, RigType.BOOL);
        return index >= 0 && rig.variables().getBool(index);
    }

    /**
     * A vector variable of the rig, an input or an output; nothing for none.
     *
     * @param variableName the variable
     */
    @ScriptCallable(category = CATEGORY, pure = true)
    public Vector3f getVariableVector(String variableName) {
        int index = variable(variableName, false, RigType.VECTOR3);
        return index < 0 ? new Vector3f() : new Vector3f(rig.variables().<Vector3f>get(index));
    }

    /**
     * Sets a number input variable of the rig: one it shows, and does not only put out.
     *
     * @param variableName the variable
     * @param value        the number
     * @implNote What Unreal's blueprint does on the rig object {@code Get Control Rig} hands it.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setVariableFloat(String variableName, float value) {
        int index = variable(variableName, true, RigType.FLOAT);
        if (index >= 0) {
            rig.variables().setFloat(index, value);
            evaluationRequested = true;
        }
    }

    /**
     * Sets an integer input variable of the rig.
     *
     * @param variableName the variable
     * @param value        the whole number
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setVariableInt(String variableName, int value) {
        int index = variable(variableName, true, RigType.INT);
        if (index >= 0) {
            rig.variables().setInt(index, value);
            evaluationRequested = true;
        }
    }

    /**
     * Sets a bool input variable of the rig.
     *
     * @param variableName the variable
     * @param value        on or off
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setVariableBool(String variableName, boolean value) {
        int index = variable(variableName, true, RigType.BOOL);
        if (index >= 0) {
            rig.variables().setBool(index, value);
            evaluationRequested = true;
        }
    }

    /**
     * Sets a vector input variable of the rig.
     *
     * @param variableName the variable
     * @param value        the vector
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public void setVariableVector(String variableName, Vector3fc value) {
        int index = variable(variableName, true, RigType.VECTOR3);
        if (index >= 0 && value != null) {
            rig.variables().<Vector3f>get(index).set(value);
            evaluationRequested = true;
        }
    }

    // ---- the rig's own events

    /**
     * Runs one of the rig's own events now, as the rig is: an event its graph names, or a backwards solve.
     *
     * @param eventName the event's name
     * @return whether the rig has it
     * @implNote Unreal's {@code ExecuteEvent} on the rig.
     */
    @ScriptCallable(category = CATEGORY, side = ScriptSide.COSMETIC)
    public boolean executeEvent(String eventName) {
        ControlRig running = built();
        if (running == null || eventName == null || eventName.isBlank()) {
            return false;
        }
        boolean ran = running.execute(eventName.strip());
        evaluationRequested = true;
        return ran;
    }

    private static String nonNull(@Nullable String name) {
        return name == null ? "" : name;
    }
}
