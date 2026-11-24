package com.lowdragmc.entitystudio.core.ik.pbik;

/**
 * Settings for the whole solve.
 *
 * @implNote Unreal's {@code FPBIKSolverSettings} with its {@code FRootPrePullSettings} in it as fields of its own,
 *     less the deprecated {@code bStartSolveFromInputPose}. The pre-pull's per-axis alphas are along the rig's axes
 *     (Y up), and its rotation is taken apart into this project's Euler angles, where Unreal's are a rotator.
 */
public final class PbikSolverSettings {

    /** How many times every constraint is solved. More reaches tangled poses better and costs more. */
    public int iterations = 20;
    /** Iterations of the chains alone, every bone outside them held still, before the main ones. */
    public int subIterations;
    /** Makes every bone heavier: stiffer joints that need more iterations. */
    public float massMultiplier = 1f;
    /** Whether bones may lengthen to reach their goals. */
    public boolean allowStretch;

    public PbikRootBehavior rootBehavior = PbikRootBehavior.PRE_PULL;
    /** 0 to 1: how much of the turn the goals make together the pre-pull gives the whole skeleton. */
    public float prePullRotationAlpha;
    /** How much of that turn about the rig's x axis is kept. */
    public float prePullRotationAlphaX = 1f;

    public float prePullRotationAlphaY = 1f;
    public float prePullRotationAlphaZ = 1f;
    /** 0 to 1: how much of the move the goals make together the pre-pull gives the whole skeleton. */
    public float prePullPositionAlpha = 1f;
    /** How much of that move along the rig's x axis is kept. */
    public float prePullPositionAlphaX = 1f;

    public float prePullPositionAlphaY = 1f;
    public float prePullPositionAlphaZ = 1f;

    /** 0 to 1: multiplies every goal's {@link PbikEffectorSettings#pullChainAlpha}. */
    public float globalPullChainAlpha = 1f;
    /** The most, in degrees, a bone is turned by one constraint in one iteration. Lower it if the solve diverges. */
    public float maxAngle = 30f;
    /** 1 to 2: pushes each correction further than it asks, to converge sooner at some cost to stability. */
    public float overRelaxation = 1.3f;

    public PbikSolverSettings set(PbikSolverSettings other) {
        iterations = other.iterations;
        subIterations = other.subIterations;
        massMultiplier = other.massMultiplier;
        allowStretch = other.allowStretch;
        rootBehavior = other.rootBehavior;
        prePullRotationAlpha = other.prePullRotationAlpha;
        prePullRotationAlphaX = other.prePullRotationAlphaX;
        prePullRotationAlphaY = other.prePullRotationAlphaY;
        prePullRotationAlphaZ = other.prePullRotationAlphaZ;
        prePullPositionAlpha = other.prePullPositionAlpha;
        prePullPositionAlphaX = other.prePullPositionAlphaX;
        prePullPositionAlphaY = other.prePullPositionAlphaY;
        prePullPositionAlphaZ = other.prePullPositionAlphaZ;
        globalPullChainAlpha = other.globalPullChainAlpha;
        maxAngle = other.maxAngle;
        overRelaxation = other.overRelaxation;
        return this;
    }
}
