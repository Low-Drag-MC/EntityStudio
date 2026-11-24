package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.ik.pbik.PbikLimitType;

/** How far a bone may turn about one of its axes in a Full Body IK solve. */
public enum FullBodyIkLimitType {
    /** As far as it likes. */
    FREE,
    /** Between a least and a most angle, measured from how the joint is in the rig's initial pose. */
    LIMITED,
    /** Not at all: it keeps the angle it has in the rig's initial pose. */
    LOCKED;

    PbikLimitType solverType() {
        return switch (this) {
            case FREE -> PbikLimitType.FREE;
            case LIMITED -> PbikLimitType.LIMITED;
            case LOCKED -> PbikLimitType.LOCKED;
        };
    }
}
