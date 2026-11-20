package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import java.util.Arrays;

/**
 * An element that can sit under several parents at once, each with a weight: a null or a control. Its place is the
 * weighted mix of where each parent would put it, and switching space is changing the weights.
 *
 * @implNote Unreal's {@code FRigMultiParentElement}.
 */
public abstract sealed class RigMultiParentElement extends RigTransformElement
        permits RigNullElement, RigControlElement {

    private static final RigParentConstraint[] NONE = new RigParentConstraint[0];

    RigParentConstraint[] constraints = NONE;
    int constraintCount;

    RigMultiParentElement(RigElementKey key) {
        super(key);
    }

    @Override
    public final int parentCount() {
        return constraintCount;
    }

    @Override
    public final RigTransformElement parent(int i) {
        return constraint(i).parent;
    }

    public final RigParentConstraint constraint(int i) {
        if (i < 0 || i >= constraintCount) {
            throw new IndexOutOfBoundsException(i);
        }
        return constraints[i];
    }

    /** Which of its parents {@code parent} is, or {@code -1}. */
    public final int indexOfParent(RigTransformElement parent) {
        for (int i = 0; i < constraintCount; i++) {
            if (constraints[i].parent == parent) {
                return i;
            }
        }
        return -1;
    }

    final RigParentConstraint addConstraint(RigTransformElement parent) {
        if (constraintCount == constraints.length) {
            constraints = Arrays.copyOf(constraints, Math.max(2, constraintCount * 2));
        }
        RigParentConstraint constraint = new RigParentConstraint(parent);
        constraints[constraintCount++] = constraint;
        return constraint;
    }

    final void removeConstraint(int i) {
        System.arraycopy(constraints, i + 1, constraints, i, constraintCount - i - 1);
        constraints[--constraintCount] = null;
    }
}
