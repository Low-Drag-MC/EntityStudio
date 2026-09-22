package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

import java.util.function.Consumer;

/**
 * Unreal's Blend Poses by Int (design doc 06 §5.4): N pose inputs selected by an int pin
 * (out-of-range clamps), with a timed crossfade from the previously active input. A change
 * mid-blend restarts the fade from the previously *targeted* input (single fade at a time —
 * documented simplification).
 */
public final class BlendPosesByIntNode extends AnimNode {
    private final AnimNode[] poses;
    private final ValuePin index;
    /** How long the fade takes — a {@link ValuePin} so the setting can be promoted to a pin. */
    private final ValuePin blendTime;
    private final boolean resetOnActivation;

    public BlendPosesByIntNode(AnimNode[] poses, ValuePin index, float blendTime, boolean resetOnActivation,
                               int stateSlot) {
        this(poses, index, ValuePin.constant(blendTime), resetOnActivation, stateSlot);
    }

    public BlendPosesByIntNode(AnimNode[] poses, ValuePin index, ValuePin blendTime, boolean resetOnActivation,
                               int stateSlot) {
        super(stateSlot);
        if (poses.length == 0) {
            throw new IllegalArgumentException("Blend Poses by Int needs at least one pose");
        }
        this.poses = poses.clone();
        this.index = index;
        this.blendTime = blendTime;
        this.resetOnActivation = resetOnActivation;
    }

    static final class State {
        int previous;
        int current;
        float alpha;          // 1 = fully on current
        boolean initialized;
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        return new State();
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        State s = (State) instance.nodeState(stateSlot);
        s.previous = 0;
        s.current = 0;
        s.alpha = 1f;
        s.initialized = false;
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        for (AnimNode pose : poses) {
            visitor.accept(pose);
        }
    }

    private int clampIndex(float raw) {
        int i = (int) raw;
        return Math.max(0, Math.min(poses.length - 1, i));
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = (State) instance.nodeState(stateSlot);
        int selected = clampIndex(index.eval(instance));
        float fade = Math.max(0f, blendTime.eval(instance));
        if (!s.initialized) {
            s.initialized = true;
            s.previous = selected;
            s.current = selected;
            s.alpha = 1f;
        } else if (selected != s.current) {
            s.previous = s.current;
            s.current = selected;
            s.alpha = fade <= 0f ? 1f : 0f;
            if (resetOnActivation) {
                poses[selected].initializeSubtree(instance);
            }
        }
        if (s.alpha < 1f) {
            s.alpha = fade <= 0f ? 1f : Math.min(1f, s.alpha + dt / fade);
        }
        float wCurrent = weight * s.alpha;
        float wPrevious = weight * (1f - s.alpha);
        if (relevant(wCurrent)) {
            poses[s.current].update(instance, wCurrent, dt);
        }
        if (s.previous != s.current && relevant(wPrevious)) {
            poses[s.previous].update(instance, wPrevious, dt);
        }
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        State s = (State) instance.nodeState(stateSlot);
        if (s.alpha >= 1f - RELEVANCY_EPS || s.previous == s.current) {
            poses[s.current].evaluate(instance, out);
            return;
        }
        if (s.alpha <= RELEVANCY_EPS) {
            poses[s.previous].evaluate(instance, out);
            return;
        }
        poses[s.previous].evaluate(instance, out);
        LocalPose tmp = instance.pool().borrow();
        poses[s.current].evaluate(instance, tmp);
        out.blendWith(tmp, s.alpha);
        instance.pool().release(tmp);
    }
}
