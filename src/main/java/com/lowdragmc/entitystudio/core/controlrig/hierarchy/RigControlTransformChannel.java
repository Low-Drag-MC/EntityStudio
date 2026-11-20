package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * One number of a control's transform, for a control that shows only some of them.
 *
 * @implNote Unreal's {@code ERigControlTransformChannel}; its Pitch, Yaw and Roll are the rotation about each axis
 *     here.
 */
public enum RigControlTransformChannel {
    TRANSLATION_X,
    TRANSLATION_Y,
    TRANSLATION_Z,
    ROTATION_X,
    ROTATION_Y,
    ROTATION_Z,
    SCALE_X,
    SCALE_Y,
    SCALE_Z
}
