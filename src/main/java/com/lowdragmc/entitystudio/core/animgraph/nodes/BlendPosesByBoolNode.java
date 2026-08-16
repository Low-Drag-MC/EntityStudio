package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

import java.util.function.Consumer;

/**
 * Unreal's Blend Poses by Bool (design doc 06 §5.4): switches between two poses with a timed
 * blend. {@code blendTime} 0 snaps; {@code resetOnActivation} re-initializes the side that
 * just became active (Unreal's Reset Child On Activation). The inactive side's time freezes
 * once the blend settles.
 */
public final class BlendPosesByBoolNode extends AnimNode {
    private final AnimNode truePose;
    private final AnimNode falsePose;
    private final ValuePin active;
    private final float blendTime;
    private final boolean resetOnActivation;

    public BlendPosesByBoolNode(AnimNode truePose, AnimNode falsePose, ValuePin active,
                                float blendTime, boolean resetOnActivation, int stateSlot) {
        super(stateSlot);
        this.truePose = truePose;
        this.falsePose = falsePose;
        this.active = active;
        this.blendTime = Math.max(0f, blendTime);
        this.resetOnActivation = resetOnActivation;
    }

    static final class State {
        float alpha;          // 1 = fully true side
        boolean lastActive;
        boolean initialized;
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        return new State();
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        State s = (State) instance.nodeState(stateSlot);
        s.alpha = 0f;
        s.lastActive = false;
        s.initialized = false;
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        visitor.accept(truePose);
        visitor.accept(falsePose);
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = (State) instance.nodeState(stateSlot);
        boolean isActive = active.eval(instance) > 0.5f;
        if (!s.initialized) {
            // first update snaps to the current side — no spurious blend from the default
            s.initialized = true;
            s.lastActive = isActive;
            s.alpha = isActive ? 1f : 0f;
        } else if (isActive != s.lastActive) {
            s.lastActive = isActive;
            if (resetOnActivation) {
                (isActive ? truePose : falsePose).initializeSubtree(instance);
            }
        }
        float target = isActive ? 1f : 0f;
        if (blendTime <= 0f) {
            s.alpha = target;
        } else if (s.alpha < target) {
            s.alpha = Math.min(target, s.alpha + dt / blendTime);
        } else if (s.alpha > target) {
            s.alpha = Math.max(target, s.alpha - dt / blendTime);
        }
        float wTrue = weight * s.alpha;
        float wFalse = weight * (1f - s.alpha);
        if (relevant(wTrue)) {
            truePose.update(instance, wTrue, dt);
        }
        if (relevant(wFalse)) {
            falsePose.update(instance, wFalse, dt);
        }
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        State s = (State) instance.nodeState(stateSlot);
        if (s.alpha >= 1f - RELEVANCY_EPS) {
            truePose.evaluate(instance, out);
        } else if (s.alpha <= RELEVANCY_EPS) {
            falsePose.evaluate(instance, out);
        } else {
            falsePose.evaluate(instance, out);
            LocalPose tmp = instance.pool().borrow();
            truePose.evaluate(instance, tmp);
            out.blendWith(tmp, s.alpha);
            instance.pool().release(tmp);
        }
    }
}
