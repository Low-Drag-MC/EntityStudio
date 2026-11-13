package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.function.Consumer;

/**
 * Turns two ordinary poses into one additive pose, {@code source - base} — Unreal's
 * {@code FAnimNode_MakeDynamicAdditive} (design doc 30 §3.3). For a delta no clip could carry because one side is
 * whatever the character is doing now: a hit reaction authored against the idle, minus the idle, played on a run.
 *
 * <p>Both inputs are updated at this node's full weight, as Unreal's are: neither is a share of the result, they are
 * the two things being compared, and a base whose time froze would make the delta drift.
 */
public final class MakeDynamicAdditiveNode extends AnimNode {
    private final AnimNode base;
    private final AnimNode source;
    private final boolean meshSpaceRotation;

    /** Stateless: it keeps no alpha and no playhead, so it takes no state slot. */
    public MakeDynamicAdditiveNode(AnimNode base, AnimNode source, boolean meshSpaceRotation) {
        super(-1);
        this.base = base;
        this.source = source;
        this.meshSpaceRotation = meshSpaceRotation;
    }

    /** Whether the delta it produces is a mesh-space rotation one. */
    public boolean meshSpaceRotation() {
        return meshSpaceRotation;
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        visitor.accept(base);
        visitor.accept(source);
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        base.update(instance, weight, dt);
        source.update(instance, weight, dt);
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        source.evaluate(instance, out);
        LocalPose basePose = instance.pool().borrow();
        base.evaluate(instance, basePose);
        if (meshSpaceRotation) {
            out.toMeshRotation(instance.binding().skeleton());
            basePose.toMeshRotation(instance.binding().skeleton());
        }
        out.convertToAdditive(basePose);
        instance.pool().release(basePose);
    }
}
