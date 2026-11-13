package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * Unreal's {@code EWarpingVectorMode}: which space a warping node's authored direction is given in.
 *
 * <p>Unreal's fourth mode, {@code ActorSpaceVector}, is absent. It differs from component space by
 * the actor-to-mesh transform, and here the rig's space is the component's space (the deviation doc
 * 36 §4 records for the whole IK line), so it would behave exactly like {@link #ComponentSpace}.
 */
public enum WarpingVectorMode {
    /** The direction is in the rig's own space, and turns with the body. */
    ComponentSpace,
    /** The direction is in the world, and is the same wherever the body faces — gravity, or a floor's normal. */
    WorldSpace,
    /** The direction is relative to the IK foot root bone, so it follows whatever that bone does. */
    IkFootRootLocalSpace
}
