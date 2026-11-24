package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.ik.pbik.PbikRootBehavior;

/** What a Full Body IK solve does with its root bone. */
public enum FullBodyIkRootBehavior {
    /**
     * Before solving, moves and turns the whole body with the root by how far the goals are, on average, from the
     * bones they are for: a body reaching far gets there in fewer iterations.
     */
    PRE_PULL,
    /** The root stays where the pose coming in has it, whatever its bone settings say. Good for part of a body. */
    PIN_TO_INPUT,
    /** The root is solved like any other bone, as its bone settings say. */
    FREE;

    PbikRootBehavior solverType() {
        return switch (this) {
            case PRE_PULL -> PbikRootBehavior.PRE_PULL;
            case PIN_TO_INPUT -> PbikRootBehavior.PIN_TO_INPUT;
            case FREE -> PbikRootBehavior.FREE;
        };
    }
}
