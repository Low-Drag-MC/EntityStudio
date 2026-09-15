package com.lowdragmc.entitystudio.core.animgraph.control;

/** Unreal's {@code EFootPlacementLockType} ({@code AnimNode_FootPlacement.h:217-228}): what a planted foot holds still. */
public enum FootPlacementLockType {
    /** The foot never locks; it is aligned to the ground and nothing else. */
    Unlocked,
    /** The foot locks and pivots about its ball — the toes stay put while the heel lifts. */
    PivotAroundBall,
    /** The foot locks and pivots about the ankle: the position holds, the rotation follows the animation. */
    PivotAroundAnkle,
    /** Position and rotation both hold — Unreal's suggestion for big mechanical creatures. */
    LockRotation
}
