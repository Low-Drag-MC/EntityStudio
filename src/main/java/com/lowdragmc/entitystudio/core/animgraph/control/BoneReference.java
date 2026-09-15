package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;

/**
 * A bone named by a node and resolved against the rig an instance is bound to — Unreal's
 * {@code FBoneReference}: the name is authored, the index is looked up once
 * ({@code Initialize(RequiredBones)}) and read every frame.
 *
 * <p>Per <b>instance state</b>, not per node: one compiled node serves every entity running the
 * blueprint, and two of them may be bound to rigs where the same name is a different index. The
 * name is the node's; only the index lives here.
 */
public final class BoneReference {

    private int index = -1;

    /** {@code Initialize}: resolves against the rig, {@code -1} for a blank name or one the rig lacks. */
    public void initialize(Skeleton skeleton, String name) {
        index = name.isEmpty() ? -1 : skeleton.indexOf(name);
    }

    /** {@code IsValidToEvaluate}: whether the last {@link #initialize} found the bone. */
    public boolean isValid() {
        return index >= 0;
    }

    public int index() {
        return index;
    }
}
