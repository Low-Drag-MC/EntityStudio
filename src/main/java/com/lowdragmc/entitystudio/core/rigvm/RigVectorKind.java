package com.lowdragmc.entitystudio.core.rigvm;

/**
 * What a vector given as a target is: a way to point, or a place to point at.
 *
 * @implNote Unreal's {@code EControlRigVectorKind}.
 */
public enum RigVectorKind {
    /** A way to point, whatever its length. */
    DIRECTION,
    /** A place, pointed at from wherever the thing pointing is. */
    LOCATION
}
