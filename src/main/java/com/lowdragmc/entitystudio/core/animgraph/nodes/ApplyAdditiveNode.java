package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

import java.util.function.Consumer;

/**
 * Adds an additive pose on top of a base pose at {@code alpha} — Unreal's
 * {@code FAnimNode_ApplyAdditive} ({@code AnimNode_ApplyAdditive.cpp:71-93}) and, with
 * {@link #meshSpaceRotation} set, {@code FAnimNode_ApplyMeshSpaceAdditive}. Design doc 30 §3.3.
 *
 * <p>Two shapes rather than one node with a mode read off the incoming pose, because that is where
 * the distinction actually lives: a clip is authored as one kind or the other (doc 30 §2.2), and a
 * single node fed one of each would have no defined meaning. Unreal splits them for the same reason.
 *
 * <p>⚠️ Below the relevance threshold the additive branch is <b>not updated at all</b> — its time
 * freezes, exactly as the inactive side of a {@link BlendNode} does. That is Unreal's behaviour
 * ({@code AnimNode_ApplyAdditive.cpp:63-66}) and the reason a recoil that has faded out does not
 * keep paying for itself.
 */
public final class ApplyAdditiveNode extends AnimNode {
    private final AnimNode base;
    private final AnimNode additive;
    private final ValuePin alpha;
    private final boolean meshSpaceRotation;

    public ApplyAdditiveNode(AnimNode base, AnimNode additive, ValuePin alpha, boolean meshSpaceRotation,
                             int stateSlot) {
        super(stateSlot);
        this.base = base;
        this.additive = additive;
        this.alpha = alpha;
        this.meshSpaceRotation = meshSpaceRotation;
    }

    /** Whether the deltas are applied as mesh-space rotations — what an Aim Offset's samples need. */
    public boolean meshSpaceRotation() {
        return meshSpaceRotation;
    }

    /**
     * Reports what is actually feeding the additive input, so a binding can say whether those
     * sources are additive at all and of the right kind (doc 30 §3.3).
     *
     * <p>Stops at a {@link MakeDynamicAdditiveNode}: that node's children are ordinary poses on
     * purpose — it is the thing that makes a delta out of them — so it is itself a source and
     * walking past it would report the very poses it subtracted as mistakes.
     */
    public void visitAdditiveSources(Consumer<AnimNode> visitor) {
        walkSources(additive, visitor);
    }

    private static void walkSources(AnimNode node, Consumer<AnimNode> visitor) {
        visitor.accept(node);
        if (node instanceof MakeDynamicAdditiveNode) {
            return;
        }
        node.visitChildren(child -> walkSources(child, visitor));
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
        visitor.accept(base);
        visitor.accept(additive);
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        float al = clamp01(alpha.eval(instance));
        state(instance).alpha = al;
        // the base carries the node's whole weight — it is the pose, not a share of it
        base.update(instance, weight, dt);
        float additiveWeight = weight * al;
        if (relevant(additiveWeight)) {
            additive.update(instance, additiveWeight, dt);
        }
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        float al = state(instance).alpha;
        base.evaluate(instance, out);
        if (al <= RELEVANCY_EPS) {
            return;
        }
        LocalPose delta = instance.pool().borrow();
        additive.evaluate(instance, delta);
        if (meshSpaceRotation) {
            out.toMeshRotation(instance.binding().skeleton());
            out.accumulateAdditive(delta, al);
            out.meshRotationToLocal(instance.binding().skeleton());
        } else {
            out.accumulateAdditive(delta, al);
        }
        instance.pool().release(delta);
    }
}
