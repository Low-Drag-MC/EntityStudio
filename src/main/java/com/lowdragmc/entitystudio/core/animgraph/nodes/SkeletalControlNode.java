package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.AlphaInputType;
import com.lowdragmc.entitystudio.core.animgraph.control.AlphaSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.SkeletalControlAlpha;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.function.Consumer;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>A node that moves some bones of the pose flowing through it</b> — Unreal's
 * {@code FAnimNode_SkeletalControlBase} ({@code AnimNode_SkeletalControlBase.cpp}), the base of
 * its thirty-three bone controllers: Observe Bone, Modify Bone, Two Bone IK, Leg IK, Look At,
 * Foot Placement and the rest. Design doc 36 §3.3.
 *
 * <h2>What the base does and what the node does</h2>
 *
 * <p>The base owns everything the thirty-three have in common, in Unreal's order
 * ({@code Update_AnyThread} :59-117 and {@code EvaluateComponentSpace_AnyThread} :143-202):
 * <ol>
 *   <li>the <b>source always updates and evaluates</b>, whatever this node decides;</li>
 *   <li>the LOD gate ({@link SkeletalControlAlpha#lodThreshold}); a node below it does not even
 *       read its pins;</li>
 *   <li>the alpha, by one of three recipes ({@link AlphaInputType}), clamped to {@code [0, 1]};</li>
 *   <li>below {@link #RELEVANCY_EPS} nothing else happens and the pose passes through;</li>
 *   <li>{@link #isValidToEvaluate}: are the bones the node names on this rig? If not, nothing
 *       else happens either — a node naming a bone the rig lacks is a pass-through, not a crash;</li>
 *   <li>the local pose is composed into component space ({@link ModelPose}), the node reads it
 *       and hands back the bones it moved ({@link BoneTransforms});</li>
 *   <li>the writes go back into the local pose and, at an alpha below 1, are blended towards what
 *       the animation had <b>in local space</b>.</li>
 * </ol>
 *
 * <p>A node implements the four hooks and nothing else: {@link #initializeBoneReferences},
 * {@link #isValidToEvaluate}, {@link #updateInternal} and {@link #evaluateSkeletalControl}.
 *
 * <h2>⚠️ Component space is made here, per node</h2>
 *
 * <p>Unreal's controls take a {@code FComponentSpacePoseLink}: the graph converts once and every
 * control downstream shares the result. This graph flows local poses only ({@code POSE_LOCAL}), so
 * each control composes its own {@link ModelPose} from the pose it is handed — the precedent
 * {@link AnimDynamicsNode} set (doc 36 §2.2). One forward pass over the rig per control; two
 * controls in a row pay it twice. A shared component-space stage is a change to the graph's pin
 * vocabulary and is not this node's to make.
 *
 * <h2>⚠️ The write-back is a re-walk, not Unreal's lazy pose</h2>
 *
 * <p>Unreal's {@code LocalBlendCSBoneTransforms} ({@code BonePose.h:769-860}) sets each written
 * bone into a component-space pose that re-derives locals on demand, and therefore <i>requires</i>
 * the writes sorted parent-first. Here the writes go in all at once and the rig is re-walked from
 * the lowest written joint to the highest: a written joint takes its new matrix and gets its local
 * derived against its parent's <b>current</b> matrix; an unwritten joint in that range is recomposed
 * so that a child of a moved bone moves with it. Order-free by construction, so the constraint is
 * dropped rather than copied — see {@link BoneTransforms}.
 *
 * <p>The half-weight blend is then per written joint in local space
 * ({@link LocalPose#blendJoint}), which is exactly Unreal's {@code BlendWith(SavedLocal, 1 - Alpha)}
 * — and, unlike {@link AnimDynamicsNode}'s whole-pose lerp, costs three joints' worth for a
 * three-joint control.
 *
 * @param <S> the node's per-instance state, a subclass of {@link State} when it has anything to add
 */
public abstract class SkeletalControlNode<S extends SkeletalControlNode.State> extends AnimNode {

    /** What the compiler hands every skeletal control besides its own options. */
    public record Links(AnimNode source, SkeletalControlAlpha alpha, ValuePin alphaPin, ValuePin enabledPin) {}

    protected final AnimNode source;
    private final SkeletalControlAlpha alpha;
    private final ValuePin alphaPin;
    private final ValuePin enabledPin;
    /** The node's own settings table, as compiled — what an instance with nothing wired reads. */
    private final Object settings;

    private final SettingsPins pins;

    protected SkeletalControlNode(Links links, int stateSlot) {
        this(links, null, SettingsPins.NONE, stateSlot);
    }

    /** For a node whose settings table has fields an author may wire ({@link SettingsPins}). */
    protected SkeletalControlNode(Links links, Object settings, SettingsPins pins, int stateSlot) {
        super(stateSlot);
        this.source = links.source();
        this.alpha = links.alpha();
        this.alphaPin = links.alphaPin();
        this.enabledPin = links.enabledPin();
        this.settings = settings;
        this.pins = pins;
    }

    /**
     * Everything the base remembers per graph instance. A node with state of its own extends this
     * and returns it from {@link #newState}.
     */
    public static class State {
        final ModelPose model;
        /** The animation's own locals of the joints written this frame — what a partial alpha blends back to. */
        final LocalPose saved;

        final BoneTransforms writes;
        /** The alpha recipe's memory — its clamp's smoothing, its fade, its curve. */
        final AlphaSettings.State alphaState = new AlphaSettings.State();
        /** Unreal's {@code ActualAlpha}: what the last update made of the pins, 0 when gated off. */
        float actualAlpha;
        /**
         * How much of the graph's output this node's branch is contributing — Unreal's
         * {@code Context.GetFinalBlendWeight()}, recorded because the weight is handed to every node
         * on the way down anyway.
         *
         * <p>⚠️ Not the same thing as {@link #actualAlpha}. The alpha is what the author set on this
         * node; this is how much the branch it sits in counts for right now. A control fading out
         * through a state transition has a full alpha and a falling weight.
         */
        float blendWeight;
        /**
         * <b>This branch's own root motion this update</b>, {@code [dx, dy, dz, dyaw]}, at full weight — Unreal's root
         * motion attribute as it reaches this node. Taken as what the instance's travel grew by while the source
         * updated, over {@link #blendWeight}: a graph's travel is one sum, weighted by everything above each player, so
         * read whole it is diluted by every blend this node sits under (a slot fading its source out for a montage) and
         * carries every branch beside it.
         */
        final float[] branchRootMotion = new float[4];

        float deltaSeconds;
        /** {@link #isValidToEvaluate} as of the last update. */
        boolean valid;
        /**
         * Whether the update before the current one reached {@link #updateInternal} — Unreal's
         * {@code UpdateCounter.WasSynchronizedCounter}, which a node with history (Foot Placement)
         * reads to start afresh after a spell of being gated off or weightless.
         */
        boolean wasRelevant;

        boolean relevant;
        /**
         * Whether this control actually wrote bones on the frame just evaluated — false while its
         * alpha is below {@code RELEVANCY_EPS}, while its bones are missing, and when the solver ran
         * and chose to write nothing.
         *
         * <p>⚠️ It says nothing about a node the graph <b>did not reach</b> this frame: the flag is
         * cleared at the top of {@link #evaluate}, so a node behind a branch that was not taken
         * keeps whatever it last said. Ask it of controls on the path being evaluated, which is
         * what a skeletal control on a main graph always is.
         *
         * <p>⚠️ <b>This is the only honest way to ask "is this control off right now".</b> A node's
         * own per-leg flags are written inside {@code evaluateSkeletalControl}, so a control that
         * has stopped running keeps whatever it last said — the readout freezes at "yes, I moved
         * the leg" exactly when the answer has become no. Asking the settings instead
         * ({@link #alpha()}) reports what the author wired, not what the curve made of it this
         * frame. A test that wants to assert "a full-body montage owns the legs" has to read this.
         */
        boolean evaluated;
        /** The settings this instance reads — see {@link SettingsPins#instanceCopy}. */
        Object settings;
        // scratch for the write-back, so a frame allocates nothing
        final Matrix4f scratch = new Matrix4f();
        final Vector3f translation = new Vector3f();
        final Quaternionf rotation = new Quaternionf();
        final Vector3f scale = new Vector3f();

        protected State(int jointCount) {
            model = new ModelPose(jointCount);
            saved = new LocalPose(jointCount);
            writes = new BoneTransforms(jointCount);
        }

        /** The component-space pose the control last read, for a gizmo. */
        public ModelPose model() {
            return model;
        }

        /** Whether this control ran on the frame just evaluated — see {@link #evaluated}. */
        public boolean hasEvaluated() {
            return evaluated;
        }
    }

    // ---- the hooks

    /** {@code InitializeBoneReferences}: resolve the node's bone names against this rig, into the state. */
    protected abstract void initializeBoneReferences(Skeleton skeleton, S state);

    /** {@code IsValidToEvaluate}: whether every bone the node needs resolved. */
    protected abstract boolean isValidToEvaluate(Skeleton skeleton, S state);

    /** {@code UpdateInternal}: per-frame work that is not the solve — reading pins, advancing timers. */
    protected void updateInternal(AnimGraphInstance instance, S state, float dt) {}

    /**
     * {@code EvaluateSkeletalControl_AnyThread}: read {@code model} (and {@code local}), and hand
     * back the moved bones in {@code out}, in component space. A node that only looks — Observe
     * Bone — writes nothing and the pose passes through.
     */
    protected abstract void evaluateSkeletalControl(
            AnimGraphInstance instance,
            Skeleton skeleton,
            S state,
            ModelPose model,
            LocalPose local,
            BoneTransforms out);

    /** The state this node keeps per instance; override to return a subclass. */
    @SuppressWarnings("unchecked")
    protected S newState(AnimGraphBinding binding) {
        return (S) new State(binding.skeleton().jointCount());
    }

    /**
     * Unreal's {@code UpdateComponentPose_AnyThread}: the source's update. Rigid Body overrides it to hold the incoming
     * pose still (its Freeze Incoming Pose On Start).
     */
    protected void updateSource(AnimGraphInstance instance, S state, float weight, float dt) {
        source.update(instance, weight, dt);
    }

    /** Unreal's {@code EvaluateComponentPose_AnyThread}: the source's pose, whatever this node then decides. */
    protected void evaluateSource(AnimGraphInstance instance, S state, LocalPose out) {
        source.evaluate(instance, out);
    }

    // ---- the base

    @Override
    protected final Object createState(AnimGraphBinding binding) {
        S s = newState(binding);
        s.settings = pins.instanceCopy(settings);
        return s;
    }

    /**
     * The settings table this instance reads: the compiled one, with whatever the author wired
     * written over it this update. A node reads its pinnable fields through here rather than
     * through its own field, or a wired pin is a port that changes nothing.
     */
    @SuppressWarnings("unchecked")
    protected final <T> T settings(S s) {
        return (T) s.settings;
    }

    /** The same, from outside — what this instance's settings are after its last update. */
    public Object instanceSettings(AnimGraphInstance instance) {
        return state(instance).settings;
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        S s = state(instance);
        s.alphaState.reinitialize();
        s.actualAlpha = 0f;
        s.valid = false;
        s.relevant = false;
        s.wasRelevant = false;
        // interned rather than looked up per frame: a name nothing produces reads 0 forever, which
        // is what Unreal's GetCurveValue answers for an unknown curve too
        s.alphaState.curveIndex = alpha.readsCurve() ? instance.internCurve(alpha.alphaCurveName) : -1;
        initializeBoneReferences(instance.binding().skeleton(), s);
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        visitor.accept(source);
    }

    @Override
    protected final void updateNode(AnimGraphInstance instance, float weight, float dt) {
        S s = state(instance);
        instance.peekRootMotion(s.branchRootMotion);
        // the source runs whatever this node decides — Unreal's UpdateComponentPose_AnyThread is
        // unconditional (:75), and a control gated off must not freeze the animation below it
        updateSource(instance, s, weight, dt);
        instance.rootMotionSince(s.branchRootMotion, weight);
        s.deltaSeconds = dt;
        s.blendWeight = weight;
        s.actualAlpha = 0f;
        s.valid = false;
        s.wasRelevant = s.relevant;
        s.relevant = false;
        if (!lodEnabled(instance)) {
            return; // ⚠️ not even the pins: Unreal evaluates the exposed inputs inside the gate (:80)
        }
        pins.apply(instance, s.settings);
        s.actualAlpha = clampAlpha(AlphaPins.alpha(alpha, s.alphaState, instance, alphaPin, enabledPin, false, dt));
        if (s.actualAlpha >= RELEVANCY_EPS) {
            Skeleton skeleton = instance.binding().skeleton();
            s.valid = isValidToEvaluate(skeleton, s);
            if (s.valid) {
                s.relevant = true;
                updateInternal(instance, s, dt);
            }
        }
    }

    /**
     * Unreal's {@code IsLODEnabled}: a threshold of −1 is every tier, otherwise the control runs
     * while the instance's tier is at or below it.
     */
    private boolean lodEnabled(AnimGraphInstance instance) {
        return alpha.lodThreshold < 0 || instance.lodLevel() <= alpha.lodThreshold;
    }

    @Override
    public final void evaluate(AnimGraphInstance instance, LocalPose out) {
        S s = state(instance);
        evaluateSource(instance, s, out);
        s.evaluated = false;
        if (s.actualAlpha < RELEVANCY_EPS || !s.valid) {
            return;
        }
        Skeleton skeleton = instance.binding().skeleton();
        s.model.computeFrom(skeleton, out);
        s.writes.clear();
        evaluateSkeletalControl(instance, skeleton, s, s.model, out, s.writes);
        // ⚠️ Settled AFTER the solve, not before it. A control the alpha let run and that then
        // decided to write nothing — an orientation warp handed an angle of zero, a solver whose
        // effector is already where it wants it — has not touched these bones, and "did this control
        // own these bones this frame" is the only question anything asks this. Set before the solve
        // it answered yes for a node that did nothing, which is what a gizmo drew arrows from.
        s.evaluated = s.writes.count() > 0;
        if (s.evaluated) {
            writeBack(skeleton, s, out);
        }
    }

    /**
     * The re-walk described in the class note: written joints take their component-space matrix
     * and get a local derived against their parent's current one; unwritten joints between the
     * first and last write are recomposed under whatever their parent now is; then the written
     * joints are blended back towards the animation by {@code 1 − alpha} in local space.
     */
    private void writeBack(Skeleton skeleton, S s, LocalPose out) {
        BoneTransforms writes = s.writes;
        int first = Integer.MAX_VALUE;
        int last = -1;
        for (int i = 0; i < writes.count(); i++) {
            int joint = writes.joint(i);
            first = Math.min(first, joint);
            last = Math.max(last, joint);
            s.saved.copyJoint(joint, out);
        }
        for (int joint = first; joint <= last; joint++) {
            int parent = skeleton.joint(joint).parent();
            Matrix4f model = s.model.matrix(joint);
            int slot = writes.slot(joint);
            if (slot >= 0) {
                model.set(writes.transform(slot));
                Matrix4f local = model;
                if (parent >= 0) {
                    local = s.model.matrix(parent).invertAffine(s.scratch).mulAffine(model, s.scratch);
                }
                local.getTranslation(s.translation);
                local.getUnnormalizedRotation(s.rotation).normalize();
                local.getScale(s.scale);
                out.setTranslation(joint, s.translation.x, s.translation.y, s.translation.z);
                out.setRotation(joint, s.rotation.x, s.rotation.y, s.rotation.z, s.rotation.w);
                out.setScale(joint, s.scale.x, s.scale.y, s.scale.z);
            } else if (parent >= first) {
                // a descendant of something that moved: its local is untouched, its model follows
                model.translationRotateScale(
                        out.tx(joint),
                        out.ty(joint),
                        out.tz(joint),
                        out.rx(joint),
                        out.ry(joint),
                        out.rz(joint),
                        out.rw(joint),
                        out.sx(joint),
                        out.sy(joint),
                        out.sz(joint));
                s.model.matrix(parent).mulAffine(model, model);
            }
        }
        if (s.actualAlpha < 1f - RELEVANCY_EPS) {
            float back = 1f - s.actualAlpha;
            for (int i = 0; i < writes.count(); i++) {
                out.blendJoint(writes.joint(i), s.saved, back);
            }
        }
    }

    @SuppressWarnings("unchecked")
    protected final S state(AnimGraphInstance instance) {
        return (S) instance.nodeState(stateSlot);
    }

    /** Unreal's {@code GetAlpha}: the strength the last update settled on — for the editor's readout and tests. */
    public float actualAlpha(AnimGraphInstance instance) {
        return state(instance).actualAlpha;
    }

    /**
     * Whether this control ran on the frame just evaluated — {@link State#evaluated}.
     *
     * <p>On the base rather than on each node so a caller can ask it of <b>every</b> control in a
     * graph without naming their types. A test that lists the node types it expects is a test of
     * what its author remembered.
     */
    public boolean hasEvaluated(AnimGraphInstance instance) {
        return state(instance).evaluated;
    }

    public SkeletalControlAlpha alpha() {
        return alpha;
    }
}
