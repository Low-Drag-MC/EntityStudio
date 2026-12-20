package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.ProfileName;
import com.lowdragmc.entitystudio.core.physics.JointAngles;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.core.wind.WindQuery;
import com.lowdragmc.entitystudio.runtime.collision.CanBeCharacterBase;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsWake;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What every pose-producing component shares: the rig it drives, stated rather than searched for, and the rig's
 * physics ({@link PoseSourcePhysics}).
 *
 * <p>{@link #bones} holds one object reference per joint of the skeleton, in joint order, wired at import. Driving the
 * rig means pointing each of those objects at this component's pose ({@link ESTransform#bindToJoint}); the object
 * reads its world matrix out of the {@code ModelPose} from there, so nothing pushes a transform down the bone chain
 * per frame.
 *
 * <p>{@link #rootBone} finds nothing at runtime. It exists so the inspector can show what the rig is, and so
 * {@link #rebindByName()} has somewhere to look when a tree was built by hand rather than by an import.
 */
public abstract class PoseSourceComponent extends ESComponent
        implements IPoseSource, PoseSourcePhysics.Host, PhysicsWake.Source {

    @Configurable(name = "es.animation.root_bone")
    private ESObjectRef rootBone = new ESObjectRef();
    /**
     * Joint index -> the object driven by that joint; unset entries are not driven. Persisted but not configured, as
     * the skinned renderer's: one row per joint would be a hundred rows on a humanoid, and the array is derived from
     * the skeleton anyway.
     */
    @Persisted
    private ESObjectRef[] bones = new ESObjectRef[0];

    /**
     * UE's skinned mesh component's physics asset ({@code GetPhysicsAsset}): this rig's bodies — what a Rigid Body node
     * with none of its own simulates (doc 56 §18).
     */
    @Configurable(name = "es.animation.physics_asset", tips = "es.animation.physics_asset.tips")
    @ESAssetRef(ESAssetKinds.PHYSICS_ASSET_ID)
    private AssetRef physicsAsset = AssetRef.EMPTY;

    /**
     * Whether the bodies that do not simulate follow the animation, or stay where they are.
     *
     * @implNote Unreal's {@code KinematicBonesUpdateType}.
     */
    @Configurable(
            name = "es.animation.kinematic_bones_update_type",
            tips = "es.animation.kinematic_bones_update_type.tips")
    @ScriptProperty(getter = "kinematicBonesUpdateType", setter = "setKinematicBonesUpdateType")
    private PoseSourcePhysics.KinematicBonesUpdate kinematicBonesUpdateType =
            PoseSourcePhysics.KinematicBonesUpdate.SKIP_SIMULATING_BONES;

    /**
     * Whether a joint whose motor pulls toward a position aims at the angle the animation has it at each tick — so a
     * ragdoll with motors on holds the animation's pose.
     *
     * @implNote Unreal's {@code bUpdateJointsFromAnimation}.
     */
    @Configurable(
            name = "es.animation.update_joints_from_animation",
            tips = "es.animation.update_joints_from_animation.tips")
    @ScriptProperty(getter = "updateJointsFromAnimation", setter = "setUpdateJointsFromAnimation")
    private boolean updateJointsFromAnimation;

    /**
     * Whether radial impulses leave this body alone.
     *
     * @implNote Unreal's {@code bIgnoreRadialImpulse}.
     */
    @Configurable(name = "es.animation.ignore_radial_impulse", tips = "es.animation.ignore_radial_impulse.tips")
    @ScriptProperty(getter = "ignoreRadialImpulse", setter = "setIgnoreRadialImpulse")
    private boolean ignoreRadialImpulse;

    /**
     * Whether radial forces leave this body alone.
     *
     * @implNote Unreal's {@code bIgnoreRadialForce}.
     */
    @Configurable(name = "es.animation.ignore_radial_force", tips = "es.animation.ignore_radial_force.tips")
    @ScriptProperty(getter = "ignoreRadialForce", setter = "setIgnoreRadialForce")
    private boolean ignoreRadialForce;

    /**
     * What its bodies in the level are and bump into — Unreal's skeletal mesh collision profile, {@code Ragdoll} to begin
     * with: entities walk through them; a Physics Actor's stops them and is stood on and pushed by them, all but this
     * body's own entity. Each body then as the physics asset says. Only the profile's physics is used: a ragdoll is in
     * no query until hits are talked over (doc 56 §20.4).
     */
    @Configurable(name = "es.animation.collision_preset", tips = "es.animation.collision_preset.tips")
    private ProfileName collisionProfile = ProfileName.of(CollisionProfiles.RAGDOLL);

    /**
     * Whether an entity walking into its bodies in the level may step up onto them. By default its owner's answer: a
     * character's ragdoll goes by its body shape, which says no unless set otherwise.
     *
     * @implNote Unreal's skinned mesh's {@code CanCharacterStepUpOn}, whose default is its owner's answer too.
     */
    @Configurable(name = "es.animation.can_character_step_up_on", tips = "es.animation.can_character_step_up_on.tips")
    @ScriptProperty(getter = "canCharacterStepUpOn", setter = "setCanCharacterStepUpOn")
    private CanBeCharacterBase canCharacterStepUpOn = CanBeCharacterBase.OWNER;

    /**
     * The radial pushes asked for since the Rigid Body nodes last read them — Unreal's {@code PendingRadialForces}, which
     * its nodes apply to their own bodies too. A client's only: the nodes run there.
     */
    private final transient List<RadialPush> pendingRadialForces = new ArrayList<>();

    /** One radial push for the Rigid Body nodes — Unreal's {@code FPendingRadialForces} — and the level tick it came in. */
    public record RadialPush(
            Vector3dc origin,
            float radius,
            float strength,
            RadialForceComponent.Falloff falloff,
            boolean ignoreMass,
            boolean impulse,
            long tick) {}

    private void pendRadial(
            Vector3dc origin,
            float radius,
            float strength,
            RadialForceComponent.Falloff falloff,
            boolean ignoreMass,
            boolean impulse) {
        PrefabInstance tree = tree();
        Level level = tree == null ? null : tree.level();
        if (level != null && level.isClientSide()) {
            long now = level.getGameTime();
            // only drawn graphs take them: a body off screen, or posed without a blueprint, would keep every one
            pendingRadialForces.removeIf(push -> now - push.tick() > 1);
            pendingRadialForces.add(new RadialPush(
                    new Vector3d(origin),
                    radius,
                    strength,
                    falloff == null ? RadialForceComponent.Falloff.CONSTANT : falloff,
                    ignoreMass,
                    impulse,
                    now));
        }
    }

    /** What a joint pulled apart hands over — Unreal's {@code FConstraintBrokenSignature}. */
    public record ConstraintBroken(int constraintIndex, String jointName) {}

    /**
     * A joint broke — Unreal's {@code OnConstraintBroken}: pulled past its breaking force or torque, it let its two
     * bodies go. The asset's constraint index, as {@code Find Constraint Bone Name} takes it, and its joint name. Not for a
     * joint broken on purpose ({@code Break Constraint}), as in Unreal. Where the bodies run.
     */
    public static final ESEvent<PoseSourceComponent, ConstraintBroken> ON_CONSTRAINT_BROKEN = ESEvent.builder(
                    "es:pose_source/constraint_broken",
                    "es.event.pose_source.constraint_broken",
                    PoseSourceComponent.class,
                    ConstraintBroken.class)
            .docs("es.event.pose_source.constraint_broken")
            .category("es.event.category.physics")
            .providedBy("es.event.provider.pose_source")
            .side(ESEvent.Side.BOTH)
            .delegate(source -> source.constraintBroken)
            .locator(ESEventLocators.inTree(PoseSourceComponent.class))
            .param(
                    "constraintIndex",
                    Integer.class,
                    "es.event.param.constraint_index",
                    ConstraintBroken::constraintIndex)
            .param("jointName", String.class, "es.event.param.joint_name", ConstraintBroken::jointName)
            .build();

    private final transient MulticastDelegate<ConstraintBroken> constraintBroken = new MulticastDelegate<>();

    /** Its bodies' waking and sleeping, bone by bone ({@link PhysicsWake}). */
    private final transient PhysicsWake.Watch wakeWatch = new PhysicsWake.Watch(this);

    @Override
    public PhysicsWake.Watch wakeWatch() {
        return wakeWatch;
    }

    /** What a joint that stays bent hands over — Unreal's {@code FPlasticDeformationEventSignature}, and its joint name. */
    public record PlasticDeformation(int constraintIndex, String jointName) {}

    /**
     * A joint stayed bent — Unreal's {@code OnPlasticDeformation}: bent past its plasticity threshold, its drive now
     * pulls toward where it is. The asset's constraint index and its joint name. Where the bodies run.
     */
    public static final ESEvent<PoseSourceComponent, PlasticDeformation> ON_PLASTIC_DEFORMATION = ESEvent.builder(
                    "es:pose_source/plastic_deformation",
                    "es.event.pose_source.plastic_deformation",
                    PoseSourceComponent.class,
                    PlasticDeformation.class)
            .docs("es.event.pose_source.plastic_deformation")
            .category("es.event.category.physics")
            .providedBy("es.event.provider.pose_source")
            .side(ESEvent.Side.BOTH)
            .delegate(source -> source.plasticDeformation)
            .locator(ESEventLocators.inTree(PoseSourceComponent.class))
            .param(
                    "constraintIndex",
                    Integer.class,
                    "es.event.param.constraint_index",
                    PlasticDeformation::constraintIndex)
            .param("jointName", String.class, "es.event.param.joint_name", PlasticDeformation::jointName)
            .build();

    private final transient MulticastDelegate<PlasticDeformation> plasticDeformation = new MulticastDelegate<>();

    private ESObject[] driven = new ESObject[0];

    /** UE's skeletal mesh component's physics, a part of this source as it is of UE's component (doc 56 §7.1, §12.1) */
    private final transient PoseSourcePhysics physics = new PoseSourcePhysics(this);

    // Only the graph, then the rig layers, then this source's own physics, edit the pose. A swinging chain is a node
    // (AnimDynamicsNode), as Unreal's AnimDynamics is, so the graph orders it, blends it and can switch it off per
    // state; IK and foot placement are graph nodes too, as in Unreal. (A registry of "pose post passes" here once let
    // any component edit the composed pose; it is gone.) The rig layers are what a sequence's Control Rig track lays
    // over whatever animates the body — Unreal's ControlRigLayerInstance, which runs the mesh's own animation and its
    // rigs after it — and nothing else (doc 70 §13.13). The last step is this source's own physics, as Unreal's
    // skeletal mesh component blends its bodies in itself: a fixed part of the source, not a hook (doc 56 §12.1).

    /**
     * A rig run over this source's pose after its animation and before its physics: a sequence's Control Rig track.
     * Applied on the worker that evaluates the pose; everything it is handed for a frame is handed on the render thread
     * before the frame's work leaves it.
     */
    public interface RigLayer {

        Comparator<RigLayer> ORDER = Comparator.comparingLong(RigLayer::priority);

        /**
         * Lower first. A layer that replaces bones goes before one that adds to them; two that would tie need telling
         * apart here, or which runs first is which was laid on first.
         */
        long priority();

        /** Changes {@code pose}, the animation's pose with the layers before this one applied, in place. Worker. */
        void apply(Skeleton skeleton, LocalPose pose);
    }

    private static final RigLayer[] NO_LAYERS = new RigLayer[0];

    /** Layers already said to have broken: said once each. */
    private static final Set<RigLayer> BROKEN_LAYERS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    /** Replaced whole on a change, read by the worker as the array it finds: render thread writes, between frames. */
    private transient RigLayer[] rigLayers = NO_LAYERS;

    /** The animation's pose with the layers applied, kept apart from the animation's own (which it may go on from). */
    @Nullable
    private transient LocalPose layeredPose;

    /** Lays a rig over this source's pose from the next frame on. On the render thread or the tick, between frames. */
    public void addRigLayer(RigLayer layer) {
        RigLayer[] next = Arrays.copyOf(rigLayers, rigLayers.length + 1);
        next[next.length - 1] = layer;
        Arrays.sort(next, RigLayer.ORDER);
        rigLayers = next;
        layeredValid = false;
        rigLayersChanged();
    }

    /** Takes a layer off; the pose is the animation's again from the next frame on. */
    public void removeRigLayer(RigLayer layer) {
        RigLayer[] now = rigLayers;
        for (int i = 0; i < now.length; i++) {
            if (now[i] == layer) {
                RigLayer[] next = new RigLayer[now.length - 1];
                System.arraycopy(now, 0, next, 0, i);
                System.arraycopy(now, i + 1, next, i, now.length - i - 1);
                rigLayers = next;
                layeredValid = false;
                rigLayersChanged();
                return;
            }
        }
    }

    public boolean hasRigLayers() {
        return rigLayers.length > 0;
    }

    /** The skeleton asset it poses, as saved: what an editor reads off a prefab it has not run. Empty for none. */
    public String skeletonRef() {
        return "";
    }

    /**
     * A layer was laid on or taken off, between frames: a source that poses only when something changed (a paused
     * clip, a lazy rig) poses again. While there are layers it poses every frame, as their keys go on changing.
     */
    protected void rigLayersChanged() {}

    /**
     * The rig layers over {@code animated}, into a copy of it (the animation may go on from its own pose next frame,
     * as an interpolating blueprint does), and {@code model} composed again from the copy. With no layers, nothing:
     * {@code model} is the caller's, from {@code animated}. A subclass calls this between composing its pose and
     * blending its physics in.
     *
     * @return the pose the physics is to take as the animation's
     */
    protected LocalPose applyRigLayers(Skeleton skeleton, LocalPose animated, ModelPose model) {
        RigLayer[] layers = rigLayers;
        if (layers.length == 0) {
            return animated;
        }
        LocalPose copy = layeredPose;
        if (copy == null || copy.size() != animated.size()) {
            copy = new LocalPose(animated.size());
            layeredPose = copy;
        }
        copy.copyFrom(animated);
        layOver(layers, skeleton, copy);
        model.computeFrom(skeleton, copy);
        layeredValid = true;
        return copy;
    }

    /**
     * {@code layers}, already in their {@link RigLayer#ORDER}, applied over {@code pose} in place, one after another:
     * what a body's frame does with its layers and what a bake of them does with each frame it reads, so that the two
     * come to the same pose.
     *
     * @return whether every layer was applied; one that throws is left out, said once
     */
    public static boolean layOver(RigLayer[] layers, Skeleton skeleton, LocalPose pose) {
        boolean all = true;
        for (RigLayer layer : layers) {
            try {
                layer.apply(skeleton, pose);
            } catch (RuntimeException e) {
                // one layer that breaks is left out, not the body's whole frame with it (its physics, its travel)
                all = false;
                if (BROKEN_LAYERS.add(layer)) {
                    EntityStudio.LOGGER.error("[es] a rig laid over a pose failed and is left out", e);
                }
            }
        }
        return all;
    }

    /** Whether {@link #layeredPose} is of the layers on now: not until a frame has laid them on. */
    private transient boolean layeredValid;

    // ---- after the pose: the cloth on the renderers this source drives (doc 72 §4.3) ----

    /**
     * Something run over this source's pose once it is final — rig layers, physics and travel in — in the same frame,
     * before it is drawn: a renderer's cloth. Two halves, as a blueprint's Anim Dynamics: one on the render thread with
     * what only it may read, one on the worker that evaluated the pose. Not a component of its own with its own worker
     * half: the frame pass hands components to the workers one by one, so it would run beside the pose it reads.
     */
    public interface PostPoseStage {

        /** Render thread, before the frame's work leaves it. False sits this frame out. */
        boolean prepare(PoseSourceComponent source, PostPoseFrame frame);

        /** On the worker that evaluated the pose, the pose final. Writes nothing but its own. */
        void apply(PoseSourceComponent source);

        /**
         * The source stopped driving — switched off, or taken off its tree — and its bones went back to their own
         * places: what was worked out from its pose is not to be drawn, and starts afresh when it runs again.
         */
        default void stopped(PoseSourceComponent source) {}
    }

    private static final PostPoseStage[] NO_STAGES = new PostPoseStage[0];

    /** Stages already said to have broken: said once each. */
    private static final Set<PostPoseStage> BROKEN_STAGES =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    /** The stages on this source's tree, found again when its shape or a renderer's cloth changes. Render thread. */
    private transient PostPoseStage[] postPoseStages = NO_STAGES;
    /** The first {@link #postPoseCount} are the ones prepared this frame: what the worker runs. */
    private transient PostPoseStage[] postPoseRun = NO_STAGES;

    private transient int postPoseCount;

    @Nullable
    private transient ESObject postPoseRoot;

    private transient int postPoseEpoch;
    private transient int postPoseClothEpoch;
    /** Frames ended since the stages were last prepared: more than one, and this source was not updated for some. */
    private transient int framesSincePostPose;

    private final transient PostPoseFrame postPoseFrame = new PostPoseFrame();

    /**
     * The render thread's half of the post-pose stages, from a source's {@code updateFrame}: finds them, works the frame
     * out once ({@link PostPoseFrame}) and prepares each.
     *
     * @param deltaSeconds the frame's time while the tree plays, else 0
     */
    protected final void preparePostPose(float deltaSeconds) {
        int away = framesSincePostPose;
        framesSincePostPose = 0;
        postPoseCount = 0;
        ESObject self = owner;
        if (self == null) {
            return;
        }
        findPostPoseStages(self.root());
        PostPoseStage[] stages = postPoseStages;
        if (stages.length == 0) {
            return;
        }
        PrefabInstance tree = tree();
        Entity host = tree == null ? null : tree.host();
        postPoseFrame.capture(
                tree,
                deltaSeconds,
                frameGravity(tree),
                away > 1,
                sizeBracket(tree),
                host == null ? null : ESEntityRuntime.drivingMover(host),
                previewWind);
        if (postPoseRun.length < stages.length) {
            postPoseRun = new PostPoseStage[stages.length];
        }
        for (PostPoseStage stage : stages) {
            try {
                if (stage.prepare(this, postPoseFrame)) {
                    postPoseRun[postPoseCount++] = stage;
                }
            } catch (RuntimeException e) {
                broken(stage, e);
            }
        }
    }

    /**
     * The wind what hangs off a pose with no entity under it is blown by — its cloths, and a blueprint's Anim Dynamics
     * chains — asked every frame where each is: an editor preview's own wind, in place of the level's wind sources,
     * which a preview in no level has none of (doc 72 §4.8). Null for none.
     *
     * @implNote Unreal's animation editor spawns a wind source into its preview scene for the same reason
     *     ({@code AnimationEditorPreviewScene.cpp:1121-1190}).
     */
    public void setPreviewWind(@Nullable WindQuery wind) {
        this.previewWind = wind;
    }

    @Nullable
    protected WindQuery previewWind() {
        return previewWind;
    }

    @Nullable
    private transient WindQuery previewWind;

    /** The worker's half, at the very end of a source's {@code evaluateFrame}: what {@link #preparePostPose} prepared. */
    protected final void runPostPose() {
        int count = postPoseCount;
        postPoseCount = 0;
        for (int i = 0; i < count; i++) {
            try {
                postPoseRun[i].apply(this);
            } catch (RuntimeException e) {
                // one that breaks is left out, not the body's frame with it
                broken(postPoseRun[i], e);
            }
        }
    }

    /**
     * A source's {@code afterFrame}, which runs every frame whether or not the source was updated in it: two of them
     * between preparations is a body nobody looked at, whose stages pick up from where they were left.
     */
    protected final void endPostPoseFrame() {
        framesSincePostPose++;
    }

    /** Tells the stages found last that this source stopped driving ({@link PostPoseStage#stopped}). */
    private void stopPostPoseStages() {
        postPoseCount = 0;
        for (PostPoseStage stage : postPoseStages) {
            try {
                stage.stopped(this);
            } catch (RuntimeException e) {
                broken(stage, e);
            }
        }
    }

    /**
     * The size bracket the body is in this frame for what runs after its pose ({@link PrefabInstance#sizeBracket}): the
     * one its skeletal controls' LOD thresholds are compared against, so a source that leaves its own update rate alone
     * says 0 here too.
     */
    protected int sizeBracket(@Nullable PrefabInstance tree) {
        return tree == null ? 0 : tree.sizeBracket();
    }

    private static void broken(PostPoseStage stage, RuntimeException e) {
        if (BROKEN_STAGES.add(stage)) {
            EntityStudio.LOGGER.error("[es] something run over a pose after it was final failed and is left out", e);
        }
    }

    /** Looks again only when the tree's shape, or a cloth in it, has changed: one walk, on the render thread. */
    private void findPostPoseStages(ESObject root) {
        int epoch = root.structureEpoch();
        int cloth = root.postPoseEpoch();
        if (root == postPoseRoot && epoch == postPoseEpoch && cloth == postPoseClothEpoch) {
            return;
        }
        postPoseRoot = root;
        postPoseEpoch = epoch;
        postPoseClothEpoch = cloth;
        List<SkinnedMeshRendererComponent> renderers = new ArrayList<>();
        root.getComponentsInChildren(SkinnedMeshRendererComponent.class, renderers);
        List<PostPoseStage> found = new ArrayList<>();
        for (SkinnedMeshRendererComponent renderer : renderers) {
            ClothInstance stage = renderer.clothStage();
            if (stage != null) {
                found.add(stage);
            }
        }
        postPoseStages = found.toArray(NO_STAGES);
    }

    /**
     * What this body falls at, downward positive, in blocks per second squared: its entity's gravity, else Minecraft's
     * 32 ({@code getGravity()} is per tick per tick, hence the four hundred). A source with a preview of its own may say
     * otherwise.
     */
    protected float frameGravity(@Nullable PrefabInstance tree) {
        Entity host = tree == null ? null : tree.host();
        if (host instanceof LivingEntity living) {
            float g = (float) (living.getGravity() * 20.0 * 20.0);
            if (Float.isFinite(g) && g > 0f) {
                return g;
            }
        }
        return 32f;
    }

    /** What {@link #animationPose()} answers for a source whose own pose is {@code animated}: the layered one, if any. */
    @Nullable
    protected LocalPose layeredOr(@Nullable LocalPose animated) {
        LocalPose copy = layeredPose;
        return rigLayers.length > 0
                        && layeredValid
                        && copy != null
                        && animated != null
                        && copy.size() == animated.size()
                ? copy
                : animated;
    }

    public ESObjectRef rootBone() {
        return rootBone;
    }

    public void setRootBone(@Nullable ESObject root) {
        setRootBoneRef(new ESObjectRef(root));
    }

    /**
     * Re-deriving the rig is an authoring action, so it happens on the write: fill {@link #bones} from the new root's
     * names, then point those objects at this component's pose. Both halves are needed: deriving without binding
     * leaves a rig nothing drives, and nothing reports it.
     *
     * <p>On the deserialization path of a new component both are no-ops: LDLib2 writes superclass fields first, so the
     * subclass's skeleton reference is still empty and {@link #poseSkeleton()} has nothing yet, and the array read
     * after the root bone stands. Re-deriving there would bind the rig against a skeleton reference not read yet.
     */
    @ConfigSetter(field = "rootBone")
    public void setRootBoneRef(ESObjectRef ref) {
        rootBone = ref == null ? new ESObjectRef() : ref;
        rebindByName();
        bindBones();
        InspectorRefresh.request();
    }

    public ESObjectRef[] bones() {
        return bones;
    }

    /** Takes over the rig another pose source was driving — swapping a clip for a graph — and its bodies. */
    public void copyRigFrom(PoseSourceComponent other) {
        rootBone = new ESObjectRef();
        rootBone.set(other.rootBone.resolve(other.owner == null ? null : other.owner.root()));
        bones = new ESObjectRef[other.bones.length];
        System.arraycopy(other.bones, 0, bones, 0, bones.length);
        physicsAsset = other.physicsAsset;
        kinematicBonesUpdateType = other.kinematicBonesUpdateType;
        updateJointsFromAnimation = other.updateJointsFromAnimation;
        ignoreRadialImpulse = other.ignoreRadialImpulse;
        ignoreRadialForce = other.ignoreRadialForce;
        collisionProfile = other.collisionProfile;
        canCharacterStepUpOn = other.canCharacterStepUpOn;
        applyPhysicsSettings();
    }

    public AssetRef physicsAssetRef() {
        return physicsAsset;
    }

    public void setPhysicsAssetRef(@Nullable AssetRef ref) {
        physicsAsset = ref == null ? AssetRef.EMPTY : ref;
    }

    /**
     * The rows of what only the bodies a physics asset makes in the level read. Not the radial pushes: a Rigid Body
     * node's own bodies take those too.
     */
    private static final Set<String> BODY_ROWS =
            Set.of("kinematicBonesUpdateType", "updateJointsFromAnimation", "collisionProfile", "canCharacterStepUpOn");

    /**
     * The rows of its bodies in the level shown only while it has a physics asset to make them from: with none there
     * are no bodies, and a Collision Preset of Ragdoll on a rig without any read as if it made one.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        Configurator assetRow = null;
        List<Configurator> bodyRows = new ArrayList<>(BODY_ROWS.size());
        for (Configurator row : father.getConfigurators()) {
            Field field = row.getSourceField();
            if (field == null || field.getDeclaringClass() != PoseSourceComponent.class) {
                continue;
            }
            if (field.getName().equals("physicsAsset")) {
                assetRow = row;
            } else if (BODY_ROWS.contains(field.getName())) {
                bodyRows.add(row);
            }
        }
        if (assetRow == null || bodyRows.isEmpty()) {
            return;
        }
        showBodyRows(bodyRows);
        // the asset row's tick, not theirs: a hidden row is not ticked, so it would never come back
        assetRow.addEventListener(UIEvents.TICK, e -> showBodyRows(bodyRows));
    }

    private void showBodyRows(List<Configurator> rows) {
        boolean bodies = !physicsAsset.isEmpty();
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).setDisplay(bodies);
        }
    }

    /**
     * The physics asset its bodies are made from, none for none.
     *
     * @implNote Unreal's {@code GetPhysicsAsset}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    @ScriptPin(kind = "asset:" + ESAssetKinds.PHYSICS_ASSET_ID)
    public String getPhysicsAsset() {
        return physicsAsset.ref();
    }

    /**
     * Its bodies from another physics asset from now on — or, with Force Re Init, the same made again: those in the level
     * let go, made again from it the next time they are needed, at the pose then.
     *
     * @param newPhysicsAsset the physics asset; none for none
     * @param forceReInit     the bodies made again even when it is the one they are made from
     * @implNote Unreal's {@code SetPhysicsAsset}.
     */
    @ScriptCallable(category = "es_physics")
    public void setPhysicsAsset(
            @ScriptPin(kind = "asset:" + ESAssetKinds.PHYSICS_ASSET_ID) String newPhysicsAsset, boolean forceReInit) {
        AssetRef ref = AssetRef.of(newPhysicsAsset == null ? null : newPhysicsAsset.strip());
        if (!ref.equals(physicsAsset) || forceReInit) {
            physicsAsset = ref;
            physics.term();
        }
    }

    /**
     * Its bodies in the level let go — a ragdoll, a struck arm, the cloth hanging off them — and made again from its
     * physics asset the next time they are needed, at the pose then; the asset, the pose and where it stands untouched.
     * How a body that got up from a ragdoll hands what swings back to its Rigid Body node: kept, the cloth hanging off the
     * bodies that follow the animation again is yanked as they go back to standing. Set Physics Asset with the same
     * asset and Force Re Init does the same.
     *
     * @implNote Unreal's {@code RecreatePhysicsState}, which Unreal leaves to C++ — its blueprints set the same physics
     *     asset again with Force Re Init.
     */
    @ScriptCallable(
            category = "es_physics",
            keywords = {"reset physics", "term", "force re init"})
    public void recreatePhysicsState() {
        physics.term();
    }

    public PoseSourcePhysics.KinematicBonesUpdate kinematicBonesUpdateType() {
        return kinematicBonesUpdateType;
    }

    @ConfigSetter(field = "kinematicBonesUpdateType")
    public void setKinematicBonesUpdateType(PoseSourcePhysics.KinematicBonesUpdate type) {
        kinematicBonesUpdateType = type == null ? PoseSourcePhysics.KinematicBonesUpdate.SKIP_SIMULATING_BONES : type;
        physics.setKinematicBonesUpdate(kinematicBonesUpdateType);
    }

    public boolean updateJointsFromAnimation() {
        return updateJointsFromAnimation;
    }

    @ConfigSetter(field = "updateJointsFromAnimation")
    public void setUpdateJointsFromAnimation(boolean update) {
        updateJointsFromAnimation = update;
        physics.setUpdateJointsFromAnimation(update);
    }

    public boolean ignoreRadialImpulse() {
        return ignoreRadialImpulse;
    }

    public void setIgnoreRadialImpulse(boolean ignore) {
        ignoreRadialImpulse = ignore;
    }

    public boolean ignoreRadialForce() {
        return ignoreRadialForce;
    }

    public void setIgnoreRadialForce(boolean ignore) {
        ignoreRadialForce = ignore;
    }

    /**
     * The profile its bodies are on.
     *
     * @implNote Unreal's {@code GetCollisionProfileName}.
     */
    @ScriptCallable(name = "getCollisionProfileName", pure = true)
    public String collisionProfile() {
        return collisionProfile.id();
    }

    /**
     * Puts its bodies on another profile: the running bodies too, where they are. A blank name, or one not registered,
     * changes nothing.
     *
     * @param profile the profile's id — {@code es:physics_actor}, say
     * @implNote Unreal's {@code SetCollisionProfileName}.
     */
    @ScriptCallable(name = "setCollisionProfileName")
    public void setCollisionProfile(@ScriptPin(kind = "collision_profile") String profile) {
        if (profile == null || profile.isBlank()) {
            return;
        }
        String id = profile.strip();
        if (CollisionProfiles.get(id) == null) {
            WarnOnce.warn(
                    "pose-source-profile-" + id,
                    "collision profile '{}' is not found — the bodies keep " + "their profile. Registered: {}",
                    id,
                    CollisionProfiles.ids());
            return;
        }
        collisionProfile = ProfileName.of(id);
        applyCollisionProfile();
    }

    /**
     * The Inspector's and a file's way in: a profile picked, or read. One not registered keeps its name, as a
     * collider's does: a file may name a profile from a settings table not loaded yet.
     */
    @ConfigSetter(field = "collisionProfile")
    public void setCollisionProfile(ProfileName profile) {
        if (profile != null) {
            collisionProfile = profile;
            applyCollisionProfile();
        }
    }

    private void applyCollisionProfile() {
        CollisionProfile values = CollisionProfiles.get(collisionProfile.id());
        if (values != null) {
            physics.setCollisionProfile(values);
        }
    }

    public CanBeCharacterBase canCharacterStepUpOn() {
        return canCharacterStepUpOn;
    }

    @ConfigSetter(field = "canCharacterStepUpOn")
    public void setCanCharacterStepUpOn(CanBeCharacterBase stepUpOn) {
        if (stepUpOn != null) {
            canCharacterStepUpOn = stepUpOn;
            physics.setStepUpOn(stepUpOn.stepUpOn());
        }
    }

    /** What the physics half was set to before this was read or copied: the settings above. */
    private void applyPhysicsSettings() {
        physics.setKinematicBonesUpdate(kinematicBonesUpdateType);
        physics.setUpdateJointsFromAnimation(updateJointsFromAnimation);
        applyCollisionProfile();
        physics.setStepUpOn(canCharacterStepUpOn.stepUpOn());
    }

    /** The radial pushes asked for since the last call, for a Rigid Body node to apply to its own bodies too. */
    public List<RadialPush> takePendingRadialForces() {
        if (pendingRadialForces.isEmpty()) {
            return List.of();
        }
        List<RadialPush> taken = List.copyOf(pendingRadialForces);
        pendingRadialForces.clear();
        return taken;
    }

    @Override
    public void constraintBroken(int constraintIndex, String jointName) {
        constraintBroken.broadcast(new ConstraintBroken(constraintIndex, jointName));
    }

    @Override
    public void plasticDeformation(int constraintIndex, String jointName) {
        plasticDeformation.broadcast(new PlasticDeformation(constraintIndex, jointName));
    }

    // ---- the physics, as scripts call it: Unreal's skeletal mesh component's (doc 56 §20) ---------------------------
    // A bone left blank is Unreal's None: the root body for one body, every body for "all below" with Include Self.
    // Each makes the bodies in the level if they are not yet; outside a level (the editor's document) none does
    // anything.

    @Nullable
    private static String none(@Nullable String bone) {
        return bone == null || bone.isBlank() ? null : bone;
    }

    /**
     * Makes the body's Default bodies simulate — fall, be pushed, lie where they land — or follow the animation again;
     * simulating ones are taken into the pose whole.
     *
     * @param simulate whether they simulate
     * @implNote Unreal's {@code SetSimulatePhysics}.
     */
    @ScriptCallable(category = "es_physics")
    public void setSimulatePhysics(boolean simulate) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setSimulatePhysics(simulate);
        }
    }

    /**
     * Whether a bone's body simulates, or the root body's for none.
     *
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code IsSimulatingPhysics}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    public boolean isSimulatingPhysics(String boneName) {
        return physics.isSimulatingPhysics(none(boneName));
    }

    /**
     * Makes every body simulate or follow the animation, whatever the asset says of it.
     *
     * @param newSimulate whether they simulate
     * @implNote Unreal's {@code SetAllBodiesSimulatePhysics}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllBodiesSimulatePhysics(boolean newSimulate) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setAllBodiesSimulatePhysics(newSimulate);
        }
    }

    /**
     * Makes the bodies at and under a bone simulate or follow the animation — an arm gone limp, a body from the waist
     * up.
     *
     * @param boneName    the bone they hang from; none, with Include Self, is every body
     * @param newSimulate whether they simulate
     * @param includeSelf the bone's own body too
     * @implNote Unreal's {@code SetAllBodiesBelowSimulatePhysics}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllBodiesBelowSimulatePhysics(
            String boneName, boolean newSimulate, @ScriptPin(defaultValue = "true") boolean includeSelf) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setAllBodiesBelowSimulatePhysics(none(boneName), newSimulate, includeSelf);
        }
    }

    /**
     * Makes one bone's body simulate or follow the animation.
     *
     * @param boneName the bone; none for the root body
     * @param simulate whether it simulates
     * @implNote Unreal's {@code SetBodySimulatePhysics}.
     */
    @ScriptCallable(category = "es_physics")
    public void setBodySimulatePhysics(String boneName, boolean simulate) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setBodySimulatePhysics(none(boneName), simulate);
        }
    }

    /**
     * Puts the asset's Simulated and Kinematic bodies back to what their type says.
     *
     * @implNote Unreal's {@code ResetAllBodiesSimulatePhysics}.
     */
    @ScriptCallable(category = "es_physics")
    public void resetAllBodiesSimulatePhysics() {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.resetAllBodiesSimulatePhysics();
        }
    }

    /**
     * How much of the simulation the pose takes: above 0 the Default bodies simulate, at 0 they follow the animation; below
     * 1 each takes that much and no more.
     *
     * @param physicsBlendWeight 0 the animation, 1 the simulation
     * @implNote Unreal's {@code SetPhysicsBlendWeight}.
     */
    @ScriptCallable(category = "es_physics")
    public void setPhysicsBlendWeight(float physicsBlendWeight) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setPhysicsBlendWeight(physicsBlendWeight);
        }
    }

    /**
     * Takes simulating bodies into the pose whole (on), or each by its own blend weight (off).
     *
     * @param newBlendPhysics whether they are taken whole
     * @implNote Unreal's {@code SetEnablePhysicsBlending}.
     */
    @ScriptCallable(category = "es_physics")
    public void setEnablePhysicsBlending(boolean newBlendPhysics) {
        physics.setEnablePhysicsBlending(newBlendPhysics);
    }

    /**
     * How much of each body's simulation the pose takes.
     *
     * @param physicsBlendWeight    0 the animation, 1 the simulation
     * @param skipCustomPhysicsType leave the asset's Simulated and Kinematic bodies as they are
     * @implNote Unreal's {@code SetAllBodiesPhysicsBlendWeight}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllBodiesPhysicsBlendWeight(float physicsBlendWeight, boolean skipCustomPhysicsType) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setAllBodiesPhysicsBlendWeight(physicsBlendWeight, skipCustomPhysicsType);
        }
    }

    /**
     * How much of the simulation of the bodies at and under a bone the pose takes.
     *
     * @param boneName              the bone they hang from; none, with Include Self, is every body
     * @param physicsBlendWeight    0 the animation, 1 the simulation
     * @param skipCustomPhysicsType leave the asset's Simulated and Kinematic bodies as they are
     * @param includeSelf           the bone's own body too
     * @implNote Unreal's {@code SetAllBodiesBelowPhysicsBlendWeight}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllBodiesBelowPhysicsBlendWeight(
            String boneName,
            float physicsBlendWeight,
            boolean skipCustomPhysicsType,
            @ScriptPin(defaultValue = "true") boolean includeSelf) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setAllBodiesBelowPhysicsBlendWeight(
                    none(boneName), physicsBlendWeight, skipCustomPhysicsType, includeSelf);
        }
    }

    /**
     * Gives the bodies at and under a bone more of the simulation, up to all of it — or less with a negative amount; called
     * every tick it fades a hit reaction in or out.
     *
     * @param boneName              the bone they hang from
     * @param addPhysicsBlendWeight how much more of the simulation each takes
     * @param skipCustomPhysicsType leave the asset's Simulated and Kinematic bodies as they are
     * @implNote Unreal's {@code AccumulateAllBodiesBelowPhysicsBlendWeight}.
     */
    @ScriptCallable(category = "es_physics")
    public void accumulateAllBodiesBelowPhysicsBlendWeight(
            String boneName, float addPhysicsBlendWeight, boolean skipCustomPhysicsType) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.accumulateAllBodiesBelowPhysicsBlendWeight(none(boneName), addPhysicsBlendWeight, skipCustomPhysicsType);
        }
    }

    /**
     * Takes the bodies at and under a bone out of the simulation where they are — they neither move nor touch anything, and
     * the pose shows the animation there — or puts them back in where the bone is drawn.
     *
     * @param boneName    the bone they hang from; none, with Include Self, is every body
     * @param disabled    out of the simulation, or back in
     * @param includeSelf the bone's own body too
     * @implNote Unreal's {@code SetAllBodiesBelowPhysicsDisabled}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllBodiesBelowPhysicsDisabled(
            String boneName, boolean disabled, @ScriptPin(defaultValue = "true") boolean includeSelf) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setAllBodiesBelowPhysicsDisabled(none(boneName), disabled, includeSelf);
        }
    }

    /**
     * Removes the bodies at and under a bone, and the joints holding them: those bones show the animation from then on,
     * until the bodies are made again.
     *
     * @param parentBoneName the bone they hang from
     * @implNote Unreal's {@code TermBodiesBelow}.
     */
    @ScriptCallable(category = "es_physics")
    public void termBodiesBelow(String parentBoneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null && none(parentBoneName) != null) {
            p.termBodiesBelow(parentBoneName);
        }
    }

    /**
     * Pushes a bone's body through its centre — a change of momentum at once, or with Vel Change a change of speed whatever
     * it weighs. Only a simulating body moves.
     *
     * @param impulse   kg times blocks per second; blocks per second with Vel Change
     * @param boneName  the bone; none for the root body
     * @param velChange the impulse is a change of speed, its mass left out
     * @implNote Unreal's {@code AddImpulse}.
     */
    @ScriptCallable(category = "es_physics")
    public void addImpulse(Vector3f impulse, String boneName, boolean velChange) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.addImpulse(impulse, none(boneName), velChange);
        }
    }

    /**
     * Pushes a bone's body at a point in the world, which turns it too — where a blow lands.
     *
     * @param impulse  kg times blocks per second
     * @param location where, in the world
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code AddImpulseAtLocation}.
     */
    @ScriptCallable(category = "es_physics")
    public void addImpulseAtLocation(Vector3f impulse, Vector3d location, String boneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.addImpulseAtLocation(impulse, location, none(boneName));
        }
    }

    /**
     * Changes the speed of a bone's body by as much at a point in the world, whatever it weighs, which turns it too.
     *
     * @param impulse  blocks per second
     * @param location where, in the world
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code AddVelocityChangeImpulseAtLocation}.
     */
    @ScriptCallable(category = "es_physics")
    public void addVelocityChangeImpulseAtLocation(Vector3f impulse, Vector3d location, String boneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.addVelocityChangeImpulseAtLocation(impulse, location, none(boneName));
        }
    }

    /**
     * Pushes every body at and under a bone through its centre.
     *
     * @param impulse     kg times blocks per second for each; blocks per second with Vel Change
     * @param boneName    the bone they hang from; none, with Include Self, is every body
     * @param velChange   the impulse is a change of speed, each one's mass left out
     * @param includeSelf the bone's own body too
     * @implNote Unreal's {@code AddImpulseToAllBodiesBelow}.
     */
    @ScriptCallable(category = "es_physics")
    public void addImpulseToAllBodiesBelow(
            Vector3f impulse,
            String boneName,
            boolean velChange,
            @ScriptPin(defaultValue = "true") boolean includeSelf) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.addImpulseToAllBodiesBelow(impulse, none(boneName), velChange, includeSelf);
        }
    }

    /**
     * Twists a bone's body about the world's axes — a turning impulse at once, or with Vel Change a change of spin whatever
     * it weighs.
     *
     * @param impulse   kg·block² per second about each axis; radians per second with Vel Change
     * @param boneName  the bone; none for the root body
     * @param velChange the impulse is a change of spin, how hard it turns left out
     * @implNote Unreal's {@code AddAngularImpulseInRadians}.
     */
    @ScriptCallable(category = "es_physics")
    public void addAngularImpulseInRadians(Vector3f impulse, String boneName, boolean velChange) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.addAngularImpulseInRadians(impulse, none(boneName), velChange);
        }
    }

    /**
     * {@code Add Angular Impulse in Radians}, in degrees.
     *
     * @param impulse   the impulse, in degrees; degrees per second with Vel Change
     * @param boneName  the bone; none for the root body
     * @param velChange the impulse is a change of spin, how hard it turns left out
     * @implNote Unreal's {@code AddAngularImpulseInDegrees}.
     */
    @ScriptCallable(category = "es_physics")
    public void addAngularImpulseInDegrees(Vector3f impulse, String boneName, boolean velChange) {
        addAngularImpulseInRadians(radians(impulse), boneName, velChange);
    }

    /**
     * Pushes a bone's body through its centre for the next tick — a steady push, called every tick it is wanted.
     *
     * @param force       newtons; blocks per second² with Accel Change
     * @param boneName    the bone; none for the root body
     * @param accelChange the force is an acceleration, its mass left out
     * @implNote Unreal's {@code AddForce}.
     */
    @ScriptCallable(category = "es_physics")
    public void addForce(@ScriptPin(name = "Force") Vector3f force, String boneName, boolean accelChange) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.addForce(force, none(boneName), accelChange);
        }
    }

    /**
     * Pushes a bone's body for the next tick at a point in the world, which turns it too.
     *
     * @param force    newtons
     * @param location where, in the world
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code AddForceAtLocation}.
     */
    @ScriptCallable(category = "es_physics")
    public void addForceAtLocation(@ScriptPin(name = "Force") Vector3f force, Vector3d location, String boneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.addForceAtLocation(force, location, none(boneName));
        }
    }

    /**
     * {@code Add Force at Location} with the force and the point in the body's own frame, as it is now — a thruster on a
     * limb.
     *
     * @param force    newtons, along the body's own axes
     * @param location where, in the body's own frame
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code AddForceAtLocationLocal}.
     */
    @ScriptCallable(category = "es_physics")
    public void addForceAtLocationLocal(@ScriptPin(name = "Force") Vector3f force, Vector3f location, String boneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.addForceAtLocationLocal(force, location, none(boneName));
        }
    }

    /**
     * Pushes every body at and under a bone through its centre for the next tick.
     *
     * @param force       newtons for each; blocks per second² with Accel Change
     * @param boneName    the bone they hang from; none, with Include Self, is every body
     * @param accelChange the force is an acceleration, each one's mass left out
     * @param includeSelf the bone's own body too
     * @implNote Unreal's {@code AddForceToAllBodiesBelow}.
     */
    @ScriptCallable(category = "es_physics")
    public void addForceToAllBodiesBelow(
            @ScriptPin(name = "Force") Vector3f force,
            String boneName,
            boolean accelChange,
            @ScriptPin(defaultValue = "true") boolean includeSelf) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.addForceToAllBodiesBelow(force, none(boneName), accelChange, includeSelf);
        }
    }

    /**
     * Turns a bone's body about the world's axes for the next tick.
     *
     * @param torque      N·m about each axis; radians per second² with Accel Change
     * @param boneName    the bone; none for the root body
     * @param accelChange the torque is a change of spin a second, how hard it turns left out
     * @implNote Unreal's {@code AddTorqueInRadians}.
     */
    @ScriptCallable(category = "es_physics")
    public void addTorqueInRadians(Vector3f torque, String boneName, boolean accelChange) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.addTorqueInRadians(torque, none(boneName), accelChange);
        }
    }

    /**
     * {@code Add Torque in Radians}, in degrees.
     *
     * @param torque      the torque, in degrees; degrees per second² with Accel Change
     * @param boneName    the bone; none for the root body
     * @param accelChange the torque is a change of spin a second, how hard it turns left out
     * @implNote Unreal's {@code AddTorqueInDegrees}.
     */
    @ScriptCallable(category = "es_physics")
    public void addTorqueInDegrees(Vector3f torque, String boneName, boolean accelChange) {
        addTorqueInRadians(radians(torque), boneName, accelChange);
    }

    /**
     * Pushes the bodies within a radius away from a point, or pulls them toward it with a negative strength — a blast.
     * The strength is shared by mass, so all of the body moves alike, unless Vel Change makes it each one's change of
     * speed; the Rigid Body nodes' bodies are pushed too.
     *
     * @param origin    the middle, in the world
     * @param radius    how far it reaches, blocks
     * @param strength  kg times blocks per second for the whole body; blocks per second with Vel Change
     * @param falloff   Constant: as strong at the edge; Linear: fading to nothing there
     * @param velChange the strength is a change of speed for each body, its mass left out
     * @implNote Unreal's {@code AddRadialImpulse}.
     */
    @ScriptCallable(category = "es_physics")
    public void addRadialImpulse(
            Vector3d origin, float radius, float strength, RadialForceComponent.Falloff falloff, boolean velChange) {
        if (ignoreRadialImpulse || origin == null) {
            return;
        }
        pendRadial(origin, radius, strength, falloff, velChange, true);
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.addRadialImpulse(origin, radius, strength, falloff, velChange);
        }
    }

    /**
     * {@code Add Radial Impulse} as a force for the next tick — a wind from a point, called every tick it blows.
     *
     * @param origin      the middle, in the world
     * @param radius      how far it reaches, blocks
     * @param strength    newtons for the whole body; blocks per second² with Accel Change
     * @param falloff     Constant: as strong at the edge; Linear: fading to nothing there
     * @param accelChange the strength is an acceleration for each body, its mass left out
     * @implNote Unreal's {@code AddRadialForce}.
     */
    @ScriptCallable(category = "es_physics")
    public void addRadialForce(
            Vector3d origin, float radius, float strength, RadialForceComponent.Falloff falloff, boolean accelChange) {
        if (ignoreRadialForce || origin == null) {
            return;
        }
        pendRadial(origin, radius, strength, falloff, accelChange, false);
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.addRadialForce(origin, radius, strength, falloff, accelChange);
        }
    }

    /**
     * Sets how fast a bone's body moves, blocks per second.
     *
     * @param newVel       the speed and direction
     * @param addToCurrent add it to the speed it has
     * @param boneName     the bone; none for the root body
     * @implNote Unreal's {@code SetPhysicsLinearVelocity}.
     */
    @ScriptCallable(category = "es_physics")
    public void setPhysicsLinearVelocity(Vector3f newVel, boolean addToCurrent, String boneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setPhysicsLinearVelocity(newVel, addToCurrent, none(boneName));
        }
    }

    /**
     * How fast a bone's body moves, blocks per second.
     *
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code GetPhysicsLinearVelocity}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    public Vector3f getPhysicsLinearVelocity(String boneName) {
        return physics.physicsLinearVelocity(none(boneName));
    }

    /**
     * How fast a bone's body moves at a point in the world, its turning counted.
     *
     * @param point    where, in the world
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code GetPhysicsLinearVelocityAtPoint}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    public Vector3f getPhysicsLinearVelocityAtPoint(Vector3d point, String boneName) {
        return physics.physicsLinearVelocityAtPoint(point, none(boneName));
    }

    /**
     * Sets how fast every body moves.
     *
     * @param newVel       the speed and direction, blocks per second
     * @param addToCurrent add it to the speed each has
     * @implNote Unreal's {@code SetAllPhysicsLinearVelocity}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllPhysicsLinearVelocity(Vector3f newVel, boolean addToCurrent) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setAllPhysicsLinearVelocity(newVel, addToCurrent);
        }
    }

    /**
     * Sets how fast every body at and under a bone moves.
     *
     * @param boneName       the bone they hang from
     * @param linearVelocity the speed and direction, blocks per second
     * @param includeSelf    the bone's own body too
     * @implNote Unreal's {@code SetAllBodiesBelowLinearVelocity}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllBodiesBelowLinearVelocity(
            String boneName, Vector3f linearVelocity, @ScriptPin(defaultValue = "true") boolean includeSelf) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setAllBodiesBelowLinearVelocity(none(boneName), linearVelocity, includeSelf);
        }
    }

    /**
     * How fast a bone's body moves, blocks per second.
     *
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code GetBoneLinearVelocity}.
     */
    @ScriptCallable(category = "es_physics")
    public Vector3f getBoneLinearVelocity(String boneName) {
        return physics.physicsLinearVelocity(none(boneName));
    }

    /**
     * Sets how fast a bone's body spins about the world's axes, radians per second.
     *
     * @param newAngVel    the spin about each axis
     * @param addToCurrent add it to the spin it has
     * @param boneName     the bone; none for the root body
     * @implNote Unreal's {@code SetPhysicsAngularVelocityInRadians}.
     */
    @ScriptCallable(category = "es_physics")
    public void setPhysicsAngularVelocityInRadians(Vector3f newAngVel, boolean addToCurrent, String boneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setPhysicsAngularVelocityInRadians(newAngVel, addToCurrent, none(boneName));
        }
    }

    /**
     * {@code Set Physics Angular Velocity in Radians}, in degrees per second.
     *
     * @param newAngVel    the spin about each axis, degrees per second
     * @param addToCurrent add it to the spin it has
     * @param boneName     the bone; none for the root body
     * @implNote Unreal's {@code SetPhysicsAngularVelocityInDegrees}.
     */
    @ScriptCallable(category = "es_physics")
    public void setPhysicsAngularVelocityInDegrees(Vector3f newAngVel, boolean addToCurrent, String boneName) {
        setPhysicsAngularVelocityInRadians(radians(newAngVel), addToCurrent, boneName);
    }

    /**
     * How fast a bone's body spins about the world's axes, radians per second.
     *
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code GetPhysicsAngularVelocityInRadians}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    public Vector3f getPhysicsAngularVelocityInRadians(String boneName) {
        return physics.physicsAngularVelocityInRadians(none(boneName));
    }

    /**
     * How fast a bone's body spins, degrees per second.
     *
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code GetPhysicsAngularVelocityInDegrees}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    public Vector3f getPhysicsAngularVelocityInDegrees(String boneName) {
        return degrees(physics.physicsAngularVelocityInRadians(none(boneName)));
    }

    /**
     * Sets how fast every body spins, each about its own centre.
     *
     * @param newAngVel    the spin about each world axis, radians per second
     * @param addToCurrent add it to the spin each has
     * @implNote Unreal's {@code SetAllPhysicsAngularVelocityInRadians}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllPhysicsAngularVelocityInRadians(Vector3f newAngVel, boolean addToCurrent) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setAllPhysicsAngularVelocityInRadians(newAngVel, addToCurrent);
        }
    }

    /**
     * {@code Set All Physics Angular Velocity in Radians}, in degrees per second.
     *
     * @param newAngVel    the spin about each world axis, degrees per second
     * @param addToCurrent add it to the spin each has
     * @implNote Unreal's {@code SetAllPhysicsAngularVelocityInDegrees}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllPhysicsAngularVelocityInDegrees(Vector3f newAngVel, boolean addToCurrent) {
        setAllPhysicsAngularVelocityInRadians(radians(newAngVel), addToCurrent);
    }

    /**
     * Wakes every body, so a resting one moves again.
     *
     * @implNote Unreal's {@code WakeAllRigidBodies}.
     */
    @ScriptCallable(category = "es_physics")
    public void wakeAllRigidBodies() {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.wakeAllRigidBodies();
            wakeWatch.quiet(); // on purpose: not told, as in Unreal
        }
    }

    /**
     * Puts every body to sleep where it is — still until something touches or pushes it.
     *
     * @implNote Unreal's {@code PutAllRigidBodiesToSleep}.
     */
    @ScriptCallable(category = "es_physics")
    public void putAllRigidBodiesToSleep() {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.putAllRigidBodiesToSleep();
            wakeWatch.quiet();
        }
    }

    /**
     * Wakes a bone's body.
     *
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code WakeRigidBody}.
     */
    @ScriptCallable(category = "es_physics")
    public void wakeRigidBody(String boneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.wakeRigidBody(none(boneName));
            wakeWatch.quiet();
        }
    }

    /**
     * Puts a bone's body to sleep where it is.
     *
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code PutRigidBodyToSleep}.
     */
    @ScriptCallable(category = "es_physics")
    public void putRigidBodyToSleep(String boneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.putRigidBodyToSleep(none(boneName));
            wakeWatch.quiet();
        }
    }

    /**
     * Whether any simulating body is awake — moving, or able to.
     *
     * @implNote Unreal's {@code IsAnyRigidBodyAwake}.
     */
    @ScriptCallable(category = "es_physics")
    public boolean isAnyRigidBodyAwake() {
        return physics.isAnyRigidBodyAwake();
    }

    /**
     * Lets every body fall, or none — a body whose asset says it does not fall still does not.
     *
     * @param gravityEnabled whether they fall
     * @implNote Unreal's {@code SetEnableGravity}.
     */
    @ScriptCallable(category = "es_physics")
    public void setEnableGravity(boolean gravityEnabled) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setEnableGravity(gravityEnabled);
        }
    }

    /**
     * Whether the bodies fall, as Set Enable Gravity last said.
     *
     * @implNote Unreal's {@code IsGravityEnabled}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    public boolean isGravityEnabled() {
        return physics.isGravityEnabled();
    }

    /**
     * Lets a bone's body fall, or not.
     *
     * @param enableGravity whether it falls
     * @param boneName      the bone; none for the root body
     * @implNote Unreal's {@code SetEnableBodyGravity}.
     */
    @ScriptCallable(category = "es_physics")
    public void setEnableBodyGravity(boolean enableGravity, String boneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setEnableBodyGravity(enableGravity, none(boneName));
        }
    }

    /**
     * Whether a bone's body falls.
     *
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code IsBodyGravityEnabled}.
     */
    @ScriptCallable(category = "es_physics")
    public boolean isBodyGravityEnabled(String boneName) {
        return physics.isBodyGravityEnabled(none(boneName));
    }

    /**
     * Lets the bodies at and under a bone fall, or not.
     *
     * @param enableGravity whether they fall
     * @param boneName      the bone they hang from; none, with Include Self, is every body
     * @param includeSelf   the bone's own body too
     * @implNote Unreal's {@code SetEnableGravityOnAllBodiesBelow}.
     */
    @ScriptCallable(category = "es_physics")
    public void setEnableGravityOnAllBodiesBelow(
            boolean enableGravity, String boneName, @ScriptPin(defaultValue = "true") boolean includeSelf) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setEnableGravityOnAllBodiesBelow(enableGravity, none(boneName), includeSelf);
        }
    }

    /**
     * What all the bodies weigh, kilograms; 0 while there are none.
     *
     * @implNote Unreal's {@code GetMass}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    public float getMass() {
        return physics.mass();
    }

    /**
     * What a bone's body weighs, kilograms. Its mass scale is in that already; Scale Mass multiplies by it once more.
     *
     * @param boneName  the bone; none for the root body
     * @param scaleMass times its mass scale
     * @implNote Unreal's {@code GetBoneMass}, whose Scale Mass applies the scale a second time too.
     */
    @ScriptCallable(category = "es_physics")
    public float getBoneMass(String boneName, @ScriptPin(defaultValue = "true") boolean scaleMass) {
        return physics.boneMass(none(boneName), scaleMass);
    }

    /**
     * Where all of the bodies balance, in the world.
     *
     * @implNote Unreal's {@code GetSkeletalCenterOfMass}.
     */
    @ScriptCallable(category = "es_physics")
    public Vector3d getSkeletalCenterOfMass() {
        return physics.skeletalCenterOfMass();
    }

    /**
     * Where a bone's body balances, in the world.
     *
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code GetCenterOfMass}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    public Vector3d getCenterOfMass(String boneName) {
        return physics.centerOfMass(none(boneName));
    }

    /**
     * Moves where a bone's body balances, in its own frame from where its shapes put it.
     *
     * @param centerOfMassOffset how far, blocks, along the body's own axes
     * @param boneName           the bone; none for the root body
     * @implNote Unreal's {@code SetCenterOfMass}.
     */
    @ScriptCallable(category = "es_physics")
    public void setCenterOfMass(Vector3f centerOfMassOffset, String boneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setCenterOfMass(centerOfMassOffset, none(boneName));
        }
    }

    /**
     * Makes a bone's body heavier or lighter than its shapes and material make it.
     *
     * @param boneName  the bone; none for the root body
     * @param massScale times what it weighs
     * @implNote Unreal's {@code SetMassScale}.
     */
    @ScriptCallable(category = "es_physics")
    public void setMassScale(String boneName, @ScriptPin(defaultValue = "1") float massScale) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setMassScale(none(boneName), massScale);
        }
    }

    /**
     * How much heavier or lighter a bone's body is than its shapes and material make it.
     *
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code GetMassScale}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    public float getMassScale(String boneName) {
        return physics.massScale(none(boneName));
    }

    /**
     * Makes every body heavier or lighter than its shapes and material make it.
     *
     * @param massScale times what each weighs
     * @implNote Unreal's {@code SetAllMassScale}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllMassScale(@ScriptPin(defaultValue = "1") float massScale) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setAllMassScale(massScale);
        }
    }

    /**
     * Makes a bone's body weigh so many kilograms — or with Override Mass off, what its shapes and material make it again.
     *
     * @param boneName     the bone; none for the root body
     * @param massInKg     what it weighs
     * @param overrideMass whether it weighs that, or what its shapes make it
     * @implNote Unreal's {@code SetMassOverrideInKg}.
     */
    @ScriptCallable(category = "es_physics")
    public void setMassOverrideInKg(
            String boneName,
            @ScriptPin(defaultValue = "1") float massInKg,
            @ScriptPin(defaultValue = "true") boolean overrideMass) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setMassOverrideInKg(none(boneName), massInKg, overrideMass);
        }
    }

    /**
     * How hard a bone's body is to turn about each of its own axes, kg·block².
     *
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code GetInertiaTensor}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    public Vector3f getInertiaTensor(String boneName) {
        return physics.inertiaTensor(none(boneName));
    }

    /**
     * A spin a second times how hard a bone's body is to turn, in the world — the torque that turns it that fast.
     *
     * @param inputVector the change of spin a second, radians, about the world's axes
     * @param boneName    the bone; none for the root body
     * @implNote Unreal's {@code ScaleByMomentOfInertia}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    public Vector3f scaleByMomentOfInertia(Vector3f inputVector, String boneName) {
        return physics.scaleByMomentOfInertia(inputVector, none(boneName));
    }

    /**
     * Sweeps a bone's body when it moves fast, so it does not pass through thin things.
     *
     * @param useCcd   whether it is swept
     * @param boneName the bone; none for the root body
     * @implNote Unreal's {@code SetUseCCD}.
     */
    @ScriptCallable(category = "es_physics", displayName = "Set Use CCD")
    public void setUseCcd(boolean useCcd, String boneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setUseCcd(useCcd, none(boneName));
        }
    }

    /**
     * Sweeps every body when it moves fast.
     *
     * @param useCcd whether they are swept
     * @implNote Unreal's {@code SetAllUseCCD}.
     */
    @ScriptCallable(category = "es_physics", displayName = "Set All Use CCD")
    public void setAllUseCcd(boolean useCcd) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setAllUseCcd(useCcd);
        }
    }

    /**
     * Makes every body touch as a physical material does — its friction and bounce — or each its own again for none. What
     * they weigh stays as their own materials make it.
     *
     * @param newPhysMaterial the physical material; none for each body's own
     * @implNote Unreal's {@code SetPhysMaterialOverride}, which leaves the mass to the bodies' own materials too.
     */
    @ScriptCallable(category = "es_physics")
    public void setPhysMaterialOverride(
            @ScriptPin(kind = "asset:" + ESAssetKinds.PHYSICAL_MATERIAL_ID) String newPhysMaterial) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setPhysMaterialOverride(
                    newPhysMaterial == null || newPhysMaterial.isBlank()
                            ? null
                            : assets().get(ESAssetKinds.PHYSICAL_MATERIAL, newPhysMaterial));
        }
    }

    /**
     * Swaps one joint to a constraint profile of the physics asset.
     *
     * @param jointName         the joint: its child bone's name, unless renamed
     * @param profileName       the profile; none for the joint's default
     * @param defaultIfNotFound a joint the profile does not have goes back to its default, rather than stay as it is
     * @implNote Unreal's {@code SetConstraintProfile}.
     */
    @ScriptCallable(category = "es_physics")
    public void setConstraintProfile(
            String jointName, @ScriptPin(name = "Profile Name") String profileName, boolean defaultIfNotFound) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setConstraintProfile(jointName, none(profileName), defaultIfNotFound);
        }
    }

    /**
     * Swaps every joint to a constraint profile of the physics asset — loose for a fall, stiff for a pose.
     *
     * @param profileName       the profile; none for each joint's default
     * @param defaultIfNotFound a joint the profile does not have goes back to its default, rather than stay as it is
     * @implNote Unreal's {@code SetConstraintProfileForAll}.
     */
    @ScriptCallable(category = "es_physics")
    public void setConstraintProfileForAll(
            @ScriptPin(name = "Profile Name") String profileName, boolean defaultIfNotFound) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setConstraintProfileForAll(none(profileName), defaultIfNotFound);
        }
    }

    /**
     * The joint name of one of the physics asset's constraints, by its index — what On Constraint Broken hands over.
     *
     * @param constraintIndex the asset's constraint index
     * @return the joint name; none for no such constraint
     * @implNote Unreal's {@code FindConstraintBoneName}.
     */
    @ScriptCallable(category = "es_physics")
    public String findConstraintBoneName(int constraintIndex) {
        String name = physics.findConstraintBoneName(constraintIndex);
        return name == null ? "" : name;
    }

    /**
     * Breaks a joint and gives the bone's body a push where the blow lands — a limb torn loose. What hangs from a broken
     * joint is let go into the simulation, its joints' motors off.
     *
     * @param impulse     kg times blocks per second on the bone's body
     * @param hitLocation where, in the world
     * @param boneName    the joint: its child bone's name, unless renamed
     * @implNote Unreal's {@code BreakConstraint}.
     */
    @ScriptCallable(category = "es_physics")
    public void breakConstraint(Vector3f impulse, Vector3d hitLocation, String boneName) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null && none(boneName) != null) {
            p.breakConstraint(impulse, hitLocation, boneName);
        }
    }

    /**
     * Holds a joint to these angles either way — 0 locks that axis, 180 or more frees it.
     *
     * @param boneName          the joint: its child bone's name, unless renamed
     * @param swing1LimitAngle  degrees
     * @param twistLimitAngle   degrees
     * @param swing2LimitAngle  degrees
     * @implNote Unreal's {@code SetAngularLimits}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAngularLimits(
            String boneName, float swing1LimitAngle, float twistLimitAngle, float swing2LimitAngle) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null && none(boneName) != null) {
            p.setAngularLimits(boneName, swing1LimitAngle, twistLimitAngle, swing2LimitAngle);
        }
    }

    /**
     * A joint's angles now, degrees — what Get Current Joint Angles hands over.
     *
     * @param swing1Angle the first swing, degrees
     * @param twistAngle  the twist about the joint's own axis, degrees
     * @param swing2Angle the second swing, degrees
     */
    @ScriptStruct
    public record JointAnglesInDegrees(
            @ScriptProperty float swing1Angle, @ScriptProperty float twistAngle, @ScriptProperty float swing2Angle) {}

    /**
     * A joint's angles now, as its limits measure them, degrees; all 0 for none or a broken one.
     *
     * @param boneName the joint: its child bone's name, unless renamed
     * @implNote Unreal's {@code GetCurrentJointAngles}.
     */
    @ScriptCallable(category = "es_physics")
    @ScriptPin(split = true)
    public JointAnglesInDegrees getCurrentJointAngles(String boneName) {
        JointAngles angles = new JointAngles();
        if (none(boneName) == null || !physics.currentJointAngles(boneName, angles)) {
            return new JointAnglesInDegrees(0, 0, 0);
        }
        return new JointAnglesInDegrees(
                (float) Math.toDegrees(angles.swing1), (float) Math.toDegrees(angles.twist), (float)
                        Math.toDegrees(angles.swing2));
    }

    /**
     * Turns every joint's angular motor toward its target orientation on or off — twist and swing each.
     *
     * @param enableSwingDrive      the swing motor
     * @param enableTwistDrive      the twist motor
     * @param skipCustomPhysicsType leave the joints of the asset's Simulated and Kinematic bodies as they are
     * @implNote Unreal's {@code SetAllMotorsAngularPositionDrive}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllMotorsAngularPositionDrive(
            boolean enableSwingDrive, boolean enableTwistDrive, boolean skipCustomPhysicsType) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setAllMotorsAngularPositionDrive(enableSwingDrive, enableTwistDrive, skipCustomPhysicsType);
        }
    }

    /**
     * Turns every joint's angular motor toward its target spin on or off.
     *
     * @param enableSwingDrive      the swing motor
     * @param enableTwistDrive      the twist motor
     * @param skipCustomPhysicsType leave the joints of the asset's Simulated and Kinematic bodies as they are
     * @implNote Unreal's {@code SetAllMotorsAngularVelocityDrive}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllMotorsAngularVelocityDrive(
            boolean enableSwingDrive, boolean enableTwistDrive, boolean skipCustomPhysicsType) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null) {
            p.setAllMotorsAngularVelocityDrive(enableSwingDrive, enableTwistDrive, skipCustomPhysicsType);
        }
    }

    /**
     * How strong every joint's angular motors are, their stiffness and damping given as a spring, the way the physics
     * asset gives them.
     *
     * @param spring                how hard they pull and how they settle
     * @param forceLimit            the most torque they use, N·m; 0 for no limit
     * @param skipCustomPhysicsType leave the joints of the asset's Simulated and Kinematic bodies as they are
     * @implNote Unreal's {@code SetAllMotorsAngularDriveParams}, with its stiffness and damping written as the physics
     *     asset writes them.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllMotorsAngularDriveParams(SpringSetting spring, float forceLimit, boolean skipCustomPhysicsType) {
        PoseSourcePhysics p = physicsInLevel();
        if (p != null && spring != null) {
            p.setAllMotorsAngularDriveParams(spring, forceLimit, skipCustomPhysicsType);
        }
    }

    /**
     * The pose as it is drawn now — the simulation blended in — kept to come back to. What a body getting up from lying
     * as a ragdoll blends out of; an Animation Blueprint keeps one by name with Save Pose Snapshot. Not valid while
     * there is no pose.
     *
     * @return the snapshot
     * @implNote Unreal's {@code SnapshotPose}.
     */
    @ScriptCallable(category = "es_anim")
    public PoseSnapshot snapshotPose() {
        Skeleton skeleton = poseSkeleton();
        ModelPose pose = modelPose();
        return skeleton == null || pose == null ? PoseSnapshot.INVALID : PoseSnapshot.of("", skeleton, pose);
    }

    private static Vector3f radians(Vector3fc degrees) {
        return new Vector3f(degrees).mul((float) (Math.PI / 180));
    }

    private static Vector3f degrees(Vector3fc radians) {
        return new Vector3f(radians).mul((float) (180 / Math.PI));
    }

    /**
     * Wires the array directly — what the importer does, since it created the bones itself.
     *
     * @param boneObjects a null entry becomes an unset reference, never a null slot: the index is the joint, and a
     *                    null would serialize as the string "null"
     */
    public void setBones(ESObject[] boneObjects) {
        releaseBones();
        bones = new ESObjectRef[boneObjects.length];
        for (int i = 0; i < boneObjects.length; i++) {
            bones[i] = boneObjects[i] == null ? new ESObjectRef() : new ESObjectRef(boneObjects[i]);
        }
        bindBones();
    }

    /**
     * Fills {@link #bones} by matching the skeleton's joint names against the objects under {@link #rootBone} — an
     * authoring action for hand-built trees, never a per-frame lookup.
     *
     * <p>The skeleton is the one this component names ({@link #skeletonRef()}), looked up now, else the one being
     * posed. Named first because a prefab being edited poses nothing: a pose source added there by hand (an Animation
     * Blueprint in place of an import's Animation) found no skeleton, kept no bones and stood in its rest pose in the
     * game.
     */
    public void rebindByName() {
        String stated = skeletonRef();
        rebindByName(stated.isEmpty() ? poseSkeleton() : assets().get(ESAssetKinds.SKELETON, stated));
    }

    /** Whether no joint has an object yet: a pose source added by hand, before its rig is complete. */
    protected boolean hasNoBones() {
        return bones.length == 0;
    }

    /**
     * The same, against a skeleton the caller states: {@link #poseSkeleton()} only answers once a graph has compiled,
     * and a rig swapped in after an import has to be re-matched before then or the first frames drive the wrong
     * objects. Null (nothing resolved) leaves the existing array alone rather than clearing it.
     */
    public void rebindByName(@Nullable Skeleton skeleton) {
        ESObject root = owner == null ? null : rootBone.resolve(owner.root());
        if (skeleton == null || root == null) {
            return;
        }
        Map<String, ESObject> byName = new HashMap<>();
        ESObject.collectByName(root, byName);
        releaseBones();
        bones = new ESObjectRef[skeleton.jointCount()];
        for (int i = 0; i < bones.length; i++) {
            bones[i] = new ESObjectRef(byName.get(skeleton.joint(i).name()));
        }
    }

    /**
     * The object carrying this component, which is the rig: {@link #bindBones()} binds the bones of the skeleton this
     * component poses.
     */
    @Nullable
    @Override
    public ESObject poseRoot() {
        return owner;
    }

    // ---- physics ----

    /** The physics half: its bodies, which of them simulate, how much of them the pose takes (UE's names). */
    public PoseSourcePhysics physics() {
        return physics;
    }

    /**
     * The physics half in the game (doc 56 §20): in its level's scene, on this source's physics asset as it is now — set if
     * they are not, so a call that needs bodies makes them in the level, where every ragdoll meets the blocks, the level's
     * rigid bodies and the others. Null outside a level (a document: the editor's preview sets its own scene) or where the
     * level has no physics. On the level's thread.
     */
    @Nullable
    public PoseSourcePhysics physicsInLevel() {
        PrefabInstance tree = tree();
        Level level = tree == null ? null : tree.level();
        LevelPhysicsScene scene = level == null ? null : LevelPhysicsScene.of(level);
        if (scene == null) {
            return null;
        }
        ESAssets assets = assets();
        physics.setScene(scene);
        physics.setPhysicsAsset(
                physicsAsset.isEmpty() ? null : assets.get(ESAssetKinds.PHYSICS_ASSET, physicsAsset.ref()));
        physics.setMaterials(
                ref -> ref == null || ref.isEmpty() ? null : assets.get(ESAssetKinds.PHYSICAL_MATERIAL, ref));
        return physics;
    }

    /** The animation's pose before physics is blended in, local to each joint's parent; null when there is none. */
    @Nullable
    @Override
    public LocalPose animationPose() {
        return null;
    }

    /**
     * The level's place, the tree's own origin added in doubles: an object's transform is in its tree's frame (on an
     * entity, the entity's), and a ragdoll made from that stood at the level's zero, not where the body is (doc 56
     * §20). Measured from that origin as a collider is ({@link ESObject#levelMatrix}), so a float keeps its precision
     * far out.
     */
    @Override
    public void modelToWorld(Matrix4d dest, float partialTicks) {
        ESObject root = poseRoot();
        if (root == null) {
            dest.identity();
            return;
        }
        PrefabInstance tree = tree();
        Vec3 origin = tree == null ? Vec3.ZERO : tree.levelOrigin(partialTicks);
        dest.set(root.levelMatrix(new Matrix4f(), partialTicks, origin.x, origin.y, origin.z));
        dest.m30(dest.m30() + origin.x).m31(dest.m31() + origin.y).m32(dest.m32() + origin.z);
    }

    /**
     * Blends the physics into the pose again from the animation's — after a scene stepped and before the frame is drawn,
     * as UE blends at the end of its physics tick. What the frame's evaluation does on its own; this is for an owner that
     * steps its scene after it (the editor's preview).
     */
    public void refreshPhysicsPose() {
        if (physics.isBlending()) {
            physics.blend();
            onPhysicsPose();
        }
    }

    /** The pose drawn replaced whole by one kept from before — what an editor's replay of its simulation shows. */
    public void showPose(ModelPose pose) {
        ModelPose drawn = modelPose();
        if (drawn != null && drawn.size() == pose.size()) {
            for (int i = 0; i < pose.size(); i++) {
                drawn.matrix(i).set(pose.matrix(i));
            }
            onPhysicsPose();
        }
    }

    /** The pose drawn was just changed by the physics: a source counting its poses counts it. */
    protected void onPhysicsPose() {}

    /** Points every bound object at this component's pose. Called when the pose is (re)built. */
    protected void bindBones() {
        releaseBones();
        if (owner == null) {
            return;
        }
        // Not on a tree being edited (PrefabInstance.beingEdited): a bound joint reads its matrix out of the live pose
        // and ignores its own TRS, so every transform under the rig would be read-only (the Inspector's fields and the
        // gizmo do nothing). An asset being edited shows the transforms it was authored with.
        var tree = owner.tree();
        if (tree != null && tree.beingEdited()) {
            return;
        }
        ESObject root = owner.root();
        driven = new ESObject[bones.length];
        for (int i = 0; i < bones.length; i++) {
            ESObject bone = bones[i] == null ? null : bones[i].resolve(root);
            if (bone != null) {
                bone.transform().bindToJoint(this, i);
                driven[i] = bone;
            }
        }
    }

    /**
     * How many of its bones are bound to objects right now, for a debugger to compare with the skeleton's joint count:
     * a bone that found no object is a part of the body that will not move, and nothing else says so.
     */
    public int boundBoneCount() {
        int bound = 0;
        for (ESObject bone : driven) {
            if (bone != null) {
                bound++;
            }
        }
        return bound;
    }

    /**
     * The pose source this rig hangs from: up from the object above {@code from}, each step to what an object is
     * attached to on another mount, else to its parent, the first object that a source's bone is or that carries an
     * active source other than {@code self}. What a Follow Pose follows and a Copy Pose node's Use Attached Parent
     * copies (doc 76 §10.4, §10.5).
     *
     * @implNote Unreal walks {@code GetAttachParent} to the first skeletal mesh component
     *     ({@code AnimNode_CopyPoseFromMesh.cpp}); a bone stands in for the mesh, as our bones are objects.
     */
    @Nullable
    public static PoseSourceComponent attachedParentSource(@Nullable ESObject from, @Nullable IPoseSource self) {
        ESObject at = from;
        while (at != null) {
            ESObject attached = at.attachTarget();
            at = attached != null ? attached : at.parent();
            if (at == null) {
                return null;
            }
            if (at.transform().jointSource() instanceof PoseSourceComponent bound && bound != self) {
                return bound;
            }
            for (ESComponent each : at.components()) {
                if (each instanceof PoseSourceComponent source && source != self && source.isActive()) {
                    return source;
                }
            }
        }
        return null;
    }

    /**
     * Whether {@code source}'s pose this frame is finished before this component's frame work runs, so it can be read
     * on the worker: a tree of the same entity evaluated in an earlier wave. Otherwise it may be being written
     * meanwhile, and the reader copies the last one on the game thread instead.
     */
    protected final boolean posedBefore(IPoseSource source) {
        ESObject rig = source.poseRoot();
        PrefabInstance theirs = rig == null ? null : rig.tree();
        PrefabInstance mine = tree();
        ESEntityRuntime entity = mine == null ? null : mine.entity();
        return entity != null && theirs != null && entity.evaluatesBefore(theirs, mine);
    }

    /** Hands the bones back their own transforms — what "nothing is animating this" looks like. */
    protected void releaseBones() {
        for (ESObject bone : driven) {
            if (bone != null) {
                bone.transform().bindToJoint(null, -1);
            }
        }
        driven = new ESObject[0];
    }

    /**
     * Started running means the rig is mine, whether or not anything is posing it yet.
     *
     * <p>Binding is not posing, and a collider on a bone depends on the difference. A bound joint with no live pose
     * falls back to its own TRS as an unbound object does, so nothing that draws or moves can tell them apart; but
     * {@link ESTransform#isBoundToJoint()} can, and {@code ColliderComponent} takes such a volume out of the world
     * rather than leave it at the reference pose (doc 28 §5.4).
     *
     * <p>{@link #bindBones()} used to run only when a pose was built, so on a server with
     * {@code ServerPoseEvaluation.NEVER} (the default) every imported rig stayed unbound, and a sword's hurt box sat at
     * the body's origin as an ordinary object: the swing hit whatever stood next to the attacker's feet.
     *
     * <p>Fires on every activation, so a component switched off and on again takes its rig back.
     */
    @Override
    public void onEnable() {
        bindBones();
    }

    /**
     * Stopped running means stopped driving. A bone bound to a pose nobody is evaluating does not fall back to its
     * reference pose: it freezes at whatever that pose last held, and nothing says why. So switching this component
     * off, switching off the object it is on or any ancestor, unmounting the prefab or despawning the entity all have
     * to hand the bones back, and all of them arrive here. Re-enabling binds again ({@link #onEnable}).
     */
    @Override
    public void onDisable() {
        stopPostPoseStages();
        releaseBones();
        // its bodies go with it, as UE's component's physics state is destroyed with it
        physics.term();
    }

    /**
     * The physics asset's bodies are carried along at the next tick, simulated ones too, rather than dragged there.
     *
     * @implNote Unreal's skeletal mesh {@code OnUpdateTransform}: {@code UpdateKinematicBonesToAnim} with the teleport.
     */
    @Override
    public void onTeleported() {
        physics.teleported();
    }

    /**
     * Also on detach, which is not the same event: {@link #onDisable()} covers a component that was running. A
     * hand-built tree nobody has adopted never runs ({@code isActive()} needs an owner), yet {@link #bindBones()} works
     * there, so a component removed from one would keep its rig hostage. The release is idempotent, so covering both is
     * safe.
     */
    @Override
    public void onDetach() {
        stopPostPoseStages();
        releaseBones();
        physics.term();
    }

    /** The rig references were just replaced, so whatever they were driving is no longer ours. */
    @Override
    public void afterDeserialize() {
        releaseBones();
        applyPhysicsSettings();
    }
}
