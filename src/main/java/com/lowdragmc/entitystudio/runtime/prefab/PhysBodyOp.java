package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * What hiding a bone ({@link SkinnedMeshRendererComponent#hideBoneByName}) does to the physics bodies at and under it.
 *
 * @implNote Unreal's {@code EPhysBodyOp}, without its {@code PBO_MAX}.
 */
public enum PhysBodyOp {
    /** They stay as they are. */
    NONE,
    /** They are removed with the joints holding them, and showing the bone again does not make them again. */
    TERM
}
