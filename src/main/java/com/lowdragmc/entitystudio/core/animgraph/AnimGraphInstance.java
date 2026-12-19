package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe;
import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunction;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.nodes.*;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.notify.NamedNotifyTarget;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyDispatcher;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyQueue;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.PosePool;
import com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The mutable evaluation state of one bound graph, in the role of Unreal's {@code UAnimInstance}. Entirely
 * clock-driven from outside: the host feeds {@link #update} a delta and pulls the pose with {@link #evaluate}.
 *
 * <p>Per frame: {@code update(dt)} → {@code evaluate(out)} → {@code dispatchNotifies(dt)}, the last on the game thread
 * once the first two have been joined. The notify queue and the state-change buffer are both cleared at the start of
 * each update.
 */
public final class AnimGraphInstance implements NamedNotifyTarget {
    private final AnimGraphBinding binding;
    private final AnimNode root;
    private final Object[] nodeStates;
    private final float[] params;
    /**
     * The values of this graph's {@link com.lowdragmc.entitystudio.core.animgraph.ir.VarType#isReference() reference}
     * variables — the lane beside the parameter block (design doc 14 §7.4). Zero-length for a blueprint that declares
     * none. Never serialized and never replicated from here: an asset variable starts at the library path its author
     * picked (see the constructor), and the runtime kinds hold a live object on this side of the network, put there by
     * whoever decides what this graph is about.
     */
    private final Object[] refs;

    private final float[] exprRegs;
    /** Rule-graph context: [0] = state time, [1] = playback ratio. Written by the state machine. */
    public final float[] exprCtx = new float[2];

    /** While a transition rule is asked: seconds the machine has been in the rule's source state. */
    public float ruleStateTime() {
        return exprCtx[0];
    }

    /** While a transition rule is asked: how far the source state's most relevant player is through its clip, 0–1. */
    public float rulePlaybackRatio() {
        return exprCtx[1];
    }
    /**
     * What this graph is running for — passed to every {@link NativeFunction} it calls. {@code Object} because
     * {@code core} may not name it (design doc 01 §3). The animation component sets it to the {@code ESObject} it is
     * on; an editor preview may leave it null, which every host function has to tolerate.
     */
    @Nullable
    private Object host;

    /** See {@link #setMovementSource}. */
    @Nullable
    private Object movementSource;
    /**
     * The screen-size tier the host is being evaluated at — what a skeletal control's LOD threshold is compared
     * against. 0 is the biggest on screen, and the editor preview; see
     * {@link com.lowdragmc.entitystudio.core.animgraph.control.SkeletalControlAlpha#lodThreshold}.
     */
    private int lodLevel;
    /**
     * The rig's matrix into the level, entity and all — Unreal's {@code GetComponentTransform()}, which its controls
     * read for {@code WorldSpace} and the editor's gizmos read to draw where a bone is. Written by the host on the game
     * thread before the frame ({@link #setRigToWorld}), read on whichever thread evaluates; identity for a graph
     * nothing has placed in a level.
     */
    private final Matrix4f rigToWorld = new Matrix4f();
    /**
     * What Foot Placement asks about the ground — Unreal's world trace and the movement component's floor, behind one
     * interface the host implements ({@link #setGroundProbe}): the block column under a foot in a level, a flat plane
     * in a preview, nothing for a graph nobody placed. Read on whichever thread evaluates; see {@code GroundProbe} for
     * what that demands of it.
     */
    private GroundProbe groundProbe = GroundProbe.NONE;

    /**
     * What derives this graph's parameters each update, or null when the blueprint has no Event Graph. Installed by
     * the host, because {@code core} cannot name what implements it (see {@link EventGraphRunner}).
     */
    @Nullable
    private EventGraphRunner eventGraph;

    private final PosePool pool;
    /** State-machine enter/exit events, for the host to drain. See {@link GraphEvent}. */
    private final List<GraphEvent> events = new ArrayList<>();
    /**
     * What this update's players crossed, filled during the tree walk on whatever thread it runs on, and delivered by
     * {@link #dispatchNotifies} on the game thread. See {@link NotifyQueue} for why the two are separate.
     */
    private final NotifyQueue notifyQueue = new NotifyQueue();
    /**
     * Where the crossings go: the one table of open windows, per instance like Unreal's, and the calls on the notifies
     * themselves. This instance is its {@link NamedNotifyTarget} (the {@code UAnimInstance} a named notify reaches),
     * and its host, montage player and environment are handed on as they arrive.
     */
    private final NotifyDispatcher notifyDispatcher = new NotifyDispatcher(new NotifyEnvironment());

    @Nullable
    private MontagePlayer montages;

    /** The main blueprint's montages and its root motion mode, for a Slot set to read them; null when it is this. */
    @Nullable
    private MontagePlayer mainMontages;

    private RootMotionMode mainRootMotionMode = RootMotionMode.DEFAULT;
    /**
     * This frame's named curve values, indexed by {@link #curveNames} — Unreal's {@code FBlendedCurve}, flattened into
     * an array because the names are known at bind time.
     *
     * <p>A weighted sum, and not an approximation: Unreal's N-way {@code BlendCurves} is {@code Override(first, w0)}
     * then {@code Accumulate(rest, wi)}, where {@code Accumulate} is a union by name with
     * {@code value += other * weight} ({@code AnimationRuntime.cpp:230-241}, {@code AnimCurveTypes.h:817-829,
     * 919-932}). Starting from zero and adding {@code w × v} for every player that ran is exactly that, including for
     * a curve only one input has, which contributes {@code v × w} rather than its full value.
     * Cleared at the start of every update, as {@link #rootMotion} is.
     */
    private float[] curveValues;
    /**
     * {@link #curveValues} as the previous update finished them — what Unreal's {@code UAnimInstance::GetCurveValue}
     * answers to a node mid-update, since the proxy's curves are filled by the evaluation before. Kept for a reader
     * that runs before the branch carrying its curve: a Two Way Blend's {@code Curve} alpha, read before either of its
     * poses updates.
     */
    private float[] previousCurveValues;
    /**
     * How many shares {@link #curveValues} holds for each curve this update. A curve nothing played has no value this
     * frame, and a sum cannot tell that from a value of nothing; a reader that minds the difference (a rig told which
     * of its curves the animation supplies) asks this.
     */
    private int[] curveShares;
    /**
     * What the nodes that work curves out while the pose is evaluated (a Control Rig) changed each curve by at the last
     * evaluation: this graph's own nodes, a layer keeps its own.
     *
     * <p>Curves are summed while the graph updates, and such a node only has its answer later, once it has the pose.
     * It writes the table then ({@link #workCurve}), in the order the nodes evaluate: a node further on reads what
     * the one before it made of a curve, the last to write one has it, and whatever reads curves once the pose is
     * out reads this frame's. Unreal's curves travel with the pose and come to the same.
     *
     * <p>What is kept here is for the time until the next evaluation. As an update closes, the differences go back
     * on the players' new sum, so a reader in that update, and a frame that updates without evaluating, find the
     * curve held where the nodes left it; as the next evaluation begins they come off again, and the nodes start from
     * what the players have. A node that has stopped writing a curve therefore lets go of it by itself.
     */
    private float[] curveWorked;
    /** The shares {@link #workCurve} has added to {@link #curveShares} since the last update. */
    private int[] curveWorkedShares;

    private boolean curvesWorked;
    /** The graph this one is a layer of: what this graph's nodes make of a curve is made of it there too. */
    @Nullable
    private AnimGraphInstance layerOf;
    /**
     * The names behind {@link #curveValues}, seeded from the binding and grown on demand. Growth stops a name from
     * being silently dropped: a linked layer hands its curves up to this graph, and a reader may ask for a name before
     * any clip carrying it is bound. A fixed table would answer both with 0, with no way to tell "nothing wrote it"
     * from "never heard of it". Growth happens once per distinct name per entity, never in the steady state.
     */
    private String[] curveNames;

    private int curveCount;
    // pose caches (Save/Use Cached Pose): lazily evaluated once per frame; the update gate is
    // the max weight of LAST frame's users (one-frame lag, design doc 06 §5.11)
    private final LocalPose[] cachePoses;
    private final boolean[] cacheEvaluated;
    private final float[] cacheLastMax;
    private final float[] cacheThisMax;
    /**
     * Per-node update weights for tooling, indexed by {@link AnimNode#debugSlot()}. Null while nothing debugs this
     * instance ({@link #acquireDebug}), so a graph running in the game allocates and records nothing.
     */
    private float[] debugWeights;
    /** Per-node update weights by state slot — one per compiled copy, unlike {@link #debugWeights}. */
    private float[] debugNodeWeights;
    /** How many tools are debugging this instance — an editor preview, debugger tabs. */
    private int debugUsers;
    /**
     * Root motion accumulated this frame: {@code [dx, dy, dz, dyaw]}, already weighted.
     *
     * <p>Blending needs no cooperation from the blend nodes: the weight {@code update} hands a player is its effective
     * contribution to the final pose, so summing {@code weight × delta} over the players that ran is the same weighted
     * average the poses get, and a branch pruned below {@link AnimNode#RELEVANCY_EPS} never runs, so it contributes
     * nothing without a special case. Cleared at the start of every update; the host drains it after.
     *
     * <p>Filled under every {@link RootMotionMode}, as Unreal's root motion attribute is: the mode decides whether the
     * host gets it ({@link #drivenRootMotion}), not whether the nodes that warp the pose by it can read it
     * ({@link #peekRootMotion}).
     */
    private final float[] rootMotion = new float[4];
    /**
     * The share of {@link #rootMotion} the owner takes ({@link #consumeRootMotion}): what players added under a mode
     * that drives it, warped with it. Decided per instance as it is added, so a linked layer's travel goes by the
     * layer's own mode however the graph that linked it is set.
     */
    private final float[] drivenRootMotion = new float[4];
    /**
     * Sync groups (design doc 06 §7): where each group's leader stands in its own cycle, normalized. Taken from the
     * leader after it advances ({@link #reportSyncCandidate}, adopted in {@link #endSyncFrame}), never pushed onto it:
     * the leader runs on its own clock as Unreal's does, and when the lead changes the group re-anchors to wherever the
     * new leader stands, so no leader jumps.
     *
     * <p>Carried forward at the leader's rate when a frame begins, and the followers line up to that: the update is a
     * recursive walk that can reach a follower before its leader, and reading the leader's playhead mid-walk would make
     * the result depend on graph topology (Unreal sorts its tick records so the leader ticks first, which a fixed
     * topology cannot). The cost is a frame's lag when the leader's rate changes, made up the frame after.
     */
    private final float[] syncPhase;

    /** This frame's step for a phase-synced follower, as a fraction of the leader's cycle. */
    private final float[] syncPhaseDelta;
    /**
     * How far the leader has moved that the phase-synced followers have not, as a fraction of its cycle: a mispredicted
     * step is made up on the next one instead of staying as an offset. Negative while they are ahead, and then they
     * wait rather than step back.
     */
    private final float[] syncOwed;

    private final float[] syncLeaderDuration;
    private final float[] syncBestWeight;
    private final float[] syncNextDuration;
    /** The winning candidate's position and step after this frame's advance: what the group takes from it. */
    private final float[] syncNextPhase;

    private final float[] syncNextStep;
    /**
     * The member leading each group, and next frame's candidate: the identity it reported and checks itself against
     * ({@link #leadsSyncGroup}). Its per-instance state, not its node, which every instance of the graph shares.
     */
    private final Object[] syncLeader;

    private final Object[] syncNextLeader;
    /**
     * The clip the current leader of each group is playing, and next frame's candidate — the marker half of
     * {@link #syncLeaderDuration}, adopted at the same moment by the same rule. With {@link #syncPhase} it lets any
     * member ask for the leader's marker position at any point in the walk and get the same answer.
     */
    private final Clip[] syncLeaderClip;

    private final Clip[] syncNextClip;
    /**
     * Whether each group's leader plays backwards, and next frame's candidate. The followers go its way, as Unreal's
     * take the leader's position: a follower held to its own direction under a reversing leader waits until the
     * leader is half a cycle off, then jumps.
     */
    private final boolean[] syncBackwards;

    private final boolean[] syncNextBackwards;

    AnimGraphInstance(AnimGraphBinding binding) {
        this.binding = binding;
        notifyDispatcher.setNamedTarget(this);
        CompiledAnimGraph graph = binding.graph();
        this.root = graph.mainRoot();
        this.nodeStates = new Object[graph.stateSlotCount()];
        ParameterTable table = graph.params();
        this.params = new float[table.slotCount()];
        for (int slot = 0; slot < params.length; slot++) {
            params[slot] = table.slotDefault(slot);
        }
        this.refs = table.refCount() == 0 ? EMPTY_REFS : new Object[table.refCount()];
        // seeded like the float block: an asset variable's default is authored in the blackboard,
        // and a lane that started empty left a Clip variable wired into a Sequence Player posing
        // nothing until somebody wrote it by hand
        for (int lane = 0; lane < refs.length; lane++) {
            refs[lane] = table.refDefault(lane);
        }
        this.curveCount = binding.curveCount();
        this.curveNames = new String[curveCount];
        for (int i = 0; i < curveCount; i++) {
            curveNames[i] = binding.curveName(i);
        }
        this.curveValues = new float[curveCount];
        this.previousCurveValues = new float[curveCount];
        this.curveShares = new int[curveCount];
        this.curveWorked = new float[curveCount];
        this.curveWorkedShares = new int[curveCount];
        this.exprRegs = new float[graph.maxExprRegs()];
        this.pool = new PosePool(binding.skeleton().jointCount());
        // group count is read off the compiled tree too (see countSyncGroups): the tree cannot
        // disagree with itself
        int groups = countSyncGroups(graph);
        this.syncPhase = new float[groups];
        this.syncPhaseDelta = new float[groups];
        this.syncOwed = new float[groups];
        this.syncLeaderDuration = new float[groups];
        this.syncBestWeight = new float[groups];
        this.syncNextDuration = new float[groups];
        this.syncNextPhase = new float[groups];
        this.syncNextStep = new float[groups];
        this.syncLeader = new Object[groups];
        this.syncNextLeader = new Object[groups];
        this.syncLeaderClip = new Clip[groups];
        this.syncNextClip = new Clip[groups];
        this.syncBackwards = new boolean[groups];
        this.syncNextBackwards = new boolean[groups];
        int cacheCount = graph.cacheCount();
        this.cachePoses = new LocalPose[cacheCount];
        this.cacheEvaluated = new boolean[cacheCount];
        this.cacheLastMax = new float[cacheCount];
        this.cacheThisMax = new float[cacheCount];
        for (int i = 0; i < cacheCount; i++) {
            cachePoses[i] = new LocalPose(binding.skeleton().jointCount());
            graph.cache(i).root().allocateStates(this, binding);
        }
        // every root, not just Main: a layer's state slots live in this same array, whether the
        // layer is reached from our own call site or evaluated for a blueprint that linked to us
        for (AnimNode graphRoot : graph.roots()) {
            graphRoot.allocateStates(this, binding);
        }
        resetToInitial();
    }

    public AnimGraphBinding binding() {
        return binding;
    }

    public PosePool pool() {
        return pool;
    }

    // ---- debug weights (the data-flow overlay, in the editor and the debugger)

    /**
     * Starts recording per-node weights for one more tool — Unreal's {@code bIsBeingDebugged}: the tables are on every
     * compiled graph, but only an instance somebody is looking at pays for filling them.
     *
     * <p>Counted, because two tools can look at one body (a debugger window each) and the first to stop must not
     * switch the other off. Pair every call with {@link #releaseDebug}.
     *
     * <p>Between frames, on the render thread: the workers that record are not running then.
     */
    public void acquireDebug() {
        if (debugUsers++ == 0) {
            debugNodeWeights = new float[binding.graph().stateSlotCount()];
            debugWeights = new float[binding.graph().debugSlotCount()];
        }
    }

    /** One tool has stopped looking; the last one to stop ends the recording. */
    public void releaseDebug() {
        if (debugUsers > 0 && --debugUsers == 0) {
            debugWeights = null;
            debugNodeWeights = null;
        }
    }

    public boolean isDebugEnabled() {
        return debugWeights != null;
    }

    /**
     * Records a node's update weight this frame: into its editor element's slot, which every copy of the element
     * shares (the hottest wins), and, for a node with state of its own, into its state slot, so a tool can tell the
     * copy that ran from the frozen one.
     */
    public void recordDebugWeight(int slot, int nodeStateSlot, float weight) {
        float[] weights = debugWeights;
        if (weights != null && slot >= 0 && slot < weights.length && weight > weights[slot]) {
            weights[slot] = weight;
        }
        float[] nodeWeights = debugNodeWeights;
        if (nodeWeights != null
                && nodeStateSlot >= 0
                && nodeStateSlot < nodeWeights.length
                && weight > nodeWeights[nodeStateSlot]) {
            nodeWeights[nodeStateSlot] = weight;
        }
    }

    /**
     * The weight this very node — this copy, of an element compiled more than once — was updated with this
     * frame, or {@code 0} when it did not run (or nothing debugs this instance, or it keeps no state).
     */
    public float debugWeightOf(AnimNode node) {
        float[] nodeWeights = debugNodeWeights;
        int slot = node.stateSlot();
        return nodeWeights == null || slot < 0 || slot >= nodeWeights.length ? 0f : nodeWeights[slot];
    }

    /**
     * The weight the node in that slot was last updated with, or {@code 0} when it was pruned this frame (or debug is
     * off). Slots come from {@link CompiledAnimGraph#debugSlot}.
     */
    public float debugWeight(int slot) {
        float[] weights = debugWeights;
        return weights == null || slot < 0 || slot >= weights.length ? 0f : weights[slot];
    }

    /**
     * Every physics-bone node in this graph, collected once. For the frame's game-thread half, which hands each the
     * rig's world matrix before the graph is evaluated ({@code AnimDynamicsNode.preUpdate}), and the editor's gizmo,
     * which draws where the solver put the bones. Cached because the first runs every frame, and a subtree walk per
     * frame per chain is the kind of cost that never shows up in a profile as itself.
     */
    public List<AnimDynamicsNode> animDynamicsNodes() {
        if (animDynamicsNodes == null) {
            var found = new ArrayList<AnimDynamicsNode>();
            for (AnimNode graphRoot : binding.graph().allRoots()) {
                graphRoot.visitSubtree(node -> {
                    if (node instanceof AnimDynamicsNode chain) {
                        found.add(chain);
                    }
                });
            }
            animDynamicsNodes = List.copyOf(found);
        }
        return animDynamicsNodes;
    }

    @Nullable
    private List<AnimDynamicsNode> animDynamicsNodes;

    /**
     * Lets go of what this instance's nodes hold outside the heap — the Rigid Body nodes' physics worlds (doc 56 §18).
     * Called by whoever drops the instance or switches it off; a node that runs again makes its world again. The
     * linked layers' are their own instances' to let go.
     */
    public void releaseNodes() {
        for (var node : nodesOf(RigidBodyNode.class)) {
            node.release(this);
        }
    }

    /**
     * Every node of one type in this graph, collected once per type and kept — for the editor's gizmos and readouts
     * (an Observe Bone's triad), which ask every frame and must not walk the tree to answer.
     *
     * <p>This instance's graph only, not the linked layers': a layer is its own instance with its own answer, and
     * whoever draws for both asks both ({@link #linkedInstances()}).
     */
    @SuppressWarnings("unchecked")
    public <T extends AnimNode> List<T> nodesOf(Class<T> type) {
        List<?> cached = nodesByType.get(type);
        if (cached == null) {
            List<T> found = new ArrayList<>();
            for (AnimNode root : binding.graph().allRoots()) {
                root.visitSubtree(node -> {
                    if (type.isInstance(node)) {
                        found.add(type.cast(node));
                    }
                });
            }
            cached = List.copyOf(found);
            nodesByType.put(type, cached);
        }
        return (List<T>) cached;
    }

    private final Map<Class<?>, List<?>> nodesByType = new HashMap<>();

    /**
     * The first Blend Space node in the graph, for tooling that wants to look inside one — the blend space editor's
     * preview, whose synthesized blueprint holds exactly one.
     */
    @Nullable
    public BlendSpaceNode debugFindBlendSpaceNode() {
        var found = new BlendSpaceNode[1];
        for (AnimNode graphRoot : binding.graph().allRoots()) {
            graphRoot.visitSubtree(node -> {
                if (found[0] == null && node instanceof BlendSpaceNode blendSpace) {
                    found[0] = blendSpace;
                }
            });
        }
        return found[0];
    }

    /**
     * The name of the state the first state machine in this graph is in, or {@code ""} when there is none — for the
     * ordinary case of one locomotion machine; {@link #activeStateNames()} answers for a graph with several.
     *
     * <p>What an assertion about animation should ask. Comparing poses instead asserts that two clips differ, and an
     * idle and a crouch-idle can agree closely enough to pass while the machine is in the wrong state.
     */
    public String activeStateName() {
        var found = new StateMachineNode[1];
        for (AnimNode graphRoot : binding.graph().allRoots()) {
            graphRoot.visitSubtree(node -> {
                if (found[0] == null && node instanceof StateMachineNode machine) {
                    found[0] = machine;
                }
            });
        }
        return found[0] == null ? "" : found[0].activeStateName(this);
    }

    /**
     * The state every state machine that ran this frame is in, in tree order — for a graph with several (a sheathed
     * and an armed locomotion picked by a blend).
     *
     * <p>Only the machines the blend reached. A machine on the side a blend is not showing is not updated and still
     * holds the state it was frozen in, so listing every machine would say "armed" of a sheathed body forever. Empty
     * before the first frame, and when there is none.
     *
     * <p>Across every subtree that runs, pose caches included: a locomotion cached to be read twice (as a layered
     * blend's base and as an upper-body slot's source) is still the machine playing.
     */
    public List<String> activeStateNames() {
        List<String> names = new ArrayList<>();
        for (AnimNode graphRoot : binding.graph().allRoots()) {
            graphRoot.visitSubtree(node -> {
                if (node instanceof StateMachineNode machine && machine.updatedThisFrame(this)) {
                    names.add(machine.activeStateName(this));
                }
            });
        }
        return names;
    }

    /** Frames begun so far — what "this frame" means to anything that stamps itself with it. */
    public int frame() {
        return frame;
    }

    private int frame;

    // ---- sync groups (design doc 06 §7)

    private static int countSyncGroups(CompiledAnimGraph graph) {
        // Both, and the larger wins. The compiled table is what a link matches names against, but
        // the tree is what will run — the reason AnimGraphBinding finds blend spaces by walking too.
        int[] max = {graph.syncGroupCount() - 1};
        for (AnimNode root : graph.allRoots()) {
            root.visitSubtree(node -> {
                if (node instanceof PhasedPlayer player) {
                    max[0] = Math.max(max[0], player.syncGroup());
                }
            });
        }
        return max[0] + 1;
    }

    /**
     * How far a phase-synced follower moves this frame, as a fraction of a cycle: the leader's expected step plus
     * whatever it moved last frame beyond its expected one. Members advance their own playhead by this × their own
     * duration, a step rather than a position so the exit-time and event windows keep working, locked to the leader's
     * rate. Never against the leader's direction ({@link #syncPlaysBackwards}): negative only while it plays backwards.
     *
     * @return the delta, or {@code NaN} when the group has no rate yet (first frame: run free)
     */
    public float syncPhaseDelta(int group) {
        int hosted = hostSyncGroup(group);
        if (hosted >= 0) {
            return syncHost.syncPhaseDelta(hosted);
        }
        return syncLeaderDuration[group] <= 1e-6f ? Float.NaN : syncPhaseDelta[group];
    }

    /** Whether the group's leader plays backwards: the way its followers go, whatever their own play rates say. */
    public boolean syncPlaysBackwards(int group) {
        int hosted = hostSyncGroup(group);
        if (hosted >= 0) {
            return syncHost.syncPlaysBackwards(hosted);
        }
        return group >= 0 && group < syncBackwards.length && syncBackwards[group];
    }

    /**
     * A leader candidate offers itself for next frame's lead, after its own advance this frame.
     *
     * @param member    what the candidate recognises itself by in {@link #leadsSyncGroup}: its per-instance state
     * @param duration  its natural cycle length ({@link PhasedPlayer#naturalDuration}), which sets the group's rate
     *                  while it leads
     * @param backwards whether its play rate is negative
     * @param clip      what it is playing, so the group can read the leader's sync markers. Null from a candidate with
     *                  no single clip (a blend space plays several, and none of their markers is the group's). Such a
     *                  candidate can still lead; the group falls back to phase sync under it.
     * @param position  where it now stands in its own cycle, normalized: the group's position if it wins
     * @param step      how far it moved this frame, normalized and signed; what the phase followers are owed if it
     *                  keeps the lead
     */
    public void reportSyncCandidate(
            int group,
            Object member,
            float weight,
            float duration,
            boolean backwards,
            @Nullable Clip clip,
            float position,
            float step) {
        int hosted = hostSyncGroup(group);
        if (hosted >= 0) {
            syncHost.reportSyncCandidate(hosted, member, weight, duration, backwards, clip, position, step);
            return;
        }
        if (weight > syncBestWeight[group] && duration > 1e-6f) {
            syncBestWeight[group] = weight;
            syncNextLeader[group] = member;
            syncNextDuration[group] = duration;
            syncNextBackwards[group] = backwards;
            syncNextClip[group] = clip;
            syncNextPhase[group] = position;
            syncNextStep[group] = step;
        }
    }

    /**
     * Whether {@code member} leads {@code group} this frame. The leader advances on its own clock and the group follows
     * it; everybody else follows the group.
     */
    public boolean leadsSyncGroup(int group, Object member) {
        int hosted = hostSyncGroup(group);
        if (hosted >= 0) {
            return syncHost.leadsSyncGroup(hosted, member);
        }
        return group >= 0 && group < syncLeader.length && syncLeader[group] == member;
    }

    /**
     * Where the group's leader is, as a marker position — or {@link MarkerSync#NONE} when this group is not
     * marker-synced this frame.
     *
     * <p>Read off the group's copy of the leader's playhead and the clip it adopted last frame, so the answer does not
     * depend on whether the leader's node has been walked yet (see {@link #syncPhase}; Unreal sorts its tick records to
     * put the leader first, {@code FAnimGroupInstance::GroupLeaderIndex}).
     *
     * <p>Marker sync is opt-in by data: a group whose leader's clip carries no markers gets {@code NONE}, and every
     * member runs on phase until somebody marks a clip up.
     */
    public MarkerSync.Position syncMarkerPosition(int group) {
        int hosted = hostSyncGroup(group);
        if (hosted >= 0) {
            return syncHost.syncMarkerPosition(hosted);
        }
        if (group < 0 || group >= syncLeaderClip.length) {
            return MarkerSync.NONE;
        }
        var leader = syncLeaderClip[group];
        float duration = syncLeaderDuration[group];
        if (leader == null || leader.syncMarkerCount() == 0 || duration <= 1e-6f) {
            return MarkerSync.NONE;
        }
        // the leader's own playhead, in its own clip's seconds, where beginSyncFrame expects it after this frame's step
        return MarkerSync.positionAt(leader, leader.normalizeTime(syncPhase[group] * leader.duration()));
    }

    /**
     * Where one of this instance's sync groups lives when it is running as somebody's linked layer, or {@code -1} when
     * it owns the group itself.
     *
     * <p>Sync group indices are handed out per compile, so a weapon layer in its own blueprint cannot name the host's
     * "Locomotion" group by number. Without this redirect a linked layer would keep a private phase, and the arms and
     * the legs would each cycle correctly and disagree with each other. Names are all two separately compiled
     * blueprints share, so names are what the link matches on.
     */
    private int hostSyncGroup(int group) {
        int[] map = syncHostGroups;
        return syncHost == null || map == null || group < 0 || group >= map.length ? -1 : map[group];
    }

    private void beginSyncFrame(float dt) {
        for (int g = 0; g < syncPhase.length; g++) {
            float duration = syncLeaderDuration[g];
            Clip leaderClip = syncLeaderClip[g];
            boolean backwards = syncBackwards[g];
            float expected = duration > 1e-6f ? (backwards ? -dt : dt) / duration : 0f;
            float phase = syncPhase[g] + expected;
            syncPhase[g] =
                    leaderClip == null || leaderClip.loop() ? wrapPhase(phase) : Math.max(0f, Math.min(phase, 1f));
            float delta = syncOwed[g] + expected;
            syncPhaseDelta[g] = backwards ? Math.min(0f, delta) : Math.max(0f, delta);
            syncOwed[g] -= syncPhaseDelta[g];
            syncBestWeight[g] = -1f;
            // nobody relevant: the same leader, taken to have moved as expected
            syncNextLeader[g] = syncLeader[g];
            syncNextDuration[g] = duration;
            syncNextBackwards[g] = backwards;
            syncNextClip[g] = leaderClip;
            syncNextPhase[g] = syncPhase[g];
            syncNextStep[g] = expected;
        }
    }

    private void endSyncFrame() {
        for (int g = 0; g < syncPhase.length; g++) {
            // a new leader keeps its own position and the group re-anchors to it; what the phase followers were owed
            // by the old one is dropped, so they carry on from where they are at the new rate
            syncOwed[g] = syncNextLeader[g] == syncLeader[g] ? syncOwed[g] + syncNextStep[g] : 0f;
            syncLeader[g] = syncNextLeader[g];
            syncLeaderDuration[g] = syncNextDuration[g];
            syncBackwards[g] = syncNextBackwards[g];
            syncLeaderClip[g] = syncNextClip[g];
            syncPhase[g] = syncNextPhase[g];
        }
    }

    private static float wrapPhase(float phase) {
        float p = phase % 1f;
        return p < 0 ? p + 1f : p;
    }

    // ---- root motion (design doc 05 §4)

    /** The mode every player in this graph obeys — blueprint-level, fixed at compile time. */
    public RootMotionMode rootMotionMode() {
        return binding.graph().rootMotionMode();
    }

    /**
     * Holds every graph-played clip's root on the spot, whatever the mode and the clip's Enable Root Motion: an editor
     * preview playing in place. Not the mode, which stays the blueprint's, so what the graph extracts and hands on is
     * what it would be in the game; only the pose stops showing the travel. A linked layer follows the graph that
     * links it.
     */
    public void setRootsHeldInPlace(boolean held) {
        rootsHeldInPlace = held;
    }

    /** Whether {@link #setRootsHeldInPlace} holds this graph's roots, here or in the graph it is a layer of. */
    public boolean rootsHeldInPlace() {
        return rootsHeldInPlace || layerOf != null && layerOf.rootsHeldInPlace();
    }

    /**
     * Whether a graph-played clip's travel stays out of its pose: taken by the mode
     * ({@link RootMotionMode#takesOutOfPose}) or held by a preview ({@link #setRootsHeldInPlace}).
     */
    public boolean travelHeldOutOfPose(boolean enableRootMotion) {
        return rootsHeldInPlace() || rootMotionMode().takesOutOfPose(enableRootMotion);
    }

    private boolean rootsHeldInPlace;

    /**
     * Adds one player's contribution, pre-scaled by the weight it was updated with — to what the warping nodes read
     * whatever the mode, and to what the owner takes only under a mode that drives it: this instance's own, which for
     * a linked layer is the layer's, as Unreal consumes each linked instance by its own mode.
     */
    public void accumulateRootMotion(float weight, float dx, float dy, float dz, float dyaw) {
        rootMotion[0] += dx * weight;
        rootMotion[1] += dy * weight;
        rootMotion[2] += dz * weight;
        rootMotion[3] += dyaw * weight;
        if (rootMotionMode().drivesOwner()) {
            drivenRootMotion[0] += dx * weight;
            drivenRootMotion[1] += dy * weight;
            drivenRootMotion[2] += dz * weight;
            drivenRootMotion[3] += dyaw * weight;
        }
    }

    /**
     * Hands out the root motion of the last update into {@code dest} ({@code [dx, dy, dz, dyaw]}) and clears it, so a
     * host that skips a frame cannot apply the same displacement twice.
     *
     * <p>Only what was added under a mode that drives the owner ({@link #drivenRootMotion}). The players add their
     * travel to the graph whatever the mode, as Unreal's root motion attribute does: the warping nodes read that
     * ({@link #peekRootMotion}) under every mode, and only this decides whether the body moves by it.
     *
     * @return true when there was anything to apply
     */
    public boolean consumeRootMotion(float[] dest) {
        boolean any = false;
        for (int i = 0; i < 4; i++) {
            dest[i] = drivenRootMotion[i];
            any |= dest[i] != 0f;
            rootMotion[i] = 0f;
            drivenRootMotion[i] = 0f;
        }
        return any;
    }

    /**
     * The root motion of the last update, without clearing it — for a node that reads it during evaluation (Foot
     * Placement's foot speed, Unreal's {@code RootMotionTransformDelta} attribute) before the host consumes it.
     */
    public void peekRootMotion(float[] dest) {
        System.arraycopy(rootMotion, 0, dest, 0, 4);
    }

    /**
     * Turns {@code before} — what {@link #peekRootMotion} read before a branch updated — into what that branch added
     * since, at full weight: the growth over {@code weight}, the weight the branch was updated with. Zero for a branch
     * updated at no weight, which added nothing.
     */
    public void rootMotionSince(float[] before, float weight) {
        for (int i = 0; i < 4; i++) {
            before[i] = weight > AnimNode.RELEVANCY_EPS ? (rootMotion[i] - before[i]) / weight : 0f;
        }
    }

    /**
     * The root motion of the last update multiplied by {@code factor} — Unreal's
     * {@code RootMotionProvider::OverrideRootMotion} as Stride Warping uses it: a node that made the feet cover more
     * ground has to say so, or the body and the feet disagree by exactly the amount it warped.
     *
     * <p>Only the translation: Unreal scales the delta's translation and leaves its rotation (the yaw here) alone.
     */
    public void scaleRootMotion(float factor) {
        scaleTranslation(rootMotion, factor);
        scaleTranslation(drivenRootMotion, factor);
    }

    /**
     * What the update has summed so far, both halves (what the warping nodes read, then what the owner takes), into
     * the first eight of {@code dest} — the mark {@link #weighRootMotionSince} scales from.
     */
    public void markRootMotion(float[] dest) {
        System.arraycopy(rootMotion, 0, dest, 0, 4);
        System.arraycopy(drivenRootMotion, 0, dest, 4, 4);
    }

    /**
     * Scales what was added since {@code mark} by {@code factor}, translation and yaw alike — Unreal's root motion
     * weight modifier ({@code FractionalWeightAndRootMotion}), applied after the branch updated rather than handed down
     * to it. A linked layer's root motion arrives when its frame closes, outside the mark, and is not scaled.
     */
    public void weighRootMotionSince(float[] mark, float factor) {
        if (factor == 1f) {
            return;
        }
        for (int i = 0; i < 4; i++) {
            rootMotion[i] = mark[i] + (rootMotion[i] - mark[i]) * factor;
            drivenRootMotion[i] = mark[i + 4] + (drivenRootMotion[i] - mark[i + 4]) * factor;
        }
    }

    private static void scaleTranslation(float[] motion, float factor) {
        motion[0] *= factor;
        motion[1] *= factor;
        motion[2] *= factor;
    }

    /**
     * The root motion of the last update turned about {@code axis} by {@code radians} — the other half of
     * {@code RootMotionProvider::OverrideRootMotion}, as Orientation Warping uses it. A node that turned the feet onto
     * a new direction has to turn the travel with them, or the body walks where the animation was going while the legs
     * point where the player is going.
     *
     * <p>Only the translation, as Unreal ({@code RootMotionTransformDelta.SetTranslation(...)}) leaves the delta's
     * rotation alone. The yaw here is that rotation, and turning it as well would double the animation's own turn.
     */
    public void rotateRootMotion(Vector3fc axis, float radians) {
        if (radians == 0f) {
            return;
        }
        rotateTranslation(rootMotion, axis, radians);
        rotateTranslation(drivenRootMotion, axis, radians);
    }

    private static void rotateTranslation(float[] motion, Vector3fc axis, float radians) {
        // Rodrigues by hand rather than a JOML call on a temporary: per-frame evaluation allocates
        // nothing (doc 08 §6)
        float x = motion[0];
        float y = motion[1];
        float z = motion[2];
        float kx = axis.x();
        float ky = axis.y();
        float kz = axis.z();
        float cos = (float) Math.cos(radians);
        float sin = (float) Math.sin(radians);
        float dot = kx * x + ky * y + kz * z;
        float oneMinusCos = 1f - cos;
        motion[0] = x * cos + (ky * z - kz * y) * sin + kx * dot * oneMinusCos;
        motion[1] = y * cos + (kz * x - kx * z) * sin + ky * dot * oneMinusCos;
        motion[2] = z * cos + (kx * y - ky * x) * sin + kz * dot * oneMinusCos;
    }

    /**
     * Opt-in stopwatch for the Event Graph alone. Here rather than in the client profiler because the Event Graph runs
     * inside {@link #update}, so timing from outside would only measure both halves together. Off by default: a
     * static boolean read, no allocation, no per-instance state.
     */
    private static volatile boolean profileEventGraph;
    /** 1 = every update. See {@link #setEventUpdateInterval}. */
    private int eventUpdateInterval = 1;

    private int eventUpdateCountdown;
    /** Time owed to the Event Graph since it last ran — never dropped, only deferred. */
    private float eventPendingDt;

    private static final AtomicLong EVENT_GRAPH_NANOS = new AtomicLong();

    /**
     * Run the Event Graph once every N updates instead of every one — Unreal's Update Rate Optimization, applied to the
     * half of the work that tolerates it.
     *
     * <p>Safe because our stateful nodes take dt: {@code Interp To} eases by {@code clamp(rate × dt)}, so ten updates
     * a second with a tenth of a second each converge on the same curve as sixty with a sixtieth, as long as the
     * accumulated delta is passed through rather than dropped.
     *
     * <p>The mechanism is here, the policy is not: what counts as "far enough away to run at 10Hz" depends on the game,
     * so the host decides, and a host that decides nothing keeps every entity at 1.
     */
    public void setEventUpdateInterval(int updatesPerRun) {
        this.eventUpdateInterval = Math.max(1, updatesPerRun);
    }

    public int eventUpdateInterval() {
        return eventUpdateInterval;
    }

    public static void setProfileEventGraph(boolean enabled) {
        profileEventGraph = enabled;
    }

    /** Nanoseconds spent in Event Graphs since the last call, and resets the counter. */
    public static long takeEventGraphNanos() {
        return EVENT_GRAPH_NANOS.getAndSet(0L);
    }

    /** Advances the graph: event graph, time, weights, transitions, value pins, event collection. */
    public void update(float dt) {
        beginFrame(dt);
        root.update(this, 1f, dt);
        endFrame();
    }

    /**
     * Set by {@link #runEventGraphs} and consumed by the next {@link #beginFrame}, so a step whose Event Graph was run
     * ahead of the tree walk does not run it twice.
     */
    private boolean eventGraphRanAhead;

    /**
     * Runs this graph's Event Graph, and every linked layer's, ahead of the tree walk that would otherwise do it;
     * {@link #update} then skips that step for the same {@code dt}. Optional: {@link #update} alone runs the Event
     * Graph first, inside it.
     *
     * <p>So the tree walk can leave the render thread when the Event Graph may not — one that has not run and sealed
     * yet, or holds a node that may not leave the game thread ({@link #eventGraphsReadyForWorker}). KilaGraph resolves
     * a graph's structure lazily into a {@code PreparedGraph} that is shared by every executor over that graph and can
     * grow during a run until it is sealed ({@code PreparedGraph.node} → {@code admit}). Unreal's
     * {@code BlueprintUpdateAnimation} is always on the game thread and the node tree goes to a worker through a proxy;
     * here a graph of thread-safe nodes goes along with the tree — our own step, doc 47 §12.
     */
    public void runEventGraphs(float dt) {
        tickEventGraph(dt);
        eventGraphRanAhead = true;
        for (AnimGraphInstance linked : linkedInstances) {
            linked.runEventGraphs(dt);
        }
    }

    /** This instance's Event Graph runner, or null when the blueprint carries none. */
    @Nullable
    public EventGraphRunner eventGraph() {
        return eventGraph;
    }

    /**
     * Whether every Event Graph in this tree says it can run on a worker ({@link EventGraphRunner#readyForWorker()}).
     *
     * <p>All or nothing: a base graph and the layers linked into it update as one tree, in one order, and running some
     * ahead on the render thread and some inside the tree walk would have an overlay read the base's parameters from
     * the wrong side of its update. So one unready runner keeps the whole tree on the render thread, which costs a
     * frame of the saving and cannot cost correctness.
     *
     * <p>Asked every frame rather than cached: readiness can move in either direction (an asset is re-saved, a seal is
     * breached), and a cache here would be a second thing to invalidate.
     */
    public boolean eventGraphsReadyForWorker() {
        if (eventGraph != null && !eventGraph.readyForWorker()) {
            return false;
        }
        for (AnimGraphInstance linked : linkedInstances) {
            if (!linked.eventGraphsReadyForWorker()) {
                return false;
            }
        }
        return true;
    }

    /**
     * First in the frame, and here rather than something callers must remember: a variable the Event Graph computes
     * has to be the value this same update reads, or the character reacts a frame late to everything it derives.
     */
    private void tickEventGraph(float dt) {
        eventPendingDt += dt;
        if (--eventUpdateCountdown > 0) {
            return;
        }
        eventUpdateCountdown = eventUpdateInterval;
        float owed = eventPendingDt;
        eventPendingDt = 0f;
        if (eventGraph == null) {
            return;
        }
        if (profileEventGraph) {
            long started = System.nanoTime();
            eventGraph.run(this, owed);
            EVENT_GRAPH_NANOS.addAndGet(System.nanoTime() - started);
        } else {
            eventGraph.run(this, owed);
        }
    }

    /**
     * Everything an update does around the tree walk itself. Split out because an instance running as somebody's
     * linked layer needs all of it (its own Event Graph, sync frame, pose caches) but must not have its Main root
     * walked: the host decides which of its roots run, and Main is not one of them.
     */
    private void beginFrame(float dt) {
        frame++;
        if (eventGraphRanAhead) {
            eventGraphRanAhead = false; // this step's Event Graph already ran — see runEventGraphs
        } else {
            tickEventGraph(dt);
        }
        events.clear();
        // What the previous update queued is gone here whether or not anybody dispatched it. The
        // host dispatches between the join and the next update (dispatchNotifies); a host that
        // never does loses one update's notifies rather than accumulating them forever.
        notifyQueue.reset();
        updatedLayerRootCount = 0;
        Arrays.fill(rootMotion, 0f);
        Arrays.fill(drivenRootMotion, 0f);
        System.arraycopy(curveValues, 0, previousCurveValues, 0, curveCount);
        Arrays.fill(curveValues, 0, curveCount, 0f);
        Arrays.fill(curveShares, 0, curveCount, 0);
        Arrays.fill(curveWorkedShares, 0, curveCount, 0);
        // pruned branches are simply never recorded, so the arrays have to start from zero. Read once
        // into a local: a tool switching debugging off nulls the field, and two reads could straddle it
        float[] weights = debugWeights;
        if (weights != null) {
            Arrays.fill(weights, 0f);
        }
        float[] nodeWeights = debugNodeWeights;
        if (nodeWeights != null) {
            Arrays.fill(nodeWeights, 0f);
        }
        beginSyncFrame(dt);
        // Linked layers open their frame before any of our tree walks into them, which means
        // before the pose caches too: a Linked Anim Layer node may sit inside a Save Cached Pose
        // subtree, which the loop below advances. Opened afterwards, the layer's frame would clear
        // the root motion and events that update had just produced (it would animate but never
        // travel or fire a notify), and its Event Graph would not have run yet.
        for (AnimGraphInstance linked : linkedInstances) {
            linked.beginLinkedFrame(dt, this);
        }
        // caches update ahead of the main tree, gated by last frame's user weights
        CompiledAnimGraph graph = binding.graph();
        for (int i = 0; i < cachePoses.length; i++) {
            cacheLastMax[i] = cacheThisMax[i];
            cacheThisMax[i] = 0f;
            cacheEvaluated[i] = false;
            if (cacheLastMax[i] >= AnimNode.RELEVANCY_EPS) {
                graph.cache(i).root().update(this, cacheLastMax[i], dt);
            }
        }
    }

    private void endFrame() {
        endSyncFrame();
        for (AnimGraphInstance linked : linkedInstances) {
            linked.endLinkedFrame(this);
        }
        // last, and before a layer hands its table up (endLinkedFrame): see curveWorked
        if (curvesWorked) {
            for (int i = 0; i < curveCount; i++) {
                curveValues[i] += curveWorked[i];
            }
        }
    }

    /** Produces the final local pose. {@code out} must be sized to the bound skeleton. */
    public void evaluate(LocalPose out) {
        takeBackWorkedCurves();
        root.evaluate(this, out);
        if (pool.outstanding() != 0) {
            throw new IllegalStateException("pose pool imbalance after evaluate: " + pool.outstanding());
        }
    }

    /** Resets everything to initial state (players to start, state machines to entry). */
    public void resetToInitial() {
        // a window the playhead was inside is cut short, not left open across a rewind
        endNotifyStates();
        Arrays.fill(syncPhase, 0f);
        Arrays.fill(syncOwed, 0f);
        Arrays.fill(syncLeaderDuration, 0f);
        Arrays.fill(syncLeader, null);
        Arrays.fill(syncBackwards, false);
        // nor do the curves of before the rewind reach its first update (a Blend's Curve alpha reads the previous
        // one), as Unreal's proxy drops its curves on Uninitialize
        Arrays.fill(curveValues, 0, curveCount, 0f);
        Arrays.fill(curveShares, 0, curveCount, 0);
        Arrays.fill(curveWorked, 0, curveCount, 0f);
        Arrays.fill(curveWorkedShares, 0, curveCount, 0);
        curvesWorked = false;
        Arrays.fill(previousCurveValues, 0, curveCount, 0f);
        CompiledAnimGraph graph = binding.graph();
        for (int i = 0; i < cachePoses.length; i++) {
            cacheLastMax[i] = 0f;
            cacheThisMax[i] = 0f;
            cacheEvaluated[i] = false;
            graph.cache(i).root().initializeSubtree(this);
        }
        for (AnimNode graphRoot : graph.roots()) {
            graphRoot.initializeSubtree(this);
        }
        // a linked implementation is part of what this graph is playing, so "back to the start"
        // means all of it (else Stop rewinds the locomotion and leaves the weapon layer mid-swing).
        // Safe to recurse: linkLayers refuses a link that would close a cycle.
        for (AnimGraphInstance linked : linkedInstances) {
            linked.resetToInitial();
        }
    }

    // ---- animation layers (design doc 06 §5.15)

    /**
     * The instances implementing one or more of this graph's layers. Rebuilt whenever a link changes, never per frame,
     * although every frame opens and closes theirs: the set rarely changes.
     */
    private List<AnimGraphInstance> linkedInstances = List.of();
    /** Guards a diamond (two call sites, one implementation) against opening the frame twice. */
    private boolean linkedFrameOpen;
    /** Whose sync groups we share while running as a linked layer. */
    @Nullable
    private AnimGraphInstance syncHost;
    /** Our sync group index → the host's index for the group of the same name, or -1. */
    @Nullable
    private int[] syncHostGroups;
    /**
     * The call whose inputs this graph's Input Pose nodes read now, or {@code null} outside one. One reference, not one
     * per layer: each call site swaps itself in and puts back what it replaced, so nested calls unwind as a stack (see
     * {@link LayerInputPoseNode}).
     */
    @Nullable
    private LinkedAnimLayerNode.Call layerCall;

    /** Layer roots already advanced this frame — see {@link #updateLayerRoot}. */
    private String[] updatedLayerRoots = new String[0];

    private int updatedLayerRootCount;

    /** A layer root of this graph by name, or {@code null} — Main is never a layer. */
    @Nullable
    public AnimNode layerRoot(String layerName) {
        return CompiledAnimGraph.MAIN_ROOT.equals(layerName)
                ? null
                : binding.graph().root(layerName);
    }

    /**
     * Whether this graph declares that layer with exactly that input pose signature, and fills it. The rule for a
     * signature lives on {@link com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer} only, so the two cannot disagree
     * about what "same signature" means. A layer whose Output Pose has nothing wired to it is declared but empty — one
     * of an interface the author has not filled — and linking leaves the call site to whatever ran it, rather than
     * putting the reference pose there. Empty compiles to the reference pose standing in (AnimGraphCompiler's
     * {@code poseInput}), which no node an author wires produces.
     *
     * @implNote The emptiness is Unreal's {@code FAnimBlueprintFunction::bImplemented}: the function's root has no
     *           linked input ({@code AnimBlueprintGeneratedClass.cpp}), and {@code LinkAnimClassLayers} skips it.
     */
    public boolean implementsLayer(String layerName, String[] inputNames) {
        var declared = binding.graph().layer(layerName);
        return declared != null
                && declared.matches(IRLayer.of(layerName, inputNames))
                && !(binding.graph().root(layerName) instanceof OutputPoseNode out
                        && (out.input() == null || out.input() instanceof BindPoseNode));
    }

    /**
     * Advances one of this graph's layer roots on behalf of the blueprint that linked to it.
     *
     * <p>At most once per frame per root, however many call sites point at it. A linked implementation has one root
     * for a layer (unlike the Self path, where each call site gets its own inlined body), so two call sites would
     * otherwise advance one playhead by twice the delta, fire its notifies twice and double its root motion: a layer
     * that plays at 1× until linked and then at 2×.
     *
     * @return whether the root ran now: false when this graph has no such layer or another call site ran it already
     */
    public boolean updateLayerRoot(String layerName, float weight, float dt) {
        AnimNode layer = layerRoot(layerName);
        if (layer == null || !markLayerRootUpdated(layerName)) {
            return false;
        }
        layer.update(this, weight, dt);
        return true;
    }

    /** @return false when this root has already run this frame. Linear scan: layers are few. */
    private boolean markLayerRootUpdated(String layerName) {
        for (int i = 0; i < updatedLayerRootCount; i++) {
            if (updatedLayerRoots[i].equals(layerName)) {
                return false;
            }
        }
        if (updatedLayerRootCount == updatedLayerRoots.length) {
            updatedLayerRoots = Arrays.copyOf(updatedLayerRoots, Math.max(4, updatedLayerRootCount * 2));
        }
        updatedLayerRoots[updatedLayerRootCount++] = layerName;
        return true;
    }

    /**
     * Points every {@code Linked Anim Layer} call site in this graph that {@code impl} implements at {@code impl} —
     * Unreal's {@code Link Anim Class Layers}. {@code null} sends them all back to this blueprint's own
     * implementations.
     *
     * <p>Nothing else is touched (state machines, playheads, sync phases, pose caches): linking writes one reference
     * into one node's state slot per call site. That is why the swap is a link and not a rebuild — a character can
     * change weapon mid-stride and keep the stride.
     *
     * @return how many call sites now point at {@code impl}
     * @throws IllegalArgumentException when the implementation was bound to a different skeleton: its poses would be
     *         indexed by joint numbers that mean something else here
     */
    public int linkLayers(@Nullable AnimGraphInstance impl) {
        if (impl != null) {
            requireSameSkeleton(impl);
            if (wouldCycle(impl)) {
                return 0;
            }
        }
        int linked = 0;
        beginLinkChanges();
        try {
            for (LinkedAnimLayerNode node : layerCallSites()) {
                if (impl == null) {
                    node.link(this, null);
                } else if (node.link(this, impl)) {
                    linked++;
                }
            }
            if (impl != null && linked > 0) {
                adopt(impl);
            }
            refreshLinkedInstances();
        } finally {
            endLinkChanges();
        }
        return linked;
    }

    // ---- the blends a change of implementation asks for (design doc 92)

    /**
     * What this instance is, as an implementation of a layer: two instances with the same key are the same
     * implementation, so a call site moving from one to the other is not a switch and asks for no blend. The host sets
     * the asset reference here, so an overlay rebuilt after a re-save, or rebuilt as its document is edited, does not
     * fade; Unreal re-links a reinstanced class without a blend too ({@code HandleObjectsReinstanced_Impl}). Unset, the
     * instance itself is the key.
     */
    @Nullable
    private Object linkKey;

    private int linkChangeDepth;

    @Nullable
    private Object[] linkKeysBefore;

    @Nullable
    private InertializationRequest[] blendOutsBefore;

    public void setLinkKey(@Nullable Object key) {
        this.linkKey = key;
    }

    @Nullable
    public Object linkKey() {
        return linkKey;
    }

    /**
     * Opens a run of link changes judged as one: only where a call site ends up served by a different implementation
     * than when the run began does it ask for a blend, so unlinking everything and linking it back in one go (what a
     * host re-applying its overlays does) asks for nothing where nothing changed. Unreal's
     * {@code InitializeSelfLayer} skips its request for the same reason ({@code AnimNode_LinkedAnimLayer.cpp:116–121}).
     * Nested runs count; {@link #linkLayers} is one by itself. Close every one with {@link #endLinkChanges}.
     */
    public void beginLinkChanges() {
        if (linkChangeDepth++ > 0) {
            return;
        }
        LinkedAnimLayerNode[] sites = layerCallSites();
        Object[] keys = new Object[sites.length];
        InertializationRequest[] outs = new InertializationRequest[sites.length];
        for (int i = 0; i < sites.length; i++) {
            AnimGraphInstance impl = sites[i].linkedImplementation(this);
            keys[i] = implementationKey(impl);
            // read now: the host may let go of the old implementation before the run ends
            outs[i] = layerBlendRequest(impl, sites[i].layerName(), false);
        }
        linkKeysBefore = keys;
        blendOutsBefore = outs;
    }

    /**
     * Closes the run {@link #beginLinkChanges} opened and, for every call site whose implementation changed, records
     * the old one's blend-out and the new one's blend-in on it — Unreal's {@code RequestBlend(PriorClass, NewClass)}.
     */
    public void endLinkChanges() {
        if (linkChangeDepth == 0 || --linkChangeDepth > 0) {
            return;
        }
        Object[] keys = linkKeysBefore;
        InertializationRequest[] outs = blendOutsBefore;
        linkKeysBefore = null;
        blendOutsBefore = null;
        if (keys == null || outs == null) {
            return;
        }
        LinkedAnimLayerNode[] sites = layerCallSites();
        for (int i = 0; i < sites.length; i++) {
            AnimGraphInstance impl = sites[i].linkedImplementation(this);
            if (Objects.equals(implementationKey(impl), keys[i])) {
                continue;
            }
            // even with neither side set: a later switch replaces an undelivered earlier one's request, as in Unreal
            sites[i].requestBlend(this, outs[i], layerBlendRequest(impl, sites[i].layerName(), true));
        }
    }

    /** Self is this blueprint's own implementation, so it is keyed as this instance is. */
    private Object implementationKey(@Nullable AnimGraphInstance impl) {
        AnimGraphInstance who = impl == null ? this : impl;
        return who.linkKey != null ? who.linkKey : who;
    }

    /** One side of an implementation's fade for a layer, or null when it set none. */
    @Nullable
    private InertializationRequest layerBlendRequest(@Nullable AnimGraphInstance impl, String layer, boolean in) {
        AnimGraphInstance who = impl == null ? this : impl;
        LayerBlend blend = who.binding.graph().layerBlend(layer);
        float time = in ? blend.blendInTime() : blend.blendOutTime();
        if (time < 0f) {
            return null;
        }
        int slot = in ? blend.blendInProfile() : blend.blendOutProfile();
        return slot < 0
                ? new InertializationRequest(time, null, null)
                : new InertializationRequest(time, who.binding.profileWeights(slot), who.binding.profileMode(slot));
    }

    /** The implementation currently serving that layer, or {@code null} when it is our own. */
    @Nullable
    public AnimGraphInstance linkedImplementation(String layerName) {
        for (LinkedAnimLayerNode node : layerCallSites()) {
            if (node.layerName().equals(layerName)) {
                return node.linkedImplementation(this);
            }
        }
        return null;
    }

    /**
     * Every {@code Linked Anim Layer} node in this graph, across all roots and pose caches. Collected once: the graph is
     * fixed with the binding, and {@link #linkedImplementation} is asked every frame.
     */
    private LinkedAnimLayerNode[] layerCallSites() {
        LinkedAnimLayerNode[] sites = callSites;
        if (sites == null) {
            List<LinkedAnimLayerNode> found = new ArrayList<>();
            for (AnimNode graphRoot : binding.graph().allRoots()) {
                graphRoot.visitSubtree(node -> {
                    if (node instanceof LinkedAnimLayerNode call) {
                        found.add(call);
                    }
                });
            }
            sites = found.toArray(new LinkedAnimLayerNode[0]);
            callSites = sites;
        }
        return sites;
    }

    @Nullable
    private LinkedAnimLayerNode[] callSites;

    /**
     * Whether linking {@code impl} would close a loop — it being us, or something that already (transitively) links
     * back to us.
     *
     * <p>Refused rather than survived. The per-node re-entrancy flag saves {@code evaluate}, but nothing saves the
     * rest: the {@code syncHost} chain becomes circular so {@link #syncPhaseDelta} recurses until the stack ends, and
     * the frames open each other in a ring so an Event Graph runs twice with the same delta. A cycle has no meaning
     * anyway: there is no "first" implementation in a ring.
     */
    private boolean wouldCycle(AnimGraphInstance impl) {
        if (impl == this) {
            return true;
        }
        Set<AnimGraphInstance> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<AnimGraphInstance> pending = new ArrayDeque<>(impl.linkedInstances);
        while (!pending.isEmpty()) {
            AnimGraphInstance next = pending.pop();
            if (next == this) {
                return true;
            }
            if (seen.add(next)) {
                pending.addAll(next.linkedInstances);
            }
        }
        return false;
    }

    /**
     * The instance at the top of the links this one runs under: the blueprint whose layers it fills, or that one's
     * main, and so on; itself when it is not linked into anything. Its Event Graph and Java updates have run when a
     * linked one's run ({@link #runEventGraphs}), so what it reads there is this update's.
     *
     * @implNote Unreal's {@code UAnimInstance::GetMainAnimInstance}.
     */
    public AnimGraphInstance mainInstance() {
        AnimGraphInstance current = this;
        while (current.syncHost != null) {
            current = current.syncHost;
        }
        return current;
    }

    /**
     * The implementations currently linked into this graph. The host needs them to hand each the same
     * {@link com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunction} host and gameplay context this instance
     * gets: a linked blueprint has its own variable table, and nothing would write to it otherwise.
     */
    public List<AnimGraphInstance> linkedInstances() {
        return linkedInstances;
    }

    /**
     * Bumped whenever the linked set changes, so a host can cache what it derives from that set instead of rebuilding
     * it every frame.
     */
    public int linkGeneration() {
        return linkGeneration;
    }

    private int linkGeneration;

    /** Takes an implementation into our frame: same host, and our sync groups where names agree. */
    private void adopt(AnimGraphInstance impl) {
        impl.setHost(host);
        // and where its notifies land: a layer plays on the same body as we do, as Unreal's linked instances are the
        // same mesh component's, so an effect or a sound on a clip it plays needs our client and our bones
        impl.shareNotifyEnvironment(notifyDispatcher.env());
        // and the montages: a Slot node inside a linked layer reads them as one in the main graph
        // does, and without this reads null, so every montage is silently invisible in the layer
        impl.setMontagePlayer(montages);
        impl.setMainMontages(mainMontages, mainRootMotionMode);
        // and what its Event Graph's members are about: the pawn's mover, the component running it
        impl.setMovementSource(movementSource);
        impl.setBlueprint(blueprint);
        impl.syncHost = this;
        CompiledAnimGraph mine = binding.graph();
        CompiledAnimGraph theirs = impl.binding().graph();
        int[] map = new int[impl.syncPhase.length];
        for (int g = 0; g < map.length; g++) {
            String name = theirs.syncGroupName(g);
            map[g] = name.isEmpty() ? -1 : mine.syncGroupIndex(name);
        }
        impl.syncHostGroups = map;
    }

    private void shareNotifyEnvironment(NotifyEnvironment env) {
        notifyDispatcher.shareEnvironment(env);
        for (AnimGraphInstance linked : linkedInstances) {
            linked.shareNotifyEnvironment(env);
        }
    }

    private void requireSameSkeleton(AnimGraphInstance impl) {
        var mine = binding.skeleton();
        var theirs = impl.binding().skeleton();
        if (mine == theirs) {
            return;
        }
        if (mine.jointCount() != theirs.jointCount()) {
            throw new IllegalArgumentException("cannot link a layer bound to a different skeleton: "
                    + theirs.jointCount() + " joints vs " + mine.jointCount());
        }
        for (int i = 0; i < mine.jointCount(); i++) {
            if (!mine.joint(i).name().equals(theirs.joint(i).name())) {
                throw new IllegalArgumentException("cannot link a layer bound to a different skeleton: "
                        + "joint " + i + " is '" + theirs.joint(i).name() + "', expected '"
                        + mine.joint(i).name() + "'");
            }
        }
    }

    private void refreshLinkedInstances() {
        List<AnimGraphInstance> found = new ArrayList<>();
        for (LinkedAnimLayerNode node : layerCallSites()) {
            AnimGraphInstance impl = node.linkedImplementation(this);
            // identity, not equals: two call sites on one instance must open exactly one frame
            if (impl != null && !containsIdentity(found, impl)) {
                found.add(impl);
            }
        }
        for (AnimGraphInstance previous : linkedInstances) {
            if (!containsIdentity(found, previous) && previous.syncHost == this) {
                previous.syncHost = null;
                previous.syncHostGroups = null;
            }
        }
        List<AnimGraphInstance> updated = found.isEmpty() ? List.of() : List.copyOf(found);
        if (!updated.equals(linkedInstances)) {
            linkGeneration++;
        }
        linkedInstances = updated;
    }

    private static boolean containsIdentity(List<AnimGraphInstance> list, AnimGraphInstance value) {
        for (AnimGraphInstance entry : list) {
            if (entry == value) {
                return true;
            }
        }
        return false;
    }

    private void beginLinkedFrame(float dt, AnimGraphInstance parent) {
        if (linkedFrameOpen) {
            return;
        }
        linkedFrameOpen = true;
        layerOf = parent;
        beginFrame(dt);
        // after: beginFrame keeps this layer's own table, and a layer reads the whole graph's
        takePreviousCurvesFrom(parent);
    }

    /** Closes the frame and hands what a layer produced back up: root motion and graph events. */
    private void endLinkedFrame(AnimGraphInstance parent) {
        if (!linkedFrameOpen) {
            return;
        }
        linkedFrameOpen = false;
        endFrame();
        // both halves, each as this layer decided it: the travel for the graph above's nodes, and the share its own
        // mode gives the owner
        for (int i = 0; i < rootMotion.length; i++) {
            parent.rootMotion[i] += rootMotion[i];
            parent.drivenRootMotion[i] += drivenRootMotion[i];
            rootMotion[i] = 0f;
            drivenRootMotion[i] = 0f;
        }
        // a layer's state changes are hoisted so a host draining the top instance sees them; its
        // notifies are not: each instance dispatches its own (dispatchNotifies)
        parent.events.addAll(events);
        events.clear();
        hoistCurvesTo(parent);
    }

    /**
     * Adds this layer's blended curve values into the graph that linked it.
     *
     * <p>In Unreal a curve travels with the pose: a linked layer's output carries it, and it blends into the parent
     * along with the bones. Ours are accumulated per instance rather than carried on the pose, so the handover is
     * explicit — without it a weapon overlay's {@code FootIK} would be computed and thrown away, and "my curve node
     * returns zero" would have nothing to explain it.
     *
     * <p>By name, not by index: the two graphs have separate tables built from their own clips. The mapping is worked
     * out once per (layer, parent) pair, and the parent interns names it does not have, or a curve only the overlay's
     * clips define would be dropped just as silently.
     */
    private void hoistCurvesTo(AnimGraphInstance parent) {
        if (curveCount == 0) {
            return;
        }
        int[] map = curveMapTo(parent);
        for (int i = 0; i < curveCount; i++) {
            parent.curveValues[map[i]] += curveValues[i];
            parent.curveShares[map[i]] += curveShares[i];
        }
    }

    /**
     * The other way: what the previous update finished with is the parent's table, the whole graph's — Unreal copies
     * the main instance's curves into every linked one after it evaluates ({@code LinkedInstance->CopyCurveValues}).
     * So a Two Way Blend inside a layer reads a curve the base locomotion plays, as the same body inlined in the parent
     * would. Called once the parent has kept its own table, before any of this layer walks.
     */
    private void takePreviousCurvesFrom(AnimGraphInstance parent) {
        if (curveCount == 0) {
            return;
        }
        int[] map = curveMapTo(parent);
        for (int i = 0; i < curveCount; i++) {
            previousCurveValues[i] = parent.previousCurveValues[map[i]];
        }
    }

    /** This layer's curve indices in the parent's table, by name; worked out once per parent and table size. */
    private int[] curveMapTo(AnimGraphInstance parent) {
        if (curveHoistParent != parent || curveHoist == null || curveHoist.length < curveCount) {
            curveHoistParent = parent;
            curveHoist = new int[curveCount];
            for (int i = 0; i < curveCount; i++) {
                curveHoist[i] = parent.internCurve(curveNames[i]);
            }
        }
        return curveHoist;
    }

    /** Cached target of {@link #hoistCurvesTo}; a relink or a grown table rebuilds it. */
    @Nullable
    private AnimGraphInstance curveHoistParent;

    @Nullable
    private int[] curveHoist;

    // ---- layer calls (opened by LinkedAnimLayerNode, read by LayerInputPoseNode)

    /** The call whose inputs this graph's Input Pose nodes read now, or {@code null} outside one. */
    @Nullable
    public LinkedAnimLayerNode.Call layerCall() {
        return layerCall;
    }

    /** Makes {@code call} the one read and returns the one it replaces, which the caller must swap back. */
    @Nullable
    public LinkedAnimLayerNode.Call swapLayerCall(@Nullable LinkedAnimLayerNode.Call call) {
        LinkedAnimLayerNode.Call previous = layerCall;
        layerCall = call;
        return previous;
    }

    // ---- pose caches (called by UseCachedPoseNode)

    /** Accumulates a consumer's weight into the cache's next-frame update gate. */
    public void markCacheUse(int cacheIndex, float weight) {
        if (weight > cacheThisMax[cacheIndex]) {
            cacheThisMax[cacheIndex] = weight;
        }
    }

    /** Copies the cache result into {@code out}, evaluating the cache subtree lazily once per frame. */
    public void evaluateCache(int cacheIndex, LocalPose out) {
        if (!cacheEvaluated[cacheIndex]) {
            // set before evaluating: a (compiler-rejected) cycle degrades to a stale read, not recursion
            cacheEvaluated[cacheIndex] = true;
            binding.graph().cache(cacheIndex).root().evaluate(this, cachePoses[cacheIndex]);
        }
        out.copyFrom(cachePoses[cacheIndex]);
    }

    // ---- parameters

    /**
     * @return the parameter slot for the given variable name, or {@code -1} — which also means "it
     * is a reference", because a reference has no slot. {@link #refIndex} is the other lane.
     */
    public int paramIndex(String name) {
        return binding.graph().params().slotOf(name);
    }

    // ---- pose snapshots (UE's PoseSnapshots on the anim instance)

    /** Saved by name; replaced whole on a save, so an evaluation on another thread reads one map */
    private volatile Map<String, PoseSnapshot> poseSnapshots = Map.of();

    /** Keeps {@code snapshot} under its name for the Pose Snapshot node — UE's {@code SavePoseSnapshot}, one per name. */
    public synchronized void savePoseSnapshot(PoseSnapshot snapshot) {
        Map<String, PoseSnapshot> next = new HashMap<>(poseSnapshots);
        next.put(snapshot.snapshotName(), snapshot);
        poseSnapshots = Map.copyOf(next);
    }

    /** The snapshot saved under {@code name}, or null — UE's {@code GetPoseSnapshot}. */
    @Nullable
    public PoseSnapshot poseSnapshot(String name) {
        return poseSnapshots.get(name);
    }

    /** UE's {@code RemovePoseSnapshot}. */
    public synchronized void removePoseSnapshot(String name) {
        if (poseSnapshots.containsKey(name)) {
            Map<String, PoseSnapshot> next = new HashMap<>(poseSnapshots);
            next.remove(name);
            poseSnapshots = Map.copyOf(next);
        }
    }

    // ---- the reference lane (design doc 14 §7.4)

    private static final Object[] EMPTY_REFS = new Object[0];

    /** @return this variable's index into the reference lane, or {@code -1} if it is not one. */
    public int refIndex(String name) {
        return binding.graph().params().refIndexOf(name);
    }

    /** How many reference variables this graph declares. */
    public int refCount() {
        return refs.length;
    }

    /**
     * What that reference currently points at, or {@code null} — which is a real answer, not a
     * failure: an object that is gone has to read as nothing rather than as the last thing it was.
     */
    @Nullable
    public Object getRef(int refIndex) {
        return refIndex >= 0 && refIndex < refs.length ? refs[refIndex] : null;
    }

    /** Out-of-range writes are dropped rather than thrown: a stale editor row can ask for one. */
    public void setRef(int refIndex, @Nullable Object value) {
        if (refIndex >= 0 && refIndex < refs.length) {
            refs[refIndex] = value;
        }
    }

    public void setFloat(int index, float value) {
        setParamRaw(index, value);
    }

    public void setInt(int index, int value) {
        setParamRaw(index, value);
    }

    public void setBool(int index, boolean value) {
        setParamRaw(index, value ? 1f : 0f);
    }

    public float getParam(int index) {
        return params[index];
    }

    /** Raw slot write, no type interpretation. */
    public void setParamRaw(int index, float value) {
        params[index] = value;
    }

    // ---- named curves (Unreal's FBlendedCurve)

    /**
     * The table index for a curve name, creating one if this graph has not seen it — for whoever is about to read or
     * write that curve repeatedly: resolve once, keep the index. A reader that interns a name nothing writes reads 0
     * forever, which is the honest answer.
     */
    public int internCurve(String name) {
        int existing = curveIndex(name);
        if (existing >= 0) {
            return existing;
        }
        if (curveCount == curveNames.length) {
            int grown = Math.max(4, curveNames.length * 2);
            curveNames = Arrays.copyOf(curveNames, grown);
            curveValues = Arrays.copyOf(curveValues, grown);
            previousCurveValues = Arrays.copyOf(previousCurveValues, grown);
            curveShares = Arrays.copyOf(curveShares, grown);
            curveWorked = Arrays.copyOf(curveWorked, grown);
            curveWorkedShares = Arrays.copyOf(curveWorkedShares, grown);
        }
        curveNames[curveCount] = name;
        curveValues[curveCount] = 0f;
        previousCurveValues[curveCount] = 0f;
        curveShares[curveCount] = 0;
        curveWorked[curveCount] = 0f;
        curveWorkedShares[curveCount] = 0;
        return curveCount++;
    }

    /**
     * The table index for a curve name, or {@code -1}. A linear scan on purpose: a graph carries a handful of curves,
     * and it allocates nothing. Everything that reads a curve per frame resolves its index once and keeps it.
     */
    public int curveIndex(String name) {
        for (int i = 0; i < curveCount; i++) {
            if (curveNames[i].equals(name)) {
                return i;
            }
        }
        return -1;
    }

    public int curveCount() {
        return curveCount;
    }

    public String curveName(int index) {
        return curveNames[index];
    }

    /** Adds one player's share: {@code weight × sampled value}. See {@link #curveValues}. */
    public void accumulateCurve(int index, float weightedValue) {
        if (index >= 0 && index < curveCount) {
            curveValues[index] += weightedValue;
            curveShares[index]++;
        }
    }

    public float curveValue(int index) {
        return index >= 0 && index < curveCount ? curveValues[index] : 0f;
    }

    /**
     * Overwrites what this update has summed for a curve so far, its value and its shares: for a node that combines
     * what its own inputs added instead of letting them sum (a Layered Blend Per Bone's curve blend option).
     */
    public void replaceCurve(int index, float value, int shares) {
        if (index >= 0 && index < curveCount) {
            curveValues[index] = value;
            curveShares[index] = shares;
        }
    }

    /**
     * How many shares this update has for that curve; none means nothing played it this frame, so it has no value
     * rather than a value of nothing. See {@link #curveShares}.
     */
    public int curveShares(int index) {
        return index >= 0 && index < curveCount ? curveShares[index] : 0;
    }

    /**
     * Gives a curve a value in this frame's table, for a node that works it out while the pose is evaluated: here and
     * in every graph this one is a layer of. It counts as a share, so the curve is one that was played this frame to
     * whatever evaluates after. See {@link #curveWorked} for how long it lasts.
     */
    public void workCurve(int index, float value) {
        if (index < 0 || index >= curveCount) {
            return;
        }
        float by = value - curveValues[index];
        curveWorked[index] += by;
        curveWorkedShares[index]++;
        curvesWorked = true;
        shiftCurve(index, by, 1);
    }

    /** Changes a curve in this graph's table and, by its name, in the table of every graph this one is a layer of. */
    private void shiftCurve(int index, float value, int shares) {
        curveValues[index] += value;
        curveShares[index] += shares;
        AnimGraphInstance above = layerOf;
        if (above != null) {
            above.shiftCurve(curveMapTo(above)[index], value, shares);
        }
    }

    /**
     * As an evaluation begins: the tables go back to what the players summed, in this graph and its layers, for the
     * nodes that work curves out to start from. See {@link #curveWorked}.
     */
    private void takeBackWorkedCurves() {
        for (int i = 0, n = linkedInstances.size(); i < n; i++) {
            linkedInstances.get(i).takeBackWorkedCurves();
        }
        if (!curvesWorked) {
            return;
        }
        curvesWorked = false;
        for (int i = 0; i < curveCount; i++) {
            if (curveWorked[i] != 0f || curveWorkedShares[i] != 0) {
                shiftCurve(i, -curveWorked[i], -curveWorkedShares[i]);
                curveWorked[i] = 0f;
                curveWorkedShares[i] = 0;
            }
        }
    }

    /** What the previous update finished with for that curve — see {@link #previousCurveValues}. */
    public float previousCurveValue(int index) {
        return index >= 0 && index < curveCount ? previousCurveValues[index] : 0f;
    }

    /**
     * What the last update blended for that curve, or 0 for a name nothing produced.
     *
     * <p>One update behind for a reader in the Event Graph, and Unreal is too: curves are produced while the pose
     * graph walks, and the Event Graph runs before that walk so the pose graph can read what it derives. Unreal's
     * {@code GetCurveValue} reads the proxy's curves, filled during evaluation, so a {@code BlueprintUpdateAnimation}
     * sees the previous frame's as well.
     */
    public float curveValue(String name) {
        return curveValue(curveIndex(name));
    }

    // ---- state-change events

    public void pushEvent(GraphEvent event) {
        events.add(event);
    }

    /**
     * Hands out every state change collected by the last update, then clears the buffer. Called only by tests — see
     * {@link GraphEvent} for why it is still here.
     */
    public void drainEvents(Consumer<GraphEvent> out) {
        for (GraphEvent event : events) {
            out.accept(event);
        }
        events.clear();
    }

    // ---- notifies

    /** Where this instance's players record what they crossed. Filled by the update, read by {@link #dispatchNotifies}. */
    public NotifyQueue notifyQueue() {
        return notifyQueue;
    }

    /**
     * The dispatcher: which windows are open, and (as a {@code BranchingPointSink}) where the montage player sends its
     * branching points so that they sit in the same table.
     */
    public NotifyDispatcher notifyDispatcher() {
        return notifyDispatcher;
    }

    /** Where this instance delivers into — preview or not, dedicated or not, bones. Mutable; the host fills it in. */
    public NotifyEnvironment notifyEnvironment() {
        return notifyDispatcher.env();
    }

    /**
     * Tells the queue and the dispatcher where they are running.
     *
     * @param editorPreview   a preview is playing this, so an event whose {@code fireInEditor} is
     *                        off is skipped
     * @param dedicatedServer nothing is drawn here, so a notify that opted out of the server is
     *                        dropped at queue time
     */
    public void setNotifyEnvironment(boolean editorPreview, boolean dedicatedServer) {
        notifyDispatcher.env().setEditorPreview(editorPreview);
        notifyQueue.setDedicatedServer(dedicatedServer);
        for (AnimGraphInstance linked : linkedInstances) {
            linked.setNotifyEnvironment(editorPreview, dedicatedServer);
        }
    }

    /** Observes every delivery this instance makes, after the notify has had it. */
    public void addNotifyListener(Consumer<NotifyFire> listener) {
        notifyDispatcher.addListener(listener);
    }

    public void removeNotifyListener(Consumer<NotifyFire> listener) {
        notifyDispatcher.removeListener(listener);
    }

    /**
     * A named notify arriving — Unreal's {@code AnimNotify_<Name>} call on the AnimInstance: the
     * Event Graph's matching entries run. See {@link EventGraphRunner#onNotify}.
     */
    @Override
    public void onNamedNotify(NotifyContext ctx) {
        if (eventGraph != null) {
            eventGraph.onNotify(this, ctx.fire());
        }
    }

    /**
     * Delivers what the last update queued — on the game thread, after that update has been joined.
     *
     * <p>This is where a notify's thread is decided. The tree walk that found the crossing may have been on a worker;
     * the handler it reaches may spawn a particle, deal damage or set a variable another entity reads. Unreal
     * separates the two the same way: {@code FAnimNotifyQueue} is filled during the parallel update and
     * {@code ConditionallyDispatchQueuedAnimEvents} runs on the game thread after it.
     *
     * <p>Each instance dispatches its own, linked layers first: a linked layer runs its own blueprint with its own
     * Event Graph, so its notify belongs to that graph, and Unreal also calls each linked instance before the main
     * one.
     *
     * <p>Routing is the notify type's own: a named one comes back here as {@link #onNamedNotify} and enters the Event
     * Graph, a montage one reaches the player, a sound plays. Listeners see every delivery afterwards.
     *
     * @param deltaSeconds how much time the update covered — what a state's tick reports
     */
    public void dispatchNotifies(float deltaSeconds) {
        for (AnimGraphInstance linked : linkedInstances) {
            linked.dispatchNotifies(deltaSeconds);
        }
        // what the montages queued before the fork joins the graph's own crossings here, after
        // it: one dispatch, one active-state table, one order (points, then ends, begins, ticks).
        // On the root instance only: the layers share the player, and if one of them drained the
        // queue the montage's notifies would go to the layer's Event Graph, and its state windows
        // would be tracked by a dispatcher a relink can discard.
        if (syncHost == null && montages != null && !montages.notifyQueue().isEmpty()) {
            notifyQueue.addAll(montages.notifyQueue());
            montages.notifyQueue().reset();
        }
        if (notifyQueue.isEmpty() && notifyDispatcher.activeCount() == 0) {
            return;
        }
        notifyDispatcher.dispatch(notifyQueue, deltaSeconds);
    }

    /**
     * Ends every active state notify now, as cut short — the instance is going away, or a preview was reset. Unreal's
     * {@code EndNotifyStates}. Layers first, like {@link #dispatchNotifies}.
     */
    public void endNotifyStates() {
        for (AnimGraphInstance linked : linkedInstances) {
            linked.endNotifyStates();
        }
        if (notifyDispatcher.activeCount() != 0) {
            notifyDispatcher.endAll();
        }
    }

    /**
     * Whether a player in {@code group} playing {@code clip} is the group's leader — the one whose notifies fire by
     * default ({@code FAnimNotifyQueue::AddAnimNotifies}'s {@code bSrcIsLeader}).
     *
     * <p>By clip, not by member ({@link #leadsSyncGroup}): a group whose leader reported no clip (a blend space) has no
     * single clip to name, and then every member counts as leading rather than none.
     */
    public boolean isSyncLeader(int group, @Nullable Clip clip) {
        int hosted = hostSyncGroup(group);
        if (hosted >= 0) {
            return syncHost.isSyncLeader(hosted, clip);
        }
        if (group < 0 || group >= syncLeaderClip.length) {
            return true;
        }
        var leader = syncLeaderClip[group];
        return leader == null || leader == clip;
    }

    // ---- node machinery

    public Object nodeState(int slot) {
        return nodeStates[slot];
    }

    public void setNodeState(int slot, Object state) {
        nodeStates[slot] = state;
    }

    /**
     * Installs what derives this graph's parameters, replacing whatever was there. Per instance, not per binding: the
     * runner holds this entity's cross-frame state (a damped value's memory, an edge detector's last sample), so two
     * entities playing one blueprint must not share one.
     */
    public void setEventGraph(@Nullable EventGraphRunner runner) {
        this.eventGraph = runner;
    }

    /** Whether anything will run before the pose graph reads its parameters. */
    public boolean hasEventGraph() {
        return eventGraph != null;
    }

    public void setHost(@Nullable Object host) {
        this.host = host;
        notifyDispatcher.setHost(host);
        // the links can be made before the component names the host — a layer is linked on the first frame, ahead of
        // the bind — so the layers are told again here rather than only in adopt()
        for (AnimGraphInstance linked : linkedInstances) {
            linked.setHost(host);
        }
    }

    /**
     * The montages playing on the component this graph belongs to — what every Slot node reads. Set by the component
     * that owns both; null in a graph nothing plays montages on.
     */
    public void setMontagePlayer(@Nullable MontagePlayer montages) {
        this.montages = montages;
        notifyDispatcher.setMontages(montages);
        // the links are made before the component hands the player over, so the layers are told
        // again here rather than only in adopt()
        for (AnimGraphInstance linked : linkedInstances) {
            linked.setMontagePlayer(montages);
        }
    }

    @Nullable
    public MontagePlayer montages() {
        return montages;
    }

    /**
     * The main blueprint's montages, which a Slot set to take them from there shows: a weapon's own blueprint showing
     * the body's attack on the weapon's bones (doc 76 §10.4). Not given to this instance's notifies, which fire on the
     * main. Set by the component each frame; null when this is the main or there is none.
     *
     * @param mode the main's root motion mode: what of a montage's travel it takes out of the pose
     */
    public void setMainMontages(@Nullable MontagePlayer main, RootMotionMode mode) {
        mainMontages = main == montages ? null : main;
        mainRootMotionMode = mode;
        for (AnimGraphInstance linked : linkedInstances) {
            linked.setMainMontages(main, mode);
        }
    }

    /** What a Slot reading the main's montages reads: the main's, else this instance's own. */
    @Nullable
    public MontagePlayer mainMontages() {
        return mainMontages != null ? mainMontages : montages;
    }

    /** The mode deciding what of a montage's travel stays out of the pose, for the player a Slot reads. */
    public RootMotionMode montageRootMotionMode(@Nullable MontagePlayer player) {
        return player != null && player == mainMontages ? mainRootMotionMode : rootMotionMode();
    }

    /**
     * The mover this graph reads, when something has chosen one for it — Unreal's
     * {@code BlueprintInitializeAnimation} caching {@code TryGetPawnOwner()} into a variable: something outside
     * decides which movement component the graph is about, rather than the graph assuming it belongs to the entity it
     * is drawn on. Null means there is no mover, and the nodes that read it answer zero; deliberately, there is
     * nothing else for them to fall back to.
     *
     * <p>{@code Object} for the same reason {@link #host} is: this layer may not name a type that lives in
     * {@code runtime}. The one reader casts.
     */
    public void setMovementSource(@Nullable Object source) {
        this.movementSource = source;
        // a linked layer is about the same pawn — Unreal's TryGetPawnOwner answers the same in it
        for (AnimGraphInstance linked : linkedInstances) {
            linked.setMovementSource(source);
        }
    }

    /** See {@link #lodLevel}. The host sets it once per frame, before the update. */
    public void setLodLevel(int level) {
        this.lodLevel = Math.max(0, level);
        for (AnimGraphInstance linked : linkedInstances) {
            linked.setLodLevel(level);
        }
    }

    public int lodLevel() {
        return lodLevel;
    }

    /** See {@link #rigToWorld}. The host sets it once per frame, before the update. */
    public void setRigToWorld(Matrix4f matrix) {
        rigToWorld.set(matrix);
        for (AnimGraphInstance linked : linkedInstances) {
            linked.setRigToWorld(matrix);
        }
    }

    /** Read-only by contract: the nodes read it on a worker while nothing writes it. */
    public Matrix4f rigToWorld() {
        return rigToWorld;
    }

    /** See {@link #groundProbe}. The host installs it when it binds the graph; linked layers share it. */
    public void setGroundProbe(GroundProbe probe) {
        this.groundProbe = probe == null ? GroundProbe.NONE : probe;
        for (AnimGraphInstance linked : linkedInstances) {
            linked.setGroundProbe(probe);
        }
    }

    public GroundProbe groundProbe() {
        return groundProbe;
    }

    @Nullable
    public Object movementSource() {
        return movementSource;
    }

    @Nullable
    public Object host() {
        return host;
    }

    /**
     * The component this instance animates for — what a script member called from the Event Graph on "this Animation
     * Blueprint" is called on. {@code Object} for the reason {@link #host} is.
     */
    @Nullable
    private Object blueprint;

    public void setBlueprint(@Nullable Object blueprint) {
        this.blueprint = blueprint;
        for (AnimGraphInstance linked : linkedInstances) {
            linked.setBlueprint(blueprint);
        }
    }

    @Nullable
    public Object blueprint() {
        return blueprint;
    }

    public float runExpr(ExprProgram program) {
        return program.run(params, exprCtx, exprRegs, host);
    }

    /**
     * Runs a program whose result is three wide and reads the three registers — what a vector pin evaluates. The
     * compiler guarantees the width ({@code vectorPin}); a narrower program read here would hand back whatever the
     * registers past its result happen to hold.
     */
    public Vector3f runExprVector(ExprProgram program, Vector3f dest) {
        program.run(params, exprCtx, exprRegs, host);
        int base = program.resultRegister();
        return dest.set(exprRegs[base], exprRegs[base + 1], exprRegs[base + 2]);
    }
}
