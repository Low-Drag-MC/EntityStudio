package com.lowdragmc.entitystudio.core.ik.pbik;

/**
 * What the solve does with its root bone.
 *
 * @implNote Unreal's {@code EPBIKRootBehavior}.
 */
public enum PbikRootBehavior {
    /**
     * Before solving, moves and turns the whole skeleton with the root by the average of how far the goals are from
     * the bones they are for: a body reaching far gets there in fewer iterations.
     */
    PRE_PULL,
    /** The root stays where the pose coming in has it, whatever its bone settings say. */
    PIN_TO_INPUT,
    /** The root is solved like any other bone. */
    FREE
}
