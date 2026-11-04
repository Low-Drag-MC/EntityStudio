package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunction;
import com.lowdragmc.entitystudio.core.notify.NamedNotifyTarget;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyDispatcher;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyQueue;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LinkedAnimLayerNode;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.PosePool;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The mutable evaluation state of one bound graph — the core of the future AnimInstance.
 * Entirely clock-driven from outside: the host feeds {@link #update} a delta (editor
 * PreviewClock today, game clock later) and pulls the pose with {@link #evaluate}.
 *
 * <p>Per frame: {@code update(dt)} → {@code evaluate(out)} → {@code dispatchNotifies(dt)}, the last
 * on the game thread once the first two have been joined. The notify queue and the state-change
 * buffer are both cleared at the start of each update.
 */
public final class AnimGraphInstance implements NamedNotifyTarget {
    private final AnimGraphBinding binding;
    private final AnimNode root;
    private final Object[] nodeStates;
    private final float[] params;
    /**
     * The values of this graph's {@link com.lowdragmc.entitystudio.core.animgraph.ir.VarType#isReference()
     * reference} variables — the lane beside the parameter block (design doc 14 §7.4).
     *
     * <p>Zero-length for the blueprints that declare none, which is all of them until an author asks
     * for one. Never serialized and never replicated: what these hold is a live object on this side
     * of the network, put there by whoever decides what this graph is about.
     */
    private final Object[] refs;
    private final float[] exprRegs;
    /** Rule-graph context: [0] = state time, [1] = playback ratio. Written by the state machine. */
    public final float[] exprCtx = new float[2];
    /**
     * What this graph is running for — passed to every {@link NativeFunction} it calls.
     *
     * <p>{@code Object} because {@code core} may not name an entity (design doc 01 §3). The client
     * runtime sets it to the prefab instance; an editor preview leaves it null, which every host
     * function has to tolerate.
     */
    @Nullable
    private Object host;

    /** See {@link #setMovementSource}. */
    @Nullable
    private Object movementSource;
    /**
     * The screen-size tier the host is being evaluated at — what a skeletal control's LOD threshold
     * is compared against. 0 is the biggest on screen, and the editor preview; see
     * {@link com.lowdragmc.entitystudio.core.animgraph.control.SkeletalControlAlpha#lodThreshold}.
     */
    private int lodLevel;
    /**
     * The rig's matrix into the level, entity and all — Unreal's {@code GetComponentTransform()},
     * which its controls read for {@code WorldSpace} and the editor's gizmos read to draw where a
     * bone is. Written by the host on the game thread before the frame ({@link #setRigToWorld}),
     * read on whichever thread evaluates; identity for a graph nothing has placed in a level.
     */
    private final org.joml.Matrix4f rigToWorld = new org.joml.Matrix4f();
    /**
     * What Foot Placement asks about the ground — Unreal's world trace and the movement component's
     * floor, behind one interface the host implements ({@link #setGroundProbe}): the block column
     * under a foot in a level, a flat plane in a preview, nothing at all for a graph nobody placed.
     * Read on whichever thread evaluates; see {@code GroundProbe} for what that demands of it.
     */
    private com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe groundProbe =
            com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe.NONE;

    /**
     * What derives this graph's parameters each update, or null when the blueprint has no Event
     * Graph — which is every blueprint that has not asked for one. Installed by the host, because
     * {@code core} cannot name what implements it (see {@link EventGraphRunner}).
     */
    @Nullable
    private EventGraphRunner eventGraph;
    private final PosePool pool;
    /** State-machine enter/exit events, for the host to drain. See {@link GraphEvent}. */
    private final List<GraphEvent> events = new ArrayList<>();
    /**
     * What this update's players crossed, filled during the tree walk on whatever thread it runs
     * on, and delivered by {@link #dispatchNotifies} on the game thread. See
     * {@link NotifyQueue} for why the two are separate.
     */
    private final NotifyQueue notifyQueue =
            new NotifyQueue();
    /**
     * Where the crossings go: the one table of open windows, per instance like Unreal's, and the
     * calls on the notifies themselves. This instance is its {@link NamedNotifyTarget} — the
     * {@code UAnimInstance} a named notify reaches — and its host, montage player and environment
     * are handed on as they arrive.
     */
    private final NotifyDispatcher notifyDispatcher =
            new NotifyDispatcher(new NotifyEnvironment());
    @Nullable
    private MontagePlayer montages;
    /**
     * This frame's named curve values, indexed by {@link #curveNames} — Unreal's
     * {@code FBlendedCurve}, flattened into an array because the set of names is known at bind time.
     *
     * <p><b>Weighted sum, and that is not an approximation.</b> Unreal's N-way rule is
     * {@code BlendCurves} = {@code Override(first, w0)} then {@code Accumulate(rest, wi)}, where
     * {@code Accumulate} is a union by name with {@code value += other * weight}
     * ({@code AnimationRuntime.cpp:230-241}, {@code AnimCurveTypes.h:817-829, 919-932}). Starting
     * from zero and adding {@code w × v} for every player that ran is exactly that — including for a
     * curve only one input has, which contributes {@code v × w} rather than its full value. Cleared
     * at the start of every update, the same as {@link #rootMotion}.
     */
    private float[] curveValues;
    /**
     * {@link #curveValues} as the <b>previous</b> update finished them — what Unreal's
     * {@code UAnimInstance::GetCurveValue} answers to a node mid-update, since the proxy's curves are filled by the
     * evaluation before ({@code AnimInstance.cpp:2184-2193}). Kept for a reader that runs before the branch carrying
     * its curve: a Two Way Blend's {@code Curve} alpha, read before either of its poses updates.
     */
    private float[] previousCurveValues;
    /**
     * The names behind {@link #curveValues}.
     *
     * <p>Seeded from the binding and <b>grown on demand</b>. Growth is what stops a name from being
     * silently dropped: a linked layer hands its curves up to this graph, and a reader may ask for a
     * name before any clip that carries it is bound. A fixed table would answer both with 0 and give
     * no way to tell "nothing wrote it" from "this graph has never heard of it". Growth happens once
     * per distinct name per entity and never in the steady state.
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
     * Per-node update weights for tooling, indexed by {@link AnimNode#debugSlot()}. Null while nothing
     * debugs this instance ({@link #acquireDebug}), so a graph running in the game allocates nothing and
     * records nothing.
     */
    private float[] debugWeights;
    /** Per-node update weights by state slot — one per compiled copy, unlike {@link #debugWeights}. */
    private float[] debugNodeWeights;
    /** How many tools are debugging this instance — an editor preview, debugger tabs. */
    private int debugUsers;
    /**
     * Root motion accumulated this frame: {@code [dx, dy, dz, dyaw]}, already weighted.
     *
     * <p>Blending needs no cooperation from the blend nodes: the weight {@code update} hands a
     * player IS its effective contribution to the final pose, so summing {@code weight × delta}
     * over the players that ran is the same weighted average the poses get — and a branch pruned
     * below {@link AnimNode#RELEVANCY_EPS} never runs, so it contributes nothing without a special
     * case. Cleared at the start of every update; the host drains it after.
     *
     * <p>Filled under every {@link RootMotionMode}, as Unreal's root motion attribute is: what the
     * mode decides is whether the host gets it ({@link #drivenRootMotion}), not whether the nodes
     * that warp the pose by it can read it ({@link #peekRootMotion}).
     */
    private final float[] rootMotion = new float[4];
    /**
     * The share of {@link #rootMotion} the owner takes ({@link #consumeRootMotion}): what players added under a mode
     * that drives it, warped with it. Decided per instance as it is added, so a linked layer's travel goes by the
     * layer's own mode however the graph that linked it is set.
     */
    private final float[] drivenRootMotion = new float[4];
    /**
     * Sync groups (design doc 06 §7). The GROUP owns the phase, not the leader: each frame it
     * advances by {@code dt / leaderDuration} and every member maps that one normalized phase onto
     * its own cycle.
     *
     * <p>Doing it this way rather than "read the leader's playhead" matters for two reasons. The
     * update is a recursive walk, so a follower can be visited before its leader — reading the
     * leader would make the result depend on graph topology. And when the leader changes (a blend
     * shifts the highest weight from walk to run) only the RATE changes, never the phase, so the
     * feet cannot pop mid-stride.
     */
    private final float[] syncPhase;
    private final float[] syncPhaseDelta;
    private final float[] syncLeaderDuration;
    private final float[] syncBestWeight;
    private final float[] syncNextDuration;
    /**
     * The clip the current leader of each group is playing, and next frame's candidate — the marker
     * half of {@link #syncLeaderDuration}, adopted at the same moment and by the same rule.
     *
     * <p>Holding the leader's <b>clip</b> rather than its node is what makes marker sync independent
     * of the order the tree happens to be walked in. The group already knows where the leader is
     * ({@link #syncPhase} × its duration), so any member can ask for the leader's marker position at
     * any point in the walk and get the same answer — whereas Unreal solves the same problem by
     * sorting the tick records so the leader ticks first, which a fixed graph topology cannot do.
     */
    private final com.lowdragmc.entitystudio.core.clip.Clip[] syncLeaderClip;
    private final com.lowdragmc.entitystudio.core.clip.Clip[] syncNextClip;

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
        // ⚠️ Seeded, exactly like the float block above. An asset variable's default is authored in
        // the blackboard beside every other default, and a lane that started empty meant a Clip
        // variable wired into a Sequence Player's pin posed nothing until somebody wrote it by hand.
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
        this.exprRegs = new float[graph.maxExprRegs()];
        this.pool = new PosePool(binding.skeleton().jointCount());
        // group count is read off the compiled tree rather than carried in the graph header — the
        // tree is the only thing that can be stale, so it cannot disagree with itself
        int groups = countSyncGroups(graph);
        this.syncPhase = new float[groups];
        this.syncPhaseDelta = new float[groups];
        this.syncLeaderDuration = new float[groups];
        this.syncBestWeight = new float[groups];
        this.syncNextDuration = new float[groups];
        this.syncLeaderClip = new com.lowdragmc.entitystudio.core.clip.Clip[groups];
        this.syncNextClip = new com.lowdragmc.entitystudio.core.clip.Clip[groups];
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
     * <b>Starts recording per-node weights</b> for one more tool — Unreal's {@code bIsBeingDebugged}
     * ({@code AnimInstanceProxy.cpp:538}): the tables are on every compiled graph, but only an instance
     * somebody is looking at pays for filling them ({@code GetAnimBlueprintDebugData}, {@code :3693}).
     *
     * <p>Counted, because two tools can look at one body — a debugger window each — and the first to
     * stop must not switch the other off. Pair every call with {@link #releaseDebug}.
     *
     * <p>⚠️ Between frames, on the render thread: the workers that record are not running then.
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
     * Records a node's update weight this frame: into its editor element's slot, where every copy of the
     * element shares one and the hottest wins, and — for a node with state of its own — into the node's
     * own state slot, so a tool can tell the copy that ran from the copy that is frozen.
     */
    public void recordDebugWeight(int slot, int nodeStateSlot, float weight) {
        float[] weights = debugWeights;
        if (weights != null && slot >= 0 && slot < weights.length && weight > weights[slot]) {
            weights[slot] = weight;
        }
        float[] nodeWeights = debugNodeWeights;
        if (nodeWeights != null && nodeStateSlot >= 0 && nodeStateSlot < nodeWeights.length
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
     * The weight the node in that slot was last updated with, or {@code 0} when it was pruned
     * this frame (or debug is off). Slots come from {@link CompiledAnimGraph#debugSlot}.
     */
    public float debugWeight(int slot) {
        float[] weights = debugWeights;
        return weights == null || slot < 0 || slot >= weights.length ? 0f : weights[slot];
    }

    /**
     * <b>Every physics-bone node in this graph</b>, collected once.
     *
     * <p>Two callers and both need the list rather than a visit: the frame's game-thread half, which
     * hands each of them the rig's world matrix before the graph is evaluated
     * ({@code AnimDynamicsNode.preUpdate}), and the editor's gizmo, which draws where the solver
     * actually put the bones. ⚠️ Cached because the first runs every frame and a subtree walk per
     * frame per chain is exactly the kind of cost that never shows up in a profile as itself.
     */
    public java.util.List<com.lowdragmc.entitystudio.core.animgraph.nodes.AnimDynamicsNode> animDynamicsNodes() {
        if (animDynamicsNodes == null) {
            var found = new java.util.ArrayList<
                    com.lowdragmc.entitystudio.core.animgraph.nodes.AnimDynamicsNode>();
            for (AnimNode graphRoot : binding.graph().allRoots()) {
                graphRoot.visitSubtree(node -> {
                    if (node instanceof com.lowdragmc.entitystudio.core.animgraph.nodes.AnimDynamicsNode chain) {
                        found.add(chain);
                    }
                });
            }
            animDynamicsNodes = java.util.List.copyOf(found);
        }
        return animDynamicsNodes;
    }

    @Nullable
    private java.util.List<com.lowdragmc.entitystudio.core.animgraph.nodes.AnimDynamicsNode> animDynamicsNodes;

    /**
     * Lets go of what this instance's nodes hold outside the heap — the Rigid Body nodes' physics worlds (doc 56 §18). By
     * whoever drops the instance or switches it off; a node that runs again makes its world again. The linked layers' are
     * their own instances' to let go.
     */
    public void releaseNodes() {
        for (var node : nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode.class)) {
            node.release(this);
        }
    }

    /**
     * <b>Every node of one type in this graph</b>, collected once per type and kept — the general
     * form of {@link #animDynamicsNodes()}, for the editor's gizmos and readouts (an Observe Bone's
     * triad, later an IK goal), which ask every frame and must not walk the tree to answer.
     *
     * <p>⚠️ The main graph's roots only, not the linked layers': a layer is its own instance with
     * its own answer, and whoever draws for both asks both ({@link #linkedInstances()}).
     */
    @SuppressWarnings("unchecked")
    public <T extends com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode> java.util.List<T> nodesOf(Class<T> type) {
        java.util.List<?> cached = nodesByType.get(type);
        if (cached == null) {
            java.util.List<T> found = new java.util.ArrayList<>();
            for (com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode root : binding.graph().allRoots()) {
                root.visitSubtree(node -> {
                    if (type.isInstance(node)) {
                        found.add(type.cast(node));
                    }
                });
            }
            cached = java.util.List.copyOf(found);
            nodesByType.put(type, cached);
        }
        return (java.util.List<T>) cached;
    }

    private final java.util.Map<Class<?>, java.util.List<?>> nodesByType = new java.util.HashMap<>();

    /**
     * The first Blend Space node in the graph, for tooling that wants to look inside one — the
     * blend space editor's preview, whose synthesized blueprint holds exactly one.
     */
    @Nullable
    public com.lowdragmc.entitystudio.core.animgraph.nodes.BlendSpaceNode debugFindBlendSpaceNode() {
        var found = new com.lowdragmc.entitystudio.core.animgraph.nodes.BlendSpaceNode[1];
        for (AnimNode graphRoot : binding.graph().allRoots()) {
            graphRoot.visitSubtree(node -> {
                if (found[0] == null
                        && node instanceof com.lowdragmc.entitystudio.core.animgraph.nodes.BlendSpaceNode blendSpace) {
                    found[0] = blendSpace;
                }
            });
        }
        return found[0];
    }

    /**
     * The name of the state the first state machine in this graph is in, or {@code ""} when there
     * is no state machine.
     *
     * <p>"The first" is the honest scope: a graph may hold several, and this is for the ordinary
     * case of one locomotion machine plus tooling that wants to say what it is doing. Anything that
     * genuinely has two needs to name which, which is a bigger API than the question deserves today.
     *
     * <p><b>What an assertion about animation should ask.</b> Comparing poses instead asserts that
     * two clips differ — and an idle and a crouch-idle can agree closely enough to pass while the
     * machine is in entirely the wrong state.
     */
    public String activeStateName() {
        var found = new com.lowdragmc.entitystudio.core.animgraph.nodes.StateMachineNode[1];
        for (AnimNode graphRoot : binding.graph().allRoots()) {
            graphRoot.visitSubtree(node -> {
                if (found[0] == null
                        && node instanceof com.lowdragmc.entitystudio.core.animgraph.nodes.StateMachineNode machine) {
                    found[0] = machine;
                }
            });
        }
        return found[0] == null ? "" : found[0].activeStateName(this);
    }

    /**
     * The state every state machine <b>that ran this frame</b> is in, in tree order — for the graph
     * that genuinely has two (a sheathed and an armed locomotion picked by a blend), where
     * {@link #activeStateName()} answers for the first alone.
     *
     * <p>⚠️ Only the machines the blend reached. A machine on the side a blend is not showing is
     * not updated, and still holds a state — the one it was frozen in — so listing every machine
     * would say "armed" of a sheathed body for ever. What an assertion about two sets wants to know
     * is which set is <i>playing</i>. Empty before the first frame, and when there is none.
     *
     * <p>Across every subtree that runs, pose caches included: a locomotion cached to be read twice
     * (as a layered blend's base and as an upper-body slot's source) is still the machine playing,
     * and a walk of the main roots alone said such a graph had none.
     */
    public java.util.List<String> activeStateNames() {
        java.util.List<String> names = new ArrayList<>();
        for (AnimNode graphRoot : binding.graph().allRoots()) {
            graphRoot.visitSubtree(node -> {
                if (node instanceof com.lowdragmc.entitystudio.core.animgraph.nodes.StateMachineNode machine
                        && machine.updatedThisFrame(this)) {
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
        // the tree is the only thing that can actually be out of date with what will run — the same
        // reasoning AnimGraphBinding uses to discover blend spaces by walking rather than by table.
        int[] max = {graph.syncGroupCount() - 1};
        for (AnimNode root : graph.allRoots()) {
            root.visitSubtree(node -> {
                if (node instanceof com.lowdragmc.entitystudio.core.animgraph.nodes.PhasedPlayer player) {
                    max[0] = Math.max(max[0], player.syncGroup());
                }
            });
        }
        return max[0] + 1;
    }

    /**
     * How far the group moved this frame, as a fraction of a cycle. Members advance their own
     * playhead by this × their own duration, which keeps their raw time monotonic (the exit-time
     * and event windows depend on that) while locking them to each other.
     *
     * @return the delta, or {@code -1} when the group has no rate yet (first frame: run free)
     */
    public float syncPhaseDelta(int group) {
        int hosted = hostSyncGroup(group);
        if (hosted >= 0) {
            return syncHost.syncPhaseDelta(hosted);
        }
        return syncLeaderDuration[group] <= 1e-6f ? -1f : syncPhaseDelta[group];
    }

    /** A leader candidate offers its weight and its natural cycle length for next frame's choice. */
    public void reportSyncCandidate(int group, float weight, float duration) {
        reportSyncCandidate(group, weight, duration, null);
    }

    /**
     * @param clip what this candidate is playing, so the group can read the leader's sync markers.
     *             Null from a candidate with no single clip — a blend space is playing several, and
     *             which one's markers would be the group's is a question with no answer. Such a
     *             candidate can still lead; the group simply falls back to phase sync under it.
     */
    public void reportSyncCandidate(int group, float weight, float duration,
                                    @Nullable
                                    com.lowdragmc.entitystudio.core.clip.Clip clip) {
        int hosted = hostSyncGroup(group);
        if (hosted >= 0) {
            syncHost.reportSyncCandidate(hosted, weight, duration, clip);
            return;
        }
        if (weight > syncBestWeight[group] && duration > 1e-6f) {
            syncBestWeight[group] = weight;
            syncNextDuration[group] = duration;
            syncNextClip[group] = clip;
        }
    }

    /**
     * Where the group's leader is, as a marker position — or {@link MarkerSync#NONE} when this
     * group is not marker-synced this frame.
     *
     * <p><b>Derived, not published.</b> The leader does not report this; the group works it out from
     * the phase it already owns and the clip it adopted last frame, so the answer does not depend on
     * whether the leader's node has been walked yet. That is the one thing our fixed tree topology
     * cannot borrow from Unreal, which sorts its tick records to put the leader first
     * ({@code FAnimGroupInstance::GroupLeaderIndex}).
     *
     * <p>Marker sync is therefore <b>opt-in by data</b>: a group whose leader's clip carries no
     * markers gets {@code NONE} and every member runs on phase, which is what every existing
     * blueprint does today and what they keep doing until somebody marks a clip up.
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
        // The leader's own playhead, in its own clip's seconds. syncPhase is already this frame's —
        // beginSyncFrame advanced it — so this is where the leader IS, not where it was.
        return MarkerSync.positionAt(leader, leader.normalizeTime(syncPhase[group] * leader.duration()));
    }

    /**
     * Where one of this instance's sync groups lives when it is running as somebody's linked
     * layer, or {@code -1} when it owns the group itself.
     *
     * <p><b>Why this exists.</b> Sync group indices are handed out per compile, so a weapon layer
     * in its own blueprint has no way to name the host's "Locomotion" group by number. Without the
     * redirect a linked layer would keep a private phase and the classic symptom of S1 would come
     * straight back: the arms and the legs each cycling correctly and disagreeing with each other.
     * Names are all two separately compiled blueprints share, so names are what the link matches on.
     */
    private int hostSyncGroup(int group) {
        int[] map = syncHostGroups;
        return syncHost == null || map == null || group < 0 || group >= map.length ? -1 : map[group];
    }

    private void beginSyncFrame(float dt) {
        for (int g = 0; g < syncPhase.length; g++) {
            float duration = syncLeaderDuration[g];
            syncPhaseDelta[g] = duration > 1e-6f ? dt / duration : 0f;
            syncPhase[g] = wrapPhase(syncPhase[g] + syncPhaseDelta[g]);
            syncBestWeight[g] = -1f;
            syncNextDuration[g] = duration;   // keep the current rate when nothing is relevant
            syncNextClip[g] = syncLeaderClip[g];   // and the same leader's clip with it
        }
    }

    private void endSyncFrame() {
        System.arraycopy(syncNextDuration, 0, syncLeaderDuration, 0, syncLeaderDuration.length);
        System.arraycopy(syncNextClip, 0, syncLeaderClip, 0, syncLeaderClip.length);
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
     * Adds one player's contribution, pre-scaled by the weight it was updated with — to what the warping nodes read
     * whatever the mode, and to what the owner takes only under a mode that drives it: this instance's own, which for
     * a linked layer is the layer's, as Unreal consumes each linked instance by its own mode
     * ({@code SkeletalMeshComponent.cpp:4532-4536}).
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
     * Hands out the root motion of the last update into {@code dest} ({@code [dx, dy, dz, dyaw]})
     * and clears it, so a host that skips a frame cannot apply the same displacement twice.
     *
     * <p>⚠️ <b>Only what was added under a mode that drives the owner</b> ({@link #drivenRootMotion}). The players
     * add their travel to the graph whatever the mode, which is Unreal's root motion attribute
     * ({@code AnimSequence.cpp:1702-1712}): the warping nodes read that ({@link #peekRootMotion}) under every mode,
     * and only this decides whether the body moves by it.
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
     * The root motion of the last update, <b>without</b> clearing it — for a node that reads it
     * during evaluation (Foot Placement's foot speed, Unreal's {@code RootMotionTransformDelta}
     * attribute) while the host has yet to consume it.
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
     * {@code RootMotionProvider::OverrideRootMotion} as Stride Warping uses it
     * ({@code AnimNode_StrideWarping.cpp:224}), where a node that made the feet cover more ground
     * has to say so, or the body and the feet disagree by exactly the amount it warped.
     *
     * <p>⚠️ Only the translation. Unreal scales the translation of the delta and leaves its rotation
     * alone, and the yaw here is that rotation.
     */
    public void scaleRootMotion(float factor) {
        scaleTranslation(rootMotion, factor);
        scaleTranslation(drivenRootMotion, factor);
    }

    private static void scaleTranslation(float[] motion, float factor) {
        motion[0] *= factor;
        motion[1] *= factor;
        motion[2] *= factor;
    }

    /**
     * The root motion of the last update turned about {@code axis} by {@code radians} — the other
     * half of {@code RootMotionProvider::OverrideRootMotion}, as Orientation Warping uses it
     * ({@code AnimNode_OrientationWarping.cpp:347}).
     *
     * <p>A node that turned the feet onto a new direction has to turn the travel with them, or the
     * body walks where the animation was going while the legs point where the player is going —
     * which is the same disagreement Stride Warping's scale exists to avoid, in the other axis.
     *
     * <p>⚠️ <b>Only the translation</b>, exactly as Unreal does it: it calls
     * {@code RootMotionTransformDelta.SetTranslation(...)} and leaves the delta's rotation alone.
     * The yaw here is that rotation, and turning it as well would double the animation's own turn.
     */
    public void rotateRootMotion(org.joml.Vector3fc axis, float radians) {
        if (radians == 0f) {
            return;
        }
        rotateTranslation(rootMotion, axis, radians);
        rotateTranslation(drivenRootMotion, axis, radians);
    }

    private static void rotateTranslation(float[] motion, org.joml.Vector3fc axis, float radians) {
        // Rodrigues by hand rather than a JOML call on a temporary: this runs inside the per-frame
        // evaluation, where the rule is that a frame allocates nothing (doc 08 §6).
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

    /** Advances the graph: event graph, time, weights, transitions, value pins, event collection. */
    /**
     * Opt-in stopwatch for the Event Graph alone.
     *
     * <p>Lives here rather than in the client profiler because the Event Graph runs <i>inside</i>
     * {@link #update}, so timing it from outside would only ever measure both halves together —
     * which is exactly the shape of the mistake that made us optimise CPU skinning when the real
     * cost was vertex upload (doc 08 §6). Off by default: a static boolean read, no allocation, and
     * no per-instance state.
     */
    private static volatile boolean profileEventGraph;
    /** 1 = every update. See {@link #setEventUpdateInterval}. */
    private int eventUpdateInterval = 1;
    private int eventUpdateCountdown;
    /** Time owed to the Event Graph since it last ran — never dropped, only deferred. */
    private float eventPendingDt;
    private static final java.util.concurrent.atomic.AtomicLong EVENT_GRAPH_NANOS =
            new java.util.concurrent.atomic.AtomicLong();

    /**
     * Run the Event Graph once every N updates instead of every one — Unreal's Update Rate
     * Optimization, applied to the half of the work that tolerates it.
     *
     * <p>Micro-optimisation has run out here: the VM is already about four nanoseconds an
     * instruction, which is a switch dispatch plus a few array accesses. On a machine three times
     * slower than the one these numbers came from, the only lever with a multiplier on it is doing
     * the work <b>less often</b>.
     *
     * <p><b>Safe because our stateful nodes take dt.</b> {@code Interp To} eases by
     * {@code clamp(rate × dt)}, so ten updates a second with a tenth of a second each converges on
     * the same curve as sixty with a sixtieth — the accumulated delta is passed through, not
     * dropped. A design that hardcoded a per-frame step could not do this without changing how
     * everything feels.
     *
     * <p>The mechanism is here; <b>the policy is not</b>. What counts as "far enough away to run at
     * 10Hz" depends on the game, so the host decides — and a host that decides nothing keeps every
     * entity at 1, which is exactly today's behaviour.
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

    public void update(float dt) {
        beginFrame(dt);
        root.update(this, 1f, dt);
        endFrame();
    }

    /**
     * Set by {@link #runEventGraphs} and consumed by the next {@link #beginFrame}, so a step whose
     * Event Graph was run ahead of the tree walk is not charged for it twice.
     */
    private boolean eventGraphRanAhead;

    /**
     * Runs this graph's Event Graph, and every linked layer's, <b>ahead of</b> the tree walk that
     * would otherwise do it — after which {@link #update} skips that step for the same {@code dt}.
     *
     * <p><b>This exists so that the tree walk can leave the render thread when the Event Graph may not</b> —
     * one that has not run and sealed yet, or holds a node that may not leave the game thread
     * ({@link #eventGraphsReadyForWorker}). An Event Graph is a KilaGraph blueprint, and KilaGraph resolves a
     * graph's structure lazily into a {@code PreparedGraph} that is <i>shared by every executor over that graph</i>
     * and can grow during a run until it is sealed ({@code PreparedGraph.node} → {@code admit}). Unreal's
     * {@code BlueprintUpdateAnimation} is always game thread and the node tree goes to a worker through a proxy; a
     * graph of thread-safe nodes, here, goes along with the tree — our own step, doc 47 §12.
     *
     * <p>Calling this is optional. A caller that just calls {@link #update} gets exactly the previous
     * behaviour — the Event Graph runs first, inside it.
     */
    public void runEventGraphs(float dt) {
        tickEventGraph(dt);
        eventGraphRanAhead = true;
        for (AnimGraphInstance linked : linkedInstances) {
            linked.runEventGraphs(dt);
        }
    }

    /**
     * Whether every Event Graph in this tree says it can run on a worker
     * ({@link EventGraphRunner#readyForWorker()}).
     *
     * <p><b>All or nothing, and that is the point.</b> A base graph and the layers linked into it
     * update as one tree, in one order; running half of them ahead on the render thread and half
     * inside the tree walk would mean an overlay reading the base's parameters from the wrong side
     * of its own update. So one unready runner anywhere keeps the whole tree on the render thread —
     * which costs a frame of the saving and cannot cost correctness.
     *
     * <p>Asked every frame rather than cached: readiness is a state machine that can move in either
     * direction (an asset is re-saved, a seal is breached), and a cache of it here would be a second
     * thing to invalidate.
     */
    /** This instance's Event Graph runner, or null when the blueprint carries none. */
    @Nullable
    public EventGraphRunner eventGraph() {
        return eventGraph;
    }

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
     * FIRST, and inside update() rather than as something callers must remember: a variable the Event
     * Graph computes has to be the value this same update reads, or the character reacts one frame
     * late to everything it derives.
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
     * Everything an update does around the tree walk itself. Split out because an instance running
     * as somebody's <b>linked layer</b> needs all of it — its own Event Graph, its own sync frame,
     * its own pose caches — but must NOT have its Main root walked: the host decides which of its
     * roots run, and Main is not one of them.
     */
    private void beginFrame(float dt) {
        frame++;
        if (eventGraphRanAhead) {
            eventGraphRanAhead = false;   // this step's Event Graph already ran — see runEventGraphs
        } else {
            tickEventGraph(dt);
        }
        events.clear();
        // ⚠️ What the previous update queued is gone here whether or not anybody dispatched it. The
        // host dispatches between the join and the next update — see dispatchNotifies — and a host
        // that never does loses one update's notifies rather than accumulating them for ever.
        notifyQueue.reset();
        updatedLayerRootCount = 0;
        java.util.Arrays.fill(rootMotion, 0f);
        java.util.Arrays.fill(drivenRootMotion, 0f);
        System.arraycopy(curveValues, 0, previousCurveValues, 0, curveCount);
        java.util.Arrays.fill(curveValues, 0, curveCount, 0f);
        // pruned branches are simply never recorded, so the arrays have to start from zero. Read once
        // into a local: a tool switching debugging off nulls the field, and two reads could straddle it
        float[] weights = debugWeights;
        if (weights != null) {
            java.util.Arrays.fill(weights, 0f);
        }
        float[] nodeWeights = debugNodeWeights;
        if (nodeWeights != null) {
            java.util.Arrays.fill(nodeWeights, 0f);
        }
        beginSyncFrame(dt);
        // Linked layers open their frame before ANY of our tree walks into them — and that means
        // before the pose caches, not just before the main tree. A Linked Anim Layer node may sit
        // inside a Save Cached Pose subtree, and the cache loop below advances it; if the
        // implementation's own frame opened afterwards it would clear the root motion and the
        // events that update had just produced, so the layer would animate but never travel and
        // never fire a notify. It would also read last frame's parameters, since its Event Graph
        // runs on the way in.
        for (AnimGraphInstance linked : linkedInstances) {
            linked.beginLinkedFrame(dt, this);
        }
        // caches update ahead of the main tree, gated by last frame's user weights
        CompiledAnimGraph graph = binding.graph();
        for (int i = 0; i < cachePoses.length; i++) {
            cacheLastMax[i] = cacheThisMax[i];
            cacheThisMax[i] = 0f;
            cacheEvaluated[i] = false;
            if (cacheLastMax[i] >= com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode.RELEVANCY_EPS) {
                graph.cache(i).root().update(this, cacheLastMax[i], dt);
            }
        }
    }

    private void endFrame() {
        endSyncFrame();
        for (AnimGraphInstance linked : linkedInstances) {
            linked.endLinkedFrame(this);
        }
    }

    /** Produces the final local pose. {@code out} must be sized to the bound skeleton. */
    public void evaluate(LocalPose out) {
        root.evaluate(this, out);
        if (pool.outstanding() != 0) {
            throw new IllegalStateException("pose pool imbalance after evaluate: " + pool.outstanding());
        }
    }

    /** Resets everything to initial state (players to start, state machines to entry). */
    public void resetToInitial() {
        // a window the playhead was inside is cut short, not left open across a rewind
        endNotifyStates();
        java.util.Arrays.fill(syncPhase, 0f);
        java.util.Arrays.fill(syncLeaderDuration, 0f);
        // nor do the curves of before the rewind reach its first update (a Blend's Curve alpha reads the previous
        // one) — Unreal's proxy drops its curves on Uninitialize (AnimInstanceProxy.cpp:463)
        java.util.Arrays.fill(curveValues, 0, curveCount, 0f);
        java.util.Arrays.fill(previousCurveValues, 0, curveCount, 0f);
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
        // A linked implementation is part of what this graph is currently playing, so "back to the
        // start" has to mean all of it. Without this the transport's Stop rewinds the locomotion
        // and leaves the weapon layer mid-swing. Safe to recurse: linkLayers refuses a link that
        // would close a cycle.
        for (AnimGraphInstance linked : linkedInstances) {
            linked.resetToInitial();
        }
    }

    // ---- animation layers (design doc 06 §5.15)

    /**
     * The instances implementing one or more of this graph's layers. Rebuilt whenever a link
     * changes, never per frame: the host has to open and close their frames, and re-deriving a set
     * that changes once an hour sixty times a second would be a strange way to spend a budget.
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
     * The poses a caller published for the layer currently being evaluated. A STACK, not one slot
     * per layer: layers nest, and each call site has its own inputs (see
     * {@link com.lowdragmc.entitystudio.core.animgraph.nodes.LayerInputPoseNode}). It grows to the
     * deepest nesting ever reached and never allocates again.
     */
    private LocalPose[] layerInputs = new LocalPose[0];
    private int layerInputTop;
    private int layerInputBase = -1;
    /** Layer roots already advanced this frame — see {@link #updateLayerRoot}. */
    private String[] updatedLayerRoots = new String[0];
    private int updatedLayerRootCount;

    /** A layer root of this graph by name, or {@code null} — Main is never a layer. */
    @Nullable
    public AnimNode layerRoot(String layerName) {
        return CompiledAnimGraph.MAIN_ROOT.equals(layerName) ? null : binding.graph().root(layerName);
    }

    /**
     * Whether this graph declares that layer with exactly that input pose signature.
     *
     * <p>The rule itself lives on {@link com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer};
     * spelling it out a second time here is how the two would eventually disagree about what
     * "same signature" means.
     */
    public boolean implementsLayer(String layerName, String[] inputNames) {
        var declared = binding.graph().layer(layerName);
        return declared != null
                && declared.matches(com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer
                        .of(layerName, inputNames));
    }

    /**
     * Advances one of this graph's layer roots on behalf of the blueprint that linked to it.
     *
     * <p><b>At most once per frame per root</b>, however many call sites point at it. A linked
     * implementation has ONE root for a layer — unlike the Self path, where each call site gets its
     * own inlined body — so two call sites calling it twice would advance one playhead by twice the
     * delta, fire its notifies twice, and double its root motion. The symptom would be that a layer
     * plays at 1× until you link it and then at 2×, which is the sort of thing that gets blamed on
     * the animation.
     */
    public void updateLayerRoot(String layerName, float weight, float dt) {
        AnimNode layer = layerRoot(layerName);
        if (layer == null || !markLayerRootUpdated(layerName)) {
            return;
        }
        layer.update(this, weight, dt);
    }

    /** @return false when this root has already run this frame. Linear scan: layers are few. */
    private boolean markLayerRootUpdated(String layerName) {
        for (int i = 0; i < updatedLayerRootCount; i++) {
            if (updatedLayerRoots[i].equals(layerName)) {
                return false;
            }
        }
        if (updatedLayerRootCount == updatedLayerRoots.length) {
            updatedLayerRoots = java.util.Arrays.copyOf(updatedLayerRoots,
                    Math.max(4, updatedLayerRootCount * 2));
        }
        updatedLayerRoots[updatedLayerRootCount++] = layerName;
        return true;
    }

    /**
     * Points every {@code Linked Anim Layer} call site in this graph that {@code impl} implements
     * at {@code impl} — Unreal's {@code Link Anim Class Layers}. {@code null} sends them all back
     * to this blueprint's own implementations.
     *
     * <p><b>Nothing else is touched.</b> Not the state machines, not the playheads, not the sync
     * phases, not the pose caches: linking writes one reference into one node's state slot per call
     * site. That is the whole reason the swap is a link and not a rebuild — a character can change
     * weapon mid-stride and keep the stride.
     *
     * @return how many call sites now point at {@code impl}
     * @throws IllegalArgumentException when the implementation was bound to a different skeleton:
     *         its poses would be indexed by joint numbers that mean something else here
     */
    public int linkLayers(@Nullable AnimGraphInstance impl) {
        if (impl != null) {
            requireSameSkeleton(impl);
            if (wouldCycle(impl)) {
                return 0;
            }
        }
        int linked = 0;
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
        return linked;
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

    /** Every {@code Linked Anim Layer} node in this graph, across all roots and pose caches. */
    private List<LinkedAnimLayerNode> layerCallSites() {
        List<LinkedAnimLayerNode> found = new ArrayList<>();
        for (AnimNode graphRoot : binding.graph().allRoots()) {
            graphRoot.visitSubtree(node -> {
                if (node instanceof LinkedAnimLayerNode call) {
                    found.add(call);
                }
            });
        }
        return found;
    }

    /**
     * Whether linking {@code impl} would close a loop — it being us, or something that already
     * (transitively) links back to us.
     *
     * <p>Refused rather than survived. The per-node re-entrancy flag saves {@code evaluate}, but
     * nothing saves the rest: the {@code syncHost} chain becomes circular so
     * {@link #syncPhaseDelta} recurses until the stack ends, and the frames open each other in a
     * ring so an Event Graph runs twice with the same delta. Both were reproduced. A cycle has no
     * sensible meaning anyway — there is no "first" implementation in a ring of them.
     */
    private boolean wouldCycle(AnimGraphInstance impl) {
        if (impl == this) {
            return true;
        }
        java.util.Set<AnimGraphInstance> seen =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.ArrayDeque<AnimGraphInstance> pending = new java.util.ArrayDeque<>(impl.linkedInstances);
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
     * The implementations currently linked into this graph. The host needs them to hand each one
     * the same {@link com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunction} host and the
     * same gameplay context this instance gets — a linked blueprint has its own variable table, and
     * nothing would ever write to it otherwise.
     */
    public List<AnimGraphInstance> linkedInstances() {
        return linkedInstances;
    }

    /**
     * Bumped whenever the linked set changes, so a host can cache whatever it derives from that set
     * instead of rebuilding it every frame.
     */
    public int linkGeneration() {
        return linkGeneration;
    }

    private int linkGeneration;

    /** Takes an implementation into our frame: same host, and our sync groups where names agree. */
    private void adopt(AnimGraphInstance impl) {
        impl.setHost(host);
        // ⚠️ And the montages. A Slot node inside a linked layer reads them exactly as one in the
        // main graph does, and without this it reads null — the layer shows the source pose and
        // every montage is silently invisible in a layered blueprint.
        impl.setMontagePlayer(montages);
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
        // notifies are NOT — each instance dispatches its own, see dispatchNotifies
        parent.events.addAll(events);
        events.clear();
        hoistCurvesTo(parent);
    }

    /**
     * Adds this layer's blended curve values into the graph that linked it.
     *
     * <p>In Unreal a curve travels <b>with the pose</b>: a linked layer's output carries it, and it
     * blends into the parent along with the bones. Ours are accumulated per instance rather than
     * carried on the pose, so the handover is explicit — and it has to exist, or a weapon overlay's
     * {@code FootIK} would be computed and then thrown away, which reads as "my curve node returns
     * zero" with nothing anywhere to explain it.
     *
     * <p>By name, not by index: the two graphs have separate tables built from their own clips. The
     * mapping is worked out once per (layer, parent) pair rather than per frame, and the parent
     * <b>interns</b> names it does not have — otherwise a curve only the overlay's clips define
     * would be dropped exactly as silently.
     */
    private void hoistCurvesTo(AnimGraphInstance parent) {
        if (curveCount == 0) {
            return;
        }
        int[] map = curveMapTo(parent);
        for (int i = 0; i < curveCount; i++) {
            parent.curveValues[map[i]] += curveValues[i];
        }
    }

    /**
     * The other way: what the previous update finished with is the <b>parent's</b> table, the whole graph's — Unreal
     * copies the main instance's curves into every linked one after it evaluates ({@code LinkedInstance->
     * CopyCurveValues}, {@code SkeletalMeshComponent.cpp:3293-3298}). So a Two Way Blend inside a layer reads a curve
     * the base locomotion plays, as the same body inlined in the parent would. Called once the parent has kept its
     * own table, before any of this layer walks.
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

    // ---- layer input poses (published by LinkedAnimLayerNode, read by LayerInputPoseNode)

    /**
     * Reserves room for {@code count} input poses and returns the previous base, which the caller
     * must hand back to {@link #endLayerInputs}.
     */
    public int beginLayerInputs(int count) {
        if (layerInputTop + count > layerInputs.length) {
            layerInputs = java.util.Arrays.copyOf(layerInputs, Math.max(4, (layerInputTop + count) * 2));
        }
        int previous = layerInputBase;
        layerInputBase = layerInputTop;
        layerInputTop += count;
        return previous;
    }

    public void setLayerInput(int index, LocalPose pose) {
        layerInputs[layerInputBase + index] = pose;
    }

    /** The caller's pose for that input, or {@code null} when read outside a layer call. */
    @Nullable
    public LocalPose layerInput(int index) {
        if (layerInputBase < 0 || index < 0) {
            return null;
        }
        int slot = layerInputBase + index;
        return slot < layerInputTop ? layerInputs[slot] : null;
    }

    public void endLayerInputs(int previousBase) {
        for (int i = layerInputBase; i < layerInputTop; i++) {
            layerInputs[i] = null;   // the poses go back to the pool; do not keep them reachable
        }
        layerInputTop = layerInputBase;
        layerInputBase = previousBase;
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
    private volatile java.util.Map<String, com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot> poseSnapshots =
            java.util.Map.of();

    /** Keeps {@code snapshot} under its name for the Pose Snapshot node — UE's {@code SavePoseSnapshot}, one per name. */
    public synchronized void savePoseSnapshot(com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot snapshot) {
        java.util.Map<String, com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot> next =
                new java.util.HashMap<>(poseSnapshots);
        next.put(snapshot.snapshotName(), snapshot);
        poseSnapshots = java.util.Map.copyOf(next);
    }

    /** The snapshot saved under {@code name}, or null — UE's {@code GetPoseSnapshot}. */
    @Nullable
    public com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot poseSnapshot(String name) {
        return poseSnapshots.get(name);
    }

    /** UE's {@code RemovePoseSnapshot}. */
    public synchronized void removePoseSnapshot(String name) {
        if (poseSnapshots.containsKey(name)) {
            java.util.Map<String, com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot> next =
                    new java.util.HashMap<>(poseSnapshots);
            next.remove(name);
            poseSnapshots = java.util.Map.copyOf(next);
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

    // ---- named curves (design doc README §4.1; Unreal's FBlendedCurve)

    /**
     * The table index for a curve name, <b>creating one</b> if this graph has not seen it.
     *
     * <p>For whoever is about to read or write that curve repeatedly: resolve once, keep the index.
     * A reader that interns a name nothing writes simply reads 0 forever, which is the honest answer
     * and distinguishable — {@link #curveIndex} still reports whether anything ever claimed it.
     */
    public int internCurve(String name) {
        int existing = curveIndex(name);
        if (existing >= 0) {
            return existing;
        }
        if (curveCount == curveNames.length) {
            int grown = Math.max(4, curveNames.length * 2);
            curveNames = java.util.Arrays.copyOf(curveNames, grown);
            curveValues = java.util.Arrays.copyOf(curveValues, grown);
            previousCurveValues = java.util.Arrays.copyOf(previousCurveValues, grown);
        }
        curveNames[curveCount] = name;
        curveValues[curveCount] = 0f;
        previousCurveValues[curveCount] = 0f;
        return curveCount++;
    }

    /**
     * The table index for a curve name, or {@code -1}.
     *
     * <p>A linear scan on purpose: a graph carries a handful of curves, an array walk over that many
     * interned strings beats a hash lookup, and it allocates nothing. Everything that reads a curve
     * per frame resolves its index once and keeps it.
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
        }
    }

    public float curveValue(int index) {
        return index >= 0 && index < curveCount ? curveValues[index] : 0f;
    }

    /** What the previous update finished with for that curve — see {@link #previousCurveValues}. */
    public float previousCurveValue(int index) {
        return index >= 0 && index < curveCount ? previousCurveValues[index] : 0f;
    }

    /**
     * What the last update blended for that curve, or 0 for a name nothing produced.
     *
     * <p><b>One update behind whoever reads it from the Event Graph</b>, and Unreal is too: curves
     * are produced while the pose graph walks, and the Event Graph runs before that walk so the pose
     * graph can read what it derives. {@code UAnimInstance::GetCurveValue} reads the proxy's
     * animation curves, which are filled during evaluation ({@code AnimInstance.cpp:2184-2193}), so
     * a {@code BlueprintUpdateAnimation} sees the previous frame's there as well.
     */
    public float curveValue(String name) {
        return curveValue(curveIndex(name));
    }

    // ---- state-change events

    public void pushEvent(GraphEvent event) {
        events.add(event);
    }

    /**
     * Hands out every state change collected by the last update, then clears the buffer.
     *
     * <p>⚠️ Called only by tests — see {@link GraphEvent} for why it is still here.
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
     * The dispatcher: which windows are open, and — as a {@code BranchingPointSink} — where the
     * montage player sends its branching points so that they sit in the same table.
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
    public void addNotifyListener(java.util.function.Consumer<NotifyFire> listener) {
        notifyDispatcher.addListener(listener);
    }

    public void removeNotifyListener(java.util.function.Consumer<NotifyFire> listener) {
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
     * Delivers what the last update queued — <b>on the game thread, after that update has been
     * joined</b>.
     *
     * <p>This is the far end of a notify, and the place its thread is decided. The tree walk that
     * found the crossing may have been on a worker; the handler it reaches may spawn a particle,
     * deal damage or set a variable another entity reads. Unreal separates the two in exactly this
     * way — {@code FAnimNotifyQueue} is filled during the parallel update and
     * {@code ConditionallyDispatchQueuedAnimEvents} runs on the game thread after it
     * ({@code SkeletalMeshComponent.cpp:2114-2135}) — and so does this.
     *
     * <p><b>Each instance dispatches its own, linked layers first.</b> A linked layer runs its own
     * blueprint with its own Event Graph, so its notify belongs to that graph; Unreal's
     * {@code ConditionallyDispatchQueuedAnimEvents} calls each linked instance before the main one.
     *
     * <p>Routing is the notify type's own: a named one comes back here as
     * {@link #onNamedNotify} and enters the Event Graph, a montage one reaches the player, a
     * sound plays. Listeners see every delivery afterwards.
     *
     * @param deltaSeconds how much time the update covered — what a state's tick reports
     */
    public void dispatchNotifies(float deltaSeconds) {
        for (AnimGraphInstance linked : linkedInstances) {
            linked.dispatchNotifies(deltaSeconds);
        }
        // what the montages queued before the fork joins the graph's own crossings here, after
        // it: one dispatch, one active-state table, one order (points, then ends, begins, ticks).
        // ⚠️ On the root instance only: the layers share the player, and were the first of them
        // to look allowed to drain the queue, the montage's notifies would go to the layer's Event
        // Graph and its state windows would be tracked by a dispatcher a relink can discard.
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
     * Ends every active state notify now, as cut short — the instance is going away, or a preview
     * was reset. Unreal's {@code EndNotifyStates}. Layers first, like {@link #dispatchNotifies}.
     */
    public void endNotifyStates() {
        for (AnimGraphInstance linked : linkedInstances) {
            linked.endNotifyStates();
        }
        if (notifyDispatcher.activeCount() != 0) {
            notifyDispatcher.endAll();
        }
    }

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(AnimGraphInstance.class);

    /**
     * Whether a player in {@code group} playing {@code clip} is the group's leader — the one whose
     * notifies fire by default ({@code FAnimNotifyQueue::AddAnimNotifies}'s {@code bSrcIsLeader},
     * {@code AnimNotifyQueue.cpp:60}).
     *
     * <p>By clip, because that is what the group remembers of its leader (see
     * {@link #syncMarkerPosition}). A group whose leader reported no clip — a blend space — has no
     * single clip to name, and then every member counts as leading rather than none of them.
     */
    public boolean isSyncLeader(int group, @Nullable com.lowdragmc.entitystudio.core.clip.Clip clip) {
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
     * Installs what derives this graph's parameters, replacing whatever was there.
     *
     * <p>Per instance, not per binding: the runner holds this entity's cross-frame state (a damped
     * value's memory, an edge detector's last sample), so two entities playing one blueprint must
     * not share one.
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
     * The montages playing on the component this graph belongs to — what every Slot node reads.
     * Set by the component that owns both; null in a graph nothing plays montages on.
     */
    public void setMontagePlayer(@Nullable
                                 MontagePlayer montages) {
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
     * The mover this graph reads, when something has chosen one for it.
     *
     * <p>Unreal's {@code BlueprintInitializeAnimation} caching {@code TryGetPawnOwner()} into a
     * variable, at the stage this project has reached: something outside decides which movement
     * component the graph is about, and the graph asks for it rather than assuming it belongs to the
     * entity it is drawn on. <b>Null means there is no mover</b>, and the nodes that read it answer
     * zero — there is nothing else for them to fall back to, deliberately.
     *
     * <p>{@code Object} for the same reason {@link #host} is: this layer may not name a type that
     * lives in {@code runtime}. The one reader casts.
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
    public void setRigToWorld(org.joml.Matrix4f matrix) {
        rigToWorld.set(matrix);
        for (AnimGraphInstance linked : linkedInstances) {
            linked.setRigToWorld(matrix);
        }
    }

    /** ⚠️ Read-only by contract: the nodes read it on a worker while nothing writes it. */
    public org.joml.Matrix4f rigToWorld() {
        return rigToWorld;
    }

    /** See {@link #groundProbe}. The host installs it when it binds the graph; linked layers share it. */
    public void setGroundProbe(com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe probe) {
        this.groundProbe = probe == null ? com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe.NONE : probe;
        for (AnimGraphInstance linked : linkedInstances) {
            linked.setGroundProbe(probe);
        }
    }

    public com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe groundProbe() {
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
     * Runs a program whose result is three wide and reads the three registers — what a vector pin
     * evaluates. The compiler guarantees the width ({@code vectorPin}); a narrower program read
     * here would hand back whatever the registers past its result happen to hold.
     */
    public org.joml.Vector3f runExprVector(ExprProgram program, org.joml.Vector3f dest) {
        program.run(params, exprCtx, exprRegs, host);
        int base = program.resultRegister();
        return dest.set(exprRegs[base], exprRegs[base + 1], exprRegs[base + 2]);
    }

    public boolean runExprBool(ExprProgram program) {
        return program.run(params, exprCtx, exprRegs, host) > 0.5f;
    }
}
