package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Unreal's {@code FIKFootPelvisPullDownSolver} ({@code BoneControllerSolvers.h:14-47}): with the
 * feet warped away from where the animation put them, the pelvis is pulled towards them so the legs
 * still reach, a few iterations at a time and then sprung.
 *
 * <p>Distances are in model units, Unreal's centimetres divided by a hundred.
 *
 * <p>⚠️ This is <b>not</b> Foot Placement's pelvis. That one solves the offset that keeps every leg
 * inside its own reach (Johansen), against the ground each foot is planted on. This one only knows
 * how far each FK foot was from the pelvis and where the warped IK feet ended up, and averages the
 * pelvis position that would restore those distances. A graph that runs both gets Stride Warping's
 * answer first and Foot Placement's on top of it, which is the order Unreal's own sample runs them.
 */
public final class PelvisPullDownSettings {

    /** Unreal's {@code PelvisAdjustmentInterp} stiffness: the spring that carries the adjustment. */
    @Configurable(name = "es.stride_warping.pelvis_stiffness", tips = "es.stride_warping.pelvis_stiffness.tips")
    @ConfigNumber(
            range = {0, 2000},
            wheel = 5)
    public float adjustmentStiffness = 150f;

    /** The same spring's damping ratio: 1 is critical, below it overshoots. */
    @Configurable(name = "es.stride_warping.pelvis_damping_ratio", tips = "es.stride_warping.pelvis_damping_ratio.tips")
    @ConfigNumber(
            range = {0, 4},
            wheel = 0.05)
    public float adjustmentDampingRatio = 1f;

    /** Unreal's {@code PelvisAdjustmentInterpAlpha}: how much of the solved adjustment to take, so some of the animation's own pelvis motion survives. */
    @Configurable(name = "es.stride_warping.pelvis_alpha", tips = "es.stride_warping.pelvis_alpha.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float adjustmentAlpha = 0.5f;

    /** Unreal's {@code PelvisAdjustmentMaxDistance}: the pelvis may not move further than this from where the animation had it. */
    @Configurable(name = "es.stride_warping.pelvis_max_distance", tips = "es.stride_warping.pelvis_max_distance.tips")
    @ConfigNumber(
            range = {0, 2},
            wheel = 0.01)
    public float adjustmentMaxDistance = 0.1f;

    /**
     * Unreal's {@code PelvisAdjustmentErrorTolerance}: the solve stops once an iteration moves the
     * pelvis less than this. ⚠️ Unreal's own comment says "the default value of 0.01 specifies 1
     * centimetre", which its units do not bear out — 0.01 centimetres is a tenth of a millimetre.
     * The number is carried over as it is, the sentence is not.
     */
    @Configurable(
            name = "es.stride_warping.pelvis_error_tolerance",
            tips = "es.stride_warping.pelvis_error_tolerance.tips")
    @ConfigNumber(
            range = {0.00001, 0.1},
            wheel = 0.0001)
    public float adjustmentErrorTolerance = 1e-4f;

    /** Unreal's {@code PelvisAdjustmentMaxIter}. */
    @Configurable(
            name = "es.stride_warping.pelvis_max_iterations",
            tips = "es.stride_warping.pelvis_max_iterations.tips")
    @ConfigNumber(
            range = {0, 16},
            wheel = 1)
    public int adjustmentMaxIterations = 3;
}
