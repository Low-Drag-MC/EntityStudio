package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * What decides whether a control's shape shows.
 *
 * @implNote Unreal's {@code ERigControlVisibility}.
 */
public enum RigControlVisibility {
    /** The control's own visible flag, which the rig can set. */
    USER_DEFINED,
    /** A proxy control shows while it, or a control it drives, is selected. */
    BASED_ON_SELECTION
}
