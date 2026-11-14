package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The bones of a limb, from the foot up: what Two Bone IK and Leg IK both resolve at bind time,
 * with the one extension both share (doc 36 §4, "两骨 IK 怎么取骨").
 *
 * <p>Unreal's rule ({@code PopulateLegBoneIndices}, {@code TwoBoneIK::InitializeBoneReferences}):
 * the end bone, then its parents. That needs the end to be a joint of the leg, an ankle whose
 * parents are the shin and the thigh.
 *
 * <p>Ours, on top: when the end bone is a marker at the shin's tail rather than a joint of the leg
 * (hf_man's {@code Leg_ik_L}, a Blender IK target that is a sibling of the pelvis), the caller names
 * the shin as {@code lowerBone}; the chain is then the shin and its parents, and the foot is a
 * virtual joint at the shin's tail, where the marker sat relative to the shin in the bind pose
 * ({@link #tailLocal}). Nothing is written to the marker; the shin's rotation carries the tail.
 */
public final class LimbChain {

    /** Joint indices from the foot up: {@code joints[0]} is the foot, or {@code -1} when it is virtual. */
    public int[] joints = new int[0];
    /** How many of {@link #joints} are set. */
    public int count;
    /** Whether the foot is a virtual joint at the tail of {@code joints[1]}. */
    public boolean footIsVirtual;
    /** The marker bone the virtual foot is measured from, or -1. */
    public int marker = -1;
    /** Where the virtual foot sits in the lower bone's own space, from the bind pose. */
    public final Vector3f tailLocal = new Vector3f();

    /**
     * Resolves the chain.
     *
     * @param endBone     the foot, or the marker at the shin's tail
     * @param lowerBone   blank for Unreal's rule; else the bone the marker is the tail of
     * @param bonesAbove  how many parents above the foot the chain includes (Unreal's {@code NumBonesInLimb}; 2 for a leg)
     * @return whether the chain resolved with at least {@code bonesAbove + 1} joints
     */
    public boolean resolve(
            Skeleton skeleton,
            String endBone,
            String lowerBone,
            int bonesAbove,
            Matrix4f scratchA,
            Matrix4f scratchB,
            Matrix4f scratchC) {
        int needed = Math.max(bonesAbove, 1) + 1;
        if (joints.length < needed) {
            joints = new int[needed];
        }
        count = 0;
        footIsVirtual = false;
        marker = -1;
        tailLocal.set(0f, 0f, 0f);
        int end = endBone.isEmpty() ? -1 : skeleton.indexOf(endBone);
        if (end < 0) {
            return false;
        }
        int first;
        if (lowerBone.isEmpty()) {
            first = end;
            joints[count++] = end;
        } else {
            int lower = skeleton.indexOf(lowerBone);
            if (lower < 0) {
                return false;
            }
            footIsVirtual = true;
            marker = end;
            joints[count++] = -1;
            first = lower;
            joints[count++] = lower;
            // the marker's bind position, in the lower bone's bind frame
            AffineInverse.invert(skeleton.bindComponentTransform(lower, scratchA, scratchB));
            skeleton.bindComponentTransform(end, scratchB, scratchC);
            scratchB.getTranslation(tailLocal);
            scratchA.transformPosition(tailLocal);
        }
        int walk = first;
        int parents = footIsVirtual ? bonesAbove - 1 : bonesAbove;
        for (int i = 0; i < parents; i++) {
            walk = skeleton.joint(walk).parent();
            if (walk < 0) {
                break;
            }
            joints[count++] = walk;
        }
        return count >= needed;
    }

    /** The bone at {@code link}: the foot at 0 (or -1 when virtual), the root last. */
    public int joint(int link) {
        return joints[link];
    }

    /** The bone the virtual foot hangs off — {@code joints[1]} — or the foot itself when it is real. */
    public int lower() {
        return footIsVirtual ? joints[1] : joints[0];
    }
}
