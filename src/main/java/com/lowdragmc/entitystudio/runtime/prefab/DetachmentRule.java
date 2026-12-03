package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * What one part of an object's transform does when it is detached from another mount's object
 * ({@link ESObject#detach}) and goes back to following its own parent.
 *
 * @implNote Unreal's {@code EDetachmentRule}.
 */
public enum DetachmentRule {
    /** The local value stays as it is, now measured from the object's own parent: the object moves back. */
    KEEP_RELATIVE,
    /** The local value is worked out again so the object stays where it is. */
    KEEP_WORLD
}
