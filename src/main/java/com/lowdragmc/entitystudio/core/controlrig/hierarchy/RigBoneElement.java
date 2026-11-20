package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/** A bone: one of the skeleton's joints, or one the rig's author added. */
public final class RigBoneElement extends RigSingleParentElement {

    RigBoneType boneType;

    RigBoneElement(RigElementKey key, RigBoneType boneType) {
        super(key);
        this.boneType = boneType;
    }

    public RigBoneType boneType() {
        return boneType;
    }
}
