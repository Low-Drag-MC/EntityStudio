package com.lowdragmc.entitystudio.core.ik.pbik;

/**
 * How far a joint may turn about one of its axes.
 *
 * @implNote Unreal's {@code PBIK::ELimitType}.
 */
public enum PbikLimitType {
    /** As far as it likes. */
    FREE,
    /** Between a least and a most angle, measured from how the joint is in the reference pose. */
    LIMITED,
    /** Not at all: it stays at the reference pose's angle. */
    LOCKED
}
