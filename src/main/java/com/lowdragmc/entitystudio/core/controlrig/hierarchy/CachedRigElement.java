package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import org.jetbrains.annotations.Nullable;

/**
 * A key and the element it was last found to be, so that naming an element every frame costs a comparison rather
 * than a map lookup. It finds the element again by itself when the hierarchy's elements change.
 *
 * <p>One per place that names an element: a rig written in Java keeps one in a field, and a compiled graph gives
 * every node that takes a key one of its own.
 *
 * @implNote Unreal's {@code FCachedRigElement}, which its rig units keep as hidden state for the same reason.
 */
public final class CachedRigElement {

    private RigElementKey key;

    @Nullable
    private RigElement element;

    @Nullable
    private RigHierarchy hierarchy;

    private int topologyVersion = -1;

    public CachedRigElement() {
        this(null);
    }

    public CachedRigElement(@Nullable RigElementKey key) {
        this.key = key;
    }

    public RigElementKey key() {
        return key;
    }

    /** Names another element; the next {@link #resolve} finds it. */
    public CachedRigElement setKey(@Nullable RigElementKey key) {
        if (key == null ? this.key != null : !key.equals(this.key)) {
            this.key = key;
            topologyVersion = -1;
            element = null;
        }
        return this;
    }

    /** The element this names in {@code hierarchy}, or null when there is none. */
    @Nullable
    public RigElement resolve(RigHierarchy hierarchy) {
        if (this.hierarchy != hierarchy || topologyVersion != hierarchy.topologyVersion()) {
            this.hierarchy = hierarchy;
            topologyVersion = hierarchy.topologyVersion();
            element = key == null ? null : hierarchy.find(key);
        }
        return element;
    }

    /** {@link #resolve} for a key expected to name a bone, a null, a control, a reference or a socket. */
    @Nullable
    public RigTransformElement resolveTransform(RigHierarchy hierarchy) {
        return resolve(hierarchy) instanceof RigTransformElement transform ? transform : null;
    }

    @Nullable
    public RigControlElement resolveControl(RigHierarchy hierarchy) {
        return resolve(hierarchy) instanceof RigControlElement control ? control : null;
    }

    @Nullable
    public RigCurveElement resolveCurve(RigHierarchy hierarchy) {
        return resolve(hierarchy) instanceof RigCurveElement curve ? curve : null;
    }
}
