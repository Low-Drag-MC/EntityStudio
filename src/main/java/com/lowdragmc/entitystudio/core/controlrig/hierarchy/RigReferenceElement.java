package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import com.lowdragmc.entitystudio.core.ik.Trs;
import org.jetbrains.annotations.Nullable;

/**
 * A frame whose place is decided outside the rig: before each run the hierarchy asks its source where it is, in rig
 * space. The built-in world space is one, which is what lets a control be parented to the world.
 *
 * @implNote Unreal's {@code FRigReferenceElement} and its {@code GetWorldTransformDelegate}.
 */
public final class RigReferenceElement extends RigSingleParentElement {

    /** Where a reference is, in rig space. */
    @FunctionalInterface
    public interface Source {

        /**
         * @param initial whether the initial pose is asked for rather than this frame's
         * @param dest    receives the frame, in rig space
         */
        void transform(boolean initial, Trs dest);
    }

    @Nullable
    Source source;

    RigReferenceElement(RigElementKey key) {
        super(key);
    }
}
