package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.retarget.IKRetargetResolver;
import com.lowdragmc.entitystudio.core.retarget.IKRetargetSolver;
import com.lowdragmc.entitystudio.core.retarget.IKRetargeter;
import com.lowdragmc.entitystudio.core.retarget.IKRig;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.skeleton.SkeletonResolver;
import org.jetbrains.annotations.Nullable;

/**
 * Runtime pose node that evaluates a source {@link Clip} (authored on another skeleton) through an
 * {@link IKRetargeter} and outputs the retargeted {@link LocalPose} onto the graph's target skeleton (Tier 2).
 */
public final class RetargetClipNode extends AnimNode {

    private final String retargeterRef;
    private final int clipSlot;
    private final ValuePin playRate;
    private final LoopMode loopMode;

    public RetargetClipNode(String retargeterRef, int clipSlot, ValuePin playRate, LoopMode loopMode, int stateSlot) {
        super(stateSlot);
        this.retargeterRef = retargeterRef == null ? "" : retargeterRef;
        this.clipSlot = clipSlot;
        this.playRate = playRate == null ? ValuePin.constant(1f) : playRate;
        this.loopMode = loopMode == null ? LoopMode.USE_CLIP : loopMode;
    }

    public String retargeterRef() {
        return retargeterRef;
    }

    public int clipSlot() {
        return clipSlot;
    }

    static final class State {
        float time;

        @Nullable
        IKRetargetSolver solver;

        @Nullable
        Clip sourceClip;

        @Nullable
        ClipBinding sourceBinding;

        @Nullable
        SampleCursors cursors;

        @Nullable
        LocalPose sourcePose;

        boolean initialized;
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        return new State();
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        State s = (State) instance.nodeState(stateSlot);
        s.time = 0f;
        if (s.cursors != null) {
            s.cursors.reset();
        }
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        if (!relevant(weight)) {
            return;
        }
        State s = (State) instance.nodeState(stateSlot);
        ensureInit(instance, s);
        if (s.sourceClip == null) {
            return;
        }
        float rate = playRate.eval(instance);
        s.time += dt * rate;
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        State s = (State) instance.nodeState(stateSlot);
        ensureInit(instance, s);
        if (s.solver == null
                || s.sourceClip == null
                || s.sourceBinding == null
                || s.cursors == null
                || s.sourcePose == null) {
            instance.binding().skeleton().copyBindPoseTo(out);
            return;
        }
        s.solver.sourceSkeleton().copyBindPoseTo(s.sourcePose);
        boolean looping =
                switch (loopMode) {
                    case LOOP -> true;
                    case ONCE -> false;
                    case USE_CLIP -> s.sourceClip.loop();
                };
        float duration = s.sourceClip.duration();
        float t;
        if (looping) {
            float m = s.time % duration;
            t = m < 0f ? m + duration : m;
        } else {
            t = Math.max(0f, Math.min(s.time, duration));
        }
        s.sourceClip.sampleWithin(t, s.sourceBinding, s.sourcePose, s.cursors);
        s.solver.retarget(s.sourcePose, out);
    }

    private void ensureInit(AnimGraphInstance instance, State s) {
        if (s.initialized) {
            return;
        }
        s.initialized = true;
        AnimGraphBinding binding = instance.binding();
        Clip clip = binding.clip(clipSlot);
        if (clip == null || retargeterRef.isEmpty()) {
            return;
        }
        IKRetargetResolver retargetResolver = binding.retargetResolver();
        SkeletonResolver skeletons = binding.skeletonResolver();
        IKRetargeter retargeter = retargetResolver.resolveRetargeter(retargeterRef);
        if (retargeter == null) {
            return;
        }
        IKRig srcRig = retargetResolver.resolveRig(retargeter.sourceIkRigRef());
        IKRig tgtRig = retargetResolver.resolveRig(retargeter.targetIkRigRef());
        if (srcRig == null || tgtRig == null) {
            return;
        }
        Skeleton srcSkel = skeletons.resolve(srcRig.skeletonRef());
        if (srcSkel == null) {
            return;
        }
        s.solver = IKRetargetSolver.compile(retargeter, srcRig, srcSkel, tgtRig, binding.skeleton());
        s.sourceClip = clip;
        s.sourceBinding = ClipBinding.bind(clip, srcSkel);
        s.cursors = new SampleCursors(clip);
        s.sourcePose = new LocalPose(srcSkel.jointCount());
    }
}
