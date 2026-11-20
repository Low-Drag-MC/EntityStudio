package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import org.jetbrains.annotations.Nullable;

/**
 * An element under at most one parent: a bone, a reference, a socket.
 *
 * @implNote Unreal's {@code FRigSingleParentElement}.
 */
public abstract sealed class RigSingleParentElement extends RigTransformElement
        permits RigBoneElement, RigReferenceElement, RigSocketElement {

    @Nullable
    RigTransformElement parent;

    RigSingleParentElement(RigElementKey key) {
        super(key);
    }

    @Override
    public final int parentCount() {
        return parent == null ? 0 : 1;
    }

    @Override
    public final RigTransformElement parent(int i) {
        if (i != 0 || parent == null) {
            throw new IndexOutOfBoundsException(i);
        }
        return parent;
    }
}
