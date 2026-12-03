package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * What one part of an object's transform does when it is attached to another mount's object
 * ({@link ESObject#attachTo}): its position, its rotation and its scale are each given one.
 *
 * @implNote Unreal's {@code EAttachmentRule}.
 */
public enum AttachmentRule {
    /** The local value stays as it is, now measured from the new target: the object moves with the change. */
    KEEP_RELATIVE,
    /** The local value is worked out again so the object stays where it is. */
    KEEP_WORLD,
    /** The local value is reset, putting the object right on the target. */
    SNAP_TO_TARGET
}
