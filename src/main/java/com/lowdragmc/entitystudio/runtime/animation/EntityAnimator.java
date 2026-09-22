package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;

/**
 * One entity's animation state (design doc 16 §3).
 *
 * <p><b>What is per-entity and what is shared is the whole point of this class.</b> The skeleton,
 * the compiled graph and the binding (clip resolution, joint index maps, triangulated blend
 * spaces) are identical for every entity using the same blueprint, so they are shared through
 * {@link AnimBindingCache}. Only the {@link AnimGraphInstance} — playheads, phases, state machine
 * positions — and the pose buffers are per entity. A hundred identical mobs therefore cost a
 * hundred playheads, not a hundred skeletons.
 *
 * <p>Deliberately free of Minecraft: it is handed a binding and a time step, and hands back a
 * pose. Filling the context, and drawing the result, belong outside.
 */
public final class EntityAnimator {

    private final AnimGraphBinding binding;
    private final AnimGraphInstance instance;
    private final LocalPose localPose;
    private final ModelPose modelPose;
    private final AnimContext context;
    private final AnimContext.ParameterSink sink;

    /**
     * Where the graph writes when the displayed pose is trailing it — Unreal's
     * {@code CachedBoneSpaceTransforms}.
     *
     * <p>Null until the first frame this animator is actually throttled, which is most of them: a
     * second pose is about a kilobyte for a 25-joint rig, and a character nobody is throttling never
     * pays for one. {@link #localPose} is then the displayed pose that trails towards it, which is
     * exactly Unreal's pair and exactly the direction Unreal lerps in
     * ({@code SkeletalMeshComponent.cpp:3262} — displayed towards cached, not the reverse).
     */
    @org.jetbrains.annotations.Nullable
    private LocalPose targetPose;

    public EntityAnimator(AnimGraphBinding binding) {
        this(binding, new AnimContext());
    }

    /**
     * @param context the variables to feed the graph from — <b>the caller's</b>, so that they
     *                outlive this animator. A component owns its variables and builds animators
     *                as its assets come and go; a server never builds one at all and still has
     *                to carry the values it replicates.
     */
    public EntityAnimator(AnimGraphBinding binding, AnimContext context) {
        this.binding = binding;
        this.context = context;
        this.instance = binding.newInstance();
        int joints = binding.skeleton().jointCount();
        this.localPose = new LocalPose(joints);
        this.modelPose = new ModelPose(joints);
        this.sink = new InstanceSink(instance);
        binding.skeleton().copyBindPoseTo(localPose);
        modelPose.computeFrom(binding.skeleton(), localPose);
    }

    public Skeleton skeleton() {
        return binding.skeleton();
    }

    public AnimGraphInstance instance() {
        return instance;
    }

    /** What gameplay decided, read every frame. See {@link AnimContext} for who writes it. */
    public AnimContext context() {
        return context;
    }

    /** Joint matrices for the last evaluated frame, in model space. */
    public ModelPose modelPose() {
        return modelPose;
    }

    public LocalPose localPose() {
        return localPose;
    }

    /**
     * Advances by {@code dt} seconds and re-evaluates the pose.
     *
     * <p>{@code dt} is render-frame time, not tick time: animation has to be smooth at whatever
     * frame rate the client is running, while gameplay stays on the tick (doc 16 §3.2).
     */
    public void update(float dt) {
        prepareFrame(dt);
        advanceFrame(dt, null);
    }

    /**
     * The half of a frame that has to happen where the world is: parameters in, Event Graphs run.
     *
     * <p>Split from {@link #advanceFrame} so the expensive half can be handed to a worker thread.
     * What stays here is everything that reads gameplay or touches structure shared between
     * entities — see {@link AnimGraphInstance#runEventGraphs}.
     *
     * @param dt the step this frame will advance by, including any time owed from skipped frames
     */
    public void prepareFrame(float dt) {
        prepareFrame(dt, true);
    }

    /**
     * @param eventGraphMayLeave whether the author allows this blueprint's Event Graph onto a worker.
     *                           False runs it here, which is where every Event Graph ran before any
     *                           of this — see {@code AnimationBlueprintComponent#parallelEventGraph}
     *                           for the cases that need it
     */
    public void prepareFrame(float dt, boolean eventGraphMayLeave) {
        context.applyTo(sink);
        applyContextToLinkedLayers();
        // ⚠️ Asked here and answered here, on the render thread, because saying yes is what SEALS the
        // shared structure the workers are about to read — and a seal has to be released before the
        // fork, not during it. A graph that is not ready runs now instead, exactly as all of them did
        // before KilaGraph could be sealed.
        if (!eventGraphMayLeave || !instance.eventGraphsReadyForWorker()) {
            instance.runEventGraphs(dt);
        }
    }

    /**
     * The half of a frame that is pure pose maths, and may run on any thread.
     *
     * <p>Touches nothing but this animator's own state: the graph instance is per entity, the
     * binding under it is immutable once bound, and the Event Graph — the one part that is neither —
     * either sealed the structure it shares or already ran in {@link #prepareFrame}.
     *
     * <p><b>Notifies are only <i>collected</i> here.</b> The walk records what it crossed in the
     * instance's queue and nothing more; delivering them — to a handler, to the Event Graph — is
     * {@link #dispatchNotifies}, on the game thread, after this has been joined.
     *
     * <p>Three cases, which is Unreal's update-rate shape exactly
     * ({@code USkeletalMeshComponent::PostAnimEvaluation}):
     *
     * <ul>
     *   <li><b>evaluate, no interpolation</b> — the ordinary full-rate frame. The graph writes
     *       straight into the displayed pose.</li>
     *   <li><b>evaluate, interpolating</b> — the graph writes into {@link #targetPose} and the
     *       displayed pose starts moving towards it.</li>
     *   <li><b>skipped</b> — either keep moving towards the last evaluated pose, or, when
     *       interpolation is off, hold. Holding costs <b>nothing at all</b>: no blend and no local →
     *       model pass either, since neither input moved.</li>
     * </ul>
     *
     * @param dt   seconds to advance the graph by
     * @param rate what this frame is allowed to do, or <b>null for "everything, at full rate"</b> —
     *             an editor preview, a test, or anything else with no measured size on screen
     * @return whether the displayed pose changed
     */
    public boolean advanceFrame(float dt, @org.jetbrains.annotations.Nullable ESUpdateRate rate) {
        boolean update = rate == null || rate.shouldUpdate();
        boolean evaluate = rate == null || rate.shouldEvaluate();
        // ⚠️ Asked as its own question, not inferred from the alpha being 1. On the last frame before
        // the next evaluation the alpha IS 1 — that is how the displayed pose arrives — so reading
        // "alpha == 1" as "not trailing" would skip precisely the frame that lands it, and a distant
        // character would animate for ever at a reduced amplitude.
        boolean trailing = rate != null && rate.interpolating();
        if (update) {
            instance.update(dt);
        }
        if (evaluate) {
            instance.evaluate(trailing ? target() : localPose);
        } else if (!trailing) {
            return false;
        }
        long poseStart = com.lowdragmc.entitystudio.runtime.StudioProfiler.begin();
        if (trailing) {
            // nlerp on the shorter arc per joint, which is what LerpBoneTransforms does — a
            // component-wise lerp of the quaternions would shorten the arm as it swung
            localPose.blendWith(target(), rate.interpolationAlpha());
        }
        modelPose.computeFrom(binding.skeleton(), localPose);
        com.lowdragmc.entitystudio.runtime.StudioProfiler.endPose(poseStart);
        return true;
    }

    /**
     * Delivers what the last {@link #advanceFrame} queued — <b>game thread, after the join</b>.
     *
     * <p>The counterpart of {@link #prepareFrame}: that is what has to happen before the frame's
     * work can leave the render thread, this is what has to happen after it has come back. See
     * {@link AnimGraphInstance#dispatchNotifies} for the routing and the reasoning.
     *
     * @param dt the step {@link #advanceFrame} was given — what a state notify's tick reports
     */
    public void dispatchNotifies(float dt) {
        instance.dispatchNotifies(dt);
    }

    /**
     * The trailing target, seeded from the pose currently displayed.
     *
     * <p>Seeded rather than left at identity: the first interpolated frame blends towards this, and
     * a fresh {@code LocalPose} is the bind pose — so an entity would visibly snap towards a T-pose
     * on the frame it first became distant enough to throttle.
     */
    private LocalPose target() {
        LocalPose target = targetPose;
        if (target == null) {
            target = new LocalPose(localPose.size());
            target.copyFrom(localPose);
            targetPose = target;
        }
        return target;
    }

    /**
     * A linked animation layer runs on its own instance with its own variable table, so the context
     * has to be written into that table too — otherwise a weapon overlay's {@code Speed} sits at
     * its declared default forever and the layer plays as if the character were standing still.
     *
     * <p>The sink list is rebuilt only when the link set changes (Unreal links a layer class about
     * as often as a character changes weapon), so the steady state is a generation check and a
     * short loop.
     */
    private void applyContextToLinkedLayers() {
        if (linkedSinks == null || linkGeneration != instance.linkGeneration()) {
            linkGeneration = instance.linkGeneration();
            linkedSinks = new java.util.ArrayList<>();
            collectLinkedSinks(instance, linkedSinks);
        }
        for (AnimContext.ParameterSink linked : linkedSinks) {
            context.applyTo(linked);
        }
    }

    private static void collectLinkedSinks(AnimGraphInstance from,
                                           java.util.List<AnimContext.ParameterSink> out) {
        for (AnimGraphInstance linked : from.linkedInstances()) {
            out.add(new InstanceSink(linked));
            collectLinkedSinks(linked, out);   // cycles are refused at link time
        }
    }

    @org.jetbrains.annotations.Nullable
    private java.util.List<AnimContext.ParameterSink> linkedSinks;
    private int linkGeneration = -1;

    /** Adapts a graph instance to what {@link AnimContext} needs, keeping core free of runtime. */
    private record InstanceSink(AnimGraphInstance instance) implements AnimContext.ParameterSink {
        @Override
        public int paramIndex(String name) {
            return instance.paramIndex(name);
        }

        @Override
        public void setFloat(int index, float value) {
            instance.setFloat(index, value);
        }

        @Override
        public void setBool(int index, boolean value) {
            instance.setBool(index, value);
        }

        @Override
        public void setInt(int index, int value) {
            instance.setInt(index, value);
        }

        @Override
        public int refIndex(String name) {
            return instance.refIndex(name);
        }

        @Override
        public void setRef(int index, @org.jetbrains.annotations.Nullable Object value) {
            instance.setRef(index, value);
        }
    }
}
