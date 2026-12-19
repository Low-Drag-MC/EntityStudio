package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.*;
import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodyTeleportType;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ControlRigNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.CopyPoseFromMeshNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SlotNode;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontagePose;
import com.lowdragmc.entitystudio.core.montage.MontageReplication;
import com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.notify.NotifyDispatcher;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.retarget.IKRetargetResolver;
import com.lowdragmc.entitystudio.core.retarget.IKRetargeter;
import com.lowdragmc.entitystudio.core.retarget.IKRig;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.skeleton.SkeletonResolver;
import com.lowdragmc.entitystudio.core.state.*;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.core.wind.WindQuery;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate;
import com.lowdragmc.entitystudio.runtime.animation.EntityAnimator;
import com.lowdragmc.entitystudio.runtime.animation.ExposedVariables;
import com.lowdragmc.entitystudio.runtime.animation.SharedBindings;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.collision.BlockColumnProbe;
import com.lowdragmc.entitystudio.runtime.combat.AttackReports;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline;
import com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution;
import com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs;
import com.lowdragmc.entitystudio.runtime.movement.*;
import com.lowdragmc.entitystudio.runtime.notify.PlayEndClaims;
import com.lowdragmc.entitystudio.runtime.preload.PreloadContext;
import com.lowdragmc.entitystudio.runtime.preload.Preloaded;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds;
import com.lowdragmc.entitystudio.runtime.warp.WarpEvents;
import com.lowdragmc.entitystudio.runtime.wind.WindSources;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Runs an Animation Blueprint and outputs a {@link ModelPose} (doc 17 D4, §5). One implementation, editor and world
 * alike.
 *
 * <p>{@link EntityAnimator} is its kernel — the per-entity graph instance and the pose buffers — while binding sharing
 * stays here, through {@link com.lowdragmc.entitystudio.runtime.animation.SharedBindings}, so a thousand entities
 * playing one blueprint compile it once.
 *
 * <p>Consumers take the pose from {@link IPoseSource}: skinned renderers build their palette from it, and the rig's
 * bone objects read their world matrix out of it ({@code ESObject.bindToJoint}), so anything parented under a bone
 * follows it with no extra concept.
 */
public class AnimationBlueprintComponent extends PoseSourceComponent {

    @Configurable(name = "es.abp.blueprint")
    @ESAssetRef(ESAssetKinds.BLUEPRINT_ID)
    private AssetRef blueprint = AssetRef.EMPTY;

    @Configurable(name = "es.abp.skeleton")
    @ESAssetRef(ESAssetKinds.SKELETON_ID)
    private AssetRef skeleton = AssetRef.EMPTY;
    /**
     * Blueprints whose animation layers override this one's — Unreal's {@code Link Anim Class Layers} (doc 06 §5.15).
     * A list because two blueprints can each implement part of the set.
     *
     * <p>Order matters when two overlays implement the same layer: they are linked top to bottom and each link replaces
     * the one before, so the lower one fills it ({@link #applyLayerLinks}). Hence the list can be reordered.
     */
    @Configurable(name = "es.abp.layer_overlay", tips = "es.abp.layer_overlay.tip")
    @ESAssetRef(ESAssetKinds.BLUEPRINT_ID)
    @ConfigList(canReorder = true)
    private List<AssetRef> layers = new ArrayList<>();
    /** A copy of {@link #layers} as {@link #setLayers} last took it — see there for why not the field itself. */
    private transient List<AssetRef> layersSet = List.of();

    @Configurable(name = "speed")
    private float speed = 1f;

    /**
     * Whether the server poses this entity while a montage plays — see {@link ServerPoseEvaluation}. Off by default: a
     * server needs no pose to advance a montage, fire its notifies or move the body by its root motion. On, a
     * joint-bound object has a real matrix on the server while a montage plays, which is what a hit test against a hand
     * or a weapon reads.
     */
    @Configurable(name = "es.abp.server_pose", tips = "es.abp.server_pose.tip")
    private ServerPoseEvaluation serverPoseEvaluation = ServerPoseEvaluation.NEVER;

    /** Open {@link #requestServerPose} holds. */
    private transient int serverPoseHolds;

    /** Running {@link ServerPoseRequestComponent}s on this entity's mounts, as last gathered. */
    private transient int wornServerPoseRequests;

    /**
     * Whether this blueprint may be evaluated less often when it is small on screen — Unreal's
     * {@code bEnableUpdateRateOptimizations}, per component and off by default as there: an author opts a crowd in.
     *
     * <p>It used to be on by default, which throttled the player's own character too. Skipped frames are blended in
     * joint space, which is wrong for a rig whose clips disagree about an unweighted helper joint: it swings out and
     * back across every seam between two clips.
     *
     * <p>The rate itself belongs to the entity ({@code ESUpdateRate}, shared by every mount so a character and its cape
     * cannot drift apart); this says whether this blueprint obeys it.
     *
     * <p>Leave it off when:
     *
     * <ul>
     *   <li>the animation drives gameplay: root motion travels the same total distance (the skipped time is handed
     *       over) but in coarser steps, so a precise landing or a step onto a ledge can differ;
     *   <li>something must fire on an exact frame: clip events are not lost (a whole skipped step is still searched)
     *       but their timing is quantised to the update rate, up to two frames late at the default tiers — fine for a
     *       footstep, not for a frame-perfect hit window;
     *   <li>the subject is always close: it would run at full rate anyway, so the switch only adds overhead.
     * </ul>
     *
     * <p>Never applies to an editor preview: a tree with no entity has no measured size on screen, and "unmeasured"
     * must not read as "distant".
     */
    @Configurable(name = "es.abp.update_rate", tips = "es.abp.update_rate.tip")
    private boolean updateRateOptimization = false;

    /**
     * Whether the pose graph — states, blends, playheads, interpolation, the local → model pass — may be evaluated on
     * a worker thread. On by default: it is pure maths over this entity's own state and an immutable shared binding.
     * See {@link ESComponent#isParallelFrameEnabled()} for when to say no; for this component, the case is a custom
     * pose node that reaches outside its own instance.
     */
    @Configurable(name = "es.abp.parallel_pose", tips = "es.abp.parallel_pose.tip")
    private boolean parallelPoseGraph = true;

    /**
     * Whether the Event Graph may run on a worker thread. On by default.
     *
     * <p>Separate from {@link #parallelPoseGraph} because the risk is different: the pose graph is this project's own
     * code over its own data; the Event Graph is whatever an author wired up, including native functions any mod can
     * register.
     *
     * <p>Turn it off when a node in it writes something shared — reading the world, the entity or the mover is safe
     * (nothing writes them during the render), but spawning a particle, playing a sound, setting a field on another
     * entity or filling a static cache is not — or while debugging the graph. Unreal draws the same line and enforces
     * it at compile time ({@code BlueprintThreadSafe}); we have no such marker, so this switch stands in for it.
     *
     * <p>Turning this off does not turn off {@link #parallelPoseGraph}: the Event Graph runs on the render thread
     * first, and the pose graph still goes to a worker afterwards, reading what it wrote.
     */
    @Configurable(name = "es.abp.parallel_event", tips = "es.abp.parallel_event.tip")
    private boolean parallelEventGraph = true;

    /** UE's {@code bDisableRigidBodyAnimNode}: this body's Rigid Body nodes pass the animation through and hold nothing. */
    @Configurable(
            name = "es.animation.disable_rigid_body_anim_node",
            tips = "es.animation.disable_rigid_body_anim_node.tips")
    private boolean disableRigidBodyAnimNode;

    /**
     * The switches above, settable at runtime as well as authorable: a boss that has just become what the player is
     * looking at wants its update rate back whatever its size on screen says, and a blueprint about to be stepped
     * through in a debugger wants off the workers. Plain accessors rather than {@code @ConfigSetter}s because nothing
     * has to be re-resolved when they change — each is read fresh at the top of the next frame.
     */
    public boolean isUpdateRateOptimization() {
        return updateRateOptimization;
    }

    public void setUpdateRateOptimization(boolean enabled) {
        this.updateRateOptimization = enabled;
    }

    /** Opted out of the update rate, a blueprint's skeletal controls are all at bracket 0, and so is its cloth. */
    @Override
    protected int sizeBracket(@Nullable PrefabInstance tree) {
        return updateRateOptimization ? super.sizeBracket(tree) : 0;
    }

    /**
     * Takes effect on the next server tick. Turned off, the bones stay bound and unposed, so a volume on one leaves the
     * world rather than standing at the reference pose; a hold ({@link #requestServerPose}) keeps the server posing
     * whatever this says.
     */
    public void setServerPoseEvaluation(ServerPoseEvaluation value) {
        this.serverPoseEvaluation = value == null ? ServerPoseEvaluation.NEVER : value;
    }

    /** The setting as authored, without the holds on it. */
    public ServerPoseEvaluation getServerPoseEvaluation() {
        return serverPoseEvaluation;
    }

    /**
     * What the server poses this body by: the setting, raised to While Montage Playing while anything holds it there
     * ({@link #requestServerPose}).
     */
    public ServerPoseEvaluation effectiveServerPoseEvaluation() {
        return serverPoseHolds > 0 || wornServerPoseRequests > 0
                ? ServerPoseEvaluation.WHILE_MONTAGE_PLAYING
                : serverPoseEvaluation;
    }

    /**
     * Has the server pose this body while a montage plays, for as long as the returned hold is open — what needs a bone
     * where the animation puts it on the server (an attack window sweeping a blade on the hand, a shield on the arm)
     * asks for exactly the time it needs it.
     *
     * <p>Counted, never written into the setting: two holders and the author's own choice cannot undo each other, and
     * the last hold let go hands the body back to what the author set. Nothing is saved.
     *
     * <p>A hold that arrives while a montage plays poses the body at once, not at the next tick: an attack window asks
     * as it opens, from inside the tick's notifies, which run after this tick's pose was (not) taken — and its first
     * sweep has to find the blade where this tick put it.
     *
     * <p>Harmless on a client, which poses by its own frame.
     *
     * @return the hold; closing it twice is harmless
     */
    public Subscription requestServerPose() {
        serverPoseHolds++;
        poseNowIfHeld();
        return Subscription.once(() -> serverPoseHolds = Math.max(0, serverPoseHolds - 1));
    }

    /**
     * The blueprint that poses {@code source}'s bones on a server: itself, or the one a Follow Pose rig follows, as far
     * as that goes; null when no blueprint does (a single clip, a control rig, nothing).
     */
    @Nullable
    public static AnimationBlueprintComponent serverPoserOf(@Nullable IPoseSource source) {
        IPoseSource at = source;
        // a chain of followers is short; the bound only guards a rig that ends up following itself
        for (int depth = 0; at != null && depth < 8; depth++) {
            if (at instanceof AnimationBlueprintComponent blueprint) {
                return blueprint;
            }
            if (!(at instanceof FollowPoseComponent follower)) {
                return null;
            }
            at = follower.getLeaderPoseComponent();
        }
        return null;
    }

    /** {@link #requestServerPose} on whatever poses {@code source} ({@link #serverPoserOf}); nothing to hold, none. */
    public static Subscription requestServerPoseFor(@Nullable IPoseSource source) {
        AnimationBlueprintComponent poser = serverPoserOf(source);
        return poser == null ? Subscription.NONE : poser.requestServerPose();
    }

    public boolean isParallelPoseGraph() {
        return parallelPoseGraph;
    }

    public void setParallelPoseGraph(boolean enabled) {
        this.parallelPoseGraph = enabled;
    }

    public boolean isParallelEventGraph() {
        return parallelEventGraph;
    }

    public void setParallelEventGraph(boolean enabled) {
        this.parallelEventGraph = enabled;
    }

    // ---- playback state (never serialized) ----
    private boolean playing = true;

    /** The kernel: binding + graph instance + local/model pose. Null until the assets resolve. */
    @Nullable
    private EntityAnimator animator;
    /**
     * The values gameplay feeds the graph, owned here and not by the animator.
     *
     * <p>The animator is a client's pose evaluator: it exists once the assets resolve on a copy that draws, and a
     * server never builds one. The variables are state — replicated and saved with this component, written by a script
     * on whichever side decides them — and must exist without the thing that displays them. When they lived on the
     * animator, a server's {@code Set Anim Variable} wrote into nothing, and a client rebuilding its animator on a
     * re-saved asset lost every value it had been given.
     */
    private final AnimContext vars = new AnimContext();
    /**
     * This instance's values for the blueprint's exposed variables, in their stored form — see {@link #setVariable}.
     *
     * <p>Not {@link #vars} (doc 39 §4.4): these are what an author wrote on this prefab and are saved with it, while
     * {@code vars} is what gameplay decided this frame. An override seeds the graph when one is built; the context
     * writes into it every tick.
     */
    private final Map<String, CompoundTag> variableOverrides = new LinkedHashMap<>();
    /** The blueprint {@link #exposedCache} was read for — see {@link #exposedVariables()}. */
    @Nullable
    private transient String exposedFor;
    /** The projection {@link #exposedCache} was built from, so an edited blueprint is noticed. */
    @Nullable
    private transient ListTag exposedTag;
    /** Ticks until the projection is read off disk again — see {@link #exposedVariables()}. */
    private transient int exposedRecheck;
    /** Bumped whenever the projection is replaced, so Inspector rows can notice — see buildOverrideRows. */
    private transient int exposedVersion;

    private static final int EXPOSED_RECHECK_TICKS = 60;

    @Nullable
    private transient List<VariableDeclarationModelBase> exposedCache;
    /**
     * The montages this component plays — Unreal's montage instances on the anim instance (doc 24 §4.2). Here rather
     * than on the animator because it survives a graph rebuild and, on the server, exists without any graph. Advanced
     * on the render thread before the frame forks; its snapshot is what the Slot nodes read on the worker.
     */
    private final transient MontagePlayer montages = new MontagePlayer(this::resolveMontageClip);

    private final transient float[] montageRootMotion = new float[4];

    {
        montages.addListener(new MontageRootMotionBridge());
    }

    /**
     * The notify dispatcher for montages advanced on the tick — a server's. On a client the montage queue joins the
     * graph's own dispatch after the frame's fork; a server has no frame, so its montage notifies are dispatched here,
     * on the tick that queued them, as Unreal's {@code UpdateMontage} delivers them on a server that runs no graph.
     */
    private final transient NotifyDispatcher tickNotifies = new NotifyDispatcher(new NotifyEnvironment());

    /**
     * Whether this tree's montages advance by the tick rather than by the frame: on a server, which has no frame
     * ({@code ESComponent.updateFrame} is never called there) and whose decisions about a montage — the notify window a
     * hit is judged in, the root motion the body is moved by — must be on a clock the other side can agree with (doc 24
     * §4.5). A client, and an editor preview with no host, advance them by the frame.
     */
    private boolean montagesRunOnTick() {
        var level = level();
        return level != null && !level.isClientSide;
    }

    /** Whether anything has drawn this tree's host recently — see {@link #tickMontages}. */
    private boolean drawnRecently() {
        ESObject root = owner();
        var tree = root == null ? null : root.tree();
        var host = tree == null ? null : tree.host();
        var handle = host == null ? null : ESEntityRuntime.of(host);
        return handle != null && handle.drawnRecently();
    }

    /**
     * The server's half of {@link #advance}: montages by the tick, their notifies delivered on the spot, their root
     * motion applied. Called from {@link #updateTick} on both sides; on a client the frame owns the montages
     * ({@link #prepareFrame}) and this only stands in while nothing draws the entity.
     */
    private void tickMontages(float deltaSeconds) {
        ESObject root = owner();
        var tree = root == null ? null : root.tree();
        if (tree == null || tree.level() == null) {
            // In no level: an editor preview, which drives this component itself through advance(); this must not add
            // a second clock. (A tree put in the level by itself is in a level, and on a server this clock is the only
            // one it has.)
            return;
        }
        if (!montagesRunOnTick()) {
            // A client, where the frame owns the montages while something draws this entity. When nothing does, this
            // component gets no frame (it is WHEN_DRAWN, rightly: posing something nobody looks at is the work that
            // pass
            // exists to skip), and a montage on it would freeze: no window opens,
            // nothing ends. Minecraft draws no local player in first person, so this is the person holding the mouse,
            // not a corner case. Unreal splits the same way: a mesh not rendered recently runs
            // OnlyTickMontagesWhenNotRendered, advancing montages on the tick and skipping the rest.
            //
            // Only if no frame has advanced them since the last tick: the frame moves continuously, the tick in 50 ms
            // lumps that cover time already spent, so the first tick after the entity leaves the screen would add
            // 50 ms on top of frames that already covered it.
            if (montages.instances().isEmpty() || drawnRecently() || frameAdvancedMontages) {
                frameAdvancedMontages = false;
                return;
            }
            claimMontageClock(true);
            advanceMontagesAlone(montageStep(deltaSeconds));
            return;
        }
        claimMontageClock(true);
        gatherWornServerPoseRequests();
        advanceMontagesAlone(montageStep(deltaSeconds), true);
        // the reported hits held for being out of reach, asked again now that the body and its blade have moved
        attackReports.tick();
        // and tell the watchers: on any change at once, and a keyframe a second in between
        if (montages.version() != publishedMontages) {
            publishedMontages = montages.version();
            montageKeyframe = 0;
            markStateDirty();
        } else if (!montages.instances().isEmpty() && ++montageKeyframe >= MONTAGE_KEYFRAME_TICKS) {
            montageKeyframe = 0;
            markStateDirty();
        }
    }

    /**
     * How much montage time this component's own settings make of {@code deltaSeconds}. The frame path folds
     * {@link #playing} and {@link #speed} into its step; without this the tick path would not, and one montage would
     * run at two rates on one client depending on whether the entity was on screen.
     */
    private float montageStep(float deltaSeconds) {
        return playing ? Math.max(deltaSeconds, 0f) * speed : 0f;
    }

    /** Whether a frame advanced the montages since the last tick — see {@link #tickMontages}. */
    private transient boolean frameAdvancedMontages;

    // ---- the server's pose: a montage over the bind pose, while one plays (doc 24 §4.6) ----

    @Nullable
    private transient Skeleton serverRig;

    private transient String serverRigKey = "";

    @Nullable
    private transient LocalPose serverLocalPose;

    @Nullable
    private transient ModelPose serverModelPose;
    /** Whether {@link #serverModelPose} describes the current tick; false hands the bones back. */
    private transient boolean serverPoseValid;

    private final transient MontagePose.Cache serverPoseCache = new MontagePose.Cache();

    /** The Follow Pose rigs following this one on a server, posed with it before its notifies (doc 76 §10.4). */
    private final transient List<FollowPoseComponent> serverFollowers = new ArrayList<>(0);

    void addServerFollower(FollowPoseComponent follower) {
        if (!serverFollowers.contains(follower)) {
            serverFollowers.add(follower);
        }
    }

    void removeServerFollower(FollowPoseComponent follower) {
        serverFollowers.remove(follower);
    }

    /** What the server posed last tick, for tests and the inspector; -1 when it posed nothing. */
    public int serverPoseJointCount() {
        return serverPoseValid && serverRig != null ? serverRig.jointCount() : -1;
    }

    /**
     * Unreal's {@code OnlyTickMontagesAndRefreshBonesWhenPlayingMontages}, on the tick that just advanced the montages.
     * Nothing playing: the bones are handed back to their own transforms (the reference pose), as Unreal stops
     * refreshing them. A missing skeleton: the same, the failure logged once by the library.
     */
    private void evaluateServerPose() {
        if (effectiveServerPoseEvaluation() == ServerPoseEvaluation.NEVER || animator != null) {
            dropServerPose();
            return;
        }
        if (montages.instances().isEmpty()) {
            serverPoseValid = false;
            return;
        }
        Skeleton rig = serverRig;
        if (rig == null || !skeleton.ref().equals(serverRigKey)) {
            // a skeleton the server cannot read is asked for again every few seconds, not every
            // tick: the lookup is a file stat, and this runs for every such entity while it plays
            if (skeleton.ref().equals(serverRigFailedKey) && --serverRigRetryIn > 0) {
                dropServerPose();
                return;
            }
            rig = assets().get(ESAssetKinds.SKELETON, skeleton.ref());
            if (rig == null) {
                serverRigFailedKey = skeleton.ref();
                serverRigRetryIn = SERVER_RIG_RETRY_TICKS;
                dropServerPose();
                return;
            }
            serverRigFailedKey = null;
            serverRig = rig;
            serverRigKey = skeleton.ref();
            serverLocalPose = new LocalPose(rig.jointCount());
            serverModelPose = new ModelPose(rig.jointCount());
            serverPoseCache.clear();
            bindBones();
        }
        LocalPose local = serverLocalPose;
        ModelPose model = serverModelPose;
        if (local == null || model == null) {
            return;
        }
        MontagePose.evaluate(montages, rig, rootMotionMode(), local, serverPoseCache);
        model.computeFrom(rig, local);
        serverPoseValid = true;
    }

    /**
     * No pose on the server. The bones stay bound ({@link PoseSourceComponent#onEnable}): bound and unposed, a volume on
     * one leaves the world. Handing them back here put a blade's volume at the body's origin as an ordinary object
     * every time posing stopped — the swing after a hold was let go hit whatever stood at the attacker's feet.
     *
     * <p>The rig and its poses are kept for the next time: a body held posing for each swing would otherwise read its
     * skeleton, make its poses and bind its bones again on every one. A changed skeleton is noticed by its reference.
     */
    private void dropServerPose() {
        serverPoseValid = false;
    }

    /** See {@link #requestServerPose}: a server with a montage playing and no pose this tick poses now. */
    private void poseNowIfHeld() {
        if (serverPoseValid || !montagesRunOnTick() || montages.instances().isEmpty()) {
            return;
        }
        evaluateServerPose();
        if (serverPoseValid) {
            for (int i = serverFollowers.size() - 1; i >= 0; i--) {
                if (i < serverFollowers.size()) {
                    serverFollowers.get(i).poseOnLeadersTick();
                }
            }
        }
    }

    /** Whether the worn requests have to be counted again before the next server tick — see {@link #wornChanged}. */
    private transient boolean wornRequestsStale = true;

    private transient int wornRequestsGatheredShape = Integer.MIN_VALUE;

    /**
     * A {@link ServerPoseRequestComponent} switched on or off: every blueprint on its entity counts them again. Polled
     * as the overlay components are ({@link #gatherOverlayComponents}), for the same reason: a weapon's tree can be
     * built before the body's blueprint, or outlive a rebuild of it.
     */
    static void wornChanged(ESComponent source) {
        ESObject object = source.owner();
        PrefabInstance tree = object == null ? null : object.tree();
        ESEntityRuntime entity = tree == null ? null : tree.entity();
        List<PrefabInstance> trees = entity != null ? entity.all() : tree != null ? List.of(tree) : List.of();
        for (PrefabInstance each : trees) {
            List<AnimationBlueprintComponent> blueprints = new ArrayList<>(1);
            each.root().getComponentsInChildren(AnimationBlueprintComponent.class, blueprints);
            for (AnimationBlueprintComponent blueprint : blueprints) {
                blueprint.wornRequestsStale = true;
            }
        }
    }

    /**
     * Counts the running {@link ServerPoseRequestComponent}s on this entity's mounts, when this is the blueprint the
     * entity's other prefabs mean (the one {@code ESEntityRuntime.find} gives, as an overlay's); off an entity, its own
     * tree's. Again only when a tree changed shape or one of them switched on or off.
     */
    private void gatherWornServerPoseRequests() {
        PrefabInstance tree = owner == null ? null : owner.tree();
        ESEntityRuntime entity = tree == null ? null : tree.entity();
        int shape = entity != null
                ? entity.shapeEpoch()
                : tree == null ? 0 : tree.root().structureEpoch();
        if (shape == wornRequestsGatheredShape && !wornRequestsStale) {
            return;
        }
        wornRequestsGatheredShape = shape;
        wornRequestsStale = false;
        List<ServerPoseRequestComponent> found = new ArrayList<>(0);
        if (entity == null) {
            if (tree != null) {
                tree.root().getComponentsInChildren(ServerPoseRequestComponent.class, found);
            }
        } else if (entity.find(AnimationBlueprintComponent.class) == this) {
            for (PrefabInstance mounted : entity.all()) {
                mounted.root().getComponentsInChildren(ServerPoseRequestComponent.class, found);
            }
        }
        int running = 0;
        for (ServerPoseRequestComponent request : found) {
            if (request.isActive()) {
                running++;
            }
        }
        wornServerPoseRequests = running;
    }

    /** Which clock last advanced the montages, so a change of hands can close what it left open. */
    private transient boolean montagesWereOnTheTick;

    private transient boolean montageClockKnown;

    /**
     * Says which clock is about to advance the montages, and hands the open notify states over.
     *
     * <p>The two clocks dispatch through different dispatchers — the tick through this component's own, the frame
     * through the graph's, at the join — each with its own table of open states. Without a hand-over, a change of
     * owner would leave the previous one's states never mentioned again (no END) while the new one fires a second
     * BEGIN. That is one keypress away: F5 stops Minecraft drawing the local player, which moves a montage from the
     * frame to the tick.
     *
     * <p>Handed over rather than ended and begun again, which closed and reopened every window on the frame the clocks
     * traded — and any hitch long enough to leave the entity "not drawn recently" trades them. A Tag Window dropped its
     * tag and took it back, and an ability waiting for that tag to go started, cutting the move whose window it was.
     */
    private void claimMontageClock(boolean onTheTick) {
        if (montageClockKnown && montagesWereOnTheTick == onTheTick) {
            return;
        }
        EntityAnimator current = animator;
        // Nothing to hand over without a graph: both clocks then dispatch through tickNotifies.
        // The graph's own dispatcher and no linked one: montage windows are only ever merged into the root instance's
        // queue, and the player's sink is the root's.
        if (montageClockKnown && current != null) {
            NotifyDispatcher frame = current.instance().notifyDispatcher();
            if (montagesWereOnTheTick) {
                frame.adoptMontageWindows(tickNotifies, montages);
            } else {
                tickNotifies.adoptMontageWindows(frame, montages);
            }
        }
        montageClockKnown = true;
        montagesWereOnTheTick = onTheTick;
    }

    /**
     * Advances the montages without waiting for a graph's frame: deliver what they queued, and move whatever their root
     * motion moves.
     *
     * <p>For whatever has no graph frame to do it: a server ({@link #tickMontages}), a client body nothing draws, and a
     * client copy of a prefab with no rig, which has a frame but no graph. Without it that copy's montage never
     * advanced — no window opened or closed, nothing ended — and that is the shape a replicated montage arrives in on a
     * watcher.
     */
    private void advanceMontagesAlone(float deltaSeconds) {
        advanceMontagesAlone(deltaSeconds, false);
    }

    /**
     * @param poseBeforeNotifies the server: evaluate the montage's pose over the bind pose between advancing and
     *                           delivering — see below
     */
    private void advanceMontagesAlone(float deltaSeconds, boolean poseBeforeNotifies) {
        EntityAnimator current = animator;
        // The tick's dispatcher also takes the branching points on this clock, so a window a branching point opened
        // and the queued notifies of the same play sit in one table. A graph, when there is one, is the named target —
        // its Event Graph still hears a named notify a server-advanced montage crosses (a test's, mostly); without one
        // a named notify reaches nobody, which is what a server holding no Event Graph means.
        tickNotifies.setHost(owner());
        tickNotifies.setMontages(montages);
        tickNotifies.setNamedTarget(current != null ? current.instance() : null);
        // The side it is really on, as the frame's is: a client runs this clock too, for a body nothing draws (first
        // person). Hard-coded to server once, a sound or effect a montage played there was dropped; and since an open
        // window is handed between clocks rather than begun again, what its begin decided here is what it keeps.
        var level = level();
        tickNotifies.env().setClientSide(level != null && level.isClientSide());
        montages.setNotifySink(tickNotifies);
        montages.notifyQueue().setDedicatedServer(isDedicatedServer());
        // the tick's clock for a follower to tell its leader's advance by, apart from the frame's (odd)
        montages.setSyncFrame(level == null ? 0L : level.getGameTime() * 2L);
        montages.advance(deltaSeconds);
        if (poseBeforeNotifies) {
            // The pose before the notifies: this order is what makes a hit decidable on a server. A notify that asks
            // where a bone is — an attack window sweeping the collider on the hand, an effect on a socket — must read
            // this tick's pose; delivered first, it would find the sword one tick behind on every swing. Unreal's
            // TickComponent does the same: RefreshBoneTransforms, then DispatchQueuedAnimEvents.
            evaluateServerPose();
            // and what follows this pose with it, though its tree ticks later: a window sweeping the blade of a weapon
            // that follows the body finds it in this tick's swing too (Unreal reads a follower's bones off its leader)
            for (int i = serverFollowers.size() - 1; i >= 0; i--) {
                if (i < serverFollowers.size()) {
                    serverFollowers.get(i).poseOnLeadersTick();
                }
            }
        }
        // Dispatched here and never through the graph's frame join, graph or not: a server that runs one (a test)
        // still has no frame, and a queue waiting for a join that never comes is a window that never closes
        tickNotifies.dispatch(montages.notifyQueue(), deltaSeconds);
        applyRootMotion();
    }

    /** {@code GetNetMode() == NM_DEDICATED_SERVER}: nothing is drawn or heard where this runs. */
    private boolean isDedicatedServer() {
        var level = level();
        return level != null && level.getServer() != null && level.getServer().isDedicatedServer();
    }

    /**
     * Hands a root-motion montage's travel to the host's mover as a layered move, or with no mover to the body's own
     * layered moves ({@link VanillaLayeredMoves}), and takes it back when the montage ends (doc 24 §4.4; Unreal's
     * {@code FLayeredMove_AnimRootMotion}, which "will end itself if the animation is interrupted").
     *
     * <p>A montage blending out on its own keeps carrying the body through the blend-out tail, as it keeps extracting
     * until it terminates; one that was cut stops at the cut ({@code onMontageBlendingOut}). A new root-motion montage
     * cancels the previous move by type — the player already allows one such montage at a time.
     */
    private final class MontageRootMotionBridge implements MontageListener {
        private int carried = -1;
        /** Whether the carried move rides the request stream rather than this copy's own queue. */
        private boolean carriedByRequest;
        /**
         * The move this copy queued itself, so its end can take back exactly that one. Null whenever the travel is not
         * ours to end — it rides the request stream, or somebody replaced what we queued.
         *
         * <p>Held by identity, never by name: two montages share a reference all the time (a chain re-anchors the same
         * asset at a new section), and the question is whether the move I queued is still the one running.
         */
        @Nullable
        private MontageRootMotionMove carriedMove;

        /**
         * Where {@link #carriedMove} was queued, and so where it is taken back from: a mover switched on or off while
         * the montage plays is not where it went.
         */
        @Nullable
        private LayeredMoveQueue carriedOn;

        /** Played under a prediction key: the owner predicted it, and the owner's requests carry its travel. */
        private static boolean predicted(MontageInstance instance) {
            return instance.predictionKey() != 0;
        }

        @Override
        public void onMontageStarted(MontageInstance instance) {
            if (!instance.hasRootMotion()) {
                return;
            }
            var mover = hostMover();
            if (mover == null) {
                // the copy vanilla moves the body on; elsewhere the montage plays where the body is put
                VanillaLayeredMoves moves = vanillaMoves();
                if (moves != null && movesTheBody(instance)) {
                    queueTravel(moves, instance);
                }
                return;
            }
            // Only a copy that decides where this body goes. On a simulated proxy the solver never runs, and queueing
            // here would replace the authority's replicated move in state.layered with a locally invented one, and mark
            // a client-side component dirty every time a record starts a montage. A client's copy that has not ticked
            // yet still says AUTHORITY, and is a proxy all the same (the mover refuses its queue)
            Entity body = mover.hostEntity();
            if (mover.role() == MovementRole.SIMULATED
                    || mover.role() == MovementRole.AUTHORITY
                            && body != null
                            && body.level().isClientSide()) {
                return;
            }
            if (!movesTheBody(instance)) {
                return;
            }
            if (predicted(instance) && mover.isSteeredByRequests()) {
                // The owner predicted this montage, and its request stream carries the travel: the move arrives with
                // the request for the tick the owner queued it on. Queueing one here too would anchor it k ticks late
                // (the RPC's flight), and every correction would drag the owner back to that copy. See
                // MontageMoveIntentBlock.
                // Only while the stream is live. A montage played before the owner's first request reached us (a
                // script's Begin Play) is carried from here like an authority's own, and the owner's request, if one
                // comes, replaces that move on the tick it names; standing down on the key alone left the watcher's
                // proxy with no move at all.
                carried = -1;
                letGoOfCarried(mover);
                return;
            }
            carry(mover, instance);
        }

        /**
         * Lets go of the move this copy queued, taken back where it went unless that is {@code here}, whose own way of
         * replacing it (a new move, the request stream) handles it.
         */
        private void letGoOfCarried(LayeredMoveQueue here) {
            if (carriedMove != null && carriedOn != null && carriedOn != here) {
                carriedOn.cancelLayeredMove(carriedMove);
            }
            carriedMove = null;
            carriedOn = null;
        }

        /** Whether the blueprint lets this play's root motion move the body at all. */
        private boolean movesTheBody(MontageInstance instance) {
            RootMotionMode mode = rootMotionMode();
            if (mode == RootMotionMode.NO_ROOT_MOTION_EXTRACTION
                    || mode == RootMotionMode.IGNORE_ROOT_MOTION
                    || !applyRootMotion) {
                return false;
            }
            if (instance.assetRef().isEmpty()) {
                // played by object, not by name: nothing another copy could resolve, so the move
                // cannot exist — the montage still plays, its travel is simply not applied
                WarnOnce.warn(
                        "es-montage-travel-no-ref:" + instance.montage().name(),
                        "montage '{}' has root motion but was played without a reference; its travel is not applied",
                        instance.montage().name());
                return false;
            }
            return true;
        }

        /**
         * Re-anchors the move at the playhead's new position, on the authority and the predicting client alike, as the
         * start did. The move reads the asset linearly from where it was anchored — a pure function of a start
         * position and elapsed time, which is what lets a replay and a proxy re-run it — but a montage's playhead
         * starts at a named section, follows links and is jumped by combos. Anchored only once, the move read the first
         * section's travel while the mesh played another's: a dodge started at its backward section carried the body
         * forward, then back.
         */
        @Override
        public void onMontageSectionChanged(MontageInstance instance, String section, boolean looped) {
            // Not a play that was cut: its travel ended at the cut, as Unreal's stopped instance stops being the one
            // root motion comes from (FAnimMontageInstance::Stop → ClearMontageInstanceReferences). A jump and a stop
            // made before one advance reach here in the flush's order, the cut first; re-anchored after it, the jump's
            // travel ran on through the blend-out.
            if (instance.instanceId() != carried || instance.isInterrupted()) {
                return;
            }
            reanchor(instance);
        }

        /**
         * Re-anchors as a section change does, at the current position and the new rate: the move reads
         * {@code startPosition + elapsed × rate}, so a rate it was not told about moves the body at a speed the mesh is
         * not playing at.
         *
         * <p>Unreal does not do this — {@code Montage_SetPlayRate} broadcasts nothing and Mover's move keeps the rate
         * it was made with. See {@link MontageListener}.
         */
        @Override
        public void onMontagePlayRateChanged(MontageInstance instance, float playRate) {
            if (instance.instanceId() != carried || instance.isInterrupted()) {
                return; // cut: see onMontageSectionChanged
            }
            reanchor(instance);
        }

        private void reanchor(MontageInstance instance) {
            var mover = hostMover();
            if (mover != null) {
                carry(mover, instance);
            } else if (vanillaMoves() instanceof VanillaLayeredMoves moves) {
                queueTravel(moves, instance);
            }
        }

        private void carry(MovementComponent mover, MontageInstance instance) {
            if (predicted(instance)
                    && mover.requestMontageMove(
                            MontageMoveIntentBlock.START,
                            instance.assetRef(),
                            instance.position(),
                            instance.playRate(),
                            0f,
                            instance.predictionKey(),
                            instance.rootMotionMix())) {
                // the predicting owner: the move rides the next request and starts on both ends
                // on the tick that request names — a start and every re-anchor alike
                carried = instance.instanceId();
                carriedByRequest = true;
                letGoOfCarried(mover); // not ours to end; the request stream's CANCEL does that
                return;
            }
            carriedByRequest = false;
            // A copy that predicts may not invent travel. The branch below queues the move locally, which is right for
            // an authority and a guaranteed desync for a predicting client: the server never hears of a move that did
            // not ride the request stream, so the next comparison drags the player back by exactly this travel.
            // Reached when the montage has no prediction key (played outside the ability that owns this body's input)
            // or there is no request stream to ride. Either way: no travel — an animation this copy plays for itself
            // is cosmetic, and the body's position belongs to the authority.
            if (mover.role() == MovementRole.AUTONOMOUS) {
                carried = -1;
                letGoOfCarried(mover);
                // Keyed by the montage, not the call site: a single key reports the first montage this happens to and
                // swallows every other one.
                WarnOnce.warn(
                        "es-predicted-montage-travel:" + instance.montage().name(),
                        "montage '{}' has root motion but was played on a predicting client without a "
                                + "prediction key, so the server will never carry it; its travel is "
                                + "dropped rather than desynchronising the body",
                        instance.montage().name());
                return;
            }
            queueTravel(mover, instance);
        }

        /** The play's travel, queued on this copy as a move of its own. */
        private void queueTravel(LayeredMoveQueue moves, MontageInstance instance) {
            carriedByRequest = false;
            letGoOfCarried(moves);
            moves.cancelLayeredMoves(MontageRootMotionMove.TYPE);
            ESObject root = owner();
            var tree = root == null ? null : root.tree();
            var move = MontageRootMotionMove.of(
                    instance.assetRef(),
                    instance.position(),
                    instance.playRate(),
                    instance.montage(),
                    tree == null ? 1f : tree.modelToBlocks(),
                    instance.rootMotionMix());
            if (moves.queueLayeredMove(move)) {
                carried = instance.instanceId();
                // Remembered so this montage's end takes back exactly what it put in. A re-anchor replaces it; anything
                // else that installs travel simply makes it not be found.
                carriedMove = move;
                carriedOn = moves;
            } else {
                carried = -1;
                WarnOnce.warn(
                        "es-montage-travel-full:" + instance.montage().name(),
                        "montage '{}': the body's layered moves are full, its root motion is dropped",
                        instance.montage().name());
            }
        }

        @Override
        public void onMontageEnded(Montage montage, String assetRef, int instanceId, boolean interrupted) {
            if (instanceId != carried) {
                return;
            }
            endCarriedTravel(assetRef);
        }

        /**
         * A montage that is cut stops carrying the body at the cut, not when its blend-out finishes. The travel is
         * deliberately not scaled by the montage's weight while it blends out (Unreal's game-thread move does not scale
         * it either), so until the blend-out finished the body kept the clip's motion at full strength while the
         * animation faded: a dodge ending in a short backward step, cut in its own cancel window, stepped a body
         * already walking forward back again.
         *
         * <p>Only when interrupted. A montage blending out because it reached its end is different: past the section
         * edge its travel is clamped and worth nothing, but the automatic blend-out can begin before the section is
         * over, and ending here would quietly shorten every attack that was never cut. That is Mover's way — its
         * sim-driven move carries the body to the montage's end through the automatic blend-out — where the character
         * movement component's stops the travel there too, the automatic blend-out being a {@code Stop} like any other.
         *
         * <p>Unreal ends the travel here too — {@code Montage_IsPlaying} excludes an instance that is blending out.
         * Copying that was once reverted because the travel then ended by asking the mesh, and the two ends reach a
         * blend-out a fraction of a tick apart; now the end goes out as a request stamped with its tick, so both ends
         * and every replay cut at the same moment.
         */
        @Override
        public void onMontageBlendingOut(MontageInstance instance, boolean interrupted) {
            if (!interrupted || instance.instanceId() != carried) {
                return;
            }
            // Ended at the cut, while the picture blends out — Unreal's: stopping a montage clears it as the instance
            // root motion comes from (FAnimMontageInstance::Stop → ClearMontageInstanceReferences), so the next
            // movement tick is the mode's, input and all; Mover's montage proxy means to do the same (a TODO there).
            // Fading the travel over the blend instead left the body standing still under legs already walking.
            float fade = 0f;
            var mover = hostMover();
            // under its play's key: a CANCEL for the play a START this tick re-anchors is not dropped for it
            if (carriedByRequest
                    && mover != null
                    && mover.requestMontageMove(
                            MontageMoveIntentBlock.CANCEL,
                            instance.assetRef(),
                            0f,
                            1f,
                            fade,
                            instance.predictionKey())) {
                return; // the tick the request names is where both ends start the fade
            }
            if (carriedMove instanceof MontageRootMotionMove montage) {
                montage.cutAfter(fade);
            }
        }

        /** Takes back the travel this listener installed — see the two callers. */
        private void endCarriedTravel(String assetRef) {
            carried = -1;
            // Every end takes the move with it, interrupted or not. Letting a montage that ran its length expire on the
            // move's own duration does not work: that duration is the asset's remaining length, while a montage ends
            // where its section chain ends — a dodge of four unlinked sections ended after the forward roll while its
            // move went on playing the other three rolls' travel. Nor is the last tick's travel at stake: this
            // component ticks after the mover, so the tick the montage ends on is already solved.
            var mover = hostMover();
            boolean byRequest = carriedByRequest;
            carriedByRequest = false;
            // Named, so an exit arriving after the next montage has started is a no-op rather than a theft — see
            // MontageMoveIntentBlock.cancel(String).
            if (byRequest && mover != null) {
                if (mover.requestMontageMove(MontageMoveIntentBlock.CANCEL, assetRef, 0f, 1f)) {
                    // ends on both ends on the tick the request names; the montage's own end reaches
                    // the server k ticks after it happened here, and must not be what ends the move
                    carriedMove = null;
                    return;
                }
                // The stream went away under us: this copy stopped being the predicting owner while its montage played.
                // End the travel by name, as an authority does — the move does not watch the mesh, so a dropped exit
                // leaves the body carried until the asset runs out.
                mover.cancelMontageTravel(assetRef);
                carriedMove = null;
                return;
            }
            // The move this montage anchored, not every montage move: this copy's montage ends k ticks after the
            // owner's, and by then the owner's request stream has usually installed the next montage's travel. Ending
            // by kind took that away — carried on the owner's side, walked by the keys here, and the correction pushed
            // that walk onto the player. See aMontageEndingTakesOnlyTheTravelItAnchored.
            if (carriedOn != null) {
                carriedOn.cancelLayeredMove(carriedMove);
            }
            carriedMove = null;
            carriedOn = null;
        }
    }

    /** The mover of the entity this tree hangs on, or null — the body a montage's travel belongs to. */
    @Nullable
    private MovementComponent hostMover() {
        ESObject root = owner();
        var tree = root == null ? null : root.tree();
        var host = tree == null ? null : tree.host();
        // The driving mover, not any mover: ESEntityRuntime.mover() falls back to an observing one (a second prefab
        // carrying a mover), whose proposals never reach the body, while applyRootMotion stands down believing a mover
        // has it — and the lunge moves nothing.
        return host == null ? null : ESEntityRuntime.drivingMover(host);
    }

    /**
     * Whether this tree stands in a level, on an entity or by itself. There the body is what is placed, and root
     * motion moves it only through its mover (see {@link MontageRootMotionBridge}), or with none through vanilla's
     * travel ({@link VanillaLayeredMoves}). Only a document — an editor preview — moves its owner by it.
     *
     * @implNote Unreal: a mesh only travels by root motion through the movement component that consumes it, which
     *     drops it in a mode that cannot move ({@code CharacterMovementComponent.cpp} {@code PerformMovement}, "Consume
     *     root motion"). Moving the owner instead carried the mesh off its entity for as long as the montage ran.
     */
    private boolean standsInALevel() {
        ESObject root = owner();
        var tree = root == null ? null : root.tree();
        return tree != null && tree.level() != null;
    }

    /**
     * The graph's root motion mode, or the class default where there is no graph.
     *
     * <p>The server holds no graph (doc 16 §4.1), so it answers {@link RootMotionMode#DEFAULT} — montages drive the
     * body — whatever the blueprint says. The two modes that would differ both mean "a montage does not move the
     * owner", which an author expresses per clip by leaving {@code enableRootMotion} off; doc 24 §9 records the gap.
     */
    private RootMotionMode rootMotionMode() {
        EntityAnimator current = animator;
        return current == null ? RootMotionMode.DEFAULT : current.instance().rootMotionMode();
    }

    /** {@link #rootMotionMode()}, for a follower laying this body's montages over its own bones the same way. */
    RootMotionMode montageRootMotionMode() {
        return rootMotionMode();
    }

    private int poseVersion;
    /**
     * Bumped whenever the timeline is discontinuous — pressing play, or a rebuilt graph — to say "do not carry anything
     * across this point". Nothing reads it today: the per-animator baselines it served went when the frame driver took
     * over measuring, and a paused blueprint is advanced by zero ({@link #updateFrame}).
     */
    private int timelineEpoch;

    // ---- editor preview hooks; all transient, a prefab component uses none of them ----
    /**
     * Compiles what the blueprint editor has on screen instead of the saved asset, so the preview follows unsaved edits
     * (as Unreal's Persona viewport does). A supplier of IR rather than the editor document, so this component need not
     * know the editor's model exists.
     */
    @Nullable
    private transient Supplier<CompoundTag> liveIr;

    @Nullable
    private transient CompoundTag lastLiveIr;
    /**
     * The Event Graph of an open editor document, when there is one. Its own supplier because the Event Graph is not in
     * the IR (it is a KilaGraph blueprint, not EntityStudio's compiled form): a preview following only the IR would
     * show pose-graph edits at once and Event Graph edits never.
     */
    @Nullable
    private transient Supplier<CompoundTag> liveEventGraph;

    @Nullable
    private transient CompoundTag lastLiveEventGraph;

    @Nullable
    private transient Supplier<CompoundTag> liveOverlayIr;

    @Nullable
    private transient Supplier<CompoundTag> liveOverlayEventGraph;

    @Nullable
    private transient CompoundTag lastLiveOverlayIr;

    @Nullable
    private transient CompoundTag lastLiveOverlayEventGraph;

    private transient boolean liveOverlayStale;
    private transient int liveOverlayCheckCooldown;
    /** A Java blueprint this host handed over directly; see {@link #setBlueprintSource}. */
    @Nullable
    private transient AnimBlueprintSource explicitSource;
    /**
     * The source the running animator was built from, or null when it came from an asset. Remembered so the per-tick
     * resolve can skip the asset polling without re-resolving the reference — see {@code resolve()}.
     */
    @Nullable
    private transient AnimBlueprintSource activeSource;
    /** Non-null answers blend space lookups from an unsaved editor document. */
    @Nullable
    private transient Function<String, BlendSpace> liveBlendSpaces;
    /** Non-null answers control rig lookups from an unsaved editor document. */
    @Nullable
    private transient Function<String, ControlRigDefinition> liveControlRigs;
    /**
     * Whether root motion moves the owner. The blueprint editor's preview turns this off and plays in place instead
     * (Unreal Persona's "Process Root Motion"), so authoring a walk cycle does not mean chasing the model across the
     * viewport.
     */
    private transient boolean applyRootMotion = true;

    /** {@link #setPreviewInPlace}: every graph instance built here holds its roots on the spot. */
    private transient boolean previewInPlace;
    /** Scratch for {@code [dx, dy, dz, dyaw]} — the accumulator hands out into it every frame. */
    private final float[] rootMotionDelta = new float[4];

    // ---- resolution bookkeeping ----
    @Nullable
    private String resolvedBlueprint;

    @Nullable
    private String resolvedSkeleton;

    @Nullable
    private CompoundTag resolvedIr;
    /**
     * The blueprint asset {@link #resolvedIr} and {@link #resolvedEventGraph} are parts of, held so they stay the same
     * objects: the library keeps an unloaded blueprint only while something holds it (doc 66 §7.1), and read again it
     * would be new parts, an edit to the re-save check.
     */
    @Nullable
    private transient CompoundTag heldBlueprint;
    /** The Event Graph tag this component last built from — the re-save check compares identity. */
    @Nullable
    private transient CompoundTag resolvedEventGraph;
    /**
     * Set by {@link #invalidate()}, read only on the live-preview path, which compares document content and never
     * reads the {@code resolvedBlueprint} that {@code invalidate()} clears. Without it, toggling something baked into
     * the binding rather than the document (In Place root motion, a live blend-space resolver) changed nothing.
     */
    private transient boolean rebuildRequested;
    /** Cache key of the skeleton actually bound, so a re-resolve can tell whether it moved. */
    private String resolvedSkeletonKey = "";

    private final AssetRetry retry = new AssetRetry();
    /** The live path polls the open document instead, on its own fixed cadence. */
    private int liveRetryCooldown;

    private int assetCheckCooldown;
    private String lastParamSignature = "";

    @Nullable
    private String lastFailureSignature;

    /**
     * Something that decides which overlays a blueprint takes switched: an {@link AnimLayerOverlayComponent} on or off
     * or pointed elsewhere, or a blueprint on or off (which one is the entity's may change). The structure of the trees
     * is {@code ESEntityRuntime.shapeEpoch()}'s, which sees neither. Only the blueprints of {@code source}'s own entity
     * gather again — of its own tree when it is on none — so a mob coming into view costs nobody else anything.
     */
    static void overlaysChanged(ESComponent source) {
        ESObject object = source.owner();
        PrefabInstance tree = object == null ? null : object.tree();
        if (tree == null) {
            return;
        }
        ESEntityRuntime entity = tree.entity();
        if (entity == null) {
            markOverlaysStale(tree);
            return;
        }
        for (PrefabInstance mounted : entity.all()) {
            markOverlaysStale(mounted);
        }
    }

    private static void markOverlaysStale(PrefabInstance tree) {
        List<AnimationBlueprintComponent> blueprints = new ArrayList<>(1);
        tree.root().getComponentsInChildren(AnimationBlueprintComponent.class, blueprints);
        for (AnimationBlueprintComponent blueprint : blueprints) {
            blueprint.gatherOverlaysAgain();
        }
    }

    /**
     * Gathers the overlay components again before the next frame — for a tree that joined or left the entity: its
     * components were switched on before it joined, and a mount repointed at a prefab of the same shape leaves
     * {@code shapeEpoch()} where it was.
     */
    public void gatherOverlaysAgain() {
        overlaysStale = true;
    }

    /** Overlays linked from code ({@link #linkAnimClassLayers}), oldest first. Replicated, never saved. */
    private final transient List<String> linkedLayers = new ArrayList<>(0);
    /** On a client: the server's {@link #linkedLayers}, as last received. */
    private transient List<String> serverLinkedLayers = List.of();
    /** What the active {@link AnimLayerOverlayComponent}s on this entity declare, in mount then document order. */
    private transient List<String> overlayComponentRefs = List.of();

    private transient int overlaysGatheredShape = Integer.MIN_VALUE;
    private transient boolean overlaysStale = true;

    /** Set when the layer set changed; applied on the next frame without rebuilding the base. */
    private boolean layersDirty;
    /** One instance per layer blueprint, kept while its reference is still in {@link #layerRefs}. */
    private final Map<String, AnimGraphInstance> layerInstances = new LinkedHashMap<>();
    /** The ir tag each cached overlay was built from — identity changes when the asset is re-saved. */
    private final Map<String, CompoundTag> layerIr = new LinkedHashMap<>();
    /** Each overlay's blueprint asset, held as {@link #heldBlueprint} is. */
    private final Map<String, CompoundTag> layerBlueprints = new LinkedHashMap<>();

    private int layerCheckCooldown;
    /** Spaces out link retries while a reference cannot be resolved (see {@link #advance}). */
    private int layerRetryCooldown;

    @Nullable
    private String lastEmptyLayerRef;

    public static final String TYPE = "animation_blueprint";

    /** What {@link #linkedInstances} holds the {@link #setLiveOverlay} document under; no asset is named so. */
    public static final String LIVE_OVERLAY = "<live overlay>";

    @Override
    public String type() {
        return TYPE;
    }

    // ---- IPoseSource ----

    @Nullable
    @Override
    public Skeleton poseSkeleton() {
        if (animator != null) {
            return animator.skeleton();
        }
        return serverPoseValid ? serverRig : null;
    }

    /**
     * The skeleton this body's montages play on, whether or not this side evaluates a pose: what a warp point that is a
     * bone is read against (doc 34 §3.9). The posed one when there is one, else the asset by reference — a dedicated
     * server that never poses still has the rig.
     */
    @Nullable
    public Skeleton montageSkeleton() {
        Skeleton posed = poseSkeleton();
        if (posed != null) {
            return posed;
        }
        return skeleton == null ? null : assets().get(ESAssetKinds.SKELETON, skeleton.ref());
    }

    @Nullable
    @Override
    public ModelPose modelPose() {
        if (animator != null) {
            return animator.modelPose();
        }
        return serverPoseValid ? serverModelPose : null;
    }

    private transient boolean layersChanged;

    @Override
    protected void rigLayersChanged() {
        layersChanged = true;
    }

    /** The graph's pose, with the rig layers over it, before the physics is blended in; the animator keeps its own. */
    @Nullable
    @Override
    public LocalPose animationPose() {
        EntityAnimator current = animator;
        return current == null ? null : layeredOr(current.localPose());
    }

    @Override
    protected void onPhysicsPose() {
        poseVersion++;
    }

    /** @see #timelineEpoch */
    public int timelineEpoch() {
        return timelineEpoch;
    }

    @Override
    public int poseVersion() {
        return poseVersion;
    }

    /**
     * The values gameplay feeds the graph — the one seam between the world and animation. Always there: a value set
     * before the graph resolves, or on a server that never resolves one, is kept and replicated all the same (see
     * {@link #vars}).
     */
    public AnimContext animContext() {
        return vars;
    }

    // ---- exposed variable overrides (design doc 39 §6, V2) ----

    /**
     * This instance's value for one of the blueprint's exposed variables — "this character's Walk is that clip".
     * Authored data: saved with the component and read by the graph the next time one is built, which is what makes a
     * blueprint reusable.
     *
     * <p>Not replicated, deliberately: an override lives in the prefab, and both sides build their tree from the same
     * prefab, so there is nothing for the wire to carry — the channel {@code ScriptComponent}'s overrides use, and
     * Unreal's class defaults: asset content, not entity state.
     *
     * <p>What a value is for a given variable — an asset's library path, a number of the declared width — is
     * {@code ScriptVariableKinds}' business; nothing here branches on a type.
     *
     * @param value {@code null} clears it back to the blueprint's own default
     */
    public void setVariable(String name, @Nullable Object value) {
        VariableDeclarationModelBase declaration = exposedVariable(name);
        if (declaration == null) {
            ESRpc.warnOnce(
                    "abp-variable:" + effectiveBlueprintRef() + ":" + name,
                    "blueprint {} exposes no variable '{}' — the value was not set",
                    effectiveBlueprintRef(),
                    name);
            return;
        }
        ScriptVariableKinds.Kind kind = ScriptVariableKinds.forDeclaration(declaration);
        Object stored = kind.stored(value, owner == null ? null : owner.root(), declaration);
        if (stored == null) {
            variableOverrides.remove(name);
        } else {
            variableOverrides.put(name, ScriptVariableKinds.wrap(kind, stored, declaration));
        }
        applyVariableOverrides();
    }

    /**
     * The stored form of this instance's value, or null when it has none of its own. Readable off a component on no
     * tree: a saved value carries its kind, so it can say what it holds without the blueprint being resolvable.
     */
    @Nullable
    public Object variableOverride(String name) {
        CompoundTag saved = variableOverrides.get(name);
        return saved == null ? null : ScriptVariableKinds.unwrap(saved, exposedVariable(name));
    }

    /** A row's read: {@link #variableOverride} without looking the blueprint up again, which may be off this side's thread. */
    @Nullable
    private Object shownOverride(String name) {
        CompoundTag saved = variableOverrides.get(name);
        if (saved == null) {
            return null;
        }
        VariableDeclarationModelBase declaration = null;
        for (VariableDeclarationModelBase exposed : exposedAsRead()) {
            if (exposed.getName().equals(name)) {
                declaration = exposed;
                break;
            }
        }
        return ScriptVariableKinds.unwrap(saved, declaration);
    }

    /** What {@link #exposedVariables} last found, without looking again. */
    private List<VariableDeclarationModelBase> exposedAsRead() {
        List<VariableDeclarationModelBase> cache = exposedCache;
        return cache == null ? List.of() : cache;
    }

    /** The names this instance has values of its own for. */
    public Set<String> overriddenVariables() {
        return Collections.unmodifiableSet(variableOverrides.keySet());
    }

    /**
     * The blueprint's exposed variables, or empty when it exposes none or is not resolvable.
     *
     * <p>Cached, because the Inspector asks on every rebuild and decoding a constant per variable per rebuild would be
     * paid for by an author dragging a slider. Re-read when the reference changes, on a rebuild (which a re-save
     * causes), and every {@code EXPOSED_RECHECK_TICKS} calls.
     */
    public List<VariableDeclarationModelBase> exposedVariables() {
        String ref = effectiveBlueprintRef();
        // The lookup is not free and this runs on the server's tick: the asset cache keys on the file's modification
        // time, so every call is a stat syscall, once per tick per entity — enough to cause movement corrections. So
        // the answer is reused and re-read on the same cadence as the blueprint's own asset check.
        if (ref.equals(exposedFor) && --exposedRecheck > 0) {
            return exposedCache == null ? List.of() : exposedCache;
        }
        exposedRecheck = EXPOSED_RECHECK_TICKS;
        ListTag tag = ref.isEmpty() ? null : assets().get(ESAssetKinds.BLUEPRINT_EXPOSED, ref);
        // Keyed on the tag as well as the ref: adding a variable and saving leaves the ref unchanged, and a cache
        // watching only the ref goes on offering the old rows — the new variable never appears.
        if (!ref.equals(exposedFor) || !Objects.equals(tag, exposedTag)) {
            exposedFor = ref;
            exposedTag = tag == null ? null : tag.copy();
            exposedCache = tag == null ? List.of() : ExposedVariables.read(tag);
            exposedVersion++;
            vars.setReplicated(ExposedVariables.replicatedNames(tag));
        }
        return exposedCache == null ? List.of() : exposedCache;
    }

    @Nullable
    private VariableDeclarationModelBase exposedVariable(String name) {
        for (VariableDeclarationModelBase declaration : exposedVariables()) {
            if (declaration.getName().equals(name)) {
                return declaration;
            }
        }
        return null;
    }

    /**
     * Writes every override into the running graph: a number into the parameter block by slot, an object into the
     * reference lane. A name the compiled graph does not have is skipped rather than reported — a blueprint may expose
     * a variable its pose graph never reads, and the override is still the record of what the author asked for.
     */
    private void applyVariableOverrides() {
        // First, not after the early return: reading the projection also tells the context which variables the author
        // ticked to replicate, and most components override nothing.
        List<VariableDeclarationModelBase> exposed = exposedVariables();
        AnimGraphInstance inst = instance();
        if (inst == null || variableOverrides.isEmpty()) {
            return;
        }
        ESObject root = owner == null ? null : owner.root();
        for (VariableDeclarationModelBase declaration : exposed) {
            CompoundTag saved = variableOverrides.get(declaration.getName());
            if (saved == null) {
                continue;
            }
            ScriptVariableKinds.Kind kind = ScriptVariableKinds.kindOf(saved);
            Object stored = ScriptVariableKinds.unwrap(saved, declaration);
            if (kind == null || stored == null) {
                continue;
            }
            writeVariable(inst, declaration.getName(), kind.resolve(stored, root));
        }
    }

    /** One resolved value into whichever lane its name occupies. */
    private void writeVariable(AnimGraphInstance inst, String name, @Nullable Object value) {
        int ref = inst.refIndex(name);
        if (ref >= 0) {
            // An asset override resolves to its library path, not the loaded asset (the kind has no library to
            // consult); whoever reads the lane resolves it, as with a montage pin.
            inst.setRef(ref, value);
            return;
        }
        int slot = inst.paramIndex(name);
        if (slot < 0 || !(value instanceof Number number)) {
            return;
        }
        inst.setFloat(slot, number.floatValue());
    }

    // ---- playback API (preview transport) ----

    public void play() {
        playing = true;
        timelineEpoch++;
    }

    public void pause() {
        playing = false;
    }

    /** Stops and rewinds: players to start position, state machines back to Entry. */
    public void stop() {
        playing = false;
        if (animator != null) {
            animator.instance().resetToInitial();
        }
    }

    /** The montages playing on this component; play, stop and steer them through it. */
    public MontagePlayer montages() {
        return montages;
    }

    // ---- steering montages, from a script (doc 47): Unreal's UAnimInstance Montage_* functions ----
    //
    // A montage pin left empty means every montage, as Unreal's null does. One naming a montage the library cannot
    // resolve is not "every montage" (a Stop Montage whose asset was renamed would stop everything the body plays):
    // the call is dropped and said once.

    /** What {@link #montagePlay} hands back — Unreal's {@code EMontagePlayReturnType}. */
    public enum MontagePlayReturnType implements StringRepresentable {
        /** The montage's length. */
        MONTAGE_LENGTH("montage_length"),
        /** How long it plays for at the rate it was given. */
        DURATION("duration");

        private final String name;

        MontagePlayReturnType(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /**
     * Plays a montage, with no callbacks, so it works where a task cannot be held (a notify's script);
     * {@code Play Montage} is the one that calls back. Under a prediction key where a play wants one.
     *
     * @param montageToPlay          the montage
     * @param inPlayRate             how fast
     * @param returnValueType        what to hand back
     * @param inTimeToStartMontageAt where to start, in seconds
     * @param stopAllMontages        stop whatever else plays in the montage's group first
     * @return the montage's length or its duration, as asked; 0 when nothing played
     * @implNote Unreal's {@code Montage_Play}. The duration is the length over the rate, signed, as Unreal's (which
     * also multiplies the montage's own rate scale — ours have none). At a rate of 0 it answers the length, where
     * Unreal's divides by zero.
     */
    @ScriptCallable(category = "es_montage")
    public float montagePlay(
            ScriptContext context,
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montageToPlay,
            @ScriptPin(name = "Play Rate", defaultValue = "1") float inPlayRate,
            MontagePlayReturnType returnValueType,
            @ScriptPin(name = "Start Time") float inTimeToStartMontageAt,
            @ScriptPin(defaultValue = "true") boolean stopAllMontages) {
        var played = MontagePlays.play(
                context,
                this,
                montageToPlay,
                inPlayRate,
                inTimeToStartMontageAt,
                "",
                stopAllMontages,
                0,
                RootMotionMix.DEFAULT,
                "Montage Play");
        if (!played.played()) {
            return 0f;
        }
        return returnValueType == MontagePlayReturnType.DURATION && inPlayRate != 0f
                ? played.length() / inPlayRate
                : played.length();
    }

    /**
     * Blends a montage out: the playing instance of the montage named, or every playing one with none named.
     *
     * @param inBlendOutTime how long the blend-out takes, in seconds; below zero, the montage's own
     * @param montage        which
     * @implNote Unreal's {@code Montage_Stop}.
     */
    @ScriptCallable(category = "es_montage")
    public void montageStop(
            @ScriptPin(name = "Blend Out Time", defaultValue = "-1") float inBlendOutTime,
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Stop");
        if (which.valid()) {
            montages.stop(inBlendOutTime, which.montage(), which.ref());
        }
    }

    /**
     * Jumps a playing montage to a section: to its start, or its end when playing backwards. The copy steering the body
     * jumps ahead of the server it is about to ask, as it plays ahead of it: the jump is a prediction, and the server's
     * older records do not pull it back.
     *
     * @param sectionName the section
     * @param montage     which; empty for the one playing
     * @implNote Unreal's {@code Montage_JumpToSection}.
     */
    @ScriptCallable(category = "es_montage")
    public void montageJumpToSection(
            ScriptContext context,
            String sectionName,
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Jump To Section");
        if (which.valid() && sectionName != null && !sectionName.isEmpty()) {
            montages.jumpToSection(
                    sectionName, which.montage(), which.ref(), context.isClient() && context.isLocallyControlled());
        }
    }

    /**
     * Relinks which section plays after another: a combo's next swing queued while this one plays. An empty next
     * section unlinks; one that names no section of the montage is refused and the link is kept. The copy steering the
     * body relinks ahead of the server, as Montage Jump To Section jumps: the server's older records do not undo it.
     *
     * @param sectionNameToChange the section whose next one changes
     * @param nextSection         what plays after it
     * @param montage             which; empty for the one playing
     * @implNote Unreal's {@code Montage_SetNextSection}. Its {@code SetNextSectionID} checks only the section being
     * changed; an unknown next name becomes {@code INDEX_NONE} there, an unlink. Refused here because a typo would
     * silently cut a combo chain.
     */
    @ScriptCallable(category = "es_montage")
    public void montageSetNextSection(
            String sectionNameToChange,
            String nextSection,
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Set Next Section");
        if (!which.valid()
                || sectionNameToChange == null
                || sectionNameToChange.isEmpty()
                || !namesASection(which.montage(), sectionNameToChange)) {
            return;
        }
        String to = nextSection == null ? "" : nextSection;
        if (to.isEmpty() || namesASection(which.montage(), to)) {
            montages.setNextSection(sectionNameToChange, to, which.montage(), which.ref(), predictsOwnMontages());
        }
    }

    /**
     * Whether a montage is playing and not blending out; with none named, whether any is.
     *
     * @param montage which
     * @implNote Unreal's {@code Montage_IsPlaying}.
     */
    @ScriptCallable(category = "es_montage", pure = true)
    public boolean montageIsPlaying(@ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Is Playing");
        return which.valid() && montages.isPlaying(which.montage(), which.ref());
    }

    /**
     * Whether a montage is on and not blending out, paused or not.
     *
     * @param montage which; empty for any
     * @implNote Unreal's {@code Montage_IsActive}.
     */
    @ScriptCallable(category = "es_montage", pure = true)
    public boolean montageIsActive(@ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Is Active");
        return which.valid() && montages.isActive(which.montage(), which.ref());
    }

    /**
     * Changes the speed of a montage already playing; with none named, of every active one. Replicated as state, not
     * as a call: a server's change reaches the clients on the next update. The copy steering the body changes it ahead
     * of the server, as Montage Jump To Section jumps: the server's older records do not pull it back.
     *
     * @param montage     which
     * @param newPlayRate 1 is normal speed; below zero plays backwards
     * @implNote Unreal's {@code Montage_SetPlayRate}.
     */
    @ScriptCallable(category = "es_montage")
    public void montageSetPlayRate(
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage,
            @ScriptPin(defaultValue = "1") float newPlayRate) {
        Selection which = select(montage, "Montage Set Play Rate");
        if (which.valid()) {
            montages.setPlayRate(newPlayRate, which.montage(), which.ref(), predictsOwnMontages());
        }
    }

    /**
     * The speed a montage is playing at, 0 when it is not playing. A montage frozen at rate 0 answers 0 as well;
     * Montage Is Playing tells the two apart.
     *
     * @param montage which; empty for the one playing
     * @implNote Unreal's {@code Montage_GetPlayRate}.
     */
    @ScriptCallable(category = "es_montage", pure = true)
    public float montageGetPlayRate(@ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Get Play Rate");
        return which.valid() ? montages.playRate(which.montage(), which.ref()) : 0f;
    }

    /**
     * Where a playing montage is, in seconds, 0 when it is not playing.
     *
     * @param montage which; empty for the one playing
     * @implNote Unreal's {@code Montage_GetPosition}.
     */
    @ScriptCallable(category = "es_montage", pure = true)
    public float montageGetPosition(@ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Get Position");
        return which.valid() ? montages.position(which.montage(), which.ref()) : 0f;
    }

    /**
     * Moves a playing montage to a point, in seconds.
     *
     * @param montage     which; empty for the one playing
     * @param newPosition where
     * @implNote Unreal's {@code Montage_SetPosition}.
     */
    @ScriptCallable(category = "es_montage")
    public void montageSetPosition(
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage, float newPosition) {
        Selection which = select(montage, "Montage Set Position");
        if (which.valid()) {
            montages.setPosition(newPosition, which.montage(), which.ref());
        }
    }

    /**
     * The section a playing montage is in, empty when it is not playing.
     *
     * @param montage which; empty for the one playing
     * @implNote Unreal's {@code Montage_GetCurrentSection}.
     */
    @ScriptCallable(category = "es_montage", pure = true)
    public String montageGetCurrentSection(@ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Get Current Section");
        return which.valid() ? montages.currentSection(which.montage(), which.ref()) : "";
    }

    /**
     * Keeps a montage playing here in step with one playing on another blueprint: its position, speed and next section
     * follow the other's each frame, until either ends or Montage Sync Stop Following. Both must be playing already.
     * Not needed for a weapon animated with the body: Follow Pose, or a Slot showing the main's montages, takes the
     * weapon's bones from the body's montage itself.
     *
     * @param montageFollower   the montage playing on this blueprint
     * @param otherAnimInstance the blueprint the leading montage plays on; this one is allowed
     * @param montageLeader     the montage to follow
     * @implNote Unreal's {@code Montage Sync Follow}. Not replicated, as Unreal's is not: each side calls it.
     */
    @ScriptCallable(category = "es_montage", keywords = "montage sync follow leader")
    public void montageSyncFollow(
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montageFollower,
            @Nullable AnimationBlueprintComponent otherAnimInstance,
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montageLeader) {
        if (otherAnimInstance == null
                || montageFollower == null
                || montageFollower.isEmpty()
                || montageLeader == null
                || montageLeader.isEmpty()) {
            return;
        }
        Selection follower = select(montageFollower, "Montage Sync Follow");
        Selection leader = otherAnimInstance.select(montageLeader, "Montage Sync Follow");
        if (follower.valid() && leader.valid()) {
            montages.syncFollow(
                    follower.montage(), follower.ref(), otherAnimInstance.montages, leader.montage(), leader.ref());
        }
    }

    /**
     * Stops a montage following another (Montage Sync Follow); it goes on from where it is.
     *
     * @param montageFollower the montage playing on this blueprint
     * @implNote Unreal's {@code Montage Sync Stop Following}.
     */
    @ScriptCallable(category = "es_montage", keywords = "montage sync stop following")
    public void montageSyncStopFollowing(@ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montageFollower) {
        if (montageFollower == null || montageFollower.isEmpty()) {
            return;
        }
        Selection follower = select(montageFollower, "Montage Sync Stop Following");
        if (follower.valid()) {
            montages.syncStopFollowing(follower.montage(), follower.ref());
        }
    }

    /**
     * Whether any montage is on at all, paused or blending out included. Montage Is Playing with no montage named
     * leaves those two out.
     *
     * @implNote Unreal's {@code IsAnyMontagePlaying}.
     */
    @ScriptCallable(category = "es_montage", pure = true)
    public boolean isAnyMontagePlaying() {
        return montages.hasInstanceOf(null);
    }

    /**
     * Whether a named montage window is open right now — the question beside On Montage Notify Begin's event, and what
     * interrupting a montage part-way is made of: the author marks the stretch that may be cut short — a heavy swing's
     * recovery, a roll's tail — and a key pressed there asks this before the next action starts.
     *
     * <p>Asked of every montage on the body rather than of one play. Closed by the montage itself on every path it
     * leaves the window by — its end, a jump, a stop, an interruption.
     *
     * @param window the notify's name, as On Montage Notify Begin's filter spells it
     * @implNote Unreal has no such window and neither does GAS, where an ability holds a blocking tag until it may be
     * cancelled; the window is ours.
     */
    @ScriptCallable(category = "es_montage", pure = true, keywords = "montage in window")
    public boolean isMontageWindowOpen(String window) {
        return window != null && !window.isEmpty() && montages.isWindowOpen(window);
    }

    /**
     * What a montage pin names: every montage when empty, else the one the library resolves — or nothing valid. The
     * reference goes with it: a playing montage is found by the reference it was played under, not by its Name.
     */
    private record Selection(@Nullable Montage montage, String ref, boolean valid) {
        static final Selection ALL = new Selection(null, "", true);
        static final Selection NONE = new Selection(null, "", false);
    }

    private Selection select(@Nullable String ref, String what) {
        if (ref == null || ref.isEmpty()) {
            return Selection.ALL;
        }
        PrefabInstance tree = owner == null ? null : owner.tree();
        Montage montage = tree == null ? null : tree.assets().get(ESAssetKinds.MONTAGE, ref);
        if (montage == null) {
            ESRpc.warnOnce(
                    "montage-ref:" + what + ":" + ref,
                    "{} names a montage the library cannot resolve: '{}' — the call was dropped",
                    what,
                    ref);
            return Selection.NONE;
        }
        return new Selection(montage, ref, true);
    }

    /**
     * Whether {@code section} is a section of the montage being steered, or, when none is named, of the one the player
     * steers then: the first active instance, not one blending out.
     */
    private boolean namesASection(@Nullable Montage montage, String section) {
        Montage subject = montage;
        if (subject == null) {
            for (MontageInstance instance : montages.instances()) {
                if (instance.isActive()) {
                    subject = instance.montage();
                    break;
                }
            }
        }
        return subject != null && subject.isValidSectionName(section);
    }

    @Nullable
    private Clip resolveMontageClip(String ref) {
        var tree = owner == null ? null : owner.tree();
        return tree == null ? null : tree.assets().get(ESAssetKinds.CLIP, ref);
    }

    public boolean isPlaying() {
        return playing;
    }

    // No transport interface: the prefab editor does not run animation, because a pose source running there takes the
    // bone objects over and makes every transform in the Hierarchy read-only. A preview viewport drives its own tree
    // through this component's play / pause / stop.

    /** The live evaluation instance (parameter panel / transport); null until assets resolve. */
    @Nullable
    public AnimGraphInstance instance() {
        return animator == null ? null : animator.instance();
    }

    /** Its graph's curves, for a Copy Pose From Mesh node copying this body. */
    @Nullable
    @Override
    public AnimGraphInstance curveGraph() {
        return instance();
    }

    /**
     * The instances of the linked layer blueprints running inside this one, by the blueprint they run — what Unreal's
     * debug filter lists under an instance as its linked anim instances. Read only, for a debugger; they come and go as
     * the layer set changes.
     */
    public Map<String, AnimGraphInstance> linkedInstances() {
        return Collections.unmodifiableMap(layerInstances);
    }

    public String blueprintRef() {
        return blueprint.ref();
    }

    public void setBlueprintRef(String ref) {
        markStateDirty();
        setBlueprint(AssetRef.of(ref));
    }

    @ConfigSetter(field = "blueprint")
    public void setBlueprint(AssetRef value) {
        AssetRef next = value == null ? AssetRef.EMPTY : value;
        if (next.equals(blueprint)) {
            return; // replicated state re-arrives every frame; rebuilding on it would reset
        } // every playhead and state machine 60 times a second
        if (!blueprint.isEmpty()) {
            // another blueprint is another set of variables — Unreal's new AnimInstance starts blank. Only on a
            // genuine switch: the first assignment (a load, a replicated tree arriving) must not throw away values read
            // in the same breath. On the server the clear bumps the version and travels with the new reference.
            vars.clear();
        }
        blueprint = next;
        invalidate();
        InspectorRefresh.request();
    }

    @Override
    public String skeletonRef() {
        return skeleton.ref();
    }

    public void setSkeletonRef(String ref) {
        setSkeleton(AssetRef.of(ref));
    }

    @ConfigSetter(field = "skeleton")
    public void setSkeleton(AssetRef value) {
        AssetRef next = value == null ? AssetRef.EMPTY : value;
        if (next.equals(skeleton)) {
            return;
        }
        skeleton = next;
        invalidate();
        // added by hand, its Root Bone may have been set before its skeleton: the bones are found now. Only then: a
        // rig with bones keeps them, whatever its objects are called
        if (hasNoBones()) {
            rebindByName();
            bindBones();
        }
    }

    public void invalidate() {
        resolvedBlueprint = null;
        rebuildRequested = true;
    }

    // ---- animation layers (design doc 06 §5.15)

    /**
     * The read half of {@link #setLayerRefs}. Nothing in this project calls it; kept because a setter with no getter
     * forces a caller that wants to add one overlay to remember what the others were.
     */
    public List<String> layerRefs() {
        return layers.stream().map(AssetRef::ref).toList();
    }

    /**
     * Points this graph's {@code Linked Anim Layer} call sites at other blueprints' implementations.
     *
     * <p>Deliberately not an {@link #invalidate()}: a rebuild would hand the entity a fresh {@code AnimGraphInstance}
     * (state machines at Entry, playheads at zero), and the point of a layer link is that changing weapon mid-stride
     * keeps the stride. Only the links are marked dirty; the base instance is never touched.
     */
    public void setLayerRefs(List<String> refs) {
        setLayers(refs.stream().map(AssetRef::of).toList());
    }

    /**
     * The list as the author wrote it, blanks and duplicates included. The list editor hands over a blank row the
     * instant someone clicks "+", so a setter that dropped empties deleted the row before it could be filled. Filtering
     * belongs where the refs are used ({@link #linkableLayerRefs}), not where they are stored.
     *
     * <p>Compared against {@link #layersSet}, not the field: LDLib2's list editor clears and refills the field's own
     * list and then hands that same list here, so against the field every edit from the Inspector looked like no
     * change, and the overlay was neither linked nor sent to the clients.
     */
    @ConfigSetter(field = "layers")
    public void setLayers(List<AssetRef> refs) {
        List<AssetRef> next = new ArrayList<>();
        if (refs != null) {
            for (AssetRef ref : refs) {
                next.add(ref == null ? AssetRef.EMPTY : ref);
            }
        }
        if (next.equals(layersSet)) {
            return; // replicated state re-arrives every frame; relinking on it would churn
        }
        layers = next;
        layersSet = List.copyOf(next);
        layersDirty = true;
        markStateDirty();
    }

    /**
     * Links an overlay blueprint: the layers it implements replace the ones this graph calls by the same name and input
     * poses, until it is unlinked. Neither touches the base graph's state machines or playheads. Linking one already
     * linked makes it the latest. Called on the server, every client follows; called on a client, that client alone
     * links it, over what the server linked, until that client unlinks it.
     *
     * @param blueprintRef the overlay blueprint
     * @implNote Unreal's {@code UAnimInstance::LinkAnimClassLayers}. Where two linked overlays implement the same layer
     *           the later one runs it, as in Unreal. Unlike Unreal, unlinking the later one hands the layer back to
     *           the earlier rather than to the default implementation: overlays here come from independent prefabs, and
     *           taking one off must not undo another that is still on.
     */
    @ScriptCallable(category = "es_animation")
    public void linkAnimClassLayers(@ScriptPin(kind = "asset:" + ESAssetKinds.BLUEPRINT_ID) String blueprintRef) {
        if (blueprintRef == null || blueprintRef.isEmpty()) {
            return;
        }
        if (!linkedLayers.isEmpty() && linkedLayers.getLast().equals(blueprintRef)) {
            return;
        }
        linkedLayers.remove(blueprintRef);
        linkedLayers.add(blueprintRef);
        linkedLayersChanged();
    }

    /**
     * Unlinks an overlay blueprint linked by {@link #linkAnimClassLayers}; its layers go back to whatever ran them
     * before it. One linked by an {@link AnimLayerOverlayComponent} or by {@link #setLayerRefs} is theirs to remove.
     *
     * @param blueprintRef the overlay blueprint
     * @implNote Unreal's {@code UAnimInstance::UnlinkAnimClassLayers}.
     */
    @ScriptCallable(category = "es_animation")
    public void unlinkAnimClassLayers(@ScriptPin(kind = "asset:" + ESAssetKinds.BLUEPRINT_ID) String blueprintRef) {
        if (blueprintRef != null && linkedLayers.remove(blueprintRef)) {
            linkedLayersChanged();
        }
    }

    private void linkedLayersChanged() {
        layersDirty = true;
        layerRetryCooldown = 0;
        markStateDirty();
    }

    /**
     * Every overlay this graph's layers are linked to now, earliest first: a layer two of them implement runs the later
     * one's. What {@link #linkAnimClassLayers} and the {@link AnimLayerOverlayComponent}s on the entity add, after the
     * Layer Overlays set on this component; {@link #LIVE_OVERLAY} last while an overlay's document is open.
     */
    public List<String> linkedLayerRefs() {
        // a link pass gathers them only where a graph runs, which a server never does
        gatherOverlayComponents();
        return List.copyOf(linkableLayerRefs());
    }

    /**
     * The refs a link pass acts on, earliest first, so a later one overrides an earlier: the Layer Overlays set here,
     * then what the entity's overlay components declare (in mount order), then what code linked (the server's, then
     * this side's own). Each once, at its latest place. A blank row is "not chosen yet", not an unresolved blueprint,
     * which would keep {@link #applyLayerLinks} reporting the set incomplete and retrying.
     *
     * <p>Mount order rather than the order the trees were built in: both sides build on different ticks, and the same
     * overlays must win on every client.
     */
    private List<String> linkableLayerRefs() {
        List<String> refs = new ArrayList<>(
                layers.size() + overlayComponentRefs.size() + serverLinkedLayers.size() + linkedLayers.size());
        for (AssetRef ref : layers) {
            addLatest(refs, ref == null ? "" : ref.ref());
        }
        for (String ref : overlayComponentRefs) {
            addLatest(refs, ref);
        }
        for (String ref : serverLinkedLayers) {
            addLatest(refs, ref);
        }
        for (String ref : linkedLayers) {
            addLatest(refs, ref);
        }
        if (liveOverlayIr != null) {
            refs.add(LIVE_OVERLAY);
        }
        return refs;
    }

    private void addLatest(List<String> refs, String ref) {
        if (ref.isEmpty()) {
            return;
        }
        if (ref.equals(effectiveBlueprintRef())) {
            // it would build a second instance of itself and run every layer and update twice
            WarnOnce.warn("overlay-self-" + ref, "blueprint '%s' is linked over itself as an overlay; left out", ref);
            return;
        }
        refs.remove(ref);
        refs.add(ref);
    }

    /**
     * Editor preview: keep driving the pose but leave the owner where it is, and hold every root the graph plays on the
     * spot ({@link AnimGraphInstance#setRootsHeldInPlace}) — together, the viewport's "Process Root Motion" off. The
     * blueprint's own Root Motion Mode is left alone, so what the graph extracts is what it would in the game.
     */
    public void setPreviewInPlace(boolean inPlace) {
        if (inPlace == previewInPlace) {
            return;
        }
        previewInPlace = inPlace;
        applyRootMotion = !inPlace;
        // rebuilt, as when the mode was compiled in: the preview starts over on a change of mode
        invalidate();
    }

    public boolean isPreviewInPlace() {
        return previewInPlace;
    }

    /**
     * Blend spaces normally come from the asset library, but the blend space editor previews an unsaved document — the
     * same reason {@link #setLiveIr} exists.
     */
    public void setLiveBlendSpaces(@Nullable Function<String, BlendSpace> resolver) {
        this.liveBlendSpaces = resolver;
        invalidate();
    }

    /**
     * Control rigs normally come from the asset library, but the rig editor previews an unsaved document — the same
     * reason {@link #setLiveBlendSpaces} exists. Asked for each Control Rig node before every frame, on the game
     * thread; null from it falls back to the library. A definition other than the one handed over last makes the
     * node a new rig, so nothing has to be invalidated here.
     */
    public void setLiveControlRigs(@Nullable Function<String, ControlRigDefinition> resolver) {
        this.liveControlRigs = resolver;
    }

    /**
     * Previews an open overlay blueprint on the one this component runs — Unreal's Preview Animation Blueprint, applied
     * as linked layers: the IR and Event Graph supplied are linked after every other overlay, under
     * {@link #LIVE_OVERLAY}, and rebuilt as they change. Null takes it off. A half-built or failing document keeps the
     * last good one.
     */
    public void setLiveOverlay(@Nullable Supplier<CompoundTag> ir, @Nullable Supplier<CompoundTag> eventGraph) {
        liveOverlayIr = ir;
        liveOverlayEventGraph = eventGraph;
        lastLiveOverlayIr = null;
        lastLiveOverlayEventGraph = null;
        liveOverlayStale = true;
    }

    /** Drives this component off an open editor document's IR instead of the saved asset. */
    public void setLiveIr(@Nullable Supplier<CompoundTag> supplier) {
        this.liveIr = supplier;
        this.lastLiveIr = null;
        invalidate();
    }

    /**
     * Runs a blueprint this host built in Java, instead of resolving one from the asset library — the counterpart of
     * {@link #setLiveIr}, which hands over a document being edited; this hands over a finished graph.
     *
     * <p>Not persisted and not replicated: a source is an object, so the other side must be told the same by whatever
     * code built this component. Something both sides can name by reference belongs in {@code AnimBlueprints}.
     *
     * <p>Takes precedence over both the registry and the asset library, and invalidates so the change lands on the next
     * resolve.
     */
    public void setBlueprintSource(@Nullable AnimBlueprintSource source) {
        if (explicitSource == source) {
            return;
        }
        explicitSource = source;
        invalidate();
    }

    /** The same for the Event Graph half, which does not travel in the IR. */
    public void setLiveEventGraph(@Nullable Supplier<CompoundTag> supplier) {
        this.liveEventGraph = supplier;
        this.lastLiveEventGraph = null;
        invalidate();
    }

    /**
     * The resolvers a binding is given must not capture this component. A shareable binding is cached under
     * (blueprintRef, skeletonRef), outlives the entity that built it, and keeps its resolvers for the asset pins a
     * variable can drive; a method reference here would pin that entity's whole object tree for as long as the cache
     * holds the binding. The library is safe to hold: the binding already refers to its assets.
     */
    private ClipResolver libraryResolvers() {
        ESAssets library = assets();
        return ref -> library.get(ESAssetKinds.CLIP, ref);
    }

    private SkeletonResolver skeletonResolver() {
        ESAssets library = assets();
        return ref -> library.get(ESAssetKinds.SKELETON, ref);
    }

    private IKRetargetResolver retargetResolver() {
        ESAssets library = assets();
        return new IKRetargetResolver() {
            @Override
            public @Nullable IKRetargeter resolveRetargeter(String ref) {
                return library.get(ESAssetKinds.IK_RETARGETER, ref);
            }

            @Override
            public @Nullable IKRig resolveRig(String ref) {
                return library.get(ESAssetKinds.IK_RIG, ref);
            }
        };
    }

    private BlendSpaceResolver blendSpaceResolver() {
        ESAssets library = assets();
        // the live hook belongs to the blend space editor's own preview, which never shares a
        // binding — so capturing it cannot outlive the component either
        Function<String, BlendSpace> live = liveBlendSpaces;
        return ref -> {
            if (live != null) {
                BlendSpace edited = live.apply(ref);
                if (edited != null) {
                    return edited;
                }
            }
            return library.get(ESAssetKinds.BLEND_SPACE, ref);
        };
    }

    // ---- frame update ----

    /**
     * Advances the graph by {@code seconds} and re-poses — both halves and the frame's end in one call, at full rate.
     * The frame pass drives them separately ({@link #updateFrame} then {@link #evaluateFrame()}, possibly on different
     * threads, possibly skipping the second); a preview, a test or anything else holding this component directly wants
     * "advance it and pose it, now".
     *
     * <p>Takes an amount of time, not a frame — see {@link AnimationComponent#advance}. Reading
     * {@code System.nanoTime()} in here would tie this component to a clock only one side has (doc 19 §5). Nor is a
     * stalled frame clamped here: how long a display took is the clock owner's problem, and a fixed simulation tick
     * must not be altered on its way in.
     *
     * <p>The layer housekeeping (asset re-check, link retry) runs on cooldowns counted in calls rather than seconds, so
     * it behaves the same however this is driven.
     */
    public void advance(float seconds) {
        prepareFrame(seconds, null);
        evaluateFrame();
        afterFrame(seconds);
    }

    // ---- what prepareFrame decided, for the evaluateFrame that follows it ----

    private transient boolean framePrepared;
    /** Whether this frame's update ran, so {@link #afterFrame} has something to deliver. */
    private transient boolean frameDispatchPending;
    /** Whether this frame's pose was evaluated — Unreal's {@code bDoEvaluation}, which Post Evaluate waits on. */
    private transient boolean frameEvaluated;

    private transient float frameStep;
    private transient boolean frameUpdate;

    @Nullable
    private transient ESUpdateRate frameRate;

    /**
     * The render-thread half of {@link #advance}: upkeep, wiring, and the Event Graph. Everything here reads the world
     * or touches something shared between entities, which is why it is separate from the pose maths that follows. See
     * {@link ESComponent#evaluateFrame()} and {@code AnimGraphInstance.runEventGraphs}.
     *
     * @param rate the entity's update rate, or null for "every frame, fully" — an editor preview, a
     *             test, or anything else with no measured size on screen
     */
    private void prepareFrame(float seconds, @Nullable ESUpdateRate rate) {
        framePrepared = false;
        frameDispatchPending = false;
        frameEvaluated = false;
        maintainLayers();
        EntityAnimator current = animator;
        if (owner == null) {
            return;
        }
        if (current == null) {
            // No graph, but possibly montages: a client copy of a prefab with no rig is what a replicated montage
            // arrives on, and not advancing them here leaves it frozen at the position it was told.
            if ((rate == null || rate.shouldUpdate())
                    && !montagesRunOnTick()
                    && !montages.instances().isEmpty()) {
                claimMontageClock(false);
                advanceMontagesAlone(montageStep(seconds + (rate == null ? 0f : rate.additionalTime())));
                frameAdvancedMontages = true;
            }
            return;
        }
        bindGraphToTree(current);
        announceInitialized(current.instance());
        frameRate = rate;
        frameUpdate = rate == null || rate.shouldUpdate();
        // the size bracket the skeletal controls' LOD thresholds are compared against; a preview,
        // a test or a graph opted out of the rate is tier 0, the same as the character filling the screen
        current.instance().setLodLevel(rate == null ? 0 : rate.tier());
        // The owed time goes in before the speed multiplier, being real elapsed time like the frame's own; and it goes
        // in at all because dropping it makes a throttled character walk slower than an unthrottled one.
        float owed = rate == null ? 0f : rate.additionalTime();
        frameStep = playing ? Math.max(seconds + owed, 0f) * speed : 0f;
        if (frameUpdate) {
            // montages first, on this thread, before the graph: Unreal's UpdateMontage runs on the game thread ahead
            // of the graph update because a branching point may run anything, and what it decided is snapshotted for
            // the worker. On a server the tick already advanced them (updateTick); the frame — a test's — only poses
            // from where they are
            if (!montagesRunOnTick()) {
                claimMontageClock(false);
                montages.setSyncFrame(FrameTime.frames() * 2L + 1L);
                montages.advance(frameStep);
                frameAdvancedMontages = true;
            }
            montages.snapshotForEvaluation();
            current.prepareFrame(frameStep, parallelEventGraph);
        }
        framePrepared = true;
        frameDispatchPending = frameUpdate;
    }

    /**
     * The end of the frame: delivers the notifies this frame's pose walk queued. Only on a frame the graph was updated
     * on — under Update Rate Optimization a skipped frame queued nothing and must not end every active state notify for
     * want of a mention. See {@link EntityAnimator#dispatchNotifies} and
     * {@link com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance#dispatchNotifies}.
     */
    @Override
    public void afterFrame(float deltaSeconds) {
        endPostPoseFrame();
        if (!frameDispatchPending) {
            return;
        }
        frameDispatchPending = false;
        EntityAnimator current = animator;
        if (current != null) {
            // Unreal's Post Evaluate Animation, the base's then its layers', only on a frame that evaluated — then the
            // notifies the walk queued
            if (frameEvaluated) {
                AnimGraphInstance instance = current.instance();
                postEvaluate(instance);
                for (AnimGraphInstance layer : layerInstances.values()) {
                    postEvaluate(layer);
                }
            }
            current.dispatchNotifies(frameStep);
        }
    }

    private static void postEvaluate(AnimGraphInstance instance) {
        if (instance.eventGraph() != null) {
            instance.eventGraph().postEvaluate(instance);
        }
    }

    // ---- the Event Graph's other entries: Unreal's Initialize, Begin Play, Linked Layers Initialized ----

    /** Whether this animator's instance has run Initialize Animation, and Linked Animation Layers Initialized */
    private boolean initializeAnnounced;

    private boolean layersAnnounced;

    /**
     * Initialize Animation once the instance is bound to its tree — before its first update, as Unreal's comes before
     * its graph is updated — then Linked Animation Layers Initialized once its layers are first linked. On the thread
     * that prepares the frame: a client's, as the Event Graph's every run is.
     */
    private void announceInitialized(AnimGraphInstance instance) {
        EventGraphRunner graph = instance.eventGraph();
        boolean initialized = false;
        if (!initializeAnnounced) {
            initializeAnnounced = true;
            initialized = true;
            if (graph != null) {
                graph.initialize(instance);
            }
        }
        // the layers built since: after the base's own and bound to the tree by now, as Unreal's
        // InitializeGroupedLayers follows the base's Initialize
        if (!layersToInitialize.isEmpty()) {
            List<AnimGraphInstance> fresh = List.copyOf(layersToInitialize);
            layersToInitialize.clear();
            initialized = true;
            for (AnimGraphInstance layer : fresh) {
                if (layer.eventGraph() != null) {
                    layer.eventGraph().initialize(layer);
                }
            }
        }
        // once, right after — whether every layer could be linked yet or not, as Unreal's
        if (!layersAnnounced) {
            layersAnnounced = true;
            if (graph != null) {
                graph.linkedLayersInitialized(instance);
            }
        }
        // and Begin Play straight after, before the first update, as Unreal starts an instance made at runtime — not
        // left to the next tick, with updates run in between
        if (initialized && mayPlay(instance)) {
            beginPlay(instance);
        }
    }

    /** Begin Play for the instance and its layers — each once; the ones begun already are left alone. */
    private void beginPlay(AnimGraphInstance instance) {
        if (instance.eventGraph() != null) {
            instance.eventGraph().beginPlay(instance);
        }
        for (AnimGraphInstance layer : layerInstances.values()) {
            if (layer.eventGraph() != null) {
                layer.eventGraph().beginPlay(layer);
            }
        }
    }

    /** Layers built and linked whose Initialize Animation is owed — run by {@link #announceInitialized}. */
    private final List<AnimGraphInstance> layersToInitialize = new ArrayList<>(0);

    /** A layer let go: its Event Graph retired — its waits, tasks and bindings — then its nodes. */
    private void dropLayer(AnimGraphInstance layer) {
        layersToInitialize.remove(layer);
        retireEventGraph(layer);
        layer.releaseNodes();
    }

    /**
     * Begin Play on the client's copy in a level — Unreal's, from the skeletal mesh component's — then, every tick,
     * what the graph listens to looked for again; the layers' too. Not in an editor's preview, nor on a server, which
     * runs no Event Graph.
     */
    private void playEventGraphs() {
        EntityAnimator current = animator;
        if (current == null || !initializeAnnounced || !mayPlay(current.instance())) {
            return;
        }
        AnimGraphInstance instance = current.instance();
        // a component switched back on plays again from here
        beginPlay(instance);
        tickEventGraph(instance);
        for (AnimGraphInstance layer : layerInstances.values()) {
            tickEventGraph(layer);
        }
    }

    /** Whether its Event Graphs play: on a client, in a level, played — and bound to their tree. */
    private boolean mayPlay(AnimGraphInstance instance) {
        var level = level();
        return level != null && level.isClientSide() && inPlay() && instance.host() != null;
    }

    private static void tickEventGraph(AnimGraphInstance instance) {
        if (instance.eventGraph() != null) {
            instance.eventGraph().tick(instance);
        }
    }

    /** Switched back on: the Event Graphs it retired as it went off take waits again ({@link EventGraphRunner#reopen}). */
    @Override
    public void onEnable() {
        super.onEnable();
        // which blueprint is the entity's may have changed, and with it who takes the overlay components
        overlaysChanged(this);
        EntityAnimator current = animator;
        if (current == null) {
            return;
        }
        reopenEventGraph(current.instance());
        for (AnimGraphInstance layer : layerInstances.values()) {
            reopenEventGraph(layer);
        }
    }

    private static void reopenEventGraph(AnimGraphInstance instance) {
        if (instance.eventGraph() != null) {
            instance.eventGraph().reopen(instance);
        }
    }

    /** What the Event Graphs started let go — waits, tasks, bindings, timers. */
    private void retireEventGraphs() {
        EntityAnimator current = animator;
        if (current == null) {
            return;
        }
        retireEventGraph(current.instance());
        for (AnimGraphInstance layer : layerInstances.values()) {
            retireEventGraph(layer);
        }
    }

    private static void retireEventGraph(AnimGraphInstance instance) {
        if (instance.eventGraph() != null) {
            instance.eventGraph().retire(instance);
        }
    }

    /** In a level, played — not a prefab open in an editor (a script component's rule). */
    private boolean inPlay() {
        PrefabInstance tree = owner == null ? null : owner.tree();
        return isActive() && tree != null && !tree.isEditor() && (tree.host() != null || tree.isPlaced());
    }

    /**
     * The worker-thread half: advance the pose graph, interpolate, compose, and travel. Root motion moves this tree's
     * own root object, which nothing else touches while this runs, and the driver joins before anything draws.
     */
    @Override
    public void evaluateFrame() {
        evaluatePose();
        // the pose final, its physics and travel in: what runs over it, on this worker (doc 72 §4.3)
        runPostPose();
    }

    private void evaluatePose() {
        if (!framePrepared) {
            return;
        }
        framePrepared = false;
        EntityAnimator current = animator;
        if (current == null) {
            return;
        }
        long started = StudioProfiler.begin();
        // what advanceFrame decides to evaluate by, for Post Evaluate
        frameEvaluated = frameRate == null || frameRate.shouldEvaluate();
        boolean posed = current.advanceFrame(frameStep, frameRate);
        StudioProfiler.endEval(started);
        StudioProfiler.countAnimator(frameRate == null || frameRate.shouldEvaluate());
        if (!posed && layersChanged) {
            // a frame the rate skips, with a layer laid on or taken off since: the pose it shows has to say so
            current.modelPose().computeFrom(current.skeleton(), current.localPose());
        }
        if (posed || layersChanged) {
            layersChanged = false;
            // the rigs a sequence lays over the animation, then the source's own last step: the simulated bodies
            // blended in (doc 56 §7.1)
            applyRigLayers(current.skeleton(), current.localPose(), current.modelPose());
            physics().blend();
            poseVersion++;
        }
        if (frameUpdate) {
            applyRootMotion();
        }
        pushMorphCurves();
    }

    /**
     * Hands the curves this graph is producing to the renderers whose meshes have morph targets of the same names —
     * Unreal's {@code ApplyAnimationCurvesToComponent} (doc 31 §3.4).
     *
     * <p>By name, which is not the same as a curve writing a variable (what {@code ClipCurve} refuses): here the mesh
     * declares the shapes, so the match is against something the asset says exists, and the inspector marks the rows
     * a curve is driving. A curve overwriting an author's variable would have nothing declaring the name and nothing
     * showing the collision.
     *
     * <p>Only the morph target names the meshes declare are looked up, so a rig with no shapes pays no curve lookup.
     */
    private void pushMorphCurves() {
        ESObject root = owner();
        AnimGraphInstance graph = instance();
        if (root == null || graph == null) {
            return;
        }
        pushMorphCurves(root, graph);
    }

    /**
     * The same onto the renderers under {@code root}, which a follower names for its own tree (Unreal's follower takes
     * its leader's curves). No graph: every shape a curve was driving goes back to zero.
     */
    static void pushMorphCurves(ESObject root, @Nullable AnimGraphInstance graph) {
        List<MeshRendererBase> renderers = root.getComponentsInChildren(MeshRendererBase.class, new ArrayList<>());
        for (MeshRendererBase renderer : renderers) {
            var mesh = renderer.mesh();
            if (mesh == null) {
                continue;
            }
            for (int s = 0; s < mesh.submeshCount(); s++) {
                var submesh = mesh.submesh(s);
                for (int t = 0; t < submesh.morphTargetCount(); t++) {
                    String name = submesh.morphTarget(t).name();
                    int curve = graph == null ? -1 : graph.curveIndex(name);
                    if (curve >= 0) {
                        renderer.setCurveMorphWeight(name, graph.curveValue(curve));
                    } else if (renderer.isCurveDriven(name)) {
                        // the curve went away with the animation that carried it
                        renderer.setCurveMorphWeight(name, 0f);
                    }
                }
            }
        }
    }

    /**
     * Tells the graph where it is running: which object owns it, and which mover it is about — the nearest one at or
     * above it in the tree.
     *
     * <p>That is the only answer: a prefab that wants movement numbers carries a mover, as it carries the blueprint
     * that reads them. The fallbacks that used to follow (the host entity's own mover, then a velocity differenced from
     * observed positions) were removed: a plausible number from a different object is a silent downgrade, and a graph
     * that reads something looks like a graph that works.
     *
     * <p>The owner goes in as the graph's host, which is what a {@code NativeFunction} is handed — the
     * {@code ESObject} rather than the entity, because from the object a function can reach the entity (through its
     * context) and sibling components (through the tree), whereas from an entity there is no way back down.
     *
     * <p>Re-resolved every update rather than cached: a walk up a short parent chain, against a cache that would have
     * to be invalidated whenever the tree is restructured, silently when missed.
     */
    private void bindGraphToTree(EntityAnimator current) {
        if (current.instance() == null) {
            return;
        }
        current.instance().setHost(owner);
        current.instance().setBlueprint(this);
        var tree = owner.tree();
        // Get Owning Movement: this tree's mover, else the one driving the entity from another mount (Unreal's pawn
        // has one movement component, whichever of our prefabs carries it). Not an observing mover elsewhere: what
        // it describes is its own prefab.
        MovementView mover = owner.getComponentInParent(MovementView.class);
        if (mover == null && tree != null && tree.entity() != null) {
            mover = tree.entity().drivingMover();
        }
        current.instance().setMovementSource(mover);
        // a preview honours an event's "not in the editor"; a dedicated server drops what opted out
        // of it — for the graph's own queue as much as for the montage's
        var host = tree == null ? null : tree.host();
        var probe = groundProbeFor(tree);
        current.instance().setGroundProbe(probe);
        if (probe instanceof BlockColumnProbe blocks && host != null) {
            // Unreal's IsMovingOnGround(): the mover's word, not vanilla's flag — see the setter
            blocks.setGrounded(mover instanceof CharacterMovementView legs ? legs.isGrounded() : host.onGround());
        }
        current.instance()
                .setNotifyEnvironment(liveIr != null || (tree != null && tree.isEditor()), isDedicatedServer());
        var env = current.instance().notifyEnvironment();
        var level = tree == null ? null : tree.level();
        env.setClientSide(level != null && level.isClientSide());
        // where the bones are, for a notify that attaches something to one, and whatever a preview installed for its
        // notifies — re-applied here because the instance, and so its environment, is rebuilt with the blueprint
        env.setBones(bones);
        for (var service : notifyServices.entrySet()) {
            putServiceInto(env, service.getKey(), service.getValue());
        }
    }

    /** Answers a bone's world matrix off this component's last evaluated pose. */
    private final transient PoseBoneLocator bones = new PoseBoneLocator(this);

    {
        // The tick dispatcher's bones are bound once, here: a final locator on a final dispatcher. (The graph
        // instance's environment is a different object, rebuilt with the graph — see bindGraphToTree.)
        tickNotifies.env().setBones(bones);
    }

    /** Where this body's bones are, off the last evaluated pose — what an editor places a notify against. */
    public BoneLocator boneLocator() {
        return bones;
    }

    /**
     * Side-specific things a notify may ask the environment for — an editor preview's scene, say. Kept here because
     * the graph's environment is rebuilt with the graph; see {@link #putNotifyService}.
     */
    private final transient Map<Class<?>, Object> notifyServices = new HashMap<>();

    /**
     * Offers {@code service} to every notify this component delivers — through the graph's
     * dispatcher and through the tick-clock one alike — now and after every rebuild.
     */
    public <T> void putNotifyService(Class<T> type, @Nullable T service) {
        if (service == null) {
            notifyServices.remove(type);
        } else {
            notifyServices.put(type, service);
        }
        if (animator != null && animator.instance() != null) {
            putServiceInto(animator.instance().notifyEnvironment(), type, service);
        }
        putServiceInto(tickNotifies.env(), type, service);
    }

    @SuppressWarnings("unchecked")
    private static <T> void putServiceInto(NotifyEnvironment env, Class<T> type, @Nullable Object service) {
        env.putService(type, (T) service);
    }

    /**
     * Where the hits of this component's reported attack windows go up and come in (doc 32 §10): on the client that
     * steers the body, what a window on a montage it predicted sends; on the server, the windows that take those
     * reports. Offered to every notify as a service — declared after {@link #notifyServices}, which the offer goes
     * into.
     */
    private final transient AttackReports attackReports =
            new AttackReports(this::reportablePlay, this::gameTime, this::sendAttackReports, this::montagesArePosed);

    {
        putNotifyService(AttackReports.class, attackReports);
    }

    /**
     * The plays this copy stopped ahead of the server it told, which the server's records are kept off
     * ({@link PlayEndClaims}).
     */
    private final transient MontageReplication.StoppedAhead montagesStoppedAhead =
            new MontageReplication.StoppedAhead();

    /**
     * Where a walk out of a montage on a player's body Minecraft moves is told to the server and taken there (doc 94
     * §12). Offered to every notify as a service, as {@link #attackReports} is.
     */
    private final transient PlayEndClaims playEndClaims = new PlayEndClaims(
            montages, this::authorityIdOf, montagesStoppedAhead, this::sendPlayEndClaim, this::gameTime);

    {
        putNotifyService(PlayEndClaims.class, playEndClaims);
    }

    /** The server's instance id for a play here that a record of the server's played, or 0. */
    private int authorityIdOf(int play) {
        for (Map.Entry<Integer, Integer> entry : replicatedMontages.entrySet()) {
            if (entry.getValue() == play) {
                return entry.getKey();
            }
        }
        return 0;
    }

    private void sendPlayEndClaim(String montage, int predictionKey, int authorityId) {
        rpc(SERVER_END_PLAY_ON_MOVE, montage, predictionKey, authorityId);
    }

    private void receivePlayEndClaim(String montage, int predictionKey, int authorityId) {
        var level = level();
        if (level == null || level.isClientSide() || montage == null) {
            return;
        }
        playEndClaims.receive(montage, predictionKey, authorityId);
    }

    /** This component's reported windows — {@link #attackReports}. */
    public AttackReports attackReports() {
        return attackReports;
    }

    /**
     * A montage instance as a play both sides can name — its montage and the key both copies play it under: a key
     * the steering client predicted it under, or the negated server key of a server-initiated run its client
     * mirrors ({@code AbilityActivation.montagePredictionKey}) — or null for a play only the server runs (no key),
     * or one the server cannot tell its watchers of (no reference).
     */
    @Nullable
    private AttackReports.Play reportablePlay(int montageInstanceId) {
        MontageInstance instance = montages.instance(montageInstanceId);
        if (instance == null
                || instance.predictionKey() == 0
                || instance.assetRef().isEmpty()) {
            return null;
        }
        return new AttackReports.Play(instance.assetRef(), instance.predictionKey());
    }

    private long gameTime() {
        var level = level();
        return level == null ? 0L : level.getGameTime();
    }

    /**
     * Whether the montages are being played into a pose. On a client, whether the frame has them: when nothing draws
     * the body they go on by the tick with no pose evaluated ({@link #tickMontages}), and a bone reads where the last
     * drawn frame left it. On a server, whether it evaluates its montages' pose before their notifies
     * ({@link #evaluateServerPose}).
     */
    private boolean montagesArePosed() {
        var level = level();
        if (level != null && !level.isClientSide()) {
            return effectiveServerPoseEvaluation() != ServerPoseEvaluation.NEVER;
        }
        return montageClockKnown && !montagesWereOnTheTick;
    }

    static final String SERVER_ATTACK_REPORTS = "server_attack_reports";
    /** The facing a montage's root motion gives a body its own client moves — see {@link #publishRootMotionYaw}. */
    static final String SERVER_ROOT_MOTION_YAW = "server_root_motion_yaw";
    /** A play the client's walk ended — see {@link PlayEndClaims}. */
    static final String SERVER_END_PLAY_ON_MOVE = "server_end_play_on_move";

    private void sendAttackReports(AttackReports.Play play, String source, int notify, CompoundTag reports) {
        rpc(SERVER_ATTACK_REPORTS, play.montage(), play.key(), source, notify, reports);
    }

    /**
     * The call a steering client's reported windows send their hits up by (doc 32 §10) — Unreal's
     * {@code ServerSetReplicatedTargetData}, reliable as every call here is. Who may make it is the layer's rule:
     * the player who owns the body, on a mount with {@code CONTROL}.
     */
    @Override
    protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
        super.defineRpcs(builder);
        builder.as(AnimationBlueprintComponent.class)
                .server(
                        SERVER_ATTACK_REPORTS,
                        RpcArgs.of(
                                RpcArgTypes.STRING,
                                RpcArgTypes.INT,
                                RpcArgTypes.STRING,
                                RpcArgTypes.INT,
                                RpcArgTypes.NBT),
                        (self, args, call) -> self.receiveAttackReports(
                                (String) args[0], (Integer) args[1], (String) args[2], (Integer) args[3], (CompoundTag)
                                        args[4]))
                .server(
                        SERVER_ROOT_MOTION_YAW,
                        RpcArgs.of(RpcArgTypes.FLOAT),
                        (self, args, call) -> self.setReplicatedRootMotionYaw((Float) args[0]))
                .server(
                        SERVER_END_PLAY_ON_MOVE,
                        RpcArgs.of(RpcArgTypes.STRING, RpcArgTypes.INT, RpcArgTypes.INT),
                        (self, args, call) ->
                                self.receivePlayEndClaim((String) args[0], (Integer) args[1], (Integer) args[2]));
    }

    // ---- a body no mover drives (doc 80 §11.20) ----

    /** The body's layered moves this blueprint's montages travel by, made when first needed. */
    @Nullable
    private transient VanillaLayeredMoves vanillaMoves;

    /**
     * The facing the body's layered moves hold it at, as every copy should hold it: published by the copy that moves
     * the body, replicated to the others ({@code root_motion_yaw}). NaN when nothing holds it.
     */
    private transient float rootMotionYaw = Float.NaN;

    /** The last facing this client told the server, so a body standing still costs no traffic. */
    private transient float rootMotionYawSent = Float.NaN;

    /**
     * The warp events that root motion raises — {@code On Warp Begin} and the rest, as a mover's are. Made with the
     * component, not with the first montage: a script finds the events it listens to when it subscribes, and would
     * never hear ones made after.
     */
    private final transient WarpEvents rootMotionWarpEvents = new WarpEvents();

    /** The warp events root motion on a body no mover drives raises; a mover raises its own. */
    public WarpEvents rootMotionWarpEvents() {
        return rootMotionWarpEvents;
    }

    /**
     * Where this blueprint's montages queue their travel when no mover drives the body: its layered moves on the copy
     * that moves it ({@link VanillaLayeredMoves#drives}), standing in a level; null elsewhere, where the montage plays
     * where the body is put.
     */
    @Nullable
    private VanillaLayeredMoves vanillaMoves() {
        if (!(hostEntity() instanceof LivingEntity body) || !standsInALevel() || !VanillaLayeredMoves.drives(body)) {
            return null;
        }
        if (vanillaMoves == null) {
            vanillaMoves = new VanillaLayeredMoves(this, body);
        }
        return vanillaMoves;
    }

    /**
     * The copy that moves the body publishes the facing its moves hold it at — NaN when they let go: a player's client
     * tells its server, which replicates it to the other watchers; a server-moved body's server replicates it directly.
     */
    public void publishRootMotionYaw(LivingEntity body, float yaw) {
        holdRootMotionYaw(body, yaw);
        if (body.level().isClientSide()
                && Float.floatToRawIntBits(yaw) != Float.floatToRawIntBits(rootMotionYawSent)
                && (Float.isNaN(yaw) || Float.isNaN(rootMotionYawSent) || Math.abs(yaw - rootMotionYawSent) > 0.01f)) {
            rootMotionYawSent = yaw;
            rpc(SERVER_ROOT_MOTION_YAW, yaw);
        }
    }

    /**
     * A copy that does not move the body takes the facing it is told — by the owning client's call on its server (the
     * layer has checked the caller owns the body), by replication elsewhere; the one that does keeps its own, as what
     * comes back to it is older than what it has done since.
     */
    private void setReplicatedRootMotionYaw(float yaw) {
        Entity host = hostEntity();
        // a client's word: vanilla drops a player whose rotation is not a number, and an infinite one ends as NaN in
        // every copy's body angle
        if (Float.isInfinite(yaw) || host instanceof LivingEntity living && VanillaLayeredMoves.drives(living)) {
            return;
        }
        holdRootMotionYaw(host, Float.isNaN(yaw) ? yaw : Mth.wrapDegrees(yaw));
    }

    /**
     * A copy that has come to move the body holds only the facing its own moves give it. One it was told by the copy
     * that moved the body before — a rider who has got off, a server that handed the body to its rider — will not be
     * told again: that copy's letting go is not its to say any more. A body facing a way of its own publishes its own
     * hold ({@link BodyFacing}).
     */
    private void letGoOfAToldRootMotionYaw() {
        if (!Float.isNaN(rootMotionYaw)
                && hostEntity() instanceof LivingEntity body
                && VanillaLayeredMoves.drives(body)
                && IESEntity.of(body).esLayeredMoves() == null
                && IESEntity.of(body).esBodyFacing() == null) {
            publishRootMotionYaw(body, Float.NaN);
        }
    }

    /** Holds the facing on this copy and its body; on the server a change goes to the watchers at once. */
    private void holdRootMotionYaw(@Nullable Entity host, float yaw) {
        boolean changed = Float.floatToRawIntBits(yaw) != Float.floatToRawIntBits(rootMotionYaw);
        rootMotionYaw = yaw;
        if (host != null) {
            IESEntity.of(host).esSetRootMotionYaw(yaw);
        }
        var level = level();
        if (changed && level != null && !level.isClientSide()) {
            markStateDirty();
        }
    }

    private void receiveAttackReports(String montage, int key, String source, int notify, CompoundTag reports) {
        var level = level();
        if (level == null || level.isClientSide() || reports == null) {
            return;
        }
        attackReports.receive(new AttackReports.Play(montage, key), source, notify, reports, level);
    }

    /** Re-checks layer assets and retries broken links, both on their own cooldowns. */
    private void maintainLayers() {
        if (animator == null) {
            return;
        }
        gatherOverlayComponents();
        if (--layerCheckCooldown <= 0) {
            layerCheckCooldown = 60;
            refreshLayerAssets();
        }
        if (liveOverlayStale || (liveOverlayIr != null && --liveOverlayCheckCooldown <= 0)) {
            liveOverlayCheckCooldown = 20;
            refreshLiveOverlay();
        }
        // Retried on a cooldown: an overlay still loading must not be written off after one call, but re-running the
        // link every call would unlink and relink every call site each frame for as long as the reference is broken.
        if (layersDirty && --layerRetryCooldown <= 0) {
            layerRetryCooldown = 20;
            if (applyLayerLinks()) {
                layersDirty = false;
            }
        }
    }

    /**
     * Picks up what the {@link AnimLayerOverlayComponent}s on this entity declare. Polled rather than pushed: a mount
     * arrives as replicated data and is built on a tick of its own, so a weapon's tree can exist before the body's
     * blueprint does, or outlive a rebuild of it. Gathered again only when a tree changed shape or an overlay or a
     * blueprint switched on or off; otherwise every character would walk every mount every frame to find nothing.
     */
    private void gatherOverlayComponents() {
        PrefabInstance tree = owner == null ? null : owner.tree();
        ESEntityRuntime entity = tree == null ? null : tree.entity();
        int shape = entity != null
                ? entity.shapeEpoch()
                : tree == null ? 0 : tree.root().structureEpoch();
        if (shape == overlaysGatheredShape && !overlaysStale) {
            return;
        }
        overlaysGatheredShape = shape;
        overlaysStale = false;
        List<String> next = overlayComponentRefs(tree, entity);
        if (!next.equals(overlayComponentRefs)) {
            overlayComponentRefs = next;
            layersDirty = true;
            layerRetryCooldown = 0;
        }
    }

    /**
     * On an entity: what the overlay components of every mount declare, in mount order, if this is the blueprint the
     * entity's other prefabs mean (the one a montage or an ability finds, {@code ESEntityRuntime.find}) — a weapon's
     * own blueprint takes none of the body's overlays. Off one (a prefab open in its editor): its own tree's.
     */
    private List<String> overlayComponentRefs(@Nullable PrefabInstance tree, @Nullable ESEntityRuntime entity) {
        if (tree == null) {
            return List.of();
        }
        List<AnimLayerOverlayComponent> found = new ArrayList<>(0);
        if (entity == null) {
            tree.root().getComponentsInChildren(AnimLayerOverlayComponent.class, found);
        } else {
            ESMounts mounts = entity.entity().getExistingDataOrNull(ESAttachments.MOUNTS);
            if (mounts == null || entity.find(AnimationBlueprintComponent.class) != this) {
                return List.of();
            }
            for (ESMount mount : mounts.mounts()) {
                PrefabInstance mounted = entity.instance(mount.id());
                if (mounted != null) {
                    mounted.root().getComponentsInChildren(AnimLayerOverlayComponent.class, found);
                }
            }
        }
        List<String> refs = new ArrayList<>(found.size());
        for (AnimLayerOverlayComponent overlay : found) {
            if (overlay.isActive() && !overlay.blueprintRef().isEmpty()) {
                refs.add(overlay.blueprintRef());
            }
        }
        return refs.isEmpty() ? List.of() : List.copyOf(refs);
    }

    /**
     * Consumes the root motion the graph and the montages produced this frame (doc 05 §4), and in an editor preview
     * moves the owner by it, height included. In a level it is consumed and dropped: a body there travels only through
     * its mover or its layered moves ({@link #standsInALevel}). A clip's height is in its root motion only when its
     * source lifts it ({@code ImportSettings.extractVerticalRootMotion}), and then it is gone from the pose, so a preview plays a
     * rising clip rising, as Unreal's viewport does.
     *
     * <p>The displacement is authored in the character's own frame, so it is rotated by the owner's orientation before
     * being added.
     */
    private void applyRootMotion() {
        EntityAnimator current = animator;
        if (owner == null) {
            return;
        }
        boolean any;
        if (current != null) {
            any = current.instance().consumeRootMotion(rootMotionDelta);
        } else {
            // no graph: only a montage can have moved anything
            Arrays.fill(rootMotionDelta, 0f);
            any = false;
        }
        // a montage's root motion is consumed whether or not it is applied, so a mode that
        // discards it (Ignore) does not let it pile up; only the extracting modes move the owner
        // (Montage_Advance: LocalExtractedRootMotion vs ExtractedRootMotion)
        if (montages.consumeRootMotion(montageRootMotion)) {
            RootMotionMode mode = rootMotionMode();
            // With a mover on the host the travel is the mover's, carried as a layered move (MontageRootMotionBridge);
            // applying it here too would move the body twice — in the world and inside its own prefab space
            boolean moverCarries = hostMover() != null;
            if (!moverCarries
                    && mode != RootMotionMode.NO_ROOT_MOTION_EXTRACTION
                    && mode != RootMotionMode.IGNORE_ROOT_MOTION) {
                for (int i = 0; i < 4; i++) {
                    rootMotionDelta[i] += montageRootMotion[i];
                }
                any = true;
            }
        }
        if (!applyRootMotion || !any || standsInALevel()) {
            return;
        }
        Quaternionf rotation = new Quaternionf(owner.transform().localRotation());
        Vector3f step = new Vector3f(rootMotionDelta[0], rootMotionDelta[1], rootMotionDelta[2]).rotate(rotation);
        Vector3f position = owner.transform().localPosition();
        owner.transform().localPosition(position.x + step.x, position.y + step.y, position.z + step.z);
        if (rootMotionDelta[3] != 0f) {
            owner.transform().localRotation(rotation.rotateY(rootMotionDelta[3]));
        }
    }

    // ---- resolution (asset lookup → compile → bind) ----

    /**
     * Resolves the blueprint and rig if they are not already. Public because the client's animator calls it before
     * advancing — as with {@code MeshRendererBase.mesh()}, resolution is lazy and whoever needs the result asks for it.
     */
    public void resolveNow() {
        resolve();
    }

    private void resolve() {
        // Which variables replicate is settled here, above every early return below. Settled only in rebuild(), it
        // missed the server — the side that builds no graph and the only one whose answer matters, since it sends.
        // Cheap: exposedVariables() re-reads on a cadence and rebuilds the set only when the projection changes.
        exposedVariables();
        if (liveIr != null) {
            if (rebuildRequested) {
                rebuildRequested = false;
                rebuild();
                return;
            }
            resolveLive();
            return;
        }
        boolean same =
                blueprint.ref().equals(resolvedBlueprint) && skeleton.ref().equals(resolvedSkeleton);
        if (same && animator != null) {
            // A Java blueprint has no file behind it, so nothing to poll. Remembered from the rebuild rather than
            // looked up again: this runs every tick for every entity, and the lookup parses a resource location.
            if (activeSource != null) {
                return;
            }
            // cheap periodic check: was the blueprint asset re-saved? (identity changes on save)
            if (--assetCheckCooldown <= 0) {
                assetCheckCooldown = 60;
                // Both halves are checked and neither returns early: saving rebuilds the whole asset tag, so a
                // pose-graph edit moves the event tag too, and an early return on the event check skipped the only
                // production call to invalidateIfChanged — the entity visibly restarted but kept the binding from the
                // previous save.
                CompoundTag currentEvent = assets().get(ESAssetKinds.BLUEPRINT_EVENT_GRAPH, effectiveBlueprintRef());
                CompoundTag current = assets().get(ESAssetKinds.BLUEPRINT_IR, effectiveBlueprintRef());
                boolean eventMoved = currentEvent != resolvedEventGraph;
                boolean irMoved = current != null && current != resolvedIr;
                if (irMoved) {
                    // every entity in a crowd notices this on the same frame; only the first of
                    // them may drop the shared binding, or one edit costs N compiles
                    SharedBindings.invalidateIfChanged(effectiveBlueprintRef(), resolvedSkeletonKey, current);
                }
                if (eventMoved || irMoved) {
                    rebuild();
                }
            }
            return;
        }
        if (same && retry.waiting()) {
            return;
        }
        rebuild();
        if (animator == null) {
            retry.failed();
        } else {
            retry.resolved();
        }
    }

    private void resolveLive() {
        if (animator == null) {
            if (--liveRetryCooldown <= 0) {
                liveRetryCooldown = 20;
                rebuild();
            }
            return;
        }
        // follow edits: the cheapest honest signal is the IR the front-end currently produces
        if (--assetCheckCooldown <= 0) {
            assetCheckCooldown = 20;
            CompoundTag ir = liveIr == null ? null : liveIr.get();
            CompoundTag event = liveEventGraph == null ? null : liveEventGraph.get();
            boolean irMoved = ir != null && !ir.equals(lastLiveIr);
            boolean eventMoved = !Objects.equals(event, lastLiveEventGraph);
            if (irMoved || eventMoved) {
                rebuild();
            }
        }
    }

    /**
     * The blueprint a subclass runs when the author picked none — how a component says "this one is the knight's
     * animation". Overridden by anything the author sets on the instance: a default, not a law.
     *
     * <p>Answer with a reference, not a source: the component's type id is already persisted and replicated, and a
     * reference adds what a source cannot have — a binding shared across a crowd ({@code SharedBindings} keys on it)
     * and an answer both sides reach independently. Register the graph in {@link AnimBlueprints} and name it here.
     */
    protected String defaultBlueprintRef() {
        return "";
    }

    /** What this component actually runs: the author's choice, else a subclass's default. */
    private String effectiveBlueprintRef() {
        return blueprint.isEmpty() ? defaultBlueprintRef() : blueprint.ref();
    }

    private void rebuild() {
        resolvedBlueprint = blueprint.ref();
        resolvedSkeleton = skeleton.ref();
        // Dropped here, not only when the reference changes: a re-save keeps the reference and replaces the asset
        // behind it (which is why this runs again), and a cache keyed on the reference would serve stale override rows
        // and stale replicate flags.
        exposedFor = null;
        exposedTag = null;
        exposedCache = null;
        exposedRecheck = 0; // a rebuild is exactly when the cadence above must not be waited out
        // Read back immediately, above every early return: reading the projection tells the context which variables
        // the author ticked to replicate. Left to applyVariableOverrides, it was skipped with no overrides and never
        // reached on a side with no graph instance — the server, which then ticked the box and sent nothing.
        exposedVariables();
        if (owner == null) {
            dropAnimator();
            return;
        }
        // Java before the library, as Prefabs sits in front of the prefab library: an id the engine or a mod
        // relies on must not be overridable by a file that took the name. An explicit source beats both.
        AnimBlueprintSource source =
                explicitSource != null ? explicitSource : AnimBlueprints.get(effectiveBlueprintRef());
        activeSource = source;
        if (source != null) {
            rebuildFromSource(source);
            return;
        }
        CompoundTag irTag;
        if (liveIr != null) {
            irTag = liveIr.get();
            if (irTag == null) {
                return; // a half-built graph is normal while editing — keep the last good instance
            }
            lastLiveIr = irTag;
        } else {
            if (effectiveBlueprintRef().isEmpty()) {
                dropAnimator();
                return;
            }
            // the asset first, then what is derived from it: held, it is what the derivation is of
            heldBlueprint = assets().get(ESAssetKinds.BLUEPRINT, effectiveBlueprintRef());
            irTag = assets().get(ESAssetKinds.BLUEPRINT_IR, effectiveBlueprintRef());
            if (irTag == null) {
                dropAnimator();
                return;
            }
            resolvedIr = irTag;
        }
        // stated, never guessed: which skeleton a graph is played on decides every joint index in
        // the binding, and a rig that picks its own by name-matching picks a different one the day
        // a second character is imported
        Skeleton rig = assets().get(ESAssetKinds.SKELETON, skeleton.ref());
        if (rig == null) {
            dropAnimator();
            releaseBones();
            return;
        }
        // a preview compiles its own private variant (the live IR), so only the plain case may share a binding with
        // every other entity playing the same blueprint. Playing in place is the instance's, not the binding's
        boolean shareable = liveIr == null;
        resolvedSkeletonKey = skeleton.ref();
        AnimGraphBinding binding = shareable
                ? SharedBindings.get(
                        effectiveBlueprintRef(), resolvedSkeletonKey, irTag, () -> buildBinding(irTag, rig))
                : buildBinding(irTag, rig);
        if (binding == null) {
            return; // keep the last good instance (Stale); the failure was logged once
        }
        installAnimator(binding, null);
    }

    /**
     * Rebuilds from an {@link AnimBlueprintSource} — a blueprint that is Java rather than an asset. Only where the
     * compiled graph and the Event Graph runner come from differ from {@link #rebuild()}; the rest is
     * {@link #installAnimator}, shared because two copies would drift (a character that animates but fires no
     * notifies, or shows the previous blueprint's variables).
     */
    private void rebuildFromSource(AnimBlueprintSource source) {
        Skeleton rig = assets().get(ESAssetKinds.SKELETON, skeleton.ref());
        if (rig == null) {
            dropAnimator();
            releaseBones();
            return;
        }
        resolvedSkeletonKey = skeleton.ref();
        // An explicit source is never shared, because of the cache key (blueprintRef, skeletonRef): such a source has
        // nothing to do with the ref — the montage preview's driver leaves it empty — and AnimBindingCache returns a
        // hit without calling the supplier, so changing the preview slot would hand back the previous slot's binding
        // (what applyPreviewSlot exists to prevent). A component with a ref that is then given a source would likewise
        // get the asset's binding back.
        // A registry source does share: its ref is its id, and a crowd naming one built-in is the case worth sharing.
        boolean shareable = explicitSource == null;
        AnimGraphBinding binding = shareable
                ? SharedBindings.get(
                        effectiveBlueprintRef(), resolvedSkeletonKey, source, () -> bindSource(source, rig))
                : bindSource(source, rig);
        if (binding == null) {
            return; // keep the last good instance; the source logged its own reason
        }
        installAnimator(binding, source);
    }

    @Nullable
    private AnimGraphBinding bindSource(AnimBlueprintSource source, Skeleton rig) {
        CompiledAnimGraph graph;
        try {
            // no override: a preview playing in place holds the roots on the instance (setPreviewInPlace)
            graph = source.compile(null);
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("java blueprint '{}' failed to build", blueprint.ref(), e);
            return null;
        }
        if (graph == null) {
            return null;
        }
        AnimGraphBinding binding = AnimGraphBinding.bind(
                graph, rig, libraryResolvers(), blendSpaceResolver(), skeletonResolver(), retargetResolver());
        for (String diagnostic : binding.diagnostics()) {
            EntityStudio.LOGGER.warn("java blueprint '{}': {}", blueprint.ref(), diagnostic);
        }
        return binding;
    }

    /**
     * Everything both blueprint sources do once they have a binding.
     *
     * @param source non-null when the blueprint is Java, in which case the Event Graph runner comes
     *               from it rather than from the asset's {@code event} segment
     */
    private void installAnimator(AnimGraphBinding binding, @Nullable AnimBlueprintSource source) {
        lastFailureSignature = null;
        dropAnimator();
        animator = new EntityAnimator(binding, vars);
        String ref = effectiveBlueprintRef();
        // names the blueprint in its layers' warnings, and keys Self as the overlays are keyed
        animator.instance().setLinkKey(ref.isEmpty() ? null : ref);
        animator.instance().setRootsHeldInPlace(previewInPlace);
        initializeAnnounced = false;
        layersAnnounced = false;
        animator.instance().setMontagePlayer(montages);
        montages.setNotifySink(animator.instance().notifyDispatcher());
        if (source == null) {
            installEventGraph(binding);
        } else {
            animator.instance().setEventGraph(source.newEventRunner(binding.graph()));
        }
        // the links lived on the old instance's node states, and the cached implementations were
        // bound to the old skeleton; both have to be redone against what we just built
        layerInstances.clear();
        layersToInitialize.clear();
        layerIr.clear();
        layerBlueprints.clear();
        liveOverlayStale = liveOverlayIr != null;
        gatherOverlayComponents();
        layersDirty = !linkableLayerRefs().isEmpty();
        // linked on the first frame of the new instance, not a retry interval into it
        layerRetryCooldown = 0;
        poseVersion++;
        bindBones();
        // After the instance exists and before anything reads it. An override is an initial value, not a per-frame
        // clamp (Unreal's AnimNext applies its FVariableOverridesCollection at allocation too), so the Event Graph and
        // gameplay can move it afterwards, and it costs nothing per frame.
        applyVariableOverrides();
        if (liveIr != null) {
            // the blueprint editor's preview is always being debugged — its overlay is the editor's;
            // never released, because the instance goes with the preview
            animator.instance().acquireDebug();
        }
        // parameter rows follow the blueprint's variable table: rebuild the inspector on a shape change
        StringBuilder signature = new StringBuilder();
        ParameterTable params = binding.graph().params();
        for (int i = 0; i < params.variableCount(); i++) {
            signature.append(params.name(i)).append(':').append(params.type(i)).append(';');
        }
        if (!signature.toString().equals(lastParamSignature)) {
            lastParamSignature = signature.toString();
            InspectorRefresh.request();
        }
        timelineEpoch++;
    }

    /**
     * Lets go of the running instance, ending any state notify the playhead was inside: a window nothing will tick
     * again is closed as cut short, not left open, as Unreal's {@code UninitializeAnimation} does.
     */
    private void dropAnimator() {
        EntityAnimator current = animator;
        if (current == null) {
            // Nothing to drop, so nothing to end — not a formality: rebuild() calls this on every failed resolve,
            // retried on a backoff, so a copy without the blueprint or skeleton (a client without the rig, which is
            // what a replicated montage arrives on) would terminate its montages about once a second, and scripts
            // would hear the attack end and start again, for ever.
            return;
        }
        // The montages first, while the sink is still live: ending them closes any open branching-point window through
        // the graph that opened it, so a script that heard "notify begin" hears "notify end" and "montage ended".
        // Unreal ends them in UninitializeAnimation for the same reason.
        montages.terminateAll();
        if (current != null) {
            current.instance().endNotifyStates();
        }
        endTickNotifyStates();
        montages.setNotifySink(null);
        retireEventGraphs();
        releaseNodes();
        animator = null;
    }

    /** The Rigid Body nodes' worlds let go, the running instance's and its layers' — made again if they run again. */
    private void releaseNodes() {
        EntityAnimator current = animator;
        if (current != null) {
            current.instance().releaseNodes();
        }
        for (AnimGraphInstance layer : layerInstances.values()) {
            layer.releaseNodes();
        }
    }

    /** Ends what the tick's dispatcher still has open — a server's montage windows. */
    private void endTickNotifyStates() {
        if (tickNotifies.activeCount() != 0) {
            tickNotifies.endAll();
        }
    }

    @Override
    public void onDisable() {
        // the montages go first, while the graph is still there to hear their windows close —
        // Unreal's UninitializeAnimation stops every montage before the notify states
        montages.terminateAll();
        // now, and told: a copy that was only told the facing will not be told again, and the copy that moves the body
        // tells the others while its tree can still reach them
        if (!Float.isNaN(rootMotionYaw)) {
            if (hostEntity() instanceof LivingEntity body && VanillaLayeredMoves.drives(body)) {
                publishRootMotionYaw(body, Float.NaN);
            } else {
                holdRootMotionYaw(hostEntity(), Float.NaN);
            }
        }
        // the same closing: a disabled component's windows will not be ticked again
        EntityAnimator current = animator;
        if (current != null) {
            current.instance().endNotifyStates();
        }
        endTickNotifyStates();
        // a frame prepared before the switch-off must not be dispatched after a switch back on
        frameDispatchPending = false;
        // nor the server's word on montages that are gone, nor walks out of them
        montagesDue.clear();
        montagesRead = null;
        rootMotionYawWasRead = false;
        playEndClaims.clear();
        retireEventGraphs();
        releaseNodes();
        overlaysChanged(this);
        super.onDisable();
    }

    /**
     * Its Rigid Body and Anim Dynamics nodes are carried along at the next frame, as {@link #resetAnimInstanceDynamics}
     * with TeleportPhysics does, and the physics asset's bodies at the next tick.
     *
     * @implNote Unreal's skeletal mesh {@code OnUpdateTransform}: {@code ResetAnimInstanceDynamics(Teleport)}.
     */
    @Override
    public void onTeleported() {
        super.onTeleported();
        teleportTold = true;
    }

    /** The object was teleported since the last frame fed the nodes ({@link #onTeleported}). */
    private transient boolean teleportTold;

    /**
     * Gives the fresh instance its Event Graph — per instance, never shared. The binding is shared across a crowd, but
     * the runner holds this entity's executor (value slots, memo generation, damped values' memory); sharing one would
     * make a thousand foxes agree on a single smoothed speed.
     *
     * <p>Frozen only off the saved asset: a preview edits the graph it is running, and a frozen graph that gets edited
     * produces wrong answers rather than an error.
     */
    private void installEventGraph(AnimGraphBinding binding) {
        CompoundTag tag = liveEventGraph != null
                ? liveEventGraph.get()
                : assets().get(ESAssetKinds.BLUEPRINT_EVENT_GRAPH, effectiveBlueprintRef());
        if (liveEventGraph != null) {
            lastLiveEventGraph = tag;
        } else {
            resolvedEventGraph = tag;
        }
        boolean live = liveEventGraph != null;
        // not under the editor's live preview: it has no body for an update to read (the document's run once saved)
        List<EventGraphRunner> updates = live ? List.of() : javaUpdates(heldBlueprint);
        EventGraphRunner graphRunner = null;
        if (tag != null) {
            // a live document is one graph per open editor, so it is not worth sharing; a saved asset
            // is one graph for the whole crowd, which is what makes the prepared structure shared
            var graph = live
                    ? SharedEventGraphs.deserializeStandalone(
                            tag, binding.graph().params())
                    : SharedEventGraphs.get(tag, binding.graph().params());
            graphRunner = EventGraphExecution.create(graph, !live);
        }
        animator.instance().setEventGraph(BlueprintJavaUpdates.chain(updates, graphRunner));
    }

    /** Fresh runners of the Java updates {@code blueprint} names, in order; one not registered here is skipped. */
    private static List<EventGraphRunner> javaUpdates(@Nullable CompoundTag blueprint) {
        if (blueprint == null) {
            return List.of();
        }
        List<EventGraphRunner> runners = new ArrayList<>();
        for (Tag entry : blueprint.getList(ESAssetKinds.BLUEPRINT_JAVA_UPDATES_SEGMENT, Tag.TAG_STRING)) {
            String id = entry.getAsString();
            BlueprintJavaUpdates.Update update = BlueprintJavaUpdates.get(id);
            if (update == null) {
                WarnOnce.warn(
                        "abp-java-update-" + id,
                        "an animation blueprint names the Java update '{}', which is not registered; what it writes "
                                + "stays at its defaults",
                        id);
                continue;
            }
            EventGraphRunner runner = BlueprintJavaUpdates.instantiate(update);
            if (runner != null) {
                runners.add(runner);
            }
        }
        return runners;
    }

    /**
     * Builds (or reuses) an instance per layer blueprint and links it into the running graph.
     *
     * <p>Instances are cached by reference while that reference stays in the set, so the frame after a re-link is not
     * spent recompiling. The ones that left are dropped, as Unreal's unlinking destroys the linked instance: a layer
     * nobody runs is not updated, so "resuming" it would resume a frozen clock.
     *
     * @return true when every reference resolved; false leaves {@link #layersDirty} set so the next pass tries again —
     *         an overlay asset still loading must not be written off on the strength of one frame
     */
    private boolean applyLayerLinks() {
        AnimGraphInstance base = instance();
        if (base == null) {
            return false;
        }
        // One run for the whole pass: back to Self and then every overlay again is a switch only where a call site ends
        // up served by something else, and that is where the layers' blend times apply (design doc 92)
        base.beginLinkChanges();
        try {
            return relinkLayers(base);
        } finally {
            base.endLinkChanges();
        }
    }

    private boolean relinkLayers(AnimGraphInstance base) {
        List<String> refs = linkableLayerRefs();
        layerInstances.entrySet().removeIf(entry -> {
            if (refs.contains(entry.getKey())) {
                return false;
            }
            dropLayer(entry.getValue());
            return true;
        });
        base.linkLayers(null); // back to Self first, so a removed overlay really goes away
        if (refs.isEmpty()) {
            return true;
        }
        Skeleton skeleton = base.binding().skeleton();
        boolean complete = true;
        for (String ref : refs) {
            AnimGraphInstance impl = layerInstances.get(ref);
            boolean built = impl == null;
            if (impl == null) {
                if (ref.equals(LIVE_OVERLAY)) {
                    continue; // refreshLiveOverlay's to build, as the document changes
                }
                impl = buildLayerInstance(ref, skeleton);
                if (impl == null) {
                    complete = false;
                    continue;
                }
                layerInstances.put(ref, impl);
            }
            // keyed by reference: the same overlay rebuilt after a re-save, or as its document is edited, is no switch
            impl.setLinkKey(ref);
            int linked;
            try {
                linked = base.linkLayers(impl);
            } catch (IllegalArgumentException e) {
                // a skeleton mismatch is an authoring mistake, not a reason to take the frame — and
                // this runs inside advance(), so throwing here would stop the entity rendering
                dropLayer(layerInstances.remove(ref));
                if (!ref.equals(lastEmptyLayerRef)) {
                    lastEmptyLayerRef = ref;
                    EntityStudio.LOGGER.warn(
                            "blueprint '{}': layer overlay '{}' cannot be linked: {}",
                            blueprint.ref(),
                            ref,
                            e.getMessage());
                }
                continue;
            }
            if (linked == 0) {
                if (!ref.equals(lastEmptyLayerRef)) {
                    // silence here reads as "the overlay does nothing"; the cause is almost always
                    // a signature mismatch, which the author cannot see from the viewport
                    lastEmptyLayerRef = ref;
                    EntityStudio.LOGGER.warn(
                            "blueprint '{}': layer overlay '{}' implements none of the "
                                    + "layers this graph calls (names and input poses must match)",
                            blueprint.ref(),
                            ref);
                }
            } else if (ref.equals(lastEmptyLayerRef)) {
                // it works now, so the next failure is news again — a latch that only ever sets
                // makes the second mistake of a session silent
                lastEmptyLayerRef = null;
            }
            // a linked instance runs its own Initialize Animation — owed until the base is bound and has run its own
            if (built && impl.eventGraph() != null) {
                layersToInitialize.add(impl);
            }
        }
        return complete;
    }

    /**
     * Drops a cached overlay instance whose asset was re-saved, so the next pass rebuilds it — as the base blueprint's
     * re-save check does; without it, saving an edited weapon layer changed nothing on entities already wearing it.
     */
    private void refreshLayerAssets() {
        for (var entry : layerIr.entrySet()) {
            CompoundTag current = assets().get(ESAssetKinds.BLUEPRINT_IR, entry.getKey());
            if (current != null && current != entry.getValue()) {
                SharedBindings.invalidateIfChanged(entry.getKey(), resolvedSkeletonKey, current);
                AnimGraphInstance dropped = layerInstances.remove(entry.getKey());
                if (dropped != null) {
                    dropLayer(dropped);
                }
                layersDirty = true;
                layerRetryCooldown = 0;
            }
        }
        // Keyed on the current reference set, not on which of them built: an overlay whose IR failed to compile has no
        // instance, and dropping its tag would stop watching it, so fixing and saving would change nothing.
        List<String> refs = linkableLayerRefs();
        layerIr.keySet().removeIf(ref -> !refs.contains(ref));
        layerBlueprints.keySet().removeIf(ref -> !refs.contains(ref));
    }

    /**
     * Follows the document {@link #setLiveOverlay} hands over: rebuilt when its IR or Event Graph changed, the running
     * one kept while the new one does not build.
     */
    private void refreshLiveOverlay() {
        boolean forced = liveOverlayStale;
        liveOverlayStale = false;
        AnimGraphInstance base = instance();
        if (liveOverlayIr == null || base == null) {
            AnimGraphInstance dropped = layerInstances.remove(LIVE_OVERLAY);
            if (dropped != null) {
                dropLayer(dropped);
                layersDirty = true;
                layerRetryCooldown = 0;
            }
            return;
        }
        CompoundTag ir = liveOverlayIr.get();
        CompoundTag event = liveOverlayEventGraph == null ? null : liveOverlayEventGraph.get();
        if (ir == null || !forced && ir.equals(lastLiveOverlayIr) && Objects.equals(event, lastLiveOverlayEventGraph)) {
            return;
        }
        lastLiveOverlayIr = ir;
        lastLiveOverlayEventGraph = event;
        AnimGraphBinding binding =
                buildLayerBinding(LIVE_OVERLAY, ir, base.binding().skeleton());
        if (binding == null) {
            return;
        }
        AnimGraphInstance impl = binding.newInstance();
        EventGraphRunner graphRunner = event == null
                ? null
                : EventGraphExecution.create(
                        SharedEventGraphs.deserializeStandalone(
                                event, binding.graph().params()),
                        false);
        impl.setEventGraph(BlueprintJavaUpdates.chain(List.of(), graphRunner));
        // what the editor's graphs read their live values from, as the base's under setLiveIr
        impl.acquireDebug();
        AnimGraphInstance dropped = layerInstances.put(LIVE_OVERLAY, impl);
        if (dropped != null) {
            dropLayer(dropped);
        }
        if (impl.eventGraph() != null) {
            layersToInitialize.add(impl);
        }
        layersDirty = true;
        layerRetryCooldown = 0;
    }

    @Nullable
    private AnimGraphInstance buildLayerInstance(String ref, Skeleton skeleton) {
        AnimBlueprintSource java = AnimBlueprints.get(ref);
        if (java != null) {
            // a blueprint written in Java links as a file does: shared by a crowd wearing it, with its own Event Graph
            AnimGraphBinding binding = liveIr == null
                    ? SharedBindings.get(ref, resolvedSkeletonKey, java, () -> bindLayerSource(ref, java, skeleton))
                    : bindLayerSource(ref, java, skeleton);
            if (binding == null) {
                return null;
            }
            AnimGraphInstance impl = binding.newInstance();
            impl.setEventGraph(java.newEventRunner(binding.graph()));
            return impl;
        }
        CompoundTag layerBlueprint = assets().get(ESAssetKinds.BLUEPRINT, ref);
        CompoundTag irTag = assets().get(ESAssetKinds.BLUEPRINT_IR, ref);
        if (irTag == null) {
            // retried on a cooldown, so said once: an overlay that is not there used to leave no trace at all
            WarnOnce.warn(
                    "abp-overlay-missing-" + ref,
                    "layer overlay '{}' was not found, or has no compiled graph; the layers it would fill keep their "
                            + "own bodies",
                    ref);
            return null;
        }
        layerIr.put(ref, irTag);
        if (layerBlueprint != null) {
            layerBlueprints.put(ref, layerBlueprint);
        }
        // Shared like any other binding (a crowd wearing the same sword compiles it once), except under a preview's
        // live IR, as for the base. A preview playing in place holds the overlay's roots through the graph that links
        // it (AnimGraphInstance.rootsHeldInPlace), not through the binding.
        AnimGraphBinding binding = liveIr == null
                ? SharedBindings.get(ref, resolvedSkeletonKey, irTag, () -> buildLayerBinding(ref, irTag, skeleton))
                : buildLayerBinding(ref, irTag, skeleton);
        if (binding == null) {
            return null;
        }
        AnimGraphInstance impl = binding.newInstance();
        CompoundTag eventTag = assets().get(ESAssetKinds.BLUEPRINT_EVENT_GRAPH, ref);
        EventGraphRunner graphRunner = null;
        if (eventTag != null) {
            // a linked blueprint runs its own Event Graph, against its own variable table — that is
            // how a weapon overlay derives its own parameters without the base knowing they exist
            var graph = SharedEventGraphs.get(eventTag, binding.graph().params());
            graphRunner = EventGraphExecution.create(graph, true);
        }
        impl.setEventGraph(BlueprintJavaUpdates.chain(javaUpdates(layerBlueprint), graphRunner));
        return impl;
    }

    @Nullable
    private AnimGraphBinding bindLayerSource(String ref, AnimBlueprintSource source, Skeleton skeleton) {
        CompiledAnimGraph graph;
        try {
            // no override: a preview playing in place holds the roots on the instance (setPreviewInPlace)
            graph = source.compile(null);
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("java layer overlay '{}' failed to build", ref, e);
            return null;
        }
        if (graph == null) {
            return null;
        }
        AnimGraphBinding binding = AnimGraphBinding.bind(
                graph, skeleton, libraryResolvers(), blendSpaceResolver(), skeletonResolver(), retargetResolver());
        for (String diagnostic : binding.diagnostics()) {
            EntityStudio.LOGGER.warn("java layer overlay '{}': {}", ref, diagnostic);
        }
        return binding;
    }

    @Nullable
    private AnimGraphBinding buildLayerBinding(String ref, CompoundTag irTag, Skeleton skeleton) {
        try {
            IRGraph layerIrGraph = AnimGraphIRCodec.read(irTag);
            CompileResult result = AnimGraphCompiler.compile(layerIrGraph);
            if (!result.success()) {
                EntityStudio.LOGGER.warn(
                        "layer overlay '{}' failed to compile: {}",
                        ref,
                        result.report().errors());
                return null;
            }
            AnimGraphBinding binding = AnimGraphBinding.bind(
                    result.graph(),
                    skeleton,
                    libraryResolvers(),
                    blendSpaceResolver(),
                    skeletonResolver(),
                    retargetResolver());
            for (String diagnostic : binding.diagnostics()) {
                EntityStudio.LOGGER.warn("layer overlay '{}': {}", ref, diagnostic);
            }
            return binding;
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("layer overlay '{}' failed to load", ref, e);
            return null;
        }
    }

    /**
     * Builds ahead the binding a crowd playing this blueprint on this skeleton shares (doc 66), and reads its Event
     * Graph: on the calling thread, the binding kept on the render thread. A Java blueprint and a preview build their own.
     */
    public void preload(PreloadContext context) {
        String blueprintRef = effectiveBlueprintRef();
        String skeletonRef = skeleton.ref();
        if (!context.clientSide()
                || blueprintRef.isEmpty()
                || skeletonRef.isEmpty()
                || explicitSource != null
                || AnimBlueprints.get(blueprintRef) != null) {
            return;
        }
        ESAssets library = context.library();
        // told as assets so an unload lets them go: the blueprint, its skeleton, and what the binding plays
        context.asset(ESAssetKinds.BLUEPRINT, blueprintRef);
        context.asset(ESAssetKinds.SKELETON, skeletonRef);
        CompoundTag irTag = library.get(ESAssetKinds.BLUEPRINT_IR, blueprintRef);
        Skeleton rig = library.get(ESAssetKinds.SKELETON, skeletonRef);
        if (irTag == null || rig == null) {
            return;
        }
        AnimGraphBinding binding;
        try {
            CompileResult result = AnimGraphCompiler.compile(AnimGraphIRCodec.read(irTag));
            if (!result.success()) {
                return; // the entity that plays it says why
            }
            binding = AnimGraphBinding.bind(
                    result.graph(),
                    rig,
                    ref -> {
                        context.asset(ESAssetKinds.CLIP, ref);
                        return library.get(ESAssetKinds.CLIP, ref);
                    },
                    ref -> {
                        context.asset(ESAssetKinds.BLEND_SPACE, ref);
                        return library.get(ESAssetKinds.BLEND_SPACE, ref);
                    },
                    ref -> {
                        context.asset(ESAssetKinds.SKELETON, ref);
                        return library.get(ESAssetKinds.SKELETON, ref);
                    },
                    new IKRetargetResolver() {
                        @Override
                        public @Nullable IKRetargeter resolveRetargeter(String ref) {
                            context.asset(ESAssetKinds.IK_RETARGETER, ref);
                            return library.get(ESAssetKinds.IK_RETARGETER, ref);
                        }

                        @Override
                        public @Nullable IKRig resolveRig(String ref) {
                            context.asset(ESAssetKinds.IK_RIG, ref);
                            return library.get(ESAssetKinds.IK_RIG, ref);
                        }
                    });
        } catch (Exception e) {
            return; // and this too
        }
        context.loaded(new PreloadedBinding(blueprintRef));
        CompoundTag eventTag = library.get(ESAssetKinds.BLUEPRINT_EVENT_GRAPH, blueprintRef);
        if (eventTag != null) {
            SharedEventGraphs.get(eventTag, binding.graph().params());
        }
        context.onGameThread(() -> {
            // saved again while this was being built: what was built is of a blueprint the reference no longer
            // names, and handing it over would take the place of a binding somebody has built from the new one
            if (library.get(ESAssetKinds.BLUEPRINT_IR, blueprintRef) != irTag) {
                return;
            }
            if (SharedBindings.get(blueprintRef, skeletonRef, irTag, () -> binding) == binding) {
                for (String diagnostic : binding.diagnostics()) {
                    EntityStudio.LOGGER.warn("blueprint '{}': {}", blueprintRef, diagnostic);
                }
            }
        });
    }

    /** The shared bindings of a blueprint, let go of with it ({@link SharedBindings#release}). */
    private record PreloadedBinding(String blueprintRef) implements Preloaded {
        @Override
        public void release(ESAssets library) {
            SharedBindings.release(blueprintRef);
        }

        @Override
        public void keep(ESAssets library) {
            SharedBindings.keep(blueprintRef);
        }
    }

    @Nullable
    private AnimGraphBinding buildBinding(CompoundTag irTag, Skeleton skeleton) {
        IRGraph ir;
        CompileResult result;
        try {
            ir = AnimGraphIRCodec.read(irTag);
            // every binding carries the map back to the editor graph — a body in the world can be
            // debugged (the debugger window), and what costs, the recording, is off until it is
            result = AnimGraphCompiler.compile(ir);
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("blueprint '{}' failed to load", blueprint.ref(), e);
            return null;
        }
        if (!result.success()) {
            // rebuild retries on a cooldown — log each distinct failure once, not once a second
            String signature = blueprint.ref() + "|" + result.report().errors();
            if (!signature.equals(lastFailureSignature)) {
                lastFailureSignature = signature;
                EntityStudio.LOGGER.warn(
                        "blueprint '{}' failed to compile: {}",
                        blueprint.ref(),
                        result.report().errors());
            }
            return null;
        }
        AnimGraphBinding binding = AnimGraphBinding.bind(
                result.graph(),
                skeleton,
                libraryResolvers(),
                blendSpaceResolver(),
                skeletonResolver(),
                retargetResolver());
        for (String diagnostic : binding.diagnostics()) {
            // visible at default log level — "clip not found" / "joint not in skeleton" are the two
            // most common reasons a blueprint silently plays bind pose
            EntityStudio.LOGGER.warn("blueprint '{}': {}", blueprint.ref(), diagnostic);
        }
        return binding;
    }

    // ---- inspector / serialization ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        // blueprint / skeleton / layers / speed all come from @Configurable
        super.buildConfigurator(father);
        buildOverrideRows(father);
    }

    /**
     * One row per exposed variable: what this character overrides the blueprint with — pick a blueprint, then swap the
     * clips and flip the switches it exposes without opening it.
     *
     * <p>Drawn from the asset's projection rather than a running graph: an author sets these in the prefab editor,
     * where nothing is playing. The row itself is the type's ({@code ScriptVariableKinds}: the asset kind's picker or
     * LDLib2's accessor for the Java type); a type with no editor gets no row rather than a broken one.
     *
     * <p>Rebuilt as the blueprint changes. These rows describe another document, edited in another view, and
     * configurators are built once on selection, so making a variable Instance Editable and saving left the old list
     * until the author clicked away and back; a {@code revalidate()} in the blueprint editor rebuilds only its own
     * panel. So the group watches the projection it was built from and refills itself.
     */
    private void buildOverrideRows(ConfiguratorGroup father) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.abp.overrides", false);
        int[] shown = {Integer.MIN_VALUE};
        boolean[] attached = {false};
        Runnable sync = () -> {
            // Asks for the projection rather than waiting to be told: a component in the prefab editor does not tick,
            // so a listener watching only the version would watch a number that never moves (the call is throttled
            // inside). Not for one living elsewhere (the server's, in a simulation): its own tick keeps it, and the
            // re-read would change it from this thread.
            if (!father.writesElsewhere()) {
                exposedVariables();
            }
            if (shown[0] == exposedVersion) {
                return;
            }
            shown[0] = exposedVersion;
            group.removeAllConfigurators();
            boolean any = fillOverrideRows(group);
            if (any && !attached[0]) {
                father.addConfigurator(group);
                attached[0] = true;
            } else if (!any && attached[0]) {
                // a blueprint that exposes nothing shows no heading at all, rather than an empty one
                father.removeConfigurator(group);
                attached[0] = false;
            }
        };
        sync.run();
        // On the father: the group is not in the tree while the blueprint exposes nothing, and "nothing, then
        // something" is a transition this must catch.
        father.addEventListener(UIEvents.TICK, event -> sync.run());
    }

    /** @return whether any variable produced a row — a type with no editor produces none. */
    private boolean fillOverrideRows(ConfiguratorGroup group) {
        boolean any = false;
        for (VariableDeclarationModelBase declaration : exposedAsRead()) {
            String name = declaration.getName();
            ScriptVariableKinds.Kind kind = ScriptVariableKinds.forDeclaration(declaration);
            var row = ScriptVariableKinds.row(
                    kind,
                    name,
                    () -> shownOverride(name),
                    value -> setVariable(name, value),
                    () -> owner == null ? null : owner.root(),
                    ScriptVariableKinds.declaredDefault(declaration),
                    declaration);
            if (row != null) {
                group.addConfigurator(row);
                any = true;
            }
        }
        return any;
    }

    @Override
    public void afterDeserialize() {
        super.afterDeserialize();
        invalidate();
    }

    // ---- replicated state ----

    /**
     * Which graph, how fast, which overlays, what gameplay decided — and the montages.
     *
     * <p>Which blueprint an entity plays is a gameplay decision the server is entitled to make ("this mob is enraged
     * now") and no client can derive. The pose itself is never replicated: every client recomputes it from the same
     * graph and the same context (doc 16 §4).
     *
     * <p>Each field is sent only when it moves; with the component as the unit of change, setting one variable re-sent
     * the reference, the speed, the overlay list and every other variable. The variable table cannot be described field
     * by field (its names come from the blueprint), so it is one opaque value compared by its encoding; if it ever gets
     * hot, the answer is to give it a mask.
     *
     * <p>The first four persist as well as replicate: a blueprint gameplay chose and a variable it set are decisions
     * the world made, and a world that forgets them reloads a boss in its default pose. The montages are network only.
     */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        int both = ESStateField.NET | ESStateField.SAVE;
        builder.as(AnimationBlueprintComponent.class)
                .utf(
                        "blueprint",
                        both,
                        AnimationBlueprintComponent::blueprintRef,
                        AnimationBlueprintComponent::setBlueprintRef)
                .f32("speed", both, component -> component.speed, (component, value) -> component.speed = value)
                .custom(
                        "layers",
                        both,
                        AnimationBlueprintComponent::writeLayers,
                        AnimationBlueprintComponent::readLayers)
                .custom(
                        "linked_layers",
                        ESStateField.NET,
                        AnimationBlueprintComponent::writeLinkedLayers,
                        AnimationBlueprintComponent::readLinkedLayers)
                .custom(
                        "vars",
                        both,
                        AnimationBlueprintComponent::writeVariables,
                        AnimationBlueprintComponent::readVariables)
                // the montages, to every watcher: what is playing, where, and under which key
                // (doc 24 §4.5) — NET only, a montage is not a decision a world reloads
                .custom(
                        "montages",
                        ESStateField.NET,
                        AnimationBlueprintComponent::writeMontages,
                        AnimationBlueprintComponent::readMontages)
                // the facing a montage's root motion gives a body no mover drives (doc 80 §11.20): vanilla sends no
                // body angle, so the watchers are told it — NET only, it lasts as long as a montage
                .f32(
                        "root_motion_yaw",
                        ESStateField.NET,
                        component -> component.rootMotionYaw,
                        AnimationBlueprintComponent::readRootMotionYaw);
    }

    /** The authority's instance ids → this copy's, for the records that played them here. */
    private final transient Map<Integer, Integer> replicatedMontages = new HashMap<>();
    /** {@code MontagePlayer.version()} as of the last record written. */
    private transient int publishedMontages = -1;

    private transient int montageKeyframe;
    /**
     * A position keyframe every second while anything plays: the montage's own clock is the tick on both ends, so what
     * travels between changes is only the drift (doc 24 §4.5; GAS writes the position every tick and lets
     * {@code NetUpdateFrequency} thin it).
     */
    private static final int MONTAGE_KEYFRAME_TICKS = 20;

    /** How long the server waits before asking the library again for a skeleton it could not read. */
    private static final int SERVER_RIG_RETRY_TICKS = 200;

    @Nullable
    private transient String serverRigFailedKey;

    private transient int serverRigRetryIn;

    /**
     * The replicated montage record moves every tick a montage plays (its position is in it) but is declared only on a
     * change and on the keyframe, so the audit's "changed without saying so" is expected then, not a missing
     * {@code markStateDirty()}.
     */
    @Override
    public boolean declaresEveryStateChange() {
        return montages.instances().isEmpty();
    }

    /**
     * Writes only; {@code publishedMontages} is advanced by {@link #tickMontages} when it declares the change. This
     * also writes full snapshots (a resync one client asked for, a player starting to track), and counted as
     * published, a play in the same tick would reach the asker alone while every other watcher waited for the
     * keyframe, or missed a montage shorter than one.
     */
    private void writeMontages(ESStateOut out) {
        MontageReplication.write(montages, out);
    }

    /**
     * Whether this copy predicts this body's montages — see {@code MontageReplication.apply}. The client that holds the
     * controls plays its own montages under a prediction key and the authority echoes the key back, so a record naming
     * a key is about a play this copy already made. Every other copy is told about somebody else's play and has to make
     * it happen.
     */
    private boolean predictsOwnMontages() {
        ESObject root = owner();
        var tree = root == null ? null : root.tree();
        var host = tree == null ? null : tree.host();
        return host != null && host.level().isClientSide() && host.isControlledByLocalInstance();
    }

    private void readMontages(ESStateIn in) {
        var records = MontageReplication.read(in);
        if (showsMontagesOnTheTimeline()) {
            // filed under the frame they are true at once the message is read (onStateReceived)
            montagesRead = records;
            return;
        }
        applyMontages(records);
    }

    private void applyMontages(List<MontageReplication.Record> records) {
        MontageReplication.apply(
                records,
                montages,
                ref -> assets().get(ESAssetKinds.MONTAGE, ref),
                replicatedMontages,
                ref -> ESRpc.warnOnce(
                        "montage-rep-missing:" + ref,
                        "a replicated montage names '{}', which this side cannot resolve",
                        ref),
                predictsOwnMontages(),
                montagesStoppedAhead);
    }

    /**
     * Whether this copy plays the server's montages when the watched bodies' timeline ({@code ProxyTimeline}) reaches
     * the frame they were said at, rather than on arrival: a client's copy of a body whose montages it does not play
     * itself.
     *
     * <p>Because the body is drawn there: a watched body is drawn as the server had it a few frames ago
     * ({@code MovementComponent.presentReplicated}), and a swing played on arrival would land those frames ahead of the
     * lunge that carries it. Unreal keeps the two together by carrying the montage's state in the movement state an
     * interpolated body is drawn from ({@code FLayeredMove_MontageStateProvider}); ours travel in the same message,
     * under the same frame, and are played at it.
     */
    private boolean showsMontagesOnTheTimeline() {
        var level = level();
        return level != null && level.isClientSide() && !predictsOwnMontages();
    }

    /**
     * The facing a message holds the body at goes on the timeline with the montages, where they are shown on it: a move
     * that turns the body as it starts is seen turning on its montage's first tick, neither before nor after.
     */
    private void readRootMotionYaw(float yaw) {
        if (showsMontagesOnTheTimeline()) {
            rootMotionYawRead = yaw;
            rootMotionYawWasRead = true;
            return;
        }
        setReplicatedRootMotionYaw(yaw);
    }

    @Override
    protected void onStateReceived(long frame) {
        if (montagesRead != null || rootMotionYawWasRead) {
            montagesDue.addLast(new DueMontages(frame, montagesRead, rootMotionYawWasRead, rootMotionYawRead));
            montagesRead = null;
            rootMotionYawWasRead = false;
            while (montagesDue.size() > MOST_MONTAGES_DUE) {
                // a timeline that stopped reaching them (a body nothing ticks): played late rather than kept for ever
                applyDue(montagesDue.pollFirst());
            }
        }
    }

    /** How many messages' montages wait for the timeline at most: two seconds of them, a message a tick. */
    private static final int MOST_MONTAGES_DUE = 40;

    /**
     * Plays the montage records, and holds the facings, whose frame the timeline has reached — see
     * {@link #showsMontagesOnTheTimeline}.
     */
    private void playDueMontages() {
        if (montagesDue.isEmpty()) {
            return;
        }
        var level = level();
        var timeline = level == null ? null : ESLevelRuntime.timelineOf(level);
        long at = timeline == null ? ProxyTimeline.NONE : timeline.frame();
        while (!montagesDue.isEmpty()) {
            DueMontages due = montagesDue.peekFirst();
            if (at != ProxyTimeline.NONE && due.frame() > at) {
                return;
            }
            montagesDue.pollFirst();
            applyDue(due);
        }
    }

    private void applyDue(DueMontages due) {
        if (due.records() != null) {
            applyMontages(due.records());
        }
        if (due.hasYaw()) {
            setReplicatedRootMotionYaw(due.yaw());
        }
    }

    /** What a message said about the montages, waiting for its frame to be filed under. */
    @Nullable
    private transient List<MontageReplication.Record> montagesRead;
    /** The facing a message said, waiting with the montages; {@link #rootMotionYawWasRead} whether it said one. */
    private transient float rootMotionYawRead = Float.NaN;

    private transient boolean rootMotionYawWasRead;
    /** Montage records and facings waiting for the timeline to reach their frame, oldest first. */
    private final transient ArrayDeque<DueMontages> montagesDue = new ArrayDeque<>(2);

    private record DueMontages(
            long frame, @Nullable List<MontageReplication.Record> records, boolean hasYaw, float yaw) {}

    private void writeLayers(ESStateOut out) {
        List<String> refs = layerRefs();
        out.varInt(refs.size());
        for (String ref : refs) {
            out.utf(ref == null ? "" : ref);
        }
    }

    private void readLayers(ESStateIn in) {
        int count = in.varInt();
        List<String> refs = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            refs.add(in.utf());
        }
        setLayerRefs(refs);
    }

    /** In the order linked: the order is what decides which of two overlays runs a layer they both implement. */
    private void writeLinkedLayers(ESStateOut out) {
        out.varInt(linkedLayers.size());
        for (String ref : linkedLayers) {
            out.utf(ref);
        }
    }

    private void readLinkedLayers(ESStateIn in) {
        int count = in.varInt();
        List<String> refs = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            refs.add(in.utf());
        }
        // replicated state re-arrives with every change of the component; relinking on an unchanged list would churn
        if (!refs.equals(serverLinkedLayers)) {
            serverLinkedLayers = refs.isEmpty() ? List.of() : List.copyOf(refs);
            layersDirty = true;
            layerRetryCooldown = 0;
        }
    }

    /** The context version last declared, so a variable change is one integer comparison. */
    private int publishedVars = -1;

    /**
     * The overrides — saved, not replicated (see {@link #setVariable}). Written even when empty, so a nested prefab's
     * override of one variable is not an override of the whole map.
     */
    @Override
    public Tag serializeAdditionalNBT(HolderLookup.Provider provider) {
        CompoundTag tag = new CompoundTag();
        for (var entry : variableOverrides.entrySet()) {
            tag.put(entry.getKey(), entry.getValue().copy());
        }
        return tag;
    }

    /**
     * Cleared here rather than in {@link #deserializeAdditionalNBT}, which the parser calls only when the key is
     * present: an undo back to "nothing overridden" must clear what is there.
     */
    @Override
    public void beforeDeserialize() {
        super.beforeDeserialize();
        variableOverrides.clear();
    }

    @Override
    public void deserializeAdditionalNBT(Tag tag, HolderLookup.Provider provider) {
        super.deserializeAdditionalNBT(tag, provider);
        if (!(tag instanceof CompoundTag compound)) {
            return;
        }
        for (String key : compound.getAllKeys()) {
            if (compound.get(key) instanceof CompoundTag value) {
                variableOverrides.put(key, value.copy());
            }
        }
        applyVariableOverrides();
    }

    /**
     * Writes only. This also writes full snapshots (a player starting to track) and saves, neither a declaration, so
     * the version is advanced where the change is declared, in {@link #updateTick}. Advanced here, a snapshot taken
     * between a script's write and the next tick swallowed the declaration: the newcomer got the value and every
     * existing watcher waited for the audit. {@link #writeMontages} has the same rule.
     */
    private void writeVariables(ESStateOut out) {
        var payload = new ESStateBytes(32);
        vars.write(payload);
        byte[] raw = payload.toByteArray();
        out.bytes(raw, 0, raw.length);
    }

    /**
     * Additive, so a value that arrives before the graph resolves is simply there when it does —
     * the context is this component's, not the animator's, and the animator is built over it.
     */
    private void readVariables(ESStateIn in) {
        vars.read(ESStateBytes.reading(in.bytes()));
    }

    /**
     * Notices a variable somebody set through {@link #animContext()}. The context is handed out mutable, so there is
     * nothing to hook; it counts its own writes and this compares the count — every tick, with no interval, because a
     * variable set is a thing to tell clients about now.
     *
     * <p>The graph itself is not advanced here but by the display's clock, in the frame pass ({@link #updateFrame},
     * {@link #evaluateFrame()}), whose layer-asset re-checks are counted in calls; {@link #setTickInterval} is the
     * simulation's and the wrong instrument for them. The montages on a server are advanced here — see
     * {@link #tickMontages}: a server has no frame, and a montage is the one animation whose clock the other side has
     * to agree with.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        playEventGraphs();
        playDueMontages();
        tickMontages(deltaSeconds);
        letGoOfAToldRootMotionYaw();
        // How the server learns which variables replicate: elsewhere the projection is read while resolving a
        // blueprint, which the client's animator drives and a server lacks — so a server held an empty set and sent
        // nothing while every client computed a default.
        // Cheap: exposedVariables() re-reads on a cadence and rebuilds the set only when the projection changes.
        exposedVariables();
        int version = vars.version();
        if (version != publishedVars) {
            publishedVars = version;
            markStateDirty();
        }
    }

    /**
     * Prepares the graph for the frame the display just spent. Client only; the frame driver measures the frame once
     * for everybody and clamps a stalled one by vanilla's rule.
     *
     * <p>A paused blueprint still advances by zero rather than not advancing: that maintains the layer links and
     * re-poses, which keeps a paused preview showing its pose. It still costs what a pose costs, so it is measured.
     *
     * <p>Only the render-thread half, producing no pose on its own: it decides the step, whether to evaluate and how
     * far to interpolate, and runs what cannot leave this thread. {@link #evaluateFrame()} does the rest, and the
     * driver may run it on a worker or skip it. A caller holding this component and wanting a pose wants
     * {@link #advance}, which is both halves; calling this and reading the pose gets the previous frame's.
     */
    @Override
    public void updateFrame(float deltaSeconds) {
        long started = StudioProfiler.begin();
        resolveNow();
        var owner = owner();
        if (owner == null) {
            StudioProfiler.endPrepare(started);
            return;
        }
        var tree = owner.tree();
        boolean running = isPlaying() && tree != null && tree.isPlaying();
        // the author's switch, applied where the frame pass reads it — one line rather than a second
        // flag the list would have to learn about
        setParallelFrameEnabled(parallelPoseGraph);
        feedMainMontages(tree);
        feedCopyPoses();
        prepareFrame(running ? deltaSeconds : 0f, tree == null || !updateRateOptimization ? null : tree.updateRate());
        preUpdateAnimDynamics(running ? deltaSeconds : 0f);
        // a cloth goes on hanging from a paused graph: it stops with the tree, not with the graph
        preparePostPose(tree != null && tree.isPlaying() ? deltaSeconds : 0f);
        StudioProfiler.endPrepare(started);
    }

    /** The entity's main blueprint, for a Slot showing its montages: kept while it runs and the entity's shape holds. */
    @Nullable
    private transient AnimationBlueprintComponent mainBlueprint;

    @Nullable
    private transient ESEntityRuntime mainBlueprintOf;

    private transient int mainBlueprintEpoch;

    /** Whether {@link #mainBlueprint} is the main however the others are switched ({@code ESEntityRuntime.ranksFirst}). */
    private transient boolean mainBlueprintFirst;

    /**
     * Hands the graph the main blueprint's montages; nothing when this is the main or the tree is on no entity and in no
     * {@link PrefabGroup}.
     */
    private void feedMainMontages(@Nullable PrefabInstance tree) {
        AnimGraphInstance graph = instance();
        if (graph == null) {
            return;
        }
        ESEntityRuntime entity = tree == null ? null : tree.entity();
        int epoch = entity == null ? 0 : entity.shapeEpoch();
        AnimationBlueprintComponent main = mainBlueprint;
        PrefabGroup group = entity == null && tree != null ? tree.group() : null;
        if (group != null) {
            // a preview's few trees, which tell of no change: asked every frame
            main = group.find(AnimationBlueprintComponent.class);
            mainBlueprint = null;
            mainBlueprintOf = null;
        } else if (entity != mainBlueprintOf
                || epoch != mainBlueprintEpoch
                || main == null
                || !main.isActive()
                || (!mainBlueprintFirst && readsMainMontages(graph))) {
            main = entity == null ? null : entity.find(AnimationBlueprintComponent.class);
            mainBlueprint = main;
            mainBlueprintOf = entity;
            mainBlueprintEpoch = epoch;
            mainBlueprintFirst = main != null && entity.ranksFirst(main.tree());
        }
        if (main == null || main == this) {
            graph.setMainMontages(null, RootMotionMode.DEFAULT);
        } else {
            graph.setMainMontages(main.montages(), main.montageRootMotionMode());
        }
    }

    /** Whether a Slot of the graph, or of a layer linked into it, shows the main blueprint's montages. */
    private static boolean readsMainMontages(AnimGraphInstance graph) {
        if (slotReadsMain(graph)) {
            return true;
        }
        List<AnimGraphInstance> linked = graph.linkedInstances();
        for (int i = 0, n = linked.size(); i < n; i++) {
            if (slotReadsMain(linked.get(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean slotReadsMain(AnimGraphInstance graph) {
        List<SlotNode> slots = graph.nodesOf(SlotNode.class);
        for (int i = 0, n = slots.size(); i < n; i++) {
            if (slots.get(i).fromMain()) {
                return true;
            }
        }
        return false;
    }

    /** Tells each Copy Pose From Mesh node which rig it copies this frame, and whether it may read it as it is posed. */
    private void feedCopyPoses() {
        AnimGraphInstance graph = instance();
        if (graph == null) {
            return;
        }
        feedCopyPoseNodes(graph);
        List<AnimGraphInstance> linked = graph.linkedInstances();
        for (int i = 0, n = linked.size(); i < n; i++) {
            feedCopyPoseNodes(linked.get(i));
        }
    }

    private void feedCopyPoseNodes(AnimGraphInstance graph) {
        List<CopyPoseFromMeshNode> nodes = graph.nodesOf(CopyPoseFromMeshNode.class);
        for (int i = 0, n = nodes.size(); i < n; i++) {
            CopyPoseFromMeshNode node = nodes.get(i);
            CopyablePose source = node.pinnedSource(graph);
            if (source == this) {
                source = null;
            }
            if (source == null && node.useAttachedParent()) {
                source = attachedParentSource(owner(), this);
            }
            node.preUpdate(graph, source, source instanceof IPoseSource pose && posedBefore(pose));
        }
    }

    /**
     * Unreal's {@code PreUpdate}: what a bone controller cannot read for itself. A physics chain simulates in the
     * rig's own frame, so it must be told what that frame is doing in the world — and the rig's world matrix and the
     * entity's gravity are game-thread values the graph's evaluation, on a worker, may not touch. Hence
     * {@code AnimDynamicsNode}'s two entry points.
     *
     * <p>Measured from this component's own object, the space the model pose is in, not from the rig's root bone one
     * level down, where the import's scale lives: {@code ModelPose.computeFrom} already composes the root joint's bind
     * scale into the pose, so measuring from the bone counts that factor twice and simulates the links many times too
     * large.
     */
    private void preUpdateAnimDynamics(float deltaSeconds) {
        boolean teleported = teleportTold;
        teleportTold = false;
        var instance = instance();
        if (instance == null) {
            return;
        }
        ESObject rig = poseRoot();
        if (rig == null) {
            return;
        }
        PrefabInstance tree = tree();
        Entity host = tree == null ? null : tree.host();
        // the rig's place in its prefab — Unreal's Actor space, which a chain simulating in
        // "Actor" space keeps and which "World" space strips the entity's part off with
        animDynamicsModelToActor.set(rig.transform().localToWorld());
        // and as the last tick left it, for the once-a-tick motion samples: a rig a script moves tick after tick is
        // drawn between its ticks, and a sample taken there would be a different way into each tick
        boolean asOfTick = ESTransform.beginAsOfTick();
        try {
            animDynamicsTickModelToActor.set(asOfTick ? rig.transform().localToWorld() : animDynamicsModelToActor);
        } finally {
            ESTransform.endAsOfTick(asOfTick);
        }
        if (tree == null || tree.level() == null) {
            // a document or a preview: in no level, so the rig's own space is the only frame there
            // is — and whatever moves it (a root motion preview) moves it per frame, so the frame is
            // the motion sample
            animDynamicsMatrix.set(animDynamicsModelToActor);
        } else {
            // on an entity, or where a tree put in the level by itself stands — which, with no entity to
            // move per tick, is moved when it is moved: its frame is its motion sample, as a preview's is
            tree.hostToWorld(animDynamicsMatrix, FrameTime.partialTicks(), 0.0, 0.0, 0.0, hostTurn);
            animDynamicsMatrix.mul(animDynamicsModelToActor);
        }
        // every skeletal control that reads or writes in World space reads this — Unreal's
        // GetComponentTransform(), cached for the worker by the game thread
        instance.setRigToWorld(animDynamicsMatrix);
        feedControlRigs(instance);
        preUpdateRigidBodies(instance, tree, host, deltaSeconds, teleported);
        if (instance.animDynamicsNodes().isEmpty()) {
            return;
        }
        if (teleported) {
            for (var chain : instance.animDynamicsNodes()) {
                chain.resetDynamics(instance, RigidBodyTeleportType.TeleportPhysics);
            }
        }
        float gravity = gravityOf(tree);
        // the level's wind, for the chains that feel it; in an editor's preview, the preview's own wind if it has one
        WindQuery wind = tree == null || tree.level() == null ? previewWind() : WindSources.query(tree.level());
        if (tree == null || tree.level() == null) {
            animDynamicsAnchor.zero();
            animDynamicsAnchored.set(animDynamicsMatrix);
        } else {
            anchorRig(
                    tree, FrameTime.partialTicks(), animDynamicsModelToActor, animDynamicsAnchor, animDynamicsAnchored);
        }
        if (host == null) {
            for (var chain : instance.animDynamicsNodes()) {
                chain.preUpdate(
                        instance, animDynamicsAnchor, animDynamicsAnchored, animDynamicsModelToActor, gravity, wind);
                if (deltaSeconds > 0f) {
                    chain.sampleMotion(
                            instance, animDynamicsAnchor, animDynamicsAnchored, animDynamicsModelToActor, deltaSeconds);
                }
            }
            return;
        }
        for (var chain : instance.animDynamicsNodes()) {
            chain.preUpdate(
                    instance, animDynamicsAnchor, animDynamicsAnchored, animDynamicsModelToActor, gravity, wind);
        }
        // The motion is sampled once a tick, from the tick's own transform, not the interpolated one used above. An
        // entity moves per tick and is drawn along a straight line between ticks; differentiating that per frame finds
        // no acceleration inside a tick and the whole tick's change of speed in one frame at its end — a blow that
        // scales with the frame rate. See AnimDynamicsSim.sampleMotion.
        if (!(deltaSeconds > 0f)) {
            return;
        }
        int tick = host.tickCount;
        if (tick == animDynamicsSampledTick) {
            return;
        }
        int elapsed = animDynamicsSampledTick < 0 ? 0 : tick - animDynamicsSampledTick;
        animDynamicsSampledTick = tick;
        if (elapsed <= 0) {
            return; // the first sight of this host, or a host that went backwards: nothing to differentiate
        }
        anchorRig(tree, 1f, animDynamicsTickModelToActor, animDynamicsTickAnchor, animDynamicsTickMatrix);
        for (var chain : instance.animDynamicsNodes()) {
            chain.sampleMotion(
                    instance,
                    animDynamicsTickAnchor,
                    animDynamicsTickMatrix,
                    animDynamicsTickModelToActor,
                    elapsed * TICK_SECONDS);
        }
    }

    /**
     * The rig in the level as of {@code partialTicks}, measured from a whole block near its host — a float far out is
     * a block wide — for the chains and the rigid bodies alike.
     */
    private void anchorRig(
            PrefabInstance tree, float partialTicks, Matrix4f modelToActor, Vector3d anchor, Matrix4f rigToAnchor) {
        tree.levelOrigin(partialTicks, anchor).floor();
        tree.hostToWorld(rigToAnchor, partialTicks, anchor.x, anchor.y, anchor.z, hostTurn)
                .mul(modelToActor);
    }

    /**
     * The preview's ground: the floor line at y = 0 every viewport draws. The editor's Floor switch and its stairs (doc
     * 36 §6 I5) replace this with the terrain the author chose.
     */
    private static final GroundProbe PREVIEW_GROUND = GroundProbe.flat(0f);

    private transient GroundProbe groundProbe;
    /** What {@link #groundProbe} was made for: the entity, or — for a tree put in the level by itself — the level. */
    private transient Object groundProbeHost;
    /** What a graph with no entity under it stands on — the editor's Floor switch, or the plain floor line. */
    private transient Supplier<GroundProbe> previewGround = () -> PREVIEW_GROUND;

    /**
     * The ground a preview's Foot Placement probes, read every update — the ABP editor hands in its View menu's Floor
     * ({@code PreviewFloor.probe}), so switching it off takes the ground away the next frame.
     */
    public void setPreviewGround(Supplier<GroundProbe> ground) {
        this.previewGround = ground == null ? () -> PREVIEW_GROUND : ground;
    }

    /**
     * What Foot Placement reads the ground through — see {@code GroundProbe}. A block probe on a client level only: the
     * server's chunk source cannot be read off its thread without parking the caller on it, and a server-side graph has
     * no feet to place. One probe per host, kept, so re-binding every update allocates nothing.
     */
    private GroundProbe groundProbeFor(@Nullable PrefabInstance tree) {
        var level = tree == null ? null : tree.level();
        if (level == null) {
            return previewGround.get();
        }
        if (!level.isClientSide) {
            return GroundProbe.NONE;
        }
        Entity host = tree.host();
        Object by = host != null ? host : level;
        if (groundProbeHost != by || groundProbe == null) {
            groundProbeHost = by;
            // with no entity under it, it stands where its tree was put
            groundProbe =
                    host != null ? new BlockColumnProbe(host) : new BlockColumnProbe(level, () -> tree.levelOrigin(1f));
        }
        return groundProbe;
    }

    /**
     * The Rigid Body nodes' game-thread half — Unreal's {@code FAnimNode_RigidBody::PreUpdate} (doc 56 §18), for the
     * running graph and its layers: the asset each simulates (its own, else this pose source's), where the rig is —
     * relative to a whole block near it, as a float far out is centimetres off — gravity and the world's clock, and
     * once a tick where the rig was at the tick, which is what the simulation space's movement is measured from.
     *
     * @param teleported the rig's object was teleported since the last frame ({@link #onTeleported})
     */
    private void preUpdateRigidBodies(
            AnimGraphInstance instance,
            @Nullable PrefabInstance tree,
            @Nullable Entity host,
            float deltaSeconds,
            boolean teleported) {
        // this frame's radial pushes, taken whether or not a node is here to use them (Unreal resets them every tick)
        rigidBodyRadial = radialForNodes(tree);
        var nodes = instance.nodesOf(RigidBodyNode.class);
        boolean any = !nodes.isEmpty();
        for (AnimGraphInstance layer : instance.linkedInstances()) {
            any |= !layer.nodesOf(RigidBodyNode.class).isEmpty();
        }
        if (!any) {
            return;
        }
        // Clients only (doc 56 §18.4): a server poses a body for its colliders while a move plays, and in a single
        // player game it shares the client's installed solver — unfed, a node passes its pose through and makes nothing
        if (tree != null && tree.level() != null && !tree.level().isClientSide) {
            return;
        }
        // switched off — on this body (Unreal's bDisableRigidBodyAnimNode) or on this machine (p.RigidBodyNode): the
        // animation passes through and the physics is let go
        if (!allowsRigidBodyAnimNode() || !RigidBodySolver.Provider.enabled()) {
            forEachRigidBody(instance, RigidBodyNode::disable);
            return;
        }
        boolean inLevel = tree != null && tree.level() != null;
        boolean sample;
        double sampleTime;
        if (inLevel) {
            anchorRig(tree, FrameTime.partialTicks(), animDynamicsModelToActor, rigidBodyAnchor, rigidBodyMatrix);
            rigidBodyTime = FrameTime.worldSeconds();
            // an entity moves per tick: its place at the tick, once; a tree standing by itself moves when moved
            sample = host == null || host.tickCount != rigidBodySampledTick;
            sampleTime = host == null ? rigidBodyTime : host.tickCount * (double) TICK_SECONDS;
        } else {
            rigidBodyAnchor.zero();
            rigidBodyMatrix.set(animDynamicsModelToActor);
            rigidBodyTime += deltaSeconds;
            sample = deltaSeconds > 0f;
            sampleTime = rigidBodyTime;
        }
        boolean jumped = false;
        if (sample && host != null && inLevel) {
            rigidBodySampledTick = host.tickCount;
            Vector3d at = tree.levelOrigin(1f, rigidBodySampleAt);
            // Unreal's ResetDynamics(TeleportPhysics) comes with the teleport; Minecraft's say nothing, so a tick's
            // move further than a dash is one
            jumped =
                    rigidBodySampled && rigidBodyLastSample.distanceSquared(at) > TELEPORT_DISTANCE * TELEPORT_DISTANCE;
            rigidBodyLastSample.set(at);
            rigidBodySampled = true;
            anchorRig(tree, 1f, animDynamicsTickModelToActor, rigidBodySampleAnchor, rigidBodySampleMatrix);
        } else {
            rigidBodySampleAnchor.set(rigidBodyAnchor);
            rigidBodySampleMatrix.set(rigidBodyMatrix);
        }
        // and the jumps ES's own movement says it made, however short (a teleport effect)
        var mover = hostMover();
        int teleports = mover == null ? Integer.MIN_VALUE : mover.teleports();
        jumped |= teleports != rigidBodyTeleports
                && rigidBodyTeleports != Integer.MIN_VALUE
                && teleports != Integer.MIN_VALUE;
        rigidBodyTeleports = teleports;
        jumped |= teleported;
        rigidBodyGravity.set(0f, -gravityOf(tree), 0f);
        rigidBodyFrameSeconds = deltaSeconds;
        feedRigidBodies(instance, sample, sampleTime, jumped);
        for (AnimGraphInstance layer : instance.linkedInstances()) {
            feedRigidBodies(layer, sample, sampleTime, jumped);
        }
    }

    /** Blocks a host moves in one tick past which it is taken to have been teleported. */
    private static final double TELEPORT_DISTANCE = PostPoseFrame.TELEPORT_DISTANCE;

    /**
     * Lets this body's Rigid Body nodes simulate, or stops them: stopped, they pass the animation through and let their
     * physics go; let again, they start from the animation.
     *
     * @param allow whether they simulate
     * @implNote Unreal's {@code SetAllowRigidBodyAnimNode}.
     */
    @ScriptCallable(category = "es_physics")
    public void setAllowRigidBodyAnimNode(boolean allow) {
        disableRigidBodyAnimNode = !allow;
    }

    /**
     * Whether this body's Rigid Body nodes may simulate.
     *
     * @implNote Unreal's {@code !bDisableRigidBodyAnimNode}.
     */
    @ScriptCallable(category = "es_physics", pure = true)
    public boolean allowsRigidBodyAnimNode() {
        return !disableRigidBodyAnimNode;
    }

    /**
     * Resets the physics of this body's Rigid Body and Anim Dynamics nodes at their next evaluation: after moving the
     * body somewhere by hand, so what hangs off it is not dragged across the gap.
     *
     * @param type TeleportPhysics carries the bodies along with the body as they hang now; ResetPhysics puts them back
     *             to the animation, still
     * @implNote Unreal's {@code ResetAnimInstanceDynamics}, which reaches every node's {@code ResetDynamics}. Linked
     *     layers' Anim Dynamics nodes are not fed at all yet, so they are not reset either.
     */
    @ScriptCallable(category = "es_physics")
    public void resetAnimInstanceDynamics(RigidBodyTeleportType type) {
        AnimGraphInstance instance = instance();
        if (instance != null) {
            forEachRigidBody(instance, (node, at) -> node.resetDynamics(at, type));
            for (var chain : instance.animDynamicsNodes()) {
                chain.resetDynamics(instance, type);
            }
        }
    }

    /**
     * Keeps the pose as it is drawn now under a name, for this blueprint's Pose Snapshot nodes of that name: a body
     * that lay as a ragdoll keeps where it lies, and its getting up blends out of it. One per name; saving again
     * replaces it.
     *
     * @param snapshotName the name the Pose Snapshot node reads
     * @implNote Unreal's {@code SavePoseSnapshot}.
     */
    @ScriptCallable(category = "es_anim")
    public void savePoseSnapshot(String snapshotName) {
        AnimGraphInstance instance = instance();
        PoseSnapshot snapshot = snapshotPose();
        if (instance != null && snapshot.isValid()) {
            instance.savePoseSnapshot(snapshot.named(snapshotName == null ? "" : snapshotName));
        }
    }

    /** Every Rigid Body node of the running graph and its linked layers, with the instance it runs in. */
    private static void forEachRigidBody(
            AnimGraphInstance instance, BiConsumer<RigidBodyNode, AnimGraphInstance> action) {
        for (var node : instance.nodesOf(RigidBodyNode.class)) {
            action.accept(node, instance);
        }
        for (AnimGraphInstance layer : instance.linkedInstances()) {
            for (var node : layer.nodesOf(RigidBodyNode.class)) {
                action.accept(node, layer);
            }
        }
    }

    /**
     * Hands every Control Rig node what its rig cannot find out from a worker: which rig its reference names, where
     * the rig stands, and the world as this instance's ground probe sees it (doc 70 §6.11).
     */
    private void feedControlRigs(AnimGraphInstance instance) {
        feedControlRigNodes(instance, instance);
        // a linked layer is an instance of its own with nodes of its own, posing the same body in the same place
        List<AnimGraphInstance> linked = instance.linkedInstances();
        for (int i = 0, n = linked.size(); i < n; i++) {
            feedControlRigNodes(linked.get(i), instance);
        }
    }

    /**
     * @param instance the graph instance whose nodes are fed: this component's own, or a linked layer's
     * @param base     this component's own, whose ground probe every one of them asks
     */
    private void feedControlRigNodes(AnimGraphInstance instance, AnimGraphInstance base) {
        List<ControlRigNode> nodes = instance.nodesOf(ControlRigNode.class);
        if (nodes.isEmpty()) {
            return;
        }
        GroundProbe probe = base.groundProbe();
        if (controlRigWorld == null || controlRigWorldProbe != probe) {
            controlRigWorldProbe = probe;
            controlRigWorld = RigWorld.of(probe);
        }
        for (int i = 0, n = nodes.size(); i < n; i++) {
            ControlRigNode node = nodes.get(i);
            String ref = node.rigRef(instance);
            Function<String, ControlRigDefinition> live = liveControlRigs;
            ControlRigDefinition definition = ref.isEmpty() || live == null ? null : live.apply(ref);
            if (definition == null && !ref.isEmpty()) {
                definition = assets().get(ESAssetKinds.CONTROL_RIG, ref);
            }
            if (definition == null && !ref.isEmpty() && !ref.equals(controlRigMissing)) {
                // once per name: the node passes its pose through, which looks like a rig that does nothing
                controlRigMissing = ref;
                EntityStudio.LOGGER.warn("control rig '{}' is not registered; the node naming it does nothing", ref);
            }
            node.preUpdate(instance, definition, animDynamicsMatrix, controlRigWorld);
            // what the rig said on the frame just evaluated: each thing once, however often it says it
            for (RigContext.Message said = node.nextMessage(instance);
                    said != null;
                    said = node.nextMessage(instance)) {
                if (said.severity() == RigContext.Severity.INFO) {
                    EntityStudio.LOGGER.info("control rig '{}': {}", ref, said.text());
                } else {
                    EntityStudio.LOGGER.warn("control rig '{}': {}", ref, said.text());
                }
            }
        }
    }

    private void feedRigidBodies(AnimGraphInstance instance, boolean sample, double sampleTime, boolean jumped) {
        for (var node : instance.nodesOf(RigidBodyNode.class)) {
            if (jumped) {
                node.teleported(instance);
            }
            // Unreal's GetPhysicsAssetToBeUsed: the node's own, else the mesh's when it says so
            String ref = node.overrideAssetRef(instance);
            PhysicsAsset asset = !ref.isEmpty()
                    ? assets().get(ESAssetKinds.PHYSICS_ASSET, ref)
                    : node.settings().defaultToSkeletalMeshPhysicsAsset ? ownPhysicsAsset() : null;
            node.preUpdate(
                    instance,
                    asset,
                    materialsOf(asset),
                    rigidBodyAnchor,
                    rigidBodyMatrix,
                    rigidBodyGravity,
                    rigidBodyTime);
            if (sample) {
                node.sampleMotion(instance, rigidBodySampleAnchor, rigidBodySampleMatrix, sampleTime);
            }
            node.radialForces(instance, rigidBodyRadial);
            PrefabInstance tree = tree();
            Entity host = tree == null ? null : tree.host();
            node.gatherWorld(
                    instance,
                    tree == null ? null : tree.level(),
                    host,
                    FrameTime.partialTicks(),
                    rigidBodyFrameSeconds);
        }
    }

    /**
     * Unreal's skeletal mesh component's {@code GetPhysicsAsset}: in a level, the asset its reference names; outside
     * one, the asset its physics was handed when it was — the physics asset editor's, as it is being edited, the way
     * Unreal's editor sets its preview component's.
     */
    @Nullable
    private PhysicsAsset ownPhysicsAsset() {
        PrefabInstance tree = tree();
        PhysicsAsset handed = physics().physicsAsset();
        if (handed != null && (tree == null || tree.level() == null)) {
            return handed;
        }
        return physicsAssetRef().isEmpty()
                ? null
                : assets().get(ESAssetKinds.PHYSICS_ASSET, physicsAssetRef().ref());
    }

    /** This frame's radial pushes on this body, as a Rigid Body node takes them: the last tick's and this one's. */
    private List<RigidBodySolver.RadialForce> radialForNodes(@Nullable PrefabInstance tree) {
        Level level = tree == null ? null : tree.level();
        List<RadialPush> pushes = takePendingRadialForces();
        if (pushes.isEmpty() || level == null) {
            return List.of();
        }
        long now = level.getGameTime();
        double time = FrameTime.worldSeconds();
        List<RigidBodySolver.RadialForce> forces = new ArrayList<>();
        for (RadialPush push : pushes) {
            // asked for while nothing drew it: stale by now, as Unreal's would have been reset
            if (now - push.tick() <= 1) {
                forces.add(new RigidBodySolver.RadialForce(
                        push.origin().x(),
                        push.origin().y(),
                        push.origin().z(),
                        push.radius(),
                        push.strength(),
                        push.falloff() == RadialForceComponent.Falloff.LINEAR,
                        push.ignoreMass(),
                        push.impulse(),
                        time));
            }
        }
        return forces;
    }

    /**
     * An asset's physical materials by reference, looked up once per asset object (a re-save is a new one) — but outside a
     * level the asset its physics was handed, the editor's, which is edited in place: as its physics looks them up, every
     * frame. In a level its physics holds the library's own object, which the cache keeps.
     */
    private Map<String, PhysicalMaterial> materialsOf(@Nullable PhysicsAsset asset) {
        if (asset == null) {
            return Map.of();
        }
        PrefabInstance tree = tree();
        boolean handed = asset == physics().physicsAsset() && (tree == null || tree.level() == null);
        var known = handed ? null : rigidBodyMaterials.get(asset);
        if (known != null) {
            return known;
        }
        var found = new HashMap<String, PhysicalMaterial>();
        for (var body : asset.bodies) {
            String ref = body.physicalMaterial;
            if (ref != null && !ref.isEmpty() && !found.containsKey(ref)) {
                var material =
                        handed ? physics().materials().apply(ref) : assets().get(ESAssetKinds.PHYSICAL_MATERIAL, ref);
                if (material != null) {
                    found.put(ref, material);
                }
            }
        }
        if (handed) {
            return found;
        }
        if (rigidBodyMaterials.size() > 8) {
            rigidBodyMaterials.clear(); // re-saved assets are new objects: the old ones go
        }
        var materials = Map.copyOf(found);
        rigidBodyMaterials.put(asset, materials);
        return materials;
    }

    private final transient Vector3d rigidBodyAnchor = new Vector3d();
    private final transient Matrix4f rigidBodyMatrix = new Matrix4f();
    private final transient Vector3d rigidBodySampleAnchor = new Vector3d();
    private final transient Matrix4f rigidBodySampleMatrix = new Matrix4f();
    private final transient Vector3f rigidBodyGravity = new Vector3f();
    /** Unreal's {@code WorldTimeSeconds}: the world's clock in a level, a preview's own off it */
    private transient double rigidBodyTime;

    private transient float rigidBodyFrameSeconds;
    private transient List<RigidBodySolver.RadialForce> rigidBodyRadial = List.of();
    private transient int rigidBodySampledTick = Integer.MIN_VALUE;
    /** The host mover's teleport count as last seen; MIN_VALUE before it has been */
    private transient int rigidBodyTeleports = Integer.MIN_VALUE;

    private final transient Vector3d rigidBodyLastSample = new Vector3d();
    private final transient Vector3d rigidBodySampleAt = new Vector3d();
    /** {@link #rigidBodyLastSample} holds a sample */
    private transient boolean rigidBodySampled;
    /** By asset object, its physical materials by reference */
    private final transient Map<PhysicsAsset, Map<String, PhysicalMaterial>> rigidBodyMaterials =
            new IdentityHashMap<>();

    private static final float TICK_SECONDS = 1f / 20f;
    private final transient Matrix4f animDynamicsMatrix = new Matrix4f();
    /** The world its Control Rigs ask, and the ground probe it was made around: remade only when the probe changes. */
    @Nullable
    private transient RigWorld controlRigWorld;

    @Nullable
    private transient GroundProbe controlRigWorldProbe;

    /** The last Control Rig reference that named nothing, so that it is said once. */
    private transient String controlRigMissing = "";

    /** {@link #animDynamicsMatrix} less {@link #animDynamicsAnchor}, for the chains */
    private final transient Matrix4f animDynamicsAnchored = new Matrix4f();

    private final transient Vector3d animDynamicsAnchor = new Vector3d();
    /** The tick's matrix, measured from {@link #animDynamicsTickAnchor} */
    private final transient Matrix4f animDynamicsTickMatrix = new Matrix4f();

    private final transient Vector3d animDynamicsTickAnchor = new Vector3d();
    private final transient Matrix4f animDynamicsModelToActor = new Matrix4f();
    /** {@link #animDynamicsModelToActor} as the last tick left it, not as it is drawn */
    private final transient Matrix4f animDynamicsTickModelToActor = new Matrix4f();
    /** Scratch for the host's turn in {@code hostToWorld}, so the per-frame placements allocate nothing. */
    private final transient Quaternionf hostTurn = new Quaternionf();
    /** The host tick the chains last sampled their motion at; −1 until they have. */
    private transient int animDynamicsSampledTick = -1;

    /**
     * The gravity of the world this rig is in, in blocks per second squared. {@code getGravity()} is per tick per tick,
     * hence the two twenties, as in {@code MoveEnvSampler}. Unreal's default of 980 cm/s² does not transfer; 32 is
     * Minecraft's own, and is what a document with no entity gets unless its editor says otherwise.
     */
    private float gravityOf(@Nullable PrefabInstance tree) {
        Entity host = tree == null ? null : tree.host();
        if (host instanceof LivingEntity living) {
            float g = (float) (living.getGravity() * 20.0 * 20.0);
            if (Float.isFinite(g) && g > 0f) {
                return g;
            }
        }
        return host == null && previewGravity != null ? (float) previewGravity.getAsDouble() : 32f;
    }

    /** The same gravity for what hangs off the pose, so a preview's No Gravity takes it away from a cloth too. */
    @Override
    protected float frameGravity(@Nullable PrefabInstance tree) {
        return gravityOf(tree);
    }

    /** What a preview with no entity under it falls at, downward positive; null for Minecraft's */
    @Nullable
    private transient DoubleSupplier previewGravity;

    /**
     * The gravity a preview's physics nodes fall at, downward positive, read every update — the physics asset editor
     * hands in its Simulate options, so No Gravity takes it away the next frame.
     */
    public void setPreviewGravity(@Nullable DoubleSupplier gravity) {
        this.previewGravity = gravity;
    }
}
