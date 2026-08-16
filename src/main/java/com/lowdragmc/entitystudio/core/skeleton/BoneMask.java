package com.lowdragmc.entitystudio.core.skeleton;

/**
 * Runtime form of an AvatarMask bound against a concrete {@link Skeleton}: a joint bitset.
 * The mask asset itself stores joint names + includeChildren flags; binding resolves them
 * here (unresolved names are warned about and ignored at bind time).
 *
 * <p>Phase 1 masks are 0/1; a per-joint weight array is reserved in the asset format but
 * not implemented.
 */
public final class BoneMask {
    private final long[] bits;
    private final int size;

    private BoneMask(int size) {
        this.size = size;
        this.bits = new long[(size + 63) >>> 6];
    }

    public static BoneMask empty(int jointCount) {
        return new BoneMask(jointCount);
    }

    public static BoneMask all(int jointCount) {
        BoneMask mask = new BoneMask(jointCount);
        for (int i = 0; i < jointCount; i++) {
            mask.set(i);
        }
        return mask;
    }

    public static BoneMask of(int jointCount, int... joints) {
        BoneMask mask = new BoneMask(jointCount);
        for (int joint : joints) {
            mask.set(joint);
        }
        return mask;
    }

    public int size() {
        return size;
    }

    public void set(int joint) {
        checkIndex(joint);
        bits[joint >>> 6] |= 1L << (joint & 63);
    }

    public void clear(int joint) {
        checkIndex(joint);
        bits[joint >>> 6] &= ~(1L << (joint & 63));
    }

    public boolean test(int joint) {
        checkIndex(joint);
        return (bits[joint >>> 6] & 1L << (joint & 63)) != 0;
    }

    /** Marks {@code joint} and, following the skeleton hierarchy, all of its descendants. */
    public void setWithChildren(Skeleton skeleton, int joint) {
        set(joint);
        // topological order: any descendant appears after its parent, one forward pass suffices.
        // Track the subtree separately so descendants of unrelated already-set joints stay untouched.
        boolean[] inSubtree = new boolean[size];
        inSubtree[joint] = true;
        for (int i = joint + 1; i < size; i++) {
            int parent = skeleton.joint(i).parent();
            if (parent >= 0 && inSubtree[parent]) {
                inSubtree[i] = true;
                set(i);
            }
        }
    }

    private void checkIndex(int joint) {
        if (joint < 0 || joint >= size) throw new IndexOutOfBoundsException("joint " + joint + " of " + size);
    }
}
