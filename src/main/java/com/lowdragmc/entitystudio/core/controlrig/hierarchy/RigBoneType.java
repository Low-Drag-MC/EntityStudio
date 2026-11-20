package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * Where a bone came from: the skeleton it was imported from, or the rig's author. Importing a skeleton again brings
 * the imported bones in line with it and leaves the author's alone.
 *
 * @implNote Unreal's {@code ERigBoneType}.
 */
public enum RigBoneType {
    IMPORTED,
    USER
}
