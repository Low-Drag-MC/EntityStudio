package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontagePose;
import com.lowdragmc.entitystudio.core.montage.MontageReplication;
import com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.notify.NotifyDispatcher;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.state.*;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate;
import com.lowdragmc.entitystudio.runtime.animation.EntityAnimator;
import com.lowdragmc.entitystudio.runtime.animation.ExposedVariables;
import com.lowdragmc.entitystudio.runtime.animation.SharedBindings;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Runs an Animation Blueprint and <b>outputs a {@link ModelPose}</b> (design doc 17 D4, §5).
 *
 * <p>One implementation, editor and world alike. {@link EntityAnimator} is its kernel — the
 * per-entity graph instance and the pose buffers — while binding sharing stays here, through
 * {@link com.lowdragmc.entitystudio.runtime.animation.SharedBindings}, so a thousand entities
 * playing one blueprint compile it once.
 *
 * <p>Consumers take the pose from {@link IPoseSource}: skinned renderers build their palette from
 * it, and the rig's bone objects read their world matrix out of it ({@code ESObject.bindToJoint}),
 * so anything parented under a bone follows it with no extra concept.
 */
public class AnimationBlueprintComponent extends PoseSourceComponent {

    @Configurable(name = "es.abp.blueprint")
    @ESAssetRef(ESAssetKinds.BLUEPRINT_ID)
    private AssetRef blueprint = AssetRef.EMPTY;

    @Configurable(name = "es.abp.skeleton")
    @ESAssetRef(ESAssetKinds.SKELETON_ID)
    private AssetRef skeleton = AssetRef.EMPTY;
    /**
     * Blueprints whose animation layers override this one's — Unreal's {@code Link Anim Class
     * Layers} (design doc 06 §5.15). A list because two blueprints can each implement part of the
     * set.
     *
     * <p>Reordering is off: which overlay wins is decided by which one implements a given layer,
     * not by position, so a drag handle would imply a meaning the linker does not give it.
     */
    @Configurable(name = "es.abp.layer_overlay", tips = "es.abp.layer_overlay.tip")
    @ESAssetRef(ESAssetKinds.BLUEPRINT_ID)
    @ConfigList(canReorder = false)
    private List<AssetRef> layers = new ArrayList<>();

    @Configurable(name = "speed")
    private float speed = 1f;

    /**
     * Whether the <b>server</b> poses this entity while a montage plays — see
     * {@link ServerPoseEvaluation}. Off by default: a server needs no pose to advance a montage,
     * fire its notifies or move the body by its root motion. On, a joint-bound object has a real
     * matrix on the server for as long as a montage is playing, which is what a hit test against
     * a hand or a weapon reads.
     */
    @Configurable(name = "es.abp.server_pose", tips = "es.abp.server_pose.tip")
    private ServerPoseEvaluation serverPoseEvaluation = ServerPoseEvaluation.NEVER;

    /**
     * Whether this blueprint may be evaluated less often when it is small on screen — Unreal's
     * {@code bEnableUpdateRateOptimizations}, per component and <b>off</b> by default, as there
     * ({@code SkeletalMeshComponent.cpp:493}): an author opts a crowd in.
     *
     * <p>⚠️ It used to be on by default, and so the player's own character was throttled too — the
     * one thing on screen whose every frame the player watches. The skipped frames are blended in
     * joint space, which is exactly wrong for a rig whose clips disagree about an unweighted helper
     * joint: the Wither Queen's skulls swung out a tenth of a block and back across every seam
     * between two of her clips.
     *
     * <p>The rate itself belongs to the entity ({@code ESUpdateRate}, shared by every mount so a
     * character and its cape cannot drift apart); this says whether <i>this</i> blueprint obeys it.
     *
     * <h2>⚠️ When to leave it off</h2>
     *
     * <ul>
     *   <li><b>The animation drives gameplay, not looks.</b> Root motion under a lower rate travels
     *       in coarser steps — the same distance in total, because the skipped time is handed over,
     *       but sampled less finely, so a précised landing or a step-on-a-ledge can differ.</li>
     *   <li><b>Something must fire on an exact frame.</b> Clip events are not lost (their windows are
     *       computed from the time actually advanced, so a whole skipped step is still searched) but
     *       their <i>timing</i> is quantised to the update rate — up to two frames late at the
     *       default tiers. A footstep is fine; a frame-perfect hit window is not.</li>
     *   <li><b>The subject is always close.</b> It would run at full rate anyway, so the switch buys
     *       nothing and the tier arithmetic is pure overhead.</li>
     * </ul>
     *
     * <p>Never applies to an editor preview: a tree with no entity has no measured size on screen,
     * and "unmeasured" must not read as "distant".
     */
    @Configurable(name = "es.abp.update_rate", tips = "es.abp.update_rate.tip")
    private boolean updateRateOptimization = false;

    /**
     * Whether the <b>pose graph</b> — states, blends, playheads, interpolation, the local → model
     * pass — may be evaluated on a worker thread. On by default.
     *
     * <p>Pure maths over this entity's own state and an immutable shared binding, which is why it is
     * the half that could always go. See {@link ESComponent#isParallelFrameEnabled()} for when to say
     * no; for this component specifically, the case is a <b>custom pose node</b> that reaches outside
     * its own instance.
     */
    @Configurable(name = "es.abp.parallel_pose", tips = "es.abp.parallel_pose.tip")
    private boolean parallelPoseGraph = true;

    /**
     * Whether the <b>Event Graph</b> may run on a worker thread. On by default.
     *
     * <p>Separate from {@link #parallelPoseGraph} because it is a completely different risk. The pose
     * graph is this project's own code over its own data; the Event Graph is <b>whatever an author
     * wired up</b>, including native functions any mod can register.
     *
     * <h2>⚠️ When to turn it off</h2>
     *
     * <ul>
     *   <li><b>A node in it writes something shared.</b> Reading the world, the entity or the mover is
     *       safe — nothing is writing them during the render. Writing anything another entity can see
     *       is not: spawning a particle, playing a sound, setting a field on another entity, filling a
     *       static cache. Unreal draws exactly this line and enforces it with a compile-time marker
     *       ({@code BlueprintThreadSafe}); we do not have that yet, so this switch is the honest
     *       substitute.</li>
     *   <li><b>You are debugging the graph.</b></li>
     * </ul>
     *
     * <p>⚠️ Turning this off does <b>not</b> turn off {@link #parallelPoseGraph} — the Event Graph
     * simply runs on the render thread first, as it did before any of this, and the pose graph still
     * goes to a worker afterwards reading what it wrote.
     */
    @Configurable(name = "es.abp.parallel_event", tips = "es.abp.parallel_event.tip")
    private boolean parallelEventGraph = true;

    /**
     * The three switches above, readable and settable at runtime as well as authorable.
     *
     * <p>Gameplay has a legitimate reason to move them: a boss that has just become the thing the
     * player is looking at wants its update rate back whatever its size on screen says, and a
     * blueprint about to be stepped through in a debugger wants off the workers. Plain accessors
     * rather than {@code @ConfigSetter}s because nothing has to be re-resolved when they change —
     * each is read fresh at the top of the next frame.
     */
    public boolean isUpdateRateOptimization() {
        return updateRateOptimization;
    }

    public void setUpdateRateOptimization(boolean enabled) {
        this.updateRateOptimization = enabled;
    }

    /** Takes effect on the next server tick; turning it off hands the bones back at once. */
    public void setServerPoseEvaluation(ServerPoseEvaluation value) {
        this.serverPoseEvaluation = value;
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

    // ---- playback state (never serialized) ----
    private boolean playing = true;

    /** The kernel: binding + graph instance + local/model pose. Null until the assets resolve. */
    @Nullable
    private EntityAnimator animator;
    /**
     * The values gameplay feeds the graph, <b>owned here and not by the animator</b>.
     *
     * <p>The animator is a client's pose evaluator: it exists once the assets resolve on a copy
     * that draws, and a server never builds one. The variables are state — replicated with this
     * component, saved with it, written by a script on whichever side decides them — and state has
     * to exist before and without the thing that displays it. When they lived on the animator, a
     * server's {@code Set Anim Variable} wrote into nothing, so no variable ever reached a proxy,
     * and a client rebuilding its animator on a re-saved asset lost every value it had been given.
     */
    private final AnimContext vars = new AnimContext();
    /**
     * This instance's values for the blueprint's <b>exposed</b> variables, in their stored form —
     * see {@link #setVariable}.
     *
     * <p>⚠️ A different thing from {@link #vars} beside it, and the distinction is the whole design
     * (doc 39 §4.4): these are what an <b>author</b> wrote on this prefab and are saved with it,
     * while {@code vars} is what <b>gameplay</b> decided this frame. An override seeds the graph
     * when one is built; the context writes into it every tick.
     */
    private final java.util.Map<String, CompoundTag> variableOverrides = new java.util.LinkedHashMap<>();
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
     * The montages this component plays — Unreal's montage instances on the anim instance
     * (doc 24 §4.2). Lives here rather than on the animator because it survives a graph rebuild
     * and, on the server, exists without any graph at all. Advanced on the render thread before
     * the frame forks; its snapshot is what the Slot nodes read on the worker.
     */
    private final transient MontagePlayer montages = new MontagePlayer(this::resolveMontageClip);

    private final transient float[] montageRootMotion = new float[4];

    {
        montages.addListener(new MontageRootMotionBridge());
    }

    /**
     * The notify dispatcher for montages advanced on the tick — a server's. On a client the
     * montage queue joins the graph's own dispatch after the frame's fork; a server has no frame,
     * so its montage notifies are dispatched here, on the tick that queued them, the way
     * {@code UpdateMontage} delivers them on a server that runs no graph ({@code AnimInstance.cpp:703-747}).
     */
    private final transient NotifyDispatcher tickNotifies = new NotifyDispatcher(new NotifyEnvironment());

    /**
     * Whether this tree's montages advance by the tick rather than by the frame.
     *
     * <p>A server: it has no frame ({@code ESComponent.updateFrame} is never called there) and
     * what it decides about a montage — the notify window a hit is judged in, the root motion the
     * body is moved by — has to be decided on the clock the other side can agree with (doc 24 §4.5).
     * A client, and an editor preview with no host at all, advance them by the frame.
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
        var handle = host == null ? null : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(host);
        return handle != null && handle.drawnRecently();
    }

    /**
     * The server's half of {@link #advance}: montages by the tick, their notifies delivered on the
     * spot, their root motion applied. Called from {@link #updateTick} on both sides; a client
     * returns at once, because there the frame owns the montages ({@link #prepareFrame}).
     */
    private void tickMontages(float deltaSeconds) {
        ESObject root = owner();
        var tree = root == null ? null : root.tree();
        if (tree == null || tree.level() == null) {
            // ⚠️ In no level: an editor preview, which drives this component itself through advance().
            // Neither clock owns its montages and this must not add a second one. (A tree put in the level
            // by itself is in one, and on a server this clock is the only one it has.)
            return;
        }
        if (!montagesRunOnTick()) {
            // ⚠️ A client, where the frame owns the montages — <b>while something is drawing this
            // entity</b>. When nothing is, this component gets no frame at all (its type is
            // WHEN_DRAWN, and rightly: posing something nobody looks at is the work that pass
            // exists to skip), and a montage on it would freeze: no window would open, nothing
            // would end. Minecraft draws no local player in first person, so that is not a corner
            // case — it is the person holding the mouse.
            //
            // Unreal answers this with the same split: a mesh nothing has rendered recently runs
            // OnlyTickMontagesWhenNotRendered — the montages advance on the game thread's tick and
            // the rest of the animation is skipped (SkeletalMeshComponent.cpp:1735-1738).
            // ⚠️ And only if no frame has advanced them since the last tick. The two clocks read
            // the same "drawn recently" window, but the frame moves continuously while the tick
            // moves in 50 ms lumps that cover time already spent — so at the instant an entity
            // leaves the screen, the first tick after it would add a whole 50 ms on top of the
            // frames that already covered the same wall time.
            if (montages.instances().isEmpty() || drawnRecently() || frameAdvancedMontages) {
                frameAdvancedMontages = false;
                return;
            }
            claimMontageClock(true);
            advanceMontagesAlone(montageStep(deltaSeconds));
            return;
        }
        claimMontageClock(true);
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
     * How much montage time this component's own settings make of {@code deltaSeconds}.
     *
     * <p>The frame path folds {@link #playing} and {@link #speed} into its step; without this the
     * tick path would not, and the same montage would run at two different rates on one client
     * depending on whether the entity happened to be on screen.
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

    /** What the server posed last tick, for tests and the inspector; -1 when it posed nothing. */
    public int serverPoseJointCount() {
        return serverPoseValid && serverRig != null ? serverRig.jointCount() : -1;
    }

    /**
     * Unreal's {@code OnlyTickMontagesAndRefreshBonesWhenPlayingMontages}, on the tick that just
     * advanced the montages. Nothing playing → the bones are handed back to their own transforms
     * (the reference pose), as Unreal stops refreshing them; a missing skeleton → the same, with
     * the failure logged once by the library.
     */
    private void evaluateServerPose() {
        if (serverPoseEvaluation == ServerPoseEvaluation.NEVER || animator != null) {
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

    private void dropServerPose() {
        if (serverRig != null) {
            releaseBones();
        }
        serverRig = null;
        serverRigKey = "";
        serverLocalPose = null;
        serverModelPose = null;
        serverPoseValid = false;
        serverPoseCache.clear();
    }
    /** Which clock last advanced the montages, so a change of hands can close what it left open. */
    private transient boolean montagesWereOnTheTick;

    private transient boolean montageClockKnown;

    /**
     * Says which clock is about to advance the montages, and hands the open notify states over.
     *
     * <p>⚠️ The two clocks dispatch through <b>different dispatchers</b> — the tick through this
     * component's own, the frame through the graph's, at the join. Each keeps its own table of
     * which states are open. So when the owner changes, whatever the previous one was holding
     * would never be mentioned again (its END would never fire) while the new one meets the same
     * state for the first time and fires a second BEGIN. That is one keypress away: F5 stops
     * Minecraft drawing the local player, which is exactly what moves a montage from the frame to
     * the tick.
     *
     * <p>⚠️⚠️ <b>Handed over, not ended and begun again</b>, which is what this used to do: every
     * open window closed and reopened on the frame the clocks traded, and a frame long enough to
     * leave the entity "not drawn recently" is all it takes — a hitch, a screenshot. A Tag Window
     * dropped its tag and took it back; an ability waiting for that tag to go saw it go and started,
     * cutting the move whose window it was ("the queued attack cut the big laser at 0.78 s").
     */
    private void claimMontageClock(boolean onTheTick) {
        if (montageClockKnown && montagesWereOnTheTick == onTheTick) {
            return;
        }
        EntityAnimator current = animator;
        // ⚠️ Nothing to hand over without a graph: both clocks then dispatch through tickNotifies.
        // ⚠️ The graph's own dispatcher and no linked one: montage windows are only ever merged into the
        // root instance's queue, and the player's sink is the root's.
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
     * Advances the montages <b>without waiting for a graph's frame</b>: deliver what they queued,
     * and move whatever their root motion moves.
     *
     * <p>Two callers, and they are the same situation seen twice. The server has no frame at all
     * ({@link #tickMontages}). A client copy of a prefab with <b>no rig</b> has a frame but no
     * graph — and the frame path returns before it reaches the montages, so before this existed
     * such a copy played a montage that never advanced: the position it was told stayed, no notify
     * window ever opened or closed, and nothing ever ended. Which is precisely the shape a
     * replicated montage arrives in on a watcher.
     */
    private void advanceMontagesAlone(float deltaSeconds) {
        advanceMontagesAlone(deltaSeconds, false);
    }

    /**
     * @param poseBeforeNotifies the server: evaluate the montage's pose over the bind pose
     *                           <b>between</b> advancing and delivering — see below
     */
    private void advanceMontagesAlone(float deltaSeconds, boolean poseBeforeNotifies) {
        EntityAnimator current = animator;
        // ⚠️ The tick's dispatcher is ALSO where the branching points go on this clock, so that a
        // window a branching point opened and the queued notifies of the same play sit in one
        // table. A graph, when there is one, is the named target — its Event Graph still hears a
        // named notify a server-advanced montage crosses (a test's, mostly); without one a named
        // notify reaches nobody, which is what a server holding no Event Graph means.
        tickNotifies.setHost(owner());
        tickNotifies.setMontages(montages);
        tickNotifies.setNamedTarget(current != null ? current.instance() : null);
        // ⚠️ The side it is really on, as the frame's is. It was false, from when only a server ran this
        // clock; a client runs it too, for a body nothing draws — first person — and a sound or an
        // effect a montage plays there was silently dropped. And now that an open window is handed from
        // one clock to the other rather than begun again, what its begin decided on this side is what it
        // keeps: an effect begun here as a server's would have stayed unshown after the hand-over.
        var level = level();
        tickNotifies.env().setClientSide(level != null && level.isClientSide());
        montages.setNotifySink(tickNotifies);
        montages.notifyQueue().setDedicatedServer(isDedicatedServer());
        montages.advance(deltaSeconds);
        if (poseBeforeNotifies) {
            // ⚠️⚠️ The pose BEFORE the notifies, and this order is the whole of what makes a hit
            // decidable on a server. A notify that asks where a bone is — an attack window
            // sweeping the collider on the hand, an effect on a socket — must be answered with
            // THIS tick's pose; delivered first, it would read the pose of the tick before, and a
            // sword would be found one tick behind where the animation had put it, for every
            // swing, on every server. Unreal's TickComponent does the same: RefreshBoneTransforms,
            // then DispatchQueuedAnimEvents.
            evaluateServerPose();
        }
        // ⚠️ Dispatched here and never through the graph's frame join, whether or not a graph
        // exists: a server that runs one (a test) still has no frame to wait for, and a queue
        // that waits for a join that never comes is a window that never closes
        tickNotifies.dispatch(montages.notifyQueue(), deltaSeconds);
        applyRootMotion();
    }

    /** {@code GetNetMode() == NM_DEDICATED_SERVER}: nothing is drawn or heard where this runs. */
    private boolean isDedicatedServer() {
        var level = level();
        return level != null && level.getServer() != null && level.getServer().isDedicatedServer();
    }

    /**
     * Hands a root-motion montage's travel to the host's mover as a layered move, and takes it
     * back when the montage ends (doc 24 §4.4; Unreal's {@code FLayeredMove_AnimRootMotion}, which
     * "will end itself if the animation is interrupted").
     *
     * <p>Started, not blending out: the move keeps carrying the body through the blend-out tail,
     * as the montage keeps extracting until it terminates. A new root-motion montage cancels the
     * previous move by type — the player already allows one such montage at a time.
     */
    private final class MontageRootMotionBridge implements MontageListener {
        private int carried = -1;
        /** Whether the carried move rides the request stream rather than this copy's own queue. */
        private boolean carriedByRequest;
        /**
         * The move this copy queued itself, so its end can take back exactly that one.
         *
         * <p>Null whenever the travel is not ours to end — it rides the request stream, or somebody
         * replaced what we queued. ⚠️ Held by identity and never by name: two montages share a
         * reference all the time (a chain re-anchors the same asset at a new section), and the
         * question is not "is a move for this asset running" but "is the move I queued still the
         * one running".
         */
        @Nullable
        private MontageRootMotionMove carriedMove;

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
                return;
            }
            // ⚠️ Only a copy that decides where this body goes. On a simulated proxy the solver
            // never runs, and queueing here would delete the authority's replicated move out of
            // state.layered and put a locally invented one in its place — the watcher would then
            // be carrying its own guess instead of what the server sent, and would mark a
            // client-side component dirty every time a record starts a montage.
            if (mover.role() == com.lowdragmc.entitystudio.runtime.movement.MovementRole.SIMULATED) {
                return;
            }
            RootMotionMode mode = rootMotionMode();
            if (mode == RootMotionMode.NO_ROOT_MOTION_EXTRACTION || mode == RootMotionMode.IGNORE_ROOT_MOTION) {
                return;
            }
            if (instance.assetRef().isEmpty()) {
                // played by object, not by name: nothing another copy could resolve, so the move
                // cannot exist — the montage still plays, its travel is simply not applied
                EntityStudio.LOGGER.warn(
                        "montage '{}' has root motion but was played without a reference; " + "a mover cannot carry it",
                        instance.montage().name());
                return;
            }
            if (predicted(instance) && mover.isSteeredByRequests()) {
                // The owner predicted this montage, and the owner's request stream carries its
                // travel: the move arrives with the request for the tick the owner queued it on
                // and is honoured in the mover's solve. Queueing one here as well would anchor it
                // k ticks late — the RPC's flight — and that late copy is what every correction
                // then dragged the owner back to. See MontageMoveIntentBlock.
                // ⚠️ Only while the stream is live. A montage played before the owner's first
                // request reached us (a script's Begin Play) is carried from here like an
                // authority's own, and the owner's request — if one comes — replaces that move on
                // the tick it names; standing down on the key alone left the watcher's proxy with
                // no move at all.
                carried = -1;
                carriedMove = null;
                return;
            }
            carry(mover, instance);
        }

        /**
         * ⚠️ The move reads the asset <b>linearly</b> from where it was anchored — it is a pure
         * function of a start position and elapsed time, which is what lets a replay and a proxy
         * re-run it. A montage's playhead is not linear: it starts at a named section, follows
         * a link at a boundary, is jumped by a combo. Anchored once at the start, the move kept
         * reading the first section's travel while the mesh played another's — a dodge started
         * at its backward section carried the body forward and then, a second and a half later,
         * back: the famous "it teleports me back afterwards". So every section change re-anchors
         * the move at the playhead's new position, on both the authority and the predicting
         * client, exactly as the start did.
         */
        @Override
        public void onMontageSectionChanged(MontageInstance instance, String section, boolean looped) {
            // ⚠️ Not a play that was cut: its travel ended at the cut, as Unreal's stopped instance stops being the
            // one root motion comes from (FAnimMontageInstance::Stop → OnMontageInstanceStopped →
            // ClearMontageInstanceReferences, AnimMontage.cpp:1599, AnimInstance.cpp:3722-3723). A jump and a stop
            // made before one advance reach here in the flush's order, the cut first — and re-anchored after it,
            // the jump's travel ran on through the blend-out (2026-10-03: the block's lowering stepping the body
            // back under walking keys).
            if (instance.instanceId() != carried || instance.isInterrupted()) {
                return;
            }
            var mover = hostMover();
            if (mover != null) {
                carry(mover, instance);
            }
        }

        /**
         * ⚠️ <b>The other half of the same rule</b>, and the last one there is: the move reads
         * {@code startPosition + elapsed × rate}, so a rate it was not told about is travel that
         * runs at a speed the mesh is not playing at — half speed on the animation and full speed on
         * the body. Re-anchored exactly as a section change is, at the playhead's current position
         * and the rate it is now going at.
         *
         * <p>⚠️⚠️ Unreal does not do this — {@code Montage_SetPlayRate} broadcasts nothing and
         * Mover's move keeps the rate it was made with. See {@link MontageListener}.
         */
        @Override
        public void onMontagePlayRateChanged(MontageInstance instance, float playRate) {
            if (instance.instanceId() != carried || instance.isInterrupted()) {
                return; // cut: see onMontageSectionChanged
            }
            var mover = hostMover();
            if (mover != null) {
                carry(mover, instance);
            }
        }

        private void carry(
                com.lowdragmc.entitystudio.runtime.movement.MovementComponent mover, MontageInstance instance) {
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
                carriedMove = null; // not ours to end; the request stream's CANCEL does that
                return;
            }
            carriedByRequest = false;
            /*
             * ⭐⭐⭐ <b>A copy that predicts may not invent travel.</b>
             *
             * The branch below queues the move locally, which is right for an authority and is a
             * guaranteed desynchronisation for a predicting client: the server never hears about a
             * move that did not ride the request stream, so this copy carries the body and the
             * authority does not, and the next comparison drags the player back by exactly the
             * travel this produced.
             *
             * ⚠️⚠️⚠️ Measured on the reported "hf_man 翻滚完往回闪现一小段", from the player's own
             * {@code /es movelog}: four rolls, four corrections, every one of them
             * {@code BLAME MONTAGE PRESENCE | track -1.000 vs 0.050} — the server with no montage
             * move at all and the client with one that had run for exactly one tick, worth exactly
             * the 0.243 of a block it was pulled back by. No START was logged for it, because a
             * move queued here never goes through {@code applyMontageRequest}.
             *
             * ⚠️ Reached when the montage carries no prediction key — something played it outside
             * the ability that owns this body's input — or when the request stream is not there to
             * ride. Either way the honest answer is no travel: an animation this copy plays for
             * itself is cosmetic, and the body's position belongs to the authority.
             */
            if (mover.role() == com.lowdragmc.entitystudio.runtime.movement.MovementRole.AUTONOMOUS) {
                carried = -1;
                carriedMove = null;
                // ⚠️ Keyed by the montage, not by the call site. A single key reports the first
                // montage this ever happens to and swallows every other one — which is exactly what
                // it did: a log carrying this for 'WitheredDodge' was silent about the light chain
                // hitting the same path, while a player was reporting the light chain.
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn(
                        "es-predicted-montage-travel:" + instance.montage().name(),
                        "montage '{}' has root motion but was played on a predicting client without a "
                                + "prediction key, so the server will never carry it; its travel is "
                                + "dropped rather than desynchronising the body",
                        instance.montage().name());
                return;
            }
            mover.cancelLayeredMoves(MontageRootMotionMove.TYPE);
            ESObject root = owner();
            var tree = root == null ? null : root.tree();
            var move = MontageRootMotionMove.of(
                    instance.assetRef(),
                    instance.position(),
                    instance.playRate(),
                    instance.montage(),
                    tree == null ? 1f : tree.modelToBlocks(),
                    instance.rootMotionMix());
            if (mover.queueLayeredMove(move)) {
                carried = instance.instanceId();
                // ⚠️ Remembered so that this montage's end can take back exactly what it put in.
                // Cleared whenever the answer would be stale — a re-anchor replaces it below, and
                // anything else that installs travel makes it simply not be found.
                carriedMove = move;
            } else {
                carried = -1;
                carriedMove = null;
                EntityStudio.LOGGER.warn(
                        "montage '{}': the mover's layered move group is full, its root motion is dropped",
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
         * ⭐⭐⭐ <b>A montage that is CUT stops carrying the body at the cut</b>, not when its
         * blend-out finishes.
         *
         * <p>This is the last piece of the reported "翻滚完会闪回一段距离". The travel is deliberately
         * not scaled by the montage's weight while it blends out — Unreal's game-thread move does
         * not scale it either — so between the cut and the blend-out finishing, the body kept
         * receiving the clip's motion <b>at full strength while the animation faded</b>. The
         * example's dodge ends with a short step backwards; cutting it in its own cancel window
         * therefore played exactly that backwards step into a body whose player had already started
         * walking forward again. The animation nobody saw, the displacement everybody did.
         *
         * <p>⚠️ Only when it was <b>interrupted</b>. A montage blending out because it reached its
         * end is a different thing: its travel is already clamped to the section edge and worth
         * nothing, but the automatic blend-out can begin before the section is over, and ending
         * here would quietly shorten every attack that was never cut. That is Mover's way — its sim-driven move
         * carries the body to the montage's end through the automatic blend-out
         * ({@code AnimRootMotionLayeredMove.cpp:409}) — where the character movement component's stops the travel
         * there as well, the automatic blend-out being a {@code Stop} like any other.
         *
         * <p>⚠️⚠️ Unreal ends the travel here too — {@code Montage_IsPlaying} excludes an instance
         * that is blending out. Copying that literally was tried and reverted, because back then
         * the travel ended by <b>asking the mesh</b> and the two ends reach a blend-out a fraction
         * of a tick apart. That is no longer how it ends: this goes out as a request stamped with
         * the tick it happened on, so both ends and every replay cut at the same moment.
         */
        @Override
        public void onMontageBlendingOut(MontageInstance instance, boolean interrupted) {
            if (!interrupted || instance.instanceId() != carried) {
                return;
            }
            // ⚠️ ENDED at the cut, while the picture blends out — Unreal's: stopping a montage clears it as the
            // instance root motion comes from (FAnimMontageInstance::Stop → OnMontageInstanceStopped →
            // ClearMontageInstanceReferences, AnimMontage.cpp:1599, AnimInstance.cpp:3696-3726), so the very next
            // movement tick is the mode's, input and all. (Mover's montage proxy means to do the same and has it as a
            // TODO, PlayMoverMontageCallbackProxy.cpp:124.) It used to fade the travel over the blend instead, on the
            // belief that a blending-out montage still owns the body; the body then stood still for the blend under
            // legs already walking (user report, 2026-10-02: 0.23 s at under 0.1 a second, walking out of a swing).
            float fade = 0f;
            var mover = hostMover();
            if (mover == null) {
                return;
            }
            // under its play's key: a CANCEL for the play a START this tick re-anchors is not dropped for it
            if (carriedByRequest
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
            // ⚠️⚠️ Every end takes the move with it, interrupted or not. A review once changed this
            // to let a montage that "ran its length" expire on the move's own duration, to save the
            // last tick of travel — but that duration is the ASSET's remaining length, and a montage
            // ends where its section chain ends: the example's dodge is four one-second sections
            // (F, B, L, R) with no links, so a forward roll ended after a second while its move
            // ran three seconds more, playing the backward, left and right rolls' travel into a
            // body whose author had let go of every key. The last tick's travel was never at
            // stake: this component ticks after the mover, so the tick the montage ends on is
            // already solved when this runs.
            var mover = hostMover();
            boolean byRequest = carriedByRequest;
            carriedByRequest = false;
            if (mover == null) {
                return;
            }
            // ⚠️ Named, so that an exit arriving after the next montage has started is a no-op
            // rather than a theft — see MontageMoveIntentBlock.cancel(String).
            if (byRequest) {
                if (mover.requestMontageMove(MontageMoveIntentBlock.CANCEL, assetRef, 0f, 1f)) {
                    // ends on both ends on the tick the request names; the montage's own end reaches
                    // the server k ticks after it happened here, and must not be what ends the move
                    carriedMove = null;
                    return;
                }
                // ⚠️ The stream went away under us — this copy stopped being the predicting owner
                // while its montage was still playing. End the travel by name here, the way an
                // authority does: the move no longer watches the mesh, so an exit that is simply
                // dropped leaves a body carried until the asset runs out.
                mover.cancelMontageTravel(assetRef);
                carriedMove = null;
                return;
            }
            // ⚠️⚠️⚠️ The move THIS montage anchored, not every montage move there is. The two are
            // the same thing right up until they are not: this copy's montage ends k ticks after
            // the owner's, and by then the owner's request stream has usually installed the travel
            // of the NEXT montage. Ending by kind took that one away — the body was carried on the
            // owner's side and walked by the player's keys here, which is what a player reported as
            // an attack the body walked through, and the correction that followed pushed that walk onto them.
            // See aMontageEndingTakesOnlyTheTravelItAnchored.
            mover.cancelLayeredMove(carriedMove);
            carriedMove = null;
        }
    }

    /** The mover of the entity this tree hangs on, or null — the body a montage's travel belongs to. */
    @Nullable
    private com.lowdragmc.entitystudio.runtime.movement.MovementComponent hostMover() {
        ESObject root = owner();
        var tree = root == null ? null : root.tree();
        var host = tree == null ? null : tree.host();
        // ⚠️ The DRIVING mover, not any mover. ESEntityRuntime.mover() falls back to one that is
        // only observing — on an entity wearing a second prefab that carries one, the travel would
        // be queued on something whose proposals never reach the body, while applyRootMotion below
        // stands down because it believes a mover has it. The lunge would then move nothing at all.
        return host == null ? null : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(host);
    }

    /**
     * The graph's root motion mode, or the class default where there is no graph.
     *
     * <p>⚠️ The server holds no graph (doc 16 §4.1), so it answers {@link RootMotionMode#DEFAULT}
     * — montages drive the body — whatever the blueprint says. The two modes that would differ
     * both mean "a montage does not move the owner", which an author expresses per clip by leaving
     * {@code enableRootMotion} off; doc 24 §9 records the gap.
     */
    private RootMotionMode rootMotionMode() {
        EntityAnimator current = animator;
        return current == null ? RootMotionMode.DEFAULT : current.instance().rootMotionMode();
    }

    private int poseVersion;
    /**
     * Bumped whenever the timeline is discontinuous — pressing play, or a rebuilt graph.
     *
     * <p>Whoever measures elapsed time has to drop its baseline at those points, or the first call
     * after a pause charges the playhead for however long the pause was. That used to be
     * {@code lastNanos = 0} written from here; now the clock lives in the client's animator, and
     * this is how the component says "do not carry anything across this point" without knowing that
     * a clock exists.
     */
    private int timelineEpoch;

    // ---- editor preview hooks; all transient, a prefab component uses none of them ----
    /**
     * Compiles what the blueprint editor currently has on screen instead of the saved asset, so the
     * preview follows unsaved edits — which is the entire point of a preview (Unreal's Persona
     * viewport does the same). A supplier of IR rather than the editor document, so this component
     * does not have to know the editor's model exists.
     */
    @Nullable
    private transient Supplier<CompoundTag> liveIr;

    @Nullable
    private transient CompoundTag lastLiveIr;
    /**
     * The Event Graph of an open editor document, when there is one.
     *
     * <p>Its own supplier rather than a second field inside the IR: the Event Graph is not in the
     * IR any more (it is a KilaGraph blueprint, not EntityStudio's compiled form), so an editor
     * preview that only followed the IR would show pose-graph edits instantly and Event Graph edits
     * never — the sort of asymmetry an author reads as "my node does nothing".
     */
    @Nullable
    private transient Supplier<CompoundTag> liveEventGraph;

    @Nullable
    private transient CompoundTag lastLiveEventGraph;
    /** A Java blueprint this host handed over directly; see {@link #setBlueprintSource}. */
    @Nullable
    private transient AnimBlueprintSource explicitSource;
    /**
     * The source the running animator was built from, or null when it came from an asset.
     *
     * <p>Remembered so the per-tick resolve can skip the asset polling without re-resolving the
     * reference — see {@code resolve()}.
     */
    @Nullable
    private transient AnimBlueprintSource activeSource;
    /** Non-null answers blend space lookups from an unsaved editor document. */
    @Nullable
    private transient Function<String, BlendSpace> liveBlendSpaces;
    /**
     * Whether root motion moves the owner. The blueprint editor's preview turns this off and
     * compiles in-place instead (Unreal Persona's "Process Root Motion"), so authoring a walk cycle
     * does not mean chasing the model across the viewport.
     */
    private transient boolean applyRootMotion = true;

    @Nullable
    private transient RootMotionMode rootMotionOverride;
    /** Scratch for {@code [dx, dy, dz, dyaw]} — the accumulator hands out into it every frame. */
    private final float[] rootMotionDelta = new float[4];

    // ---- resolution bookkeeping ----
    @Nullable
    private String resolvedBlueprint;

    @Nullable
    private String resolvedSkeleton;

    @Nullable
    private CompoundTag resolvedIr;
    /** The Event Graph tag this component last built from — the re-save check compares identity. */
    @Nullable
    private transient CompoundTag resolvedEventGraph;
    /**
     * Set by {@link #invalidate()}, read only on the live-preview path.
     *
     * <p>{@code invalidate()} clears {@code resolvedBlueprint}, and nothing on the live path ever
     * reads it — that path compares document content instead. So toggling something that is baked
     * into the binding rather than into the document (In Place root motion, a live blend-space
     * resolver) marked the component dirty and then changed nothing: the button lit up and the
     * character carried on exactly as before.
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
    /** Set when the layer set changed; applied on the next frame without rebuilding the base. */
    private boolean layersDirty;
    /** One instance per layer blueprint, kept while its reference is still in {@link #layerRefs}. */
    private final java.util.Map<String, AnimGraphInstance> layerInstances = new java.util.LinkedHashMap<>();
    /** The ir tag each cached overlay was built from — identity changes when the asset is re-saved. */
    private final java.util.Map<String, CompoundTag> layerIr = new java.util.LinkedHashMap<>();

    private int layerCheckCooldown;
    /** Spaces out link retries while a reference cannot be resolved (see {@link #advance}). */
    private int layerRetryCooldown;

    @Nullable
    private String lastEmptyLayerRef;

    public static final String TYPE = "animation_blueprint";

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
     * The skeleton this body's montages play on, <b>whether or not this side evaluates a pose</b>:
     * what a warp point that is a bone is read against (doc 34 §3.9). The posed one when there is
     * one, else the asset by reference — a dedicated server that never poses still has the rig.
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

    /** The graph's pose before the physics is blended in; the animator keeps it untouched. */
    @Nullable
    @Override
    public LocalPose animationPose() {
        EntityAnimator current = animator;
        return current == null ? null : current.localPose();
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
     * The values gameplay feeds the graph — the one seam between the world and animation. Always
     * there: a value set before the graph resolves, or on a server that never resolves one, is kept
     * and replicated all the same (see {@link #vars}).
     */
    public AnimContext animContext() {
        return vars;
    }

    // ---- exposed variable overrides (design doc 39 §6, V2) ----

    /**
     * <b>This instance's value for one of the blueprint's exposed variables</b> — "this character's
     * Walk is that clip".
     *
     * <p>Authored data: it is saved with the component and read by the graph the next time one is
     * built, which is what makes a blueprint reusable — pick it, swap a few animations, done.
     *
     * <p>⚠️ <b>Not replicated, deliberately.</b> An override lives in the prefab, and both sides
     * build their tree from the same prefab ({@code StudioEntity}: "the tree is built by the tick
     * that follows"), so there is nothing for the wire to carry. It is the same channel
     * {@code ScriptComponent}'s overrides use, and the same one Unreal's class defaults use: asset
     * content, not entity state.
     *
     * <p>What a value <i>is</i> for a given variable — an asset's library path, a number of the
     * declared width — is {@code ScriptVariableKinds}' business; nothing here branches on a type.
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
     * The stored form of this instance's value, or null when it has none of its own.
     *
     * <p>Readable off a component on no tree at all — a saved value carries its kind, so it can say
     * what it holds without the blueprint being resolvable.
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
    public java.util.Set<String> overriddenVariables() {
        return java.util.Collections.unmodifiableSet(variableOverrides.keySet());
    }

    /**
     * The blueprint's exposed variables, or empty when it exposes none or is not resolvable.
     *
     * <p>Cached per blueprint reference: the Inspector asks for these on every rebuild, and
     * decoding a constant per variable per rebuild would be paid for by an author dragging a
     * slider. Dropped when the reference changes, which is the only thing that can change them
     * without a re-save — and a re-save changes the reference's tag identity, which
     * {@link #invalidate()} already reacts to.
     */
    public List<VariableDeclarationModelBase> exposedVariables() {
        String ref = effectiveBlueprintRef();
        // ⚠️⚠️⚠️ <b>The lookup itself is not free and this runs on the server's tick.</b>
        // {@code AssetFile.Cache} keys on the file's modification time, so every call is a stat
        // syscall — once per tick per entity once the server started asking. Measured: it was enough
        // to make es_mp_dodge's "the server never had to correct the driver" go red, which is a
        // movement correction caused by an animation lookup. So the answer is reused for a while and
        // re-read on the same cadence the blueprint's own asset check uses.
        if (ref.equals(exposedFor) && --exposedRecheck > 0) {
            return exposedCache == null ? List.of() : exposedCache;
        }
        exposedRecheck = EXPOSED_RECHECK_TICKS;
        ListTag tag = ref.isEmpty() ? null : assets().get(ESAssetKinds.BLUEPRINT_EXPOSED, ref);
        // ⚠️⚠️⚠️ Keyed on the TAG as well as the ref, and the ref alone was a bug an author hits on
        // their first edit: add a variable to a blueprint, save it, and the ref has not changed — so
        // a cache that only watches the ref never notices, and the component goes on offering the
        // rows the blueprint had when it was first looked at. The new variable simply does not
        // appear, which reads as "the override layer does not work".
        if (!ref.equals(exposedFor) || !java.util.Objects.equals(tag, exposedTag)) {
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
     * Writes every override into the running graph.
     *
     * <p>Both lanes: a number goes into the parameter block by slot, an object into the reference
     * lane. A name the compiled graph does not have is skipped rather than reported — a blueprint
     * may expose a variable its pose graph never reads, and the override is still the honest record
     * of what the author asked for.
     */
    private void applyVariableOverrides() {
        // ⚠️ First, and NOT inside the early return below. Reading the projection is also what
        // tells the context which variables the author ticked to replicate, and most components
        // override nothing — so returning early on that would leave every one of them sending
        // whatever the pre-tick fallback said, with the ticks silently doing nothing.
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
            // ⚠️ An asset override resolves to its library PATH, not to the loaded asset: the kind
            // has no library to consult. Whoever reads the lane resolves it — the same arrangement
            // a montage pin has.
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
    // A montage pin left empty means every montage, as Unreal's null does; one naming a montage the library cannot
    // resolve is NOT "every montage" — that is how a Stop Montage whose asset was renamed would stop everything the
    // body
    // plays — and the call is dropped and said once.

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
     * Plays a montage — Unreal's {@code Montage_Play}: no callbacks, so it works where a task cannot be held (a notify's
     * script); {@code Play Montage} is the one that calls back. Under a prediction key where a play wants one.
     *
     * @param montageToPlay          the montage
     * @param inPlayRate             how fast
     * @param returnValueType        what to hand back
     * @param inTimeToStartMontageAt where to start, in seconds
     * @param stopAllMontages        stop whatever else plays in the montage's group first
     * @return the montage's length or its duration, as asked; 0 when nothing played
     * @implNote The duration is the length over the rate, signed, as Unreal's ({@code AnimInstance.cpp:2822}, which
     * also multiplies the montage's own rate scale — ours have none). ⚠️ At a rate of 0 it answers the length, where
     * Unreal's divides by zero.
     */
    @ScriptCallable(category = "es_montage")
    public float montagePlay(
            ScriptContext context,
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montageToPlay,
            @ScriptPin(defaultValue = "1") float inPlayRate,
            MontagePlayReturnType returnValueType,
            float inTimeToStartMontageAt,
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
     * Blends a montage out — Unreal's {@code Montage_Stop}: the playing instance of the montage named, or every playing
     * one with none named.
     *
     * @param inBlendOutTime how long the blend-out takes, in seconds; below zero, the montage's own
     * @param montage        which
     */
    @ScriptCallable(category = "es_montage")
    public void montageStop(
            @ScriptPin(defaultValue = "-1") float inBlendOutTime,
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Stop");
        if (which.valid()) {
            montages.stop(inBlendOutTime, which.montage());
        }
    }

    /**
     * Jumps a playing montage to a section — Unreal's {@code Montage_JumpToSection}: to its start, or its end when
     * playing backwards. The copy steering the body jumps ahead of the server it is about to ask, as it plays ahead of
     * it: the jump is a prediction, and the server's older records do not pull it back.
     *
     * @param sectionName the section
     * @param montage     which; empty for the one playing
     */
    @ScriptCallable(category = "es_montage")
    public void montageJumpToSection(
            ScriptContext context,
            String sectionName,
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Jump To Section");
        if (which.valid() && sectionName != null && !sectionName.isEmpty()) {
            montages.jumpToSection(sectionName, which.montage(), context.isClient() && context.isLocallyControlled());
        }
    }

    /**
     * Relinks which section plays after another — Unreal's {@code Montage_SetNextSection}: a combo's next swing queued
     * while this one plays. An empty next section unlinks; one that names no section of the montage is refused, as
     * Unreal checks both ends.
     *
     * @param sectionNameToChange the section whose next one changes
     * @param nextSection         what plays after it
     * @param montage             which; empty for the one playing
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
            montages.setNextSection(sectionNameToChange, to, which.montage());
        }
    }

    /**
     * Whether a montage is playing and not blending out — Unreal's {@code Montage_IsPlaying}; with none named, whether
     * any is.
     *
     * @param montage which
     */
    @ScriptCallable(category = "es_montage", pure = true)
    public boolean montageIsPlaying(@ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Is Playing");
        return which.valid() && montages.isPlaying(which.montage());
    }

    /**
     * Whether a montage is on at all, blending out included — Unreal's {@code Montage_IsActive}.
     *
     * @param montage which; empty for any
     */
    @ScriptCallable(category = "es_montage", pure = true)
    public boolean montageIsActive(@ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Is Active");
        return which.valid() && montages.isActive(which.montage());
    }

    /**
     * Changes the speed of a montage already playing — Unreal's {@code Montage_SetPlayRate}; with none named, of every
     * active one. Replicated as state, not as a call: a server's change reaches the clients on the next update, and an
     * owning client that changes it alone is pulled back to the server's rate.
     *
     * @param montage     which
     * @param newPlayRate 1 is normal speed; below zero plays backwards
     */
    @ScriptCallable(category = "es_montage")
    public void montageSetPlayRate(
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage,
            @ScriptPin(defaultValue = "1") float newPlayRate) {
        Selection which = select(montage, "Montage Set Play Rate");
        if (which.valid()) {
            montages.setPlayRate(newPlayRate, which.montage());
        }
    }

    /**
     * The speed a montage is playing at, 0 when it is not playing — Unreal's {@code Montage_GetPlayRate}, and what
     * tells "stopped" from "frozen at rate 0".
     *
     * @param montage which; empty for the one playing
     */
    @ScriptCallable(category = "es_montage", pure = true)
    public float montageGetPlayRate(@ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Get Play Rate");
        return which.valid() ? montages.playRate(which.montage()) : 0f;
    }

    /**
     * Where a playing montage is, in seconds, 0 when it is not playing — Unreal's {@code Montage_GetPosition}.
     *
     * @param montage which; empty for the one playing
     */
    @ScriptCallable(category = "es_montage", pure = true)
    public float montageGetPosition(@ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Get Position");
        return which.valid() ? montages.position(which.montage()) : 0f;
    }

    /**
     * Moves a playing montage to a point, in seconds — Unreal's {@code Montage_SetPosition}.
     *
     * @param montage     which; empty for the one playing
     * @param newPosition where
     */
    @ScriptCallable(category = "es_montage")
    public void montageSetPosition(
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage, float newPosition) {
        Selection which = select(montage, "Montage Set Position");
        if (which.valid()) {
            montages.setPosition(newPosition, which.montage());
        }
    }

    /**
     * The section a playing montage is in, empty when it is not playing — Unreal's {@code Montage_GetCurrentSection}.
     *
     * @param montage which; empty for the one playing
     */
    @ScriptCallable(category = "es_montage", pure = true)
    public String montageGetCurrentSection(@ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montage) {
        Selection which = select(montage, "Montage Get Current Section");
        return which.valid() ? montages.currentSection(which.montage()) : "";
    }

    /** Whether any montage is playing — Unreal's {@code IsAnyMontagePlaying}. */
    @ScriptCallable(category = "es_montage", pure = true)
    public boolean isAnyMontagePlaying() {
        return montages.isPlaying(null);
    }

    /**
     * Whether a named montage window is open right now — the question beside On Montage Notify Begin's event, and what
     * interrupting a montage part-way is made of: the author marks the stretch that may be cut short — a heavy swing's
     * recovery, a roll's tail — and a key pressed there asks this before the next action starts.
     *
     * <p>⚠️ Unreal has no such window and neither does GAS, where an ability holds a blocking tag until it may be
     * cancelled; the window is ours, and asked of every montage on the body rather than of one play. Closed by the
     * montage itself on every path it leaves the window by — its end, a jump, a stop, an interruption.
     *
     * @param window the notify's name, as On Montage Notify Begin's filter spells it
     */
    @ScriptCallable(category = "es_montage", pure = true, keywords = "montage in window")
    public boolean isMontageWindowOpen(String window) {
        return window != null && !window.isEmpty() && montages.isWindowOpen(window);
    }

    /** What a montage pin names: every montage when empty, else the one the library resolves — or nothing valid. */
    private record Selection(@Nullable Montage montage, boolean valid) {
        static final Selection ALL = new Selection(null, true);
        static final Selection NONE = new Selection(null, false);
    }

    private Selection select(@Nullable String ref, String what) {
        if (ref == null || ref.isEmpty()) {
            return Selection.ALL;
        }
        PrefabInstance tree = owner == null ? null : owner.tree();
        Montage montage = tree == null ? null : tree.assets().get(ESAssetKinds.MONTAGE, ref);
        if (montage == null) {
            com.lowdragmc.entitystudio.runtime.rpc.ESRpc.warnOnce(
                    "montage-ref:" + what + ":" + ref,
                    "{} names a montage the library cannot resolve: '{}' — the call was dropped",
                    what,
                    ref);
            return Selection.NONE;
        }
        return new Selection(montage, true);
    }

    /** Whether {@code section} is a section of the montage being steered, or of the one playing when none is named. */
    private boolean namesASection(@Nullable Montage montage, String section) {
        Montage subject = montage;
        if (subject == null) {
            List<com.lowdragmc.entitystudio.core.montage.MontageInstance> playing = montages.instances();
            subject = playing.isEmpty() ? null : playing.get(0).montage();
        }
        return subject != null && subject.isValidSectionName(section);
    }

    @Nullable
    private com.lowdragmc.entitystudio.core.clip.Clip resolveMontageClip(String ref) {
        var tree = owner == null ? null : owner.tree();
        return tree == null ? null : tree.assets().get(ESAssetKinds.CLIP, ref);
    }

    public boolean isPlaying() {
        return playing;
    }

    // ⚠️ There were five methods here implementing a transport interface — scrubbable, duration,
    // time, seek, label — for the prefab editor's Preview bar. That bar is gone: the editor does not
    // run animation, because a pose source that runs there takes the bone objects over and makes
    // every transform in the Hierarchy read-only. A preview viewport drives its own tree through
    // this component's own play/pause/setTime.

    /** The live evaluation instance (parameter panel / transport); null until assets resolve. */
    @Nullable
    public AnimGraphInstance instance() {
        return animator == null ? null : animator.instance();
    }

    /**
     * The instances of the linked layer blueprints running inside this one, by the blueprint they run —
     * what Unreal's debug filter lists under an instance as its linked anim instances. Read only, for a
     * debugger; they come and go as the layer set changes.
     */
    public java.util.Map<String, AnimGraphInstance> linkedInstances() {
        return java.util.Collections.unmodifiableMap(layerInstances);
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
            // another blueprint is another set of variables — Unreal's new AnimInstance starts
            // blank. Only on a genuine switch: the first assignment (a load, a replicated tree
            // arriving) must not throw away values that were read in the same breath. On the
            // server the clear bumps the version and travels with the new reference.
            vars.clear();
        }
        blueprint = next;
        invalidate();
        InspectorRefresh.request();
    }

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
    }

    public void invalidate() {
        resolvedBlueprint = null;
        rebuildRequested = true;
    }

    // ---- animation layers (design doc 06 §5.15)

    /**
     * The read half of {@link #setLayerRefs}. Nothing inside this project calls it — kept because
     * it is the only way to see what a component is currently wearing, and a setter with no getter
     * forces a caller that wants to add one overlay to remember what the others were.
     */
    public List<String> layerRefs() {
        return layers.stream().map(AssetRef::ref).toList();
    }

    /**
     * Points this graph's {@code Linked Anim Layer} call sites at other blueprints' implementations.
     *
     * <p><b>Deliberately not an {@link #invalidate()}.</b> Rebuilding would hand the entity a fresh
     * {@code AnimGraphInstance} — state machines back at Entry, every playhead at zero — and the
     * whole point of a layer link is that changing weapon mid-stride keeps the stride. So this only
     * marks the LINKS dirty; the base instance is never touched.
     */
    public void setLayerRefs(List<String> refs) {
        markStateDirty();
        setLayers(refs.stream().map(AssetRef::of).toList());
    }

    /**
     * The list as the author wrote it, blanks and all.
     *
     * <p>⚠️ <b>Blank rows are kept, and that is the whole point.</b> The list editor hands over a
     * blank row the instant someone clicks "+", so a setter that dropped empties deleted the row
     * before it could be filled — the Layers list could not be added to at all, and the row simply
     * vanished under the cursor. Filtering belongs where the refs are <i>used</i>
     * ({@link #linkableLayerRefs}), not where they are stored: a half-finished list is a normal
     * state of an editor field and an abnormal one for a link pass.
     *
     * <p>Duplicates are kept for the same reason — the author sees what they typed — and collapsed
     * at link time.
     */
    @ConfigSetter(field = "layers")
    public void setLayers(List<AssetRef> refs) {
        List<AssetRef> next = new ArrayList<>();
        if (refs != null) {
            for (AssetRef ref : refs) {
                next.add(ref == null ? AssetRef.EMPTY : ref);
            }
        }
        if (next.equals(layers)) {
            return; // replicated state re-arrives every frame; relinking on it would churn
        }
        layers = next;
        layersDirty = true;
    }

    /**
     * The refs a link pass acts on: non-blank, de-duplicated, in the author's order.
     *
     * <p>A blank row is "not chosen yet", not "a blueprint that failed to resolve" — the difference
     * matters because an unresolved ref keeps {@link #applyLayerLinks} reporting the set as
     * incomplete, which retries it on every frame for as long as the row stays empty.
     */
    private List<String> linkableLayerRefs() {
        List<String> refs = new ArrayList<>(layers.size());
        for (AssetRef ref : layers) {
            String value = ref == null ? "" : ref.ref();
            if (!value.isEmpty() && !refs.contains(value)) {
                refs.add(value);
            }
        }
        return refs;
    }

    /**
     * Editor preview: keep driving the pose but leave the owner where it is, and force the graph to
     * play in place. Together these are Unreal Persona's "Process Root Motion" turned off.
     */
    public void setPreviewInPlace(boolean inPlace) {
        RootMotionMode wanted = inPlace ? RootMotionMode.IGNORE_ROOT_MOTION : null;
        boolean apply = !inPlace;
        if (wanted == rootMotionOverride && apply == applyRootMotion) {
            return;
        }
        rootMotionOverride = wanted;
        applyRootMotion = apply;
        invalidate(); // the mode is compiled in, so it takes a rebuild
    }

    public boolean isPreviewInPlace() {
        return rootMotionOverride != null;
    }

    /**
     * Blend spaces normally come from the asset library, but the blend space editor previews an
     * UNSAVED document — the same reason {@link #setLiveIr} exists.
     */
    public void setLiveBlendSpaces(@Nullable Function<String, BlendSpace> resolver) {
        this.liveBlendSpaces = resolver;
        invalidate();
    }

    /** Drives this component off an open editor document's IR instead of the saved asset. */
    public void setLiveIr(@Nullable Supplier<CompoundTag> supplier) {
        this.liveIr = supplier;
        this.lastLiveIr = null;
        invalidate();
    }

    /**
     * Runs a blueprint this host built in Java, instead of resolving one from the asset library.
     *
     * <p>The counterpart of {@link #setLiveIr}: that one hands over a document the editor is
     * currently rewriting, this one hands over a finished graph. ⚠️ Not persisted and not
     * replicated — a source is an object, so the other side has to be told the same thing by
     * whatever code built this component. Something both sides can name by reference belongs in
     * {@code BuiltInBlueprints} instead.
     *
     * <p>Takes precedence over both the registry and the asset library, and invalidates so the
     * change lands on the next resolve rather than whenever the blueprint reference next moves.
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
     * ⚠️⚠️ <b>The resolvers a binding is given must not capture this component.</b> A shareable
     * binding is cached under (blueprintRef, skeletonRef) and outlives whichever entity happened to
     * build it — and it keeps its resolvers now, for the asset pins a variable can drive. A method
     * reference here would pin that entity's whole object tree for as long as the cache holds the
     * binding. The library is the right thing to hold: the binding already refers to its assets.
     */
    private com.lowdragmc.entitystudio.core.animgraph.ClipResolver libraryResolvers() {
        ESAssets library = assets();
        return ref -> library.get(ESAssetKinds.CLIP, ref);
    }

    private com.lowdragmc.entitystudio.core.animgraph.BlendSpaceResolver blendSpaceResolver() {
        ESAssets library = assets();
        // the live hook belongs to the blend space editor's own preview, which never shares a
        // binding — so capturing it cannot outlive the component either
        java.util.function.Function<String, BlendSpace> live = liveBlendSpaces;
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
     * Advances the graph by {@code seconds} and re-poses.
     *
     * <p><b>Takes an amount of time, not a frame</b> — see {@link AnimationComponent#advance}. The
     * client's animator measures it from the display's clock; a server-authoritative montage would
     * pass a fixed tick. Reading {@code System.nanoTime()} in here would have made this component
     * answerable to a clock only one side has, which is exactly the shape doc 19 §5 flags as the
     * thing root motion will collide with.
     *
     * <p>Clamping a stalled frame is <b>not</b> done here: how long a display took is the clock
     * owner's problem, and a fixed simulation tick must not be silently altered on its way in.
     *
     * <p>Also where the housekeeping that has to happen while a graph is live goes: the layer
     * assets are re-checked on a cooldown, and a link that could not be made is retried on another.
     * Both are counted in calls rather than in seconds, so they behave the same however this is
     * driven.
     *
     * <p><b>Both halves in one call, at full rate.</b> The frame pass drives the two separately —
     * {@link #updateFrame} then {@link #evaluateFrame()}, possibly on different threads and possibly
     * skipping the second — but a preview, a test or anything else holding this component directly
     * wants "advance it and pose it, now", which is what this is.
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
     * The render-thread half of {@link #advance}: upkeep, wiring, and the Event Graph.
     *
     * <p>Everything here either reads the world or touches something shared between entities, which
     * is precisely why it is separated from the pose maths that follows it. See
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
            // ⚠️ No graph, but possibly montages: a client copy of a prefab with no rig is exactly
            // what a replicated montage arrives on, and returning here without advancing them is
            // how such a copy ends up holding a montage frozen at the position it was told.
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
        // ⚠️ The owed time goes in BEFORE the speed multiplier, because it is real elapsed time like
        // the frame's own, and it goes in at all because dropping it is how a throttled character
        // ends up walking slower than an unthrottled one — an error that grows with distance and
        // that no test counting evaluations would ever see.
        float owed = rate == null ? 0f : rate.additionalTime();
        frameStep = playing ? Math.max(seconds + owed, 0f) * speed : 0f;
        if (frameUpdate) {
            // montages first, on this thread, before the graph: Unreal's UpdateMontage runs on the
            // game thread ahead of the graph update because a branching point may run anything
            // (AnimInstance.cpp:561-586), and what it decided is snapshotted for the worker.
            // On a server the tick already advanced them (updateTick); the frame — a test's —
            // only poses from where they are
            if (!montagesRunOnTick()) {
                claimMontageClock(false);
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
     * The end of the frame: delivers the notifies this frame's pose walk queued.
     *
     * <p>Only on a frame the graph was actually updated on — under Update Rate Optimization a
     * skipped frame queued nothing and must not end every active state notify for want of a
     * mention. See {@link EntityAnimator#dispatchNotifies} and
     * {@link com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance#dispatchNotifies}.
     */
    @Override
    public void afterFrame(float deltaSeconds) {
        if (!frameDispatchPending) {
            return;
        }
        frameDispatchPending = false;
        EntityAnimator current = animator;
        if (current != null) {
            // Unreal's Post Evaluate Animation, the base's then its layers', only on a frame that evaluated
            // (SkeletalMeshComponent.cpp:2824-2834, :3320) — then the notifies the walk queued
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
        // InitializeGroupedLayers follows the base's Initialize (AnimInstance.cpp:431-443)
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
        // and Begin Play straight after, before the first update, as Unreal starts an instance made at runtime
        // (SkeletalMeshComponent.cpp:1287-1294) — not left to the next tick, with updates run in between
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
     * The worker-thread half: advance the pose graph, interpolate, compose, and travel.
     *
     * <p>Root motion moves this tree's own root object, which nothing else touches while this runs —
     * and the driver joins before anything draws, so what it wrote is visible to the render pass.
     */
    @Override
    public void evaluateFrame() {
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
        if (posed) {
            // the source's own last step: the simulated bodies blended in (doc 56 §7.1)
            physics().blend();
            poseVersion++;
        }
        if (frameUpdate) {
            applyRootMotion();
        }
        pushMorphCurves();
    }

    /**
     * Hands the curves this graph is producing to the renderers whose meshes have morph targets of
     * the same names — Unreal's {@code ApplyAnimationCurvesToComponent}
     * ({@code AnimInstance.cpp:1755}, doc 31 §3.4).
     *
     * <p>⚠️ <b>By name, and that is not the same thing as a curve writing a variable.</b> A curve
     * driving a morph target is a channel Unreal has too and we copied on purpose: the mesh declares
     * the shapes, so the match is against something the asset says exists, and the inspector marks
     * the rows a curve is driving. What {@code ClipCurve} refuses is a curve silently overwriting an
     * <i>author's variable</i>, where nothing declares the name and nothing shows the collision.
     *
     * <p>⚠️ Only renderers whose mesh actually has targets are touched, and the whole method returns
     * on the first frame if none do — a rig with no shapes must not pay a map lookup per bone name.
     */
    private void pushMorphCurves() {
        ESObject root = owner();
        AnimGraphInstance graph = instance();
        if (root == null || graph == null) {
            return;
        }
        java.util.List<MeshRendererBase> renderers =
                root.getComponentsInChildren(MeshRendererBase.class, new java.util.ArrayList<>());
        for (MeshRendererBase renderer : renderers) {
            var mesh = renderer.mesh();
            if (mesh == null) {
                continue;
            }
            for (int s = 0; s < mesh.submeshCount(); s++) {
                var submesh = mesh.submesh(s);
                for (int t = 0; t < submesh.morphTargetCount(); t++) {
                    String name = submesh.morphTarget(t).name();
                    int curve = graph.curveIndex(name);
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
     * Tells the graph where it is running: which object owns it, and which mover it is about —
     * <b>the nearest one at or above it in the tree</b>.
     *
     * <p>This is what makes a movement component authored onto a prefab worth having, and it is the
     * <b>only</b> answer. A prefab that wants movement numbers carries a mover, exactly as it
     * carries the blueprint that reads them. There used to be two more steps behind this one — the
     * host entity's own mover, then a velocity differenced out of where the entity was observed to
     * be — and both were removed rather than tidied: a fallback that produces a plausible number
     * from a different object is a silent downgrade, and a graph that reads <i>something</i> looks
     * like a graph that works.
     *
     * <p>The owner goes in as the graph's host, which is what a {@code NativeFunction} registered by
     * this mod is handed. It is deliberately the {@code ESObject} rather than the entity: a native
     * function that wants the entity can reach it through the object's context, and one that wants a
     * sibling component can ask the tree — whereas from an entity there is no way back down.
     *
     * <p>Re-resolved every update rather than cached, because it is a walk up a parent chain that is
     * a handful of links long, and the alternative is a cache that has to be invalidated when the
     * tree is restructured — which is a thing that happens, and a thing that is silent when missed.
     */
    private void bindGraphToTree(EntityAnimator current) {
        if (current.instance() == null) {
            return;
        }
        current.instance().setHost(owner);
        current.instance().setBlueprint(this);
        var mover = owner.getComponentInParent(com.lowdragmc.entitystudio.runtime.movement.MovementView.class);
        current.instance().setMovementSource(mover);
        // a preview honours an event's "not in the editor"; a dedicated server drops what opted out
        // of it — for the graph's own queue as much as for the montage's, which is what the old
        // literal false here got wrong
        var tree = owner.tree();
        var host = tree == null ? null : tree.host();
        var probe = groundProbeFor(tree);
        current.instance().setGroundProbe(probe);
        if (probe instanceof com.lowdragmc.entitystudio.runtime.collision.BlockColumnProbe blocks && host != null) {
            // Unreal's IsMovingOnGround(): the mover's word, not vanilla's flag — see the setter
            blocks.setGrounded(
                    mover instanceof com.lowdragmc.entitystudio.runtime.movement.CharacterMovementView legs
                            ? legs.isGrounded()
                            : host.onGround());
        }
        current.instance()
                .setNotifyEnvironment(liveIr != null || (tree != null && tree.isEditor()), isDedicatedServer());
        var env = current.instance().notifyEnvironment();
        var level = tree == null ? null : tree.level();
        env.setClientSide(level != null && level.isClientSide());
        // where the bones are, for a notify that attaches something to one, and whatever a preview
        // installed for its notifies — re-applied here because the instance, and so its environment,
        // is rebuilt whenever the blueprint is
        env.setBones(bones);
        for (var service : notifyServices.entrySet()) {
            putServiceInto(env, service.getKey(), service.getValue());
        }
    }

    /** Answers a bone's world matrix off this component's last evaluated pose. */
    private final transient PoseBoneLocator bones = new PoseBoneLocator(this);

    {
        // ⚠️ The ONE place the tick dispatcher's bones are bound: a final locator on a final
        // dispatcher, so binding them again per advance said nothing new. (The graph instance's own
        // environment is a different object and is rebuilt with the graph — see bindGraphToTree.)
        tickNotifies.env().setBones(bones);
    }

    /** Where this body's bones are, off the last evaluated pose — what an editor places a notify against. */
    public com.lowdragmc.entitystudio.core.notify.BoneLocator boneLocator() {
        return bones;
    }

    /**
     * Side-specific things a notify may ask the environment for — an editor preview's scene, say.
     * Kept on the component rather than put straight into an environment, because the graph's
     * environment is rebuilt with the graph; see {@link #putNotifyService}.
     */
    private final transient java.util.Map<Class<?>, Object> notifyServices = new java.util.HashMap<>();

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
     * <b>Where the hits of this component's reported attack windows go up and come in</b> (doc 32 §10): on the
     * client that steers the body, what a window on a montage it predicted sends; on the server, the windows that
     * take those reports. Offered to every notify as a service — declared after {@link #notifyServices}, which the
     * offer goes into.
     */
    private final transient com.lowdragmc.entitystudio.runtime.combat.AttackReports attackReports =
            new com.lowdragmc.entitystudio.runtime.combat.AttackReports(
                    this::reportablePlay, this::gameTime, this::sendAttackReports, this::montagesArePosed);

    {
        putNotifyService(com.lowdragmc.entitystudio.runtime.combat.AttackReports.class, attackReports);
    }

    /** This component's reported windows — {@link #attackReports}. */
    public com.lowdragmc.entitystudio.runtime.combat.AttackReports attackReports() {
        return attackReports;
    }

    /**
     * A montage instance as a play both sides can name — its montage and the key both copies play it under: a key
     * the steering client predicted it under, or the negated server key of a server-initiated run its client
     * mirrors ({@code AbilityActivation.montagePredictionKey}) — or null for a play only the server runs (no key),
     * or one the server cannot tell its watchers of (no reference).
     */
    @Nullable
    private com.lowdragmc.entitystudio.runtime.combat.AttackReports.Play reportablePlay(int montageInstanceId) {
        MontageInstance instance = montages.instance(montageInstanceId);
        if (instance == null
                || instance.predictionKey() == 0
                || instance.assetRef().isEmpty()) {
            return null;
        }
        return new com.lowdragmc.entitystudio.runtime.combat.AttackReports.Play(
                instance.assetRef(), instance.predictionKey());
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
            return serverPoseEvaluation != ServerPoseEvaluation.NEVER;
        }
        return montageClockKnown && !montagesWereOnTheTick;
    }

    static final String SERVER_ATTACK_REPORTS = "server_attack_reports";

    private void sendAttackReports(
            com.lowdragmc.entitystudio.runtime.combat.AttackReports.Play play,
            String source,
            int notify,
            CompoundTag reports) {
        rpc(SERVER_ATTACK_REPORTS, play.montage(), play.key(), source, notify, reports);
    }

    /**
     * The call a steering client's reported windows send their hits up by (doc 32 §10) — Unreal's
     * {@code ServerSetReplicatedTargetData}, reliable as every call here is. Who may make it is the layer's rule:
     * the player who owns the body, on a mount with {@code CONTROL}.
     */
    @Override
    protected void defineRpcs(com.lowdragmc.entitystudio.core.rpc.ESRpcSchema.Builder<ESComponent> builder) {
        super.defineRpcs(builder);
        builder.as(AnimationBlueprintComponent.class)
                .server(
                        SERVER_ATTACK_REPORTS,
                        com.lowdragmc.entitystudio.core.rpc.RpcArgs.of(
                                com.lowdragmc.entitystudio.core.rpc.RpcArgTypes.STRING,
                                com.lowdragmc.entitystudio.core.rpc.RpcArgTypes.INT,
                                com.lowdragmc.entitystudio.core.rpc.RpcArgTypes.STRING,
                                com.lowdragmc.entitystudio.core.rpc.RpcArgTypes.INT,
                                com.lowdragmc.entitystudio.core.rpc.RpcArgTypes.NBT),
                        (self, args, call) -> self.receiveAttackReports(
                                (String) args[0], (Integer) args[1], (String) args[2], (Integer) args[3], (CompoundTag)
                                        args[4]));
    }

    private void receiveAttackReports(String montage, int key, String source, int notify, CompoundTag reports) {
        var level = level();
        if (level == null || level.isClientSide() || reports == null) {
            return;
        }
        attackReports.receive(
                new com.lowdragmc.entitystudio.runtime.combat.AttackReports.Play(montage, key),
                source,
                notify,
                reports,
                level);
    }

    /** Re-checks layer assets and retries broken links, both on their own cooldowns. */
    private void maintainLayers() {
        if (animator == null) {
            return;
        }
        if (--layerCheckCooldown <= 0) {
            layerCheckCooldown = 60;
            refreshLayerAssets();
        }
        // Retried on a cooldown, not every call. An overlay that is still loading must not be
        // written off on the strength of one call — but re-running the link every time would
        // unlink and relink every call site sixty times a second for as long as the reference
        // stays broken, which is worse than the problem.
        if (layersDirty && --layerRetryCooldown <= 0) {
            layerRetryCooldown = 20;
            if (applyLayerLinks()) {
                layersDirty = false;
            }
        }
    }

    /**
     * Moves the owner by the root motion the graph produced this frame (design doc 05 §4).
     *
     * <p><b>The whole of it, height included.</b> A clip's height is in its root motion only when
     * its source lifts it ({@code ImportSettings.extractVerticalRootMotion}); otherwise the curve's
     * height never changes and this adds nothing to it. There is no movement mode here to decide
     * that a body stays on the floor — that is a mover's call, and a body with a mover takes its
     * travel through one (see below) — so a preview plays a rising clip rising, as Unreal's
     * viewport does. It used to drop the height on purpose, which was right only while no clip
     * carried any: a clip that does has taken its height out of the pose, and dropped here it would
     * be gone from the picture altogether. The displacement is authored in the character's own
     * frame, so it is rotated by the owner's orientation before being added.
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
            java.util.Arrays.fill(rootMotionDelta, 0f);
            any = false;
        }
        // a montage's root motion is consumed whether or not it is applied, so a mode that
        // discards it (Ignore) does not let it pile up; only the extracting modes move the owner
        // (Montage_Advance: LocalExtractedRootMotion vs ExtractedRootMotion)
        if (montages.consumeRootMotion(montageRootMotion)) {
            RootMotionMode mode = rootMotionMode();
            // ⚠️ With a mover on the host the travel is the mover's, carried as a layered move
            // (MontageRootMotionBridge); applying it here as well would move the body twice — once
            // in the world and once inside its own prefab space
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
        if (!applyRootMotion || !any) {
            return;
        }
        Quaternionf rotation = new Quaternionf(owner.transform().localRotation());
        Vector3f step = new Vector3f(rootMotionDelta[0], rootMotionDelta[1], rootMotionDelta[2]).rotate(rotation);
        owner.transform().localPosition().add(step); // the accessor is the live vector, by contract
        if (rootMotionDelta[3] != 0f) {
            owner.transform().localRotation(rotation.rotateY(rootMotionDelta[3]));
        }
    }

    // ---- resolution (asset lookup → compile → bind) ----

    /**
     * Resolves the blueprint and rig if they are not already.
     *
     * <p>Public because the client's animator calls it before advancing — the same shape as
     * {@code MeshRendererBase.mesh()}: resolution is lazy and whoever needs the result asks for it,
     * rather than a per-frame hook on the component doing it whether or not anyone looks.
     */
    public void resolveNow() {
        resolve();
    }

    private void resolve() {
        // ⚠️⚠️⚠️ <b>Which variables replicate is settled HERE, before any of the branches below.</b>
        // It used to be settled inside rebuild(), and rebuild() is only one of the ways a component
        // arrives at a working blueprint — a side that builds no graph takes a different one. The
        // side that builds no graph is the SERVER, and the server is the only side whose answer to
        // this question matters, because it is the one doing the sending. Every branch below returns
        // early somewhere; this line is above all of them on purpose.
        //
        // ⚠️ Cheap after the first call: the lookup is a cached file read keyed on the blueprint
        // reference, and the set is only rebuilt when the projection's bytes actually change.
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
            // ⚠️ A Java blueprint has no file behind it, so there is nothing to poll and nothing
            // that could invalidate. Remembered from the rebuild rather than looked up again: this
            // runs every tick for every entity, and the lookup parses a resource location.
            if (activeSource != null) {
                return;
            }
            // cheap periodic check: was the blueprint asset re-saved? (identity changes on save)
            if (--assetCheckCooldown <= 0) {
                assetCheckCooldown = 60;
                // Both halves are checked, and NEITHER returns early. Saving rebuilds the whole
                // asset tag, so an edit to the pose graph moves the event tag too — an early return
                // on the event check therefore skipped the IR branch every time, and with it the
                // only production call to invalidateIfChanged. The entity would visibly restart
                // (a fresh EntityAnimator resets playheads) while still holding the binding
                // compiled from the previous save: it looks like the edit landed, and it did not.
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
            boolean eventMoved = !java.util.Objects.equals(event, lastLiveEventGraph);
            if (irMoved || eventMoved) {
                rebuild();
            }
        }
    }

    /**
     * The blueprint a <b>subclass</b> runs when the author picked none — how a component says
     * "this one <i>is</i> the knight's animation" instead of leaving it to be chosen.
     *
     * <p>⚠️ Answer with a <b>reference</b>, not a source. A reference is what survives: the
     * component's own type id is already persisted and replicated, so a subclass has identity for
     * free, and a reference on top of that keeps the two things a source cannot have — a shared
     * binding across a crowd ({@code SharedBindings} keys on it, and a source has no name to key
     * on) and an answer that both sides reach independently. Register the graph in
     * {@link BuiltInBlueprints} and name it here.
     *
     * <p>Overridden by anything the author sets on the instance, so a subclass supplies a default
     * rather than a law.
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
        // ⚠️ Dropped here rather than only when the REFERENCE changes. A re-save leaves the
        // reference alone and replaces the asset behind it, which is the whole reason this method
        // runs again — and a cache keyed on the reference would then serve the variables the
        // blueprint had before the author edited them: stale override rows, and stale replicate
        // flags, with nothing to suggest the editor was out of date.
        exposedFor = null;
        exposedTag = null;
        exposedCache = null;
        exposedRecheck = 0; // a rebuild is exactly when the cadence above must not be waited out
        // ⚠️⚠️⚠️ <b>Read back immediately, and here rather than anywhere downstream.</b> Reading the
        // projection is what tells the context which variables the author ticked to replicate, and
        // for a long time the only thing that did it was applyVariableOverrides — which returns
        // early when a component has no overrides, and is not reached at all on a side that builds
        // no graph instance. A SERVER is both of those. It went unnoticed because an untold context
        // used to fall back to "every number goes"; with that fallback removed the same gap means
        // the server ticks the box and sends nothing, and the only witness is a second client.
        // es_mp_sword is exactly that witness: 'B' waits ten seconds for a blade that is out on
        // everybody else's screen. Every early return below is past this line on purpose.
        exposedVariables();
        if (owner == null) {
            dropAnimator();
            return;
        }
        // Java before the library, the way BuiltInPrefabs sits in front of the prefab library: an
        // id the engine or a mod relies on must not be overridable by a file that happened to take
        // the name. An explicit source beats both — that is a host saying "this one, this graph".
        AnimBlueprintSource source =
                explicitSource != null ? explicitSource : BuiltInBlueprints.get(effectiveBlueprintRef());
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
        // a preview compiles its own private variant (the live IR, in-place root motion), so only
        // the plain case may share a binding with every other entity playing the same blueprint
        boolean shareable = liveIr == null && rootMotionOverride == null;
        resolvedSkeletonKey = skeleton.ref();
        AnimGraphBinding binding = shareable
                ? SharedBindings.get(effectiveBlueprintRef(), resolvedSkeletonKey, () -> buildBinding(irTag, rig))
                : buildBinding(irTag, rig);
        if (binding == null) {
            return; // keep the last good instance (Stale); the failure was logged once
        }
        installAnimator(binding, null);
    }

    /**
     * Rebuilds from an {@link AnimBlueprintSource} — a blueprint that is Java rather than an asset.
     *
     * <p>Only the first two steps differ from {@link #rebuild()}: where the compiled graph comes
     * from, and where the Event Graph runner comes from. Everything after that is
     * {@link #installAnimator}, which both paths share <b>because two copies of it would drift</b>
     * — and drift here is a character that animates but does not fire notifies, or whose Inspector
     * shows the previous blueprint's variables.
     */
    private void rebuildFromSource(AnimBlueprintSource source) {
        Skeleton rig = assets().get(ESAssetKinds.SKELETON, skeleton.ref());
        if (rig == null) {
            dropAnimator();
            releaseBones();
            return;
        }
        resolvedSkeletonKey = skeleton.ref();
        // ⚠️⚠️ An EXPLICIT source may never be shared, and the reason is the cache key. A binding is
        // cached under (blueprintRef, skeletonRef), and a source this host handed over directly has
        // nothing to do with that ref — the montage preview's driver leaves it EMPTY, so every such
        // component would key on ("", skel). AnimBindingCache returns a hit without ever calling the
        // supplier, so changing the preview slot would hand back the binding compiled for the
        // PREVIOUS slot: a montage that plays into a slot nothing reads, which is precisely the
        // failure applyPreviewSlot exists to prevent. The same key would also cross the two paths —
        // a component with a blueprint ref that is then given a source would get the ASSET's
        // binding back.
        //
        // A registry source is different and does share: there the ref IS its id, so the key means
        // what it says, and a crowd of entities naming the same built-in is exactly the case worth
        // sharing. (Plus the asset path's own rule: a root-motion override compiles a different
        // graph, so a binding made under one must never reach a crowd playing the other.)
        boolean shareable = rootMotionOverride == null && explicitSource == null;
        AnimGraphBinding binding = shareable
                ? SharedBindings.get(effectiveBlueprintRef(), resolvedSkeletonKey, () -> bindSource(source, rig))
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
            graph = source.compile(rootMotionOverride);
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("java blueprint '{}' failed to build", blueprint.ref(), e);
            return null;
        }
        if (graph == null) {
            return null;
        }
        AnimGraphBinding binding = AnimGraphBinding.bind(graph, rig, libraryResolvers(), blendSpaceResolver());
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
        initializeAnnounced = false;
        layersAnnounced = false;
        animator.instance().setMontagePlayer(montages);
        montages.setNotifySink(animator.instance().notifyDispatcher());
        if (source == null) {
            installEventGraph(binding);
        } else {
            animator.instance().setEventGraph(source.newEventRunner(binding.graph()));
        }
        // the links lived on the OLD instance's node states, and the cached implementations were
        // bound to the old skeleton; both have to be redone against what we just built
        layerInstances.clear();
        layersToInitialize.clear();
        layerIr.clear();
        layersDirty = !linkableLayerRefs().isEmpty();
        poseVersion++;
        bindBones();
        // ⚠️ After the instance exists and before anything reads it. An override is an INITIAL
        // value, not a per-frame clamp — Unreal's AnimNext applies its FVariableOverridesCollection
        // at allocation for the same reason — so the Event Graph and gameplay can move it
        // afterwards, and it costs nothing per frame.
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
     * Lets go of the running instance, ending any state notify the playhead was inside — a window
     * nothing will ever tick again is closed as cut short, not left open (Unreal's
     * {@code UninitializeAnimation} ends them for the same reason).
     */
    private void dropAnimator() {
        EntityAnimator current = animator;
        if (current == null) {
            // ⚠️ Nothing to drop, so nothing to end. This is not a formality: rebuild() calls this
            // on every failed resolve, and a failed resolve is retried on a backoff — so a copy
            // whose blueprint or skeleton it does not have (a client without the rig, which is
            // exactly the shape a replicated montage arrives on) would terminate its montages
            // about once a second. Scripts would hear the attack end and start again, for ever.
            return;
        }
        // ⚠️ The montages go FIRST, while the sink is still live. Ending them closes any open
        // branching-point window through the graph that opened it — a script that heard
        // "notify begin" hears "notify end" and "montage ended", instead of an instance frozen
        // mid-play that nothing will ever advance again. Unreal ends them in
        // UninitializeAnimation for the same reason.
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
        // the same closing: a disabled component's windows will not be ticked again
        EntityAnimator current = animator;
        if (current != null) {
            current.instance().endNotifyStates();
        }
        endTickNotifyStates();
        retireEventGraphs();
        releaseNodes();
        super.onDisable();
    }

    /**
     * Gives the fresh instance its Event Graph.
     *
     * <p><b>Per instance, never shared.</b> The binding is shared across a crowd, but the runner
     * holds this entity's executor — its value slots, its memo generation, its damped values'
     * memory. Sharing one would make a thousand foxes agree on a single smoothed speed.
     *
     * <p>Frozen only off the saved asset: a preview edits the graph it is running, and a frozen
     * graph that gets edited produces wrong answers rather than an error.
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
        if (tag == null) {
            animator.instance().setEventGraph(null);
            return;
        }
        boolean live = liveEventGraph != null;
        // a live document is one graph per open editor, so it is not worth sharing; a saved asset
        // is one graph for the whole crowd, which is what makes the prepared structure shared
        var graph = live
                ? com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs.deserializeStandalone(
                        tag, binding.graph().params())
                : com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs.get(
                        effectiveBlueprintRef(), tag, binding.graph().params());
        animator.instance()
                .setEventGraph(com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution.create(graph, !live));
    }

    /**
     * Builds (or reuses) an instance per layer blueprint and links it into the running graph.
     *
     * <p>Instances are cached by reference for as long as that reference stays in the set, so the
     * frame after a re-link is not spent recompiling. Dropping the ones that left matches Unreal,
     * where unlinking a layer class destroys its linked instance — and it is the honest behaviour:
     * a layer nobody is running is not being updated, so "resuming" it would resume a frozen clock.
     */
    /**
     * @return true when every reference resolved; false leaves {@link #layersDirty} set so the
     *         next pass tries again — an overlay asset that has not finished loading yet must not
     *         be written off forever on the strength of one frame
     */
    private boolean applyLayerLinks() {
        AnimGraphInstance base = instance();
        if (base == null) {
            return false;
        }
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
                impl = buildLayerInstance(ref, skeleton);
                if (impl == null) {
                    complete = false;
                    continue;
                }
                layerInstances.put(ref, impl);
            }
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
                // it works now, so the NEXT failure is news again — a latch that only ever sets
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
     * Drops a cached overlay instance whose asset was re-saved, so the next pass rebuilds it.
     *
     * <p>The base blueprint already gets this treatment; an overlay had no equivalent, so editing
     * a weapon layer and saving changed nothing on any entity already wearing it — the classic
     * "it looks like the edit landed, and it did not".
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
        // Keyed on the CURRENT reference set, not on which of them built successfully. An overlay
        // whose ir failed to compile has no instance, and dropping its tag here would stop us
        // watching it — so fixing the blueprint and saving would change nothing until a restart.
        List<String> refs = linkableLayerRefs();
        layerIr.keySet().removeIf(ref -> !refs.contains(ref));
    }

    @Nullable
    private AnimGraphInstance buildLayerInstance(String ref, Skeleton skeleton) {
        CompoundTag irTag = assets().get(ESAssetKinds.BLUEPRINT_IR, ref);
        if (irTag == null) {
            return null;
        }
        layerIr.put(ref, irTag);
        // Shared like any other binding — a crowd all wearing the same sword compiles it once —
        // EXCEPT under a preview's private settings, which is the same rule the base obeys: the
        // in-place override is baked into the binding, so a shared one would send the overlay
        // travelling across the viewport while the blueprint's own implementation stays put.
        AnimGraphBinding binding = rootMotionOverride == null && liveIr == null
                ? SharedBindings.get(ref, resolvedSkeletonKey, () -> buildLayerBinding(ref, irTag, skeleton))
                : buildLayerBinding(ref, irTag, skeleton);
        if (binding == null) {
            return null;
        }
        AnimGraphInstance impl = binding.newInstance();
        CompoundTag eventTag = assets().get(ESAssetKinds.BLUEPRINT_EVENT_GRAPH, ref);
        if (eventTag != null) {
            // a linked blueprint runs its OWN Event Graph, against its own variable table — that is
            // how a weapon overlay derives its own parameters without the base knowing they exist
            var graph = com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs.get(
                    ref, eventTag, binding.graph().params());
            impl.setEventGraph(com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution.create(graph, true));
        }
        return impl;
    }

    @Nullable
    private AnimGraphBinding buildLayerBinding(String ref, CompoundTag irTag, Skeleton skeleton) {
        try {
            IRGraph layerIrGraph = AnimGraphIRCodec.read(irTag);
            if (rootMotionOverride != null) {
                layerIrGraph = layerIrGraph.withRootMotionMode(rootMotionOverride);
            }
            CompileResult result = AnimGraphCompiler.compile(layerIrGraph);
            if (!result.success()) {
                EntityStudio.LOGGER.warn(
                        "layer overlay '{}' failed to compile: {}",
                        ref,
                        result.report().errors());
                return null;
            }
            AnimGraphBinding binding =
                    AnimGraphBinding.bind(result.graph(), skeleton, libraryResolvers(), blendSpaceResolver());
            for (String diagnostic : binding.diagnostics()) {
                EntityStudio.LOGGER.warn("layer overlay '{}': {}", ref, diagnostic);
            }
            return binding;
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("layer overlay '{}' failed to load", ref, e);
            return null;
        }
    }

    @Nullable
    private AnimGraphBinding buildBinding(CompoundTag irTag, Skeleton skeleton) {
        IRGraph ir;
        CompileResult result;
        try {
            ir = AnimGraphIRCodec.read(irTag);
            if (rootMotionOverride != null) {
                ir = ir.withRootMotionMode(rootMotionOverride);
            }
            // ⚠️ every binding carries the map back to the editor graph — a body in the world can be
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
        AnimGraphBinding binding =
                AnimGraphBinding.bind(result.graph(), skeleton, libraryResolvers(), blendSpaceResolver());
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
     * <b>One row per exposed variable: what this character overrides the blueprint with.</b>
     *
     * <p>This is what makes a blueprint plug-and-play — pick it, then swap the clips and flip the
     * switches it exposes, without opening it.
     *
     * <p>⚠️ Drawn from the <b>asset</b>'s projection rather than from a running graph: an author
     * sets these in the prefab editor, where nothing is playing.
     *
     * <p>The row itself is the type's — {@code ScriptVariableKinds} resolves it through the asset
     * kind's picker or LDLib2's accessor for the Java type. A type nothing has an editor for gets
     * no row rather than a broken one, which is the honest answer and costs nothing to say.
     *
     * <p>⚠️⚠️⚠️ <b>Rebuilt as the blueprint changes, and nothing else could do it.</b> These rows
     * describe a DIFFERENT document — the blueprint — and an author edits that one in another view
     * entirely. Configurators are built once when a thing is selected, so widening a variable to
     * Instance Editable and saving left this list showing the old answer until the author clicked
     * away and back, which reads as the scope not having taken. Nothing in the blueprint editor can
     * fix that from its side: a {@code revalidate()} there rebuilds the blueprint's own panel, not
     * this one. So the group watches the projection it was built from and refills itself.
     */
    private void buildOverrideRows(ConfiguratorGroup father) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.abp.overrides", false);
        int[] shown = {Integer.MIN_VALUE};
        boolean[] attached = {false};
        Runnable sync = () -> {
            // ⚠️⚠️ Asks for the projection rather than waiting to be told about it. The component's
            // own tick re-reads it in a running world, but a component sitting in the prefab editor
            // is not ticking anything — so a listener that only watched the version watched a number
            // that never moved. It is the call that re-reads, and it is throttled inside. ⚠️ Not for
            // one living elsewhere (the server's, in a simulation): its own tick keeps it, and the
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
        // ⚠️ On the FATHER, because the group is not in the tree while the blueprint exposes nothing
        // — and "nothing, then something" is exactly the transition this exists for.
        father.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.TICK, event -> sync.run());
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
     * <b>Which graph, how fast, which overlays, and what gameplay decided.</b>
     *
     * <p>Which blueprint an entity plays is a gameplay decision the server is entitled to make
     * ("this mob is enraged now"), and no client can derive it — so this component is one of the few
     * that declares anything at all. The pose itself is never replicated: every client recomputes it
     * from the same graph and the same context (doc 16 §4).
     *
     * <p>Four values, each sent only when it moves. That is the whole reason this is declared rather
     * than written: gameplay setting one variable used to re-send the blueprint reference, the
     * speed, the overlay list and every other variable — eighty-nine bytes to say four — because the
     * unit of change was the component. The variable table is the one part that cannot be described
     * field by field, since its names come from the blueprint, so it declares itself as one opaque
     * value and is compared by encoding it; if it ever gets hot enough to matter, the answer is to
     * give <i>it</i> a mask, not to make this cheaper.
     *
     * <p>All four persist as well as replicate: a blueprint gameplay chose and a variable it set are
     * decisions the world made, and a world that forgets them reloads a boss in its default pose.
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
                        AnimationBlueprintComponent::readMontages);
    }

    /** The authority's instance ids → this copy's, for the records that played them here. */
    private final transient java.util.Map<Integer, Integer> replicatedMontages = new java.util.HashMap<>();
    /** {@code MontagePlayer.version()} as of the last record written. */
    private transient int publishedMontages = -1;

    private transient int montageKeyframe;
    /**
     * A position keyframe every second while anything plays: the montage's own clock is the
     * tick on both ends, so what travels between changes is only the drift (doc 24 §4.5; GAS
     * writes the position every tick and lets {@code NetUpdateFrequency} thin it).
     */
    private static final int MONTAGE_KEYFRAME_TICKS = 20;

    /** How long the server waits before asking the library again for a skeleton it could not read. */
    private static final int SERVER_RIG_RETRY_TICKS = 200;

    @Nullable
    private transient String serverRigFailedKey;

    private transient int serverRigRetryIn;

    /**
     * The replicated montage record moves every tick a montage plays (its position is in it) but
     * is declared only on a change and on the keyframe — so the audit's "changed without saying
     * so" is expected then, not a missing {@code markStateDirty()}.
     */
    @Override
    public boolean declaresEveryStateChange() {
        return montages.instances().isEmpty();
    }

    /**
     * ⚠️ Writes only. {@code publishedMontages} is advanced by {@link #tickMontages} when it
     * declares the change, not here: this is also how a <b>full</b> snapshot is written — a resync
     * one client asked for, a player starting to track — and had that counted as published, a
     * play that landed in the same tick would have been sent to the asker alone and every other
     * watcher would have waited for the keyframe, or missed a montage shorter than one.
     */
    private void writeMontages(ESStateOut out) {
        MontageReplication.write(montages, out);
    }

    /**
     * Whether this copy is the one that <b>predicts</b> this body's montages — see
     * {@code MontageReplication.apply}.
     *
     * <p>The client that holds the controls: it plays its own montages under a prediction key and
     * the authority echoes that key back, so a record naming a key is a record about a play this
     * copy already made. Every other copy — a watcher, the server — is being told about somebody
     * else's play and has to make it happen.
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
                ref -> com.lowdragmc.entitystudio.runtime.rpc.ESRpc.warnOnce(
                        "montage-rep-missing:" + ref,
                        "a replicated montage names '{}', which this side cannot resolve",
                        ref),
                predictsOwnMontages());
    }

    /**
     * <b>Whether this copy plays the server's montages when the watched bodies' timeline reaches
     * the frame they were said at</b> ({@code ProxyTimeline}) rather than the moment they arrive: a
     * client's copy of a body whose montages it does not play itself.
     *
     * <p>Because the body is drawn there. A watched body is drawn as the server had it a few frames
     * ago ({@code MovementComponent.presentReplicated}); a swing played on arrival would land those
     * frames ahead of the lunge that carries it. Unreal keeps the two together by carrying the
     * montage's state in the movement state an interpolated body is drawn from
     * ({@code FLayeredMove_MontageStateProvider}, {@code CharacterMoverComponent.cpp:235-334}); ours
     * travel in the same message, under the same frame, and are played at it.
     */
    private boolean showsMontagesOnTheTimeline() {
        var level = level();
        return level != null && level.isClientSide() && !predictsOwnMontages();
    }

    @Override
    protected void onStateReceived(long frame) {
        if (montagesRead != null) {
            montagesDue.addLast(new DueMontages(frame, montagesRead));
            montagesRead = null;
        }
    }

    /** Plays the montage records whose frame the timeline has reached — see {@link #showsMontagesOnTheTimeline}. */
    private void playDueMontages() {
        if (montagesDue.isEmpty()) {
            return;
        }
        var level = level();
        var timeline =
                level == null ? null : com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.timelineOf(level);
        long at = timeline == null ? com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline.NONE : timeline.frame();
        while (!montagesDue.isEmpty()) {
            DueMontages due = montagesDue.peekFirst();
            if (at != com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline.NONE && due.frame() > at) {
                return;
            }
            montagesDue.pollFirst();
            applyMontages(due.records());
        }
    }

    /** What a message said about the montages, waiting for its frame to be filed under. */
    @Nullable
    private transient List<MontageReplication.Record> montagesRead;
    /** Montage records waiting for the timeline to reach their frame, oldest first. */
    private final transient java.util.ArrayDeque<DueMontages> montagesDue = new java.util.ArrayDeque<>(2);

    private record DueMontages(long frame, List<MontageReplication.Record> records) {}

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

    /** The context version last declared, so a variable change is one integer comparison. */
    private int publishedVars = -1;

    /**
     * Writes only. ⚠️ This is also the writer for a full snapshot (a player starting to track) and
     * for a save, neither of which is a declaration — so the version is advanced where the change
     * is declared, in {@link #updateTick}, not here. Advancing it here let a snapshot taken between
     * a script's write and the next tick swallow the declaration: the value reached the newcomer
     * and every existing watcher waited for the audit. {@link #writeMontages} has the same note.
     */
    /**
     * The overrides — <b>saved, not replicated</b> (see {@link #setVariable}). Written even when empty,
     * so a nested prefab's override of one variable is not an override of the whole map.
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
     * ⚠️ Cleared here rather than in {@link #deserializeAdditionalNBT}: the parser only calls that
     * when the key is present, and a save with no overrides has none — so an undo back to "nothing
     * overridden" has to clear what is there, or the values would survive their own removal.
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
     * Notices a variable somebody set through {@link #animContext()}.
     *
     * <p>The context is handed out mutable — gameplay writes into it by name — so there is nothing
     * to hook. It counts its own writes instead, and this compares the count.
     *
     * <p>Every tick, with no interval: a variable somebody set is a thing to tell clients about now,
     * and a component that noticed it three seconds later would look like network latency.
     *
     * <p>⚠️ <b>The graph itself is not advanced here.</b> That is {@link #advance(float)}, driven by
     * the display's clock in {@link #updateFrame} — including the layer-asset
     * re-checks it does on its own counters, which are counted in <i>calls</i> and belong to that
     * clock. {@link #setTickInterval} is the simulation's and would be the wrong instrument for them.
     *
     * <p><b>The montages, on a server, are</b> — see {@link #tickMontages}: a server has no frame,
     * and a montage is the one animation whose clock the other side has to agree with.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        playEventGraphs();
        playDueMontages();
        tickMontages(deltaSeconds);
        // ⚠️⚠️⚠️ <b>This is how the SERVER learns which variables replicate, and it needs its own
        // way.</b> Everywhere else the projection is read off the back of resolving a blueprint —
        // and {@code resolve()} is driven by the client's animator, which a server does not have.
        // So a server held an empty set for ever and sent nothing, while the value sat in its
        // context and every client computed a default. It was invisible until the "untold means
        // every number goes" fallback was removed, and then visible only to a SECOND client:
        // es_mp_sword's watcher reads Armed = 0 while the driver reads 1.
        //
        // ⚠️ Cheap: the lookup is a cached file read keyed on the blueprint reference and the set is
        // rebuilt only when the projection's bytes change.
        exposedVariables();
        int version = vars.version();
        if (version != publishedVars) {
            publishedVars = version;
            markStateDirty();
        }
    }

    /**
     * Evaluates the graph for the frame the display just spent. <b>Client only.</b>
     *
     * <p>This used to be {@code BlueprintAnimator}: a client-side singleton keeping a weakly-keyed
     * table of {@code System.nanoTime()} baselines plus the timeline epoch each one was taken at, so
     * it could tell a real elapsed frame from a pause and from a scrub. The frame driver measures the
     * frame once for everybody now — and vanilla clamps a stalled one for us — so the baseline, the
     * epoch it was stamped with and the hand-rolled 0.25 s ceiling all went with it.
     *
     * <p>⚠️ <b>A paused blueprint still advances by zero rather than not advancing.</b> That is not
     * pedantry: advancing by zero maintains the layer links and re-poses, which is what keeps a
     * paused preview showing the pose it is paused on. It also still costs what a pose costs, so it
     * is measured — a scene full of paused subjects that reported as free is how the profiler lied
     * once already.
     *
     * <p>⚠️ <b>This is only the render-thread half, and on its own it produces no pose.</b> It decides
     * what this frame will be — the step, whether to evaluate at all, how far to interpolate — and
     * runs the parts that cannot leave this thread. {@link #evaluateFrame()} does the rest, and the
     * driver may run it on a worker or skip straight past it.
     *
     * <p><b>A caller holding this component and wanting a pose out of it wants {@link #advance}</b>,
     * which is both halves. Two scenarios called this one and read the pose immediately after,
     * because before the split it was the whole thing — and got the previous frame's pose with
     * nothing to say so.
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
        prepareFrame(running ? deltaSeconds : 0f, tree == null || !updateRateOptimization ? null : tree.updateRate());
        preUpdateAnimDynamics(running ? deltaSeconds : 0f);
        StudioProfiler.endPrepare(started);
    }

    /**
     * <b>Unreal's {@code PreUpdate}</b>: the one thing a bone controller cannot read for itself.
     *
     * <p>A physics chain simulates in the rig's own frame, so it has to be told what that frame is
     * doing in the world — and the rig's world matrix and the entity's gravity are game-thread
     * values that the graph's evaluation, which runs on a worker, may not touch. This is the whole
     * of the split, and it is why {@code AnimDynamicsNode} has two entry points rather than one.
     *
     * <p>⚠️⚠️ Measured from <b>this component's own object</b>, which is the space the model pose is
     * in — and not from the rig's root bone, which is one level down and is where the import's scale
     * lives. Both are defensible read as English and only one is right: the solver works in the model
     * pose's space, and {@code ModelPose.computeFrom} already composes the root joint's bind scale
     * into it. Measure from the bone and that factor is counted twice — the chain is handed a pose in
     * blocks and told a block is forty units, so the links are simulated forty times too fat and land
     * nowhere near the bones they are written back to.
     */
    private void preUpdateAnimDynamics(float deltaSeconds) {
        var instance = instance();
        if (instance == null) {
            return;
        }
        ESObject rig = poseRoot();
        if (rig == null) {
            return;
        }
        PrefabInstance tree = tree();
        net.minecraft.world.entity.Entity host = tree == null ? null : tree.host();
        // the rig's place in its prefab — Unreal's Actor space, which a chain simulating in
        // "Actor" space keeps and which "World" space strips the entity's part off with
        animDynamicsModelToActor.set(rig.transform().localToWorld());
        if (tree == null || tree.level() == null) {
            // a document or a preview: in no level, so the rig's own space is the only frame there
            // is — and whatever moves it (a root motion preview) moves it per frame, so the frame IS
            // the motion sample
            animDynamicsMatrix.set(animDynamicsModelToActor);
        } else {
            // on an entity, or where a tree put in the level by itself stands — which, with no entity to
            // move per tick, is moved when it is moved: its frame is its motion sample, as a preview's is
            tree.hostToWorld(animDynamicsMatrix, FrameTime.partialTicks());
            animDynamicsMatrix.mul(animDynamicsModelToActor);
        }
        // every skeletal control that reads or writes in World space reads this — Unreal's
        // GetComponentTransform(), cached for the worker by the game thread
        instance.setRigToWorld(animDynamicsMatrix);
        preUpdateRigidBodies(instance, tree, host, deltaSeconds);
        if (instance.animDynamicsNodes().isEmpty()) {
            return;
        }
        float gravity = gravityOf(tree);
        if (host == null) {
            for (var chain : instance.animDynamicsNodes()) {
                chain.preUpdate(instance, animDynamicsMatrix, animDynamicsModelToActor, gravity);
                if (deltaSeconds > 0f) {
                    chain.sampleMotion(instance, animDynamicsMatrix, animDynamicsModelToActor, deltaSeconds);
                }
            }
            return;
        }
        for (var chain : instance.animDynamicsNodes()) {
            chain.preUpdate(instance, animDynamicsMatrix, animDynamicsModelToActor, gravity);
        }
        // ⚠️⚠️ The MOTION is sampled once a tick, from the tick's own transform, and not from the
        // interpolated one the frame above just used. An entity moves per tick; between ticks the
        // renderer draws a straight line from where it was to where it is. Differentiating that line
        // per frame finds no acceleration at all inside a tick and the whole tick's change of speed
        // squeezed into one frame at its end — a blow that scales with the frame rate, which is the
        // one thing secondary motion must not do. A fox walking at a perfectly steady pace was being
        // told, every tick, that it had just accelerated at several g. See AnimDynamicsSim.sampleMotion.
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
        tree.hostToWorld(animDynamicsTickMatrix, 1f);
        animDynamicsTickMatrix.mul(animDynamicsModelToActor);
        for (var chain : instance.animDynamicsNodes()) {
            chain.sampleMotion(instance, animDynamicsTickMatrix, animDynamicsModelToActor, elapsed * TICK_SECONDS);
        }
    }

    /**
     * The preview's ground: the floor line at y = 0 every viewport draws. The editor's Floor switch
     * and its stairs (doc 36 §6 I5) replace this with the terrain the author chose.
     */
    private static final com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe PREVIEW_GROUND =
            com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe.flat(0f);

    private transient com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe groundProbe;
    /** What {@link #groundProbe} was made for: the entity, or — for a tree put in the level by itself — the level. */
    private transient Object groundProbeHost;
    /** What a graph with no entity under it stands on — the editor's Floor switch, or the plain floor line. */
    private transient java.util.function.Supplier<com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe>
            previewGround = () -> PREVIEW_GROUND;

    /**
     * The ground a preview's Foot Placement probes, read every update — the ABP editor hands in
     * its View menu's Floor ({@code PreviewFloor.probe}), so switching it off takes the ground away
     * under the feet the next frame.
     */
    public void setPreviewGround(
            java.util.function.Supplier<com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe> ground) {
        this.previewGround = ground == null ? () -> PREVIEW_GROUND : ground;
    }

    /**
     * What Foot Placement reads the ground through — see {@code GroundProbe}. A block probe on a
     * <b>client</b> level only: the server's chunk source cannot be read off its thread without
     * parking the caller on it, and a server-side graph has no feet to place anyway. One probe per
     * host, kept, so re-binding every update allocates nothing.
     */
    private com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe groundProbeFor(
            @org.jetbrains.annotations.Nullable PrefabInstance tree) {
        var level = tree == null ? null : tree.level();
        if (level == null) {
            return previewGround.get();
        }
        if (!level.isClientSide) {
            return com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe.NONE;
        }
        net.minecraft.world.entity.Entity host = tree.host();
        Object by = host != null ? host : level;
        if (groundProbeHost != by || groundProbe == null) {
            groundProbeHost = by;
            // with no entity under it, it stands where its tree was put
            groundProbe = host != null
                    ? new com.lowdragmc.entitystudio.runtime.collision.BlockColumnProbe(host)
                    : new com.lowdragmc.entitystudio.runtime.collision.BlockColumnProbe(
                            level, () -> tree.levelOrigin(1f));
        }
        return groundProbe;
    }

    /**
     * <b>The Rigid Body nodes' game-thread half</b> — Unreal's {@code FAnimNode_RigidBody::PreUpdate} (doc 56 §18), for
     * the running graph and its layers: the asset each simulates (its own, else this pose source's), where the rig is —
     * from a whole block near it, as a float far out is centimetres off — gravity and the world's clock, and once a tick
     * where the rig was at the tick, which is what the simulation space's moving is measured from.
     */
    private void preUpdateRigidBodies(
            AnimGraphInstance instance,
            @Nullable PrefabInstance tree,
            @Nullable net.minecraft.world.entity.Entity host,
            float deltaSeconds) {
        // this frame's radial pushes, taken whether or not a node is here to use them (Unreal resets them every tick)
        rigidBodyRadial = radialForNodes(tree);
        var nodes = instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode.class);
        boolean any = !nodes.isEmpty();
        for (AnimGraphInstance layer : instance.linkedInstances()) {
            any |= !layer.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode.class)
                    .isEmpty();
        }
        if (!any) {
            return;
        }
        // ⚠️ Clients only (doc 56 §18.4): a server poses a body for its colliders while a move plays, and in a single
        // player game it shares the client's installed solver — unfed, a node passes its pose through and makes nothing
        if (tree != null && tree.level() != null && !tree.level().isClientSide) {
            return;
        }
        // switched off — on this body (Unreal's bDisableRigidBodyAnimNode) or on this machine (p.RigidBodyNode): the
        // animation passes through and the physics is let go
        if (!allowsRigidBodyAnimNode()
                || !com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver.Provider.enabled()) {
            forEachRigidBody(instance, com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode::disable);
            return;
        }
        boolean inLevel = tree != null && tree.level() != null;
        boolean sample;
        double sampleTime;
        if (inLevel) {
            net.minecraft.world.phys.Vec3 origin = tree.levelOrigin(FrameTime.partialTicks());
            rigidBodyAnchor.set(Math.floor(origin.x), Math.floor(origin.y), Math.floor(origin.z));
            tree.hostToWorld(
                            rigidBodyMatrix,
                            FrameTime.partialTicks(),
                            rigidBodyAnchor.x,
                            rigidBodyAnchor.y,
                            rigidBodyAnchor.z)
                    .mul(animDynamicsModelToActor);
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
            net.minecraft.world.phys.Vec3 at = tree.levelOrigin(1f);
            rigidBodySampleAnchor.set(Math.floor(at.x), Math.floor(at.y), Math.floor(at.z));
            tree.hostToWorld(
                            rigidBodySampleMatrix,
                            1f,
                            rigidBodySampleAnchor.x,
                            rigidBodySampleAnchor.y,
                            rigidBodySampleAnchor.z)
                    .mul(animDynamicsModelToActor);
            // Unreal's ResetDynamics(TeleportPhysics) comes with the teleport; Minecraft's say nothing, so a tick's
            // move further than a dash is one
            jumped = rigidBodyLastSample != null
                    && rigidBodyLastSample.distanceToSqr(at) > TELEPORT_DISTANCE * TELEPORT_DISTANCE;
            rigidBodyLastSample = at;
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
        rigidBodyGravity.set(0f, -gravityOf(tree), 0f);
        rigidBodyFrameSeconds = deltaSeconds;
        feedRigidBodies(instance, sample, sampleTime, jumped);
        for (AnimGraphInstance layer : instance.linkedInstances()) {
            feedRigidBodies(layer, sample, sampleTime, jumped);
        }
    }

    /** Blocks a host moves in one tick past which it is taken to have been teleported. */
    private static final double TELEPORT_DISTANCE = 8.0;

    /**
     * Resets the physics of this body's Rigid Body nodes at their next evaluation — Unreal's
     * {@code ResetAnimInstanceDynamics}: after moving the body somewhere by hand, so what hangs off it is not dragged
     * across the gap.
     *
     * @param type TeleportPhysics carries the bodies along with the body as they hang now; ResetPhysics puts them back
     *             to the animation, still
     */
    @com.lowdragmc.entitystudio.core.script.ScriptCallable(category = "es_physics")
    public void resetAnimInstanceDynamics(
            com.lowdragmc.entitystudio.core.animgraph.control.RigidBodyTeleportType type) {
        AnimGraphInstance instance = instance();
        if (instance != null) {
            forEachRigidBody(instance, (node, at) -> node.resetDynamics(at, type));
        }
    }

    /**
     * Keeps the pose as it is drawn now under a name, for this blueprint's Pose Snapshot nodes of that name — Unreal's
     * {@code SavePoseSnapshot}: a body that lay as a ragdoll keeps where it lies, and its getting up blends out of it.
     * One per name; saving again replaces it.
     *
     * @param snapshotName the name the Pose Snapshot node reads
     */
    @com.lowdragmc.entitystudio.core.script.ScriptCallable(category = "es_animation")
    public void savePoseSnapshot(String snapshotName) {
        AnimGraphInstance instance = instance();
        com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot snapshot = snapshotPose();
        if (instance != null && snapshot.isValid()) {
            instance.savePoseSnapshot(snapshot.named(snapshotName == null ? "" : snapshotName));
        }
    }

    /** Every Rigid Body node of the running graph and its linked layers, with the instance it runs in. */
    private static void forEachRigidBody(
            AnimGraphInstance instance,
            java.util.function.BiConsumer<
                            com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode, AnimGraphInstance>
                    action) {
        for (var node : instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode.class)) {
            action.accept(node, instance);
        }
        for (AnimGraphInstance layer : instance.linkedInstances()) {
            for (var node : layer.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode.class)) {
                action.accept(node, layer);
            }
        }
    }

    private void feedRigidBodies(AnimGraphInstance instance, boolean sample, double sampleTime, boolean jumped) {
        for (var node : instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode.class)) {
            if (jumped) {
                node.teleported(instance);
            }
            // Unreal's GetPhysicsAssetToBeUsed: the node's own, else the mesh's when it says so
            String ref = node.overrideAssetRef(instance);
            com.lowdragmc.entitystudio.core.physics.PhysicsAsset asset = !ref.isEmpty()
                    ? assets().get(ESAssetKinds.PHYSICS_ASSET, ref)
                    : node.settings().defaultToSkeletalMeshPhysicsAsset
                                    && !physicsAssetRef().isEmpty()
                            ? assets().get(
                                            ESAssetKinds.PHYSICS_ASSET,
                                            physicsAssetRef().ref())
                            : null;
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
            net.minecraft.world.entity.Entity host = tree == null ? null : tree.host();
            node.gatherWorld(
                    instance,
                    tree == null ? null : tree.level(),
                    host,
                    FrameTime.partialTicks(),
                    rigidBodyFrameSeconds);
        }
    }

    /** This frame's radial pushes on this body, as a Rigid Body node takes them: the last tick's and this one's. */
    private java.util.List<com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver.RadialForce>
            radialForNodes(@Nullable PrefabInstance tree) {
        net.minecraft.world.level.Level level = tree == null ? null : tree.level();
        java.util.List<RadialPush> pushes = takePendingRadialForces();
        if (pushes.isEmpty() || level == null) {
            return java.util.List.of();
        }
        long now = level.getGameTime();
        double time = FrameTime.worldSeconds();
        java.util.List<com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver.RadialForce> forces =
                new java.util.ArrayList<>();
        for (RadialPush push : pushes) {
            // asked for while nothing drew it: stale by now, as Unreal's would have been reset
            if (now - push.tick() <= 1) {
                forces.add(new com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver.RadialForce(
                        push.origin().x(),
                        push.origin().y(),
                        push.origin().z(),
                        push.radius(),
                        push.strength(),
                        push.falloff()
                                == com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent.Falloff.LINEAR,
                        push.ignoreMass(),
                        push.impulse(),
                        time));
            }
        }
        return forces;
    }

    /** An asset's physical materials by reference, looked up once per asset object (a re-save is a new one). */
    private java.util.Map<String, com.lowdragmc.entitystudio.core.physics.PhysicalMaterial> materialsOf(
            @Nullable com.lowdragmc.entitystudio.core.physics.PhysicsAsset asset) {
        if (asset == null) {
            return java.util.Map.of();
        }
        var known = rigidBodyMaterials.get(asset);
        if (known != null) {
            return known;
        }
        var found = new java.util.HashMap<String, com.lowdragmc.entitystudio.core.physics.PhysicalMaterial>();
        for (var body : asset.bodies) {
            String ref = body.physicalMaterial;
            if (ref != null && !ref.isEmpty() && !found.containsKey(ref)) {
                var material = assets().get(ESAssetKinds.PHYSICAL_MATERIAL, ref);
                if (material != null) {
                    found.put(ref, material);
                }
            }
        }
        if (rigidBodyMaterials.size() > 8) {
            rigidBodyMaterials.clear(); // re-saved assets are new objects: the old ones go
        }
        var materials = java.util.Map.copyOf(found);
        rigidBodyMaterials.put(asset, materials);
        return materials;
    }

    private final transient org.joml.Vector3d rigidBodyAnchor = new org.joml.Vector3d();
    private final transient org.joml.Matrix4f rigidBodyMatrix = new org.joml.Matrix4f();
    private final transient org.joml.Vector3d rigidBodySampleAnchor = new org.joml.Vector3d();
    private final transient org.joml.Matrix4f rigidBodySampleMatrix = new org.joml.Matrix4f();
    private final transient org.joml.Vector3f rigidBodyGravity = new org.joml.Vector3f();
    /** Unreal's {@code WorldTimeSeconds}: the world's clock in a level, a preview's own off it */
    private transient double rigidBodyTime;

    private transient float rigidBodyFrameSeconds;
    private transient java.util.List<com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver.RadialForce>
            rigidBodyRadial = java.util.List.of();
    private transient int rigidBodySampledTick = Integer.MIN_VALUE;
    /** The host mover's teleport count as last seen; MIN_VALUE before it has been */
    private transient int rigidBodyTeleports = Integer.MIN_VALUE;

    @Nullable
    private transient net.minecraft.world.phys.Vec3 rigidBodyLastSample;
    /** By asset object, its physical materials by reference */
    private final transient java.util.Map<
                    com.lowdragmc.entitystudio.core.physics.PhysicsAsset,
                    java.util.Map<String, com.lowdragmc.entitystudio.core.physics.PhysicalMaterial>>
            rigidBodyMaterials = new java.util.IdentityHashMap<>();

    private static final float TICK_SECONDS = 1f / 20f;
    private final transient org.joml.Matrix4f animDynamicsMatrix = new org.joml.Matrix4f();
    private final transient org.joml.Matrix4f animDynamicsTickMatrix = new org.joml.Matrix4f();
    private final transient org.joml.Matrix4f animDynamicsModelToActor = new org.joml.Matrix4f();
    /** The host tick the chains last sampled their motion at; −1 until they have. */
    private transient int animDynamicsSampledTick = -1;

    /**
     * The gravity of the world this rig is in, per second squared.
     *
     * <p>⚠️ {@code getGravity()} is per tick per tick, hence the two twenties — the same conversion
     * {@code MoveEnvSampler} does. Unreal's default is 980 cm/s² and does not transfer; 32 is
     * Minecraft's own, and is what a document with no entity gets.
     */
    private static float gravityOf(@Nullable PrefabInstance tree) {
        net.minecraft.world.entity.Entity host = tree == null ? null : tree.host();
        if (host instanceof net.minecraft.world.entity.LivingEntity living) {
            float g = (float) (living.getGravity() * 20.0 * 20.0);
            if (Float.isFinite(g) && g > 0f) {
                return g;
            }
        }
        return 32f;
    }
}
