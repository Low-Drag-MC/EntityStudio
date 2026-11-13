package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * Where a solved chain's tip takes its rotation from — Unreal's {@code EBoneRotationSource}, under
 * Unreal's names minus the {@code BRS_} prefix.
 *
 * <p>A position-only solver (FABRIK, CCDIK) leaves the tip pointing wherever the chain's last
 * segment ended up, which is almost never what the tip is for: a hand reaching a rail wants the
 * rail's orientation, a foot on a step the animation's ankle angle.
 */
public enum BoneRotationSource {
    /** Leave the tip's component-space rotation exactly as it came in. */
    KeepComponentSpaceRotation,
    /**
     * Keep the tip's rotation relative to its parent, so it rides the solved chain — the
     * animation's ankle angle, on a leg that has just been bent somewhere else.
     */
    KeepLocalSpaceRotation,
    /** Take the effector's own rotation: the hand takes the rail's. */
    CopyFromTarget
}
