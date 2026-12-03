package com.lowdragmc.entitystudio.runtime.prefab;

/** How an object's attachment to another mount stands, the last time it was looked up ({@link ESObject#attachStatus}). */
public enum AttachStatus {
    /** Not attached elsewhere: it follows its own parent. */
    NONE,
    /** On the object it names. */
    ATTACHED,
    /** The object it names is not in that mount's tree: on the tree's root instead, as Unreal does with a socket. */
    NO_OBJECT,
    /** The mount is not on the entity (yet): following its own parent until the mount comes. */
    NO_MOUNT,
    /** The attachment would close a loop: refused, following its own parent. */
    LOOP
}
