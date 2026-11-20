package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.AlphaSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.ControlRigNodeSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.SkeletalControlAlpha;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigPoseMapping;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;

/**
 * Runs a Control Rig on the pose flowing through: the pose goes into the rig's bones, the rig solves, the bones come
 * back out.
 *
 * <p>Not a {@link SkeletalControlNode}, though it borrows that node's alpha settings and pins so the two read the
 * same to an author: a rig keeps its own hierarchy and derives its own rig-space transforms as it needs them, and has
 * no use for the model-space pose that base class composes for every control each frame. Unreal's node is not a
 * skeletal control either.
 *
 * <p>Which rig, where the rig stands and what it may ask of the world are not things an evaluation on a worker can
 * find out, so the host hands them over on the game thread before each frame ({@link #preUpdate}). The rig instance
 * is made there too.
 *
 * <p>At an alpha below one the rig's result is blended with the incoming pose bone by bone in local space, which for
 * a single bone is exactly what Unreal's node arrives at by turning the result into an additive pose over its input
 * and accumulating that by the alpha. At an alpha of nothing, and past the LOD threshold, the rig does not run at
 * all, so anything it simulates stands still meanwhile; Unreal's does the same and says so.
 *
 * @implNote Unreal's {@code FAnimNode_ControlRig} / {@code FAnimNode_ControlRigBase}.
 */
public final class ControlRigNode extends AnimNode {

    private final AnimNode source;
    private final SkeletalControlAlpha alpha;
    private final ValuePin alphaPin;
    private final ValuePin enabledPin;
    private final ControlRigNodeSettings settings;
    private final String rigRef;
    /** The reference lane the Control Rig pin reads, or {@code -1} when it is not wired. */
    private final int rigRefLane;

    public ControlRigNode(
            SkeletalControlNode.Links links,
            ControlRigNodeSettings settings,
            String rigRef,
            int rigRefLane,
            int stateSlot) {
        super(stateSlot);
        this.source = links.source();
        this.alpha = links.alpha();
        this.alphaPin = links.alphaPin();
        this.enabledPin = links.enabledPin();
        this.settings = settings;
        this.rigRef = rigRef;
        this.rigRefLane = rigRefLane;
    }

    /** What the node keeps per graph instance. */
    public static final class State {
        final AlphaSettings.State alphaState = new AlphaSettings.State();
        float actualAlpha;
        float deltaSeconds;
        boolean evaluated;
        int messagesSeen;

        @Nullable
        ControlRigDefinition definition;

        @Nullable
        ControlRig rig;

        final RigPoseMapping mapping = new RigPoseMapping();
        final LocalPose saved;
        final Trs rigToWorld = new Trs();
        RigWorld world = RigWorld.NONE;

        State(int jointCount) {
            saved = new LocalPose(jointCount);
        }
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        return new State(binding.skeleton().jointCount());
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        State s = state(instance);
        s.alphaState.reinitialize();
        s.actualAlpha = 0f;
        s.alphaState.curveIndex = alpha.readsCurve() ? instance.internCurve(alpha.alphaCurveName) : -1;
        if (s.rig != null) {
            s.rig.requestInit();
        }
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        visitor.accept(source);
    }

    /** The rig this node names: its pin's when wired, else its option's. Empty for none. */
    public String rigRef(AnimGraphInstance instance) {
        if (rigRefLane >= 0) {
            return instance.getRef(rigRefLane) instanceof String ref ? ref : "";
        }
        return rigRef;
    }

    /**
     * Hands the node what only the game thread can know, before each frame's evaluation.
     *
     * @param definition the rig {@link #rigRef} names, or null for none; a different one than last time makes a new
     *                   rig instance
     * @param rigToWorld where the rig's space sits in the world
     * @param world      what the rig may ask of the world; one that is this instance's own
     */
    public void preUpdate(
            AnimGraphInstance instance,
            @Nullable ControlRigDefinition definition,
            Matrix4fc rigToWorld,
            RigWorld world) {
        State s = state(instance);
        if (definition != s.definition) {
            s.definition = definition;
            s.rig = null;
            s.messagesSeen = 0;
            if (definition != null) {
                Skeleton skeleton = instance.binding().skeleton();
                ControlRig rig = new ControlRig(definition);
                rig.bind(skeleton);
                if (settings.setInitialTransformsFromSkeleton) {
                    rig.setInitialTransformsFromSkeleton(skeleton);
                }
                s.rig = rig;
            }
        }
        s.rigToWorld.set(rigToWorld);
        s.world = world == null ? RigWorld.NONE : world;
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = state(instance);
        // the source runs whatever this node decides: a rig gated off must not freeze the animation below it
        source.update(instance, weight, dt);
        s.deltaSeconds = dt;
        s.actualAlpha = 0f;
        if (alpha.lodThreshold >= 0 && instance.lodLevel() > alpha.lodThreshold) {
            return;
        }
        s.actualAlpha = clampAlpha(AlphaPins.alpha(alpha, s.alphaState, instance, alphaPin, enabledPin, false, dt));
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        State s = state(instance);
        source.evaluate(instance, out);
        s.evaluated = false;
        ControlRig rig = s.rig;
        if (rig == null || rig.hasFailed() || s.actualAlpha < RELEVANCY_EPS) {
            return;
        }
        rig.context().setToWorldTransform(s.rigToWorld);
        rig.context().setWorld(s.world);
        // a construction changes which bones there are, so it has to have happened before the pose is matched to
        // them; left to the evaluation it would run after the pose went in and throw it away
        if (rig.constructIfRequired() && rig.hasFailed()) {
            return;
        }
        Skeleton skeleton = instance.binding().skeleton();
        if (s.mapping.isStale(rig.hierarchy(), skeleton)) {
            s.mapping.rebuild(rig.hierarchy(), skeleton);
        }
        boolean partial = s.actualAlpha < 1f - RELEVANCY_EPS;
        if (partial) {
            s.saved.copyFrom(out);
        }
        if (settings.transferInputPose) {
            s.mapping.input(out, settings.resetInputPoseToInitial);
        } else if (settings.resetInputPoseToInitial) {
            rig.hierarchy().resetPoseToInitial(RigElementType.BONE.mask);
        }
        rig.setDeltaTime(s.deltaSeconds);
        rig.evaluate();
        if (rig.hasFailed()) {
            // a rig that broke partway has its bones half moved; what goes on is the pose that came in, which
            // nothing here has written to
            return;
        }
        s.mapping.output(out);
        if (partial) {
            float back = 1f - s.actualAlpha;
            for (int i = 0, n = s.mapping.mappedCount(); i < n; i++) {
                out.blendJoint(s.mapping.mappedJoint(i), s.saved, back);
            }
        }
        s.evaluated = true;
    }

    /**
     * The next thing the rig has said that this has not handed out yet, or null: for the host to pass on to a log or
     * an editor. Asked on the game thread, between evaluations.
     */
    @Nullable
    public RigContext.Message nextMessage(AnimGraphInstance instance) {
        State s = state(instance);
        if (s.rig == null) {
            return null;
        }
        List<RigContext.Message> messages = s.rig.context().messages();
        if (s.messagesSeen > messages.size()) {
            // the rig started over and cleared them
            s.messagesSeen = 0;
        }
        return s.messagesSeen < messages.size() ? messages.get(s.messagesSeen++) : null;
    }

    private State state(AnimGraphInstance instance) {
        return (State) instance.nodeState(stateSlot);
    }

    /** The rig instance this graph instance runs, or null: for a debugger, a gizmo, a script setting a control. */
    @Nullable
    public ControlRig rig(AnimGraphInstance instance) {
        return state(instance).rig;
    }

    /** The strength the last update settled on. */
    public float actualAlpha(AnimGraphInstance instance) {
        return state(instance).actualAlpha;
    }

    /** Whether the rig ran on the frame just evaluated. */
    public boolean hasEvaluated(AnimGraphInstance instance) {
        return state(instance).evaluated;
    }

    public ControlRigNodeSettings settings() {
        return settings;
    }
}
