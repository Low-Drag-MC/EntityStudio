package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.Arrays;

/**
 * Where some of a rig's elements were at one moment, and what its curves were: taken ({@link RigHierarchy#getPose})
 * to be put back later, blended in, compared with another or read from. Each element is kept with its transform
 * from its parent and in the rig's space, and the parent it followed.
 *
 * <p>Its own copy of everything: the rig going on changing changes nothing here. What it holds is kept when it is
 * emptied and used again when it fills, so a pose taken every frame of the same elements allocates once.
 *
 * @implNote Unreal's {@code FRigPose}, without the Euler angles it keeps beside a control's transform: here a
 *     control's angles follow its transform when that is set.
 */
public final class RigPose {

    /**
     * A pose as a value of rig graphs. Declared here, by the class itself, so that it is registered by the time
     * anything has a pose in its hands.
     */
    public static final RigType<RigPose> TYPE = RigType.object("rig_pose", RigPose.class, RigPose::new, RigPose::set);

    private RigElementKey[] keys = new RigElementKey[0];
    private Trs[] local = new Trs[0];
    private Trs[] global = new Trs[0];
    private float[] curve = new float[0];
    private RigElementKey[] activeParent = new RigElementKey[0];
    private int size;

    /**
     * Where each key is: a table of places in the pose, each one more than the place so that nothing is zero, found
     * by a key's hash and the slots after it. Filled when first asked after the elements change, and its array kept,
     * so that a pose filled and searched every frame allocates nothing.
     */
    private int[] slots = new int[0];

    private boolean indexed;

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    public RigElementKey key(int i) {
        return keys[check(i)];
    }

    /** The element's transform from its parent. The pose's own: to be read, or written by whoever fills the pose. */
    public Trs local(int i) {
        return local[check(i)];
    }

    /** The element's transform in the rig's space. */
    public Trs global(int i) {
        return global[check(i)];
    }

    /**
     * A curve's value: not a number ({@code NaN}) for a curve that had no value when the pose was taken, nothing for
     * an element that is no curve.
     */
    public float curveValue(int i) {
        return curve[check(i)];
    }

    public void setCurveValue(int i, float value) {
        curve[check(i)] = value;
    }

    /** The parent the element followed, or a key that names nothing. */
    public RigElementKey activeParent(int i) {
        return activeParent[check(i)];
    }

    public void setActiveParent(int i, RigElementKey parent) {
        activeParent[check(i)] = parent;
    }

    private int check(int i) {
        if (i < 0 || i >= size) {
            throw new IndexOutOfBoundsException(i);
        }
        return i;
    }

    /** Where in the pose an element is, or {@code -1}. */
    public int indexOf(RigElementKey key) {
        if (size == 0) {
            return -1;
        }
        if (!indexed) {
            index();
        }
        int mask = slots.length - 1;
        for (int slot = slotOf(key) & mask; ; slot = (slot + 1) & mask) {
            int i = slots[slot] - 1;
            if (i < 0) {
                return -1;
            }
            if (keys[i].equals(key)) {
                return i;
            }
        }
    }

    private static int slotOf(RigElementKey key) {
        int hash = key.hashCode();
        return hash ^ (hash >>> 16);
    }

    private void index() {
        // a power of two at least twice the size, so that a search always ends at an empty slot and soon
        int capacity = Integer.highestOneBit(Math.max(8, size * 2) - 1) << 1;
        if (slots.length < capacity) {
            slots = new int[capacity];
        } else {
            Arrays.fill(slots, 0);
        }
        int mask = slots.length - 1;
        for (int i = 0; i < size; i++) {
            int slot = slotOf(keys[i]) & mask;
            // a key that is in the pose twice is found where it is first
            while (slots[slot] != 0 && !keys[slots[slot] - 1].equals(keys[i])) {
                slot = (slot + 1) & mask;
            }
            if (slots[slot] == 0) {
                slots[slot] = i + 1;
            }
        }
        indexed = true;
    }

    public void clear() {
        size = 0;
        indexed = false;
    }

    /**
     * Adds an element with no transform, no curve value and no parent, to be filled in.
     *
     * @return where in the pose it is
     */
    public int add(RigElementKey key) {
        if (size == keys.length) {
            int capacity = Math.max(8, size * 2);
            keys = Arrays.copyOf(keys, capacity);
            local = Arrays.copyOf(local, capacity);
            global = Arrays.copyOf(global, capacity);
            curve = Arrays.copyOf(curve, capacity);
            activeParent = Arrays.copyOf(activeParent, capacity);
        }
        if (local[size] == null) {
            local[size] = new Trs();
            global[size] = new Trs();
        } else {
            local[size].identity();
            global[size].identity();
        }
        keys[size] = key;
        curve[size] = 0f;
        activeParent[size] = RigElementKey.NONE;
        indexed = false;
        return size++;
    }

    /** Makes this pose a copy of another. */
    public RigPose set(RigPose other) {
        if (other == this) {
            return this;
        }
        clear();
        for (int i = 0; i < other.size; i++) {
            int at = add(other.keys[i]);
            local[at].set(other.local[i]);
            global[at].set(other.global[i]);
            curve[at] = other.curve[i];
            activeParent[at] = other.activeParent[i];
        }
        return this;
    }
}
