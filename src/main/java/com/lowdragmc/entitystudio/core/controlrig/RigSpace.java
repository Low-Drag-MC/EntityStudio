package com.lowdragmc.entitystudio.core.controlrig;

/**
 * Which way a transform is given or asked for.
 *
 * @implNote Unreal's {@code ERigVMTransformSpace}.
 */
public enum RigSpace {
    /** In the rig's own space: where the element is, whatever it hangs under. */
    GLOBAL,
    /** From the element's parent: how it stands under what it hangs under. */
    LOCAL
}
