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
 * pose. Deriving the context from an entity, and drawing the result, belong to the host.
 */
public final class EntityAnimator {

    private final AnimGraphBinding binding;
    private final AnimGraphInstance instance;
    private final LocalPose localPose;
    private final ModelPose modelPose;
    private final AnimContext context = new AnimContext();
    private final AnimContext.ParameterSink sink;

    /** Seconds of animation owed but not yet played, when the update rate is being throttled. */
    private float pendingTime;

    public EntityAnimator(AnimGraphBinding binding) {
        this.binding = binding;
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

    /** The context this animator reads every frame — hosts write into it. */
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
        context.applyTo(sink);
        applyContextToLinkedLayers();
        instance.update(dt);
        instance.evaluate(localPose);
        modelPose.computeFrom(binding.skeleton(), localPose);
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

    /**
     * Advances only every {@code everyNFrames}-th call, accumulating the skipped time so the
     * animation still runs at the right speed (doc 08 §3).
     *
     * <p>The skipped time is <b>accumulated, not discarded</b>: a throttled animator plays the
     * same amount of animation as an unthrottled one, just in coarser steps. Discarding it would
     * make distant characters walk in slow motion, and would silently swallow clip events, whose
     * windows are computed from the time actually advanced.
     *
     * @return true when this call evaluated
     */
    public boolean updateThrottled(float dt, int everyNFrames, long frameCounter) {
        pendingTime += dt;
        if (everyNFrames > 1 && frameCounter % everyNFrames != 0) {
            return false;
        }
        float step = pendingTime;
        pendingTime = 0f;
        update(step);
        return true;
    }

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
    }
}
