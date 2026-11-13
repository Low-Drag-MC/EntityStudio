package com.lowdragmc.entitystudio.core.animgraph.control;

import java.util.Arrays;
import org.joml.Matrix4f;

/**
 * What a skeletal control hands back: the bones it moved and their new component-space matrices —
 * Unreal's {@code TArray<FBoneTransform> OutBoneTransforms}.
 *
 * <p>Owned by the node's per-instance state and reused every frame; the arrays only grow, so a
 * control that writes the same bones each frame allocates nothing after its first.
 *
 * <p>Order does not matter here, a deliberate difference from Unreal. Its
 * {@code LocalBlendCSBoneTransforms} checks the array is sorted parent-first, because it applies the
 * writes one at a time into a lazily evaluated component-space pose, and a child written before its
 * parent would be derived against the parent's old matrix. {@code SkeletalControlNode} instead
 * re-walks the rig from the lowest written joint to the highest once all writes are in, which needs
 * no order ({@code SkeletalControlNodeTest.childBeforeParentIsTheSameAsParentBeforeChild}).
 */
public final class BoneTransforms {

    private int count;
    private int[] joints = new int[4];
    private Matrix4f[] transforms = {new Matrix4f(), new Matrix4f(), new Matrix4f(), new Matrix4f()};
    /** Joint → slot, {@code -1} when the joint has not been written this frame. */
    private final int[] slotOf;

    public BoneTransforms(int jointCount) {
        slotOf = new int[jointCount];
        Arrays.fill(slotOf, -1);
    }

    /**
     * The matrix to fill for {@code joint}, in component space. Writing a joint twice hands back the
     * same slot — the second write replaces the first, as Unreal's later entry would.
     */
    public Matrix4f add(int joint) {
        int existing = slotOf[joint];
        if (existing >= 0) {
            return transforms[existing];
        }
        if (count == joints.length) {
            int grown = joints.length * 2;
            joints = Arrays.copyOf(joints, grown);
            Matrix4f[] more = new Matrix4f[grown];
            System.arraycopy(transforms, 0, more, 0, count);
            for (int i = count; i < grown; i++) {
                more[i] = new Matrix4f();
            }
            transforms = more;
        }
        joints[count] = joint;
        slotOf[joint] = count;
        return transforms[count++];
    }

    /** Forgets every write; the node calls this before it evaluates. */
    public void clear() {
        for (int i = 0; i < count; i++) {
            slotOf[joints[i]] = -1;
        }
        count = 0;
    }

    public int count() {
        return count;
    }

    public int joint(int slot) {
        return joints[slot];
    }

    public Matrix4f transform(int slot) {
        return transforms[slot];
    }

    /** The slot {@code joint} was written to this frame, or {@code -1}. */
    public int slot(int joint) {
        return slotOf[joint];
    }
}
