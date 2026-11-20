package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import java.util.Arrays;

/**
 * An element with a transform: everything but a curve and a connector.
 *
 * @implNote Unreal's {@code FRigTransformElement}; {@link #dependents} is its {@code ElementsToDirty}.
 */
public abstract sealed class RigTransformElement extends RigElement
        permits RigSingleParentElement, RigMultiParentElement {

    private static final RigTransformElement[] NONE = new RigTransformElement[0];

    /** Where this element's four transforms are in the hierarchy's arrays. */
    int slot = -1;
    /**
     * The elements directly below this one: every element that names it as a parent, followed right now or not. What
     * a write to this element has to tell.
     */
    RigTransformElement[] dependents = NONE;

    int dependentCount;

    RigTransformElement(RigElementKey key) {
        super(key);
    }

    final void addDependent(RigTransformElement child) {
        for (int i = 0; i < dependentCount; i++) {
            if (dependents[i] == child) {
                return;
            }
        }
        if (dependentCount == dependents.length) {
            dependents = Arrays.copyOf(dependents, Math.max(4, dependentCount * 2));
        }
        dependents[dependentCount++] = child;
    }

    final void removeDependent(RigTransformElement child) {
        for (int i = 0; i < dependentCount; i++) {
            if (dependents[i] == child) {
                System.arraycopy(dependents, i + 1, dependents, i, dependentCount - i - 1);
                dependents[--dependentCount] = null;
                return;
            }
        }
    }

    /** How many elements name this one as a parent. */
    public final int childCount() {
        return dependentCount;
    }

    public final RigTransformElement child(int i) {
        if (i < 0 || i >= dependentCount) {
            throw new IndexOutOfBoundsException(i);
        }
        return dependents[i];
    }

    /** How many parents this element has, followed or not. */
    public abstract int parentCount();

    public abstract RigTransformElement parent(int i);

    /** The first parent, which is the one a single-parent element has and the default space of the others. */
    public final RigTransformElement firstParent() {
        return parentCount() == 0 ? null : parent(0);
    }
}
