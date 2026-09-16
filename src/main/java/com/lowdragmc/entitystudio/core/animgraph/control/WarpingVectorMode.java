package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * Unreal's {@code EWarpingVectorMode} ({@code BoneControllerTypes.h:25-35}): which space a warping
 * node's authored direction is given in.
 *
 * <p>⚠️ Unreal's fourth mode, {@code ActorSpaceVector}, is absent. It is the difference between the
 * actor's transform and the mesh component's, and this framework has no such difference: the rig's
 * space <b>is</b> the component's space, which is the deviation doc 36 §4 records for the whole IK
 * line. Adding a mode that behaved identically to {@link #ComponentSpace} would be a setting that
 * does nothing.
 */
public enum WarpingVectorMode {
    /** The direction is in the rig's own space, and turns with the body. */
    ComponentSpace,
    /** The direction is in the world, and is the same wherever the body faces — gravity, or a floor's normal. */
    WorldSpace,
    /** The direction is relative to the IK foot root bone, so it follows whatever that bone does. */
    IkFootRootLocalSpace
}
