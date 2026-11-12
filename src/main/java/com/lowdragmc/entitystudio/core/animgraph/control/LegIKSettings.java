package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * What a Leg IK node is told besides its legs — Unreal's {@code FAnimNode_LegIK}'s own
 * {@code Settings} ({@code AnimNode_LegIK.h:191-207}).
 *
 * <p>⚠️ {@code ReachPrecision} is a length: Unreal's default is 0.01 of its centimetres. In model
 * units — a block, on an imported rig — the equivalent is a tenth of a millimetre, and 0.001 is
 * used here: close enough for a foot, and not so small that a rig scaled in tens of units never
 * counts as arrived.
 */
public final class LegIKSettings {

    /** Unreal's {@code ReachPrecision}: how close the foot has to get to count as reached, in model units. */
    @Configurable(name = "es.leg_ik.reach_precision", tips = "es.leg_ik.reach_precision.tips")
    @ConfigNumber(
            range = {0.0001, 1},
            wheel = 0.001)
    public float reachPrecision = 0.001f;

    /** Unreal's {@code MaxIterations}: the FABRIK iteration cap, for legs of more than two bones. */
    @Configurable(name = "es.leg_ik.max_iterations", tips = "es.leg_ik.max_iterations.tips")
    @ConfigNumber(
            range = {1, 64},
            wheel = 1)
    public int maxIterations = 12;

    /** Unreal's {@code SoftPercentLength}: 1 is off; 0.97 is the value its comment recommends. */
    @Configurable(name = "es.leg_ik.soft_percent_length", tips = "es.leg_ik.soft_percent_length.tips")
    @ConfigNumber(
            range = {0.1, 1},
            wheel = 0.01)
    @PinHiddenByDefault
    public float softPercentLength = 1f;

    /** Unreal's {@code SoftAlpha}: how much of the softening applies. */
    @Configurable(name = "es.leg_ik.soft_alpha", tips = "es.leg_ik.soft_alpha.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    @PinHiddenByDefault
    public float softAlpha = 1f;
}
