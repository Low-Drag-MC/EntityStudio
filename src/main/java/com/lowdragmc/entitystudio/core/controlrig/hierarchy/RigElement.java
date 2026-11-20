package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * One element of a {@link RigHierarchy}: a bone, a null, a control, a curve, a reference, a socket or a connector.
 *
 * <p>A handle more than a value. An element belongs to the hierarchy that made it and holds no pose of its own: its
 * transforms live in the hierarchy's arrays, so copying a rig's pose is a few array copies and an element costs
 * nothing to pass around. Everything that reads or writes one goes through the hierarchy.
 *
 * <p>Elements are made and removed only by {@link RigHierarchyController}; holding one across a removal leaves a
 * handle whose {@link #index()} is {@code -1}. {@link CachedRigElement} is the way to hold one across frames.
 *
 * @implNote Unreal's {@code FRigBaseElement} and its subclasses, with the same split of who stores what
 *     ({@code FRigReusableElementStorage} on the hierarchy).
 */
public abstract sealed class RigElement permits RigTransformElement, RigCurveElement, RigConnectorElement {

    RigElementKey key;
    /** Position in the hierarchy's element list, or {@code -1} once removed. */
    int index = -1;
    /** Position among the elements of its own type. */
    int subIndex = -1;
    /**
     * The instruction of the construction that made this, or {@code -1} for an element the rig's author made. A
     * procedural element is rebuilt by every construction and is not part of the asset.
     */
    int createdAtInstruction = -1;

    /** Name to value; null until something is stored. See {@link RigHierarchy#setMetadata}. */
    @Nullable
    Map<String, Object> metadata;

    RigElement(RigElementKey key) {
        this.key = key;
    }

    public final RigElementKey key() {
        return key;
    }

    public final String name() {
        return key.name();
    }

    public final RigElementType type() {
        return key.type();
    }

    public final int index() {
        return index;
    }

    public final int subIndex() {
        return subIndex;
    }

    /** Whether a construction made this rather than the rig's author. */
    public final boolean isProcedural() {
        return createdAtInstruction >= 0;
    }

    @Override
    public String toString() {
        return key.toString();
    }
}
