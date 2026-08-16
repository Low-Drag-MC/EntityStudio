package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

import java.util.function.Consumer;

/**
 * Two-way blend: {@code lerp(A, B, alpha)} per channel (rotation nlerp). At the alpha
 * extremes only the active branch is updated — the other side's time freezes.
 */
public final class BlendNode extends AnimNode {
    private final AnimNode a;
    private final AnimNode b;
    private final ValuePin alpha;

    public BlendNode(AnimNode a, AnimNode b, ValuePin alpha, int stateSlot) {
        super(stateSlot);
        this.a = a;
        this.b = b;
        this.alpha = alpha;
    }

    static final class State {
        float alpha;
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        return new State();
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        state(instance).alpha = 0f;
    }

    private State state(AnimGraphInstance instance) {
        return (State) instance.nodeState(stateSlot);
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        visitor.accept(a);
        visitor.accept(b);
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        float al = clamp01(alpha.eval(instance));
        state(instance).alpha = al;
        float wa = weight * (1f - al);
        float wb = weight * al;
        if (relevant(wa)) {
            a.update(instance, wa, dt);
        }
        if (relevant(wb)) {
            b.update(instance, wb, dt);
        }
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        float al = state(instance).alpha;
        if (al <= RELEVANCY_EPS) {
            a.evaluate(instance, out);
        } else if (al >= 1f - RELEVANCY_EPS) {
            b.evaluate(instance, out);
        } else {
            a.evaluate(instance, out);
            LocalPose tmp = instance.pool().borrow();
            b.evaluate(instance, tmp);
            out.blendWith(tmp, al);
            instance.pool().release(tmp);
        }
    }
}
