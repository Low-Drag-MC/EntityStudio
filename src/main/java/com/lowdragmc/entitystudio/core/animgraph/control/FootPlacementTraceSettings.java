package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Unreal's {@code FFootPlacementTraceSettings} ({@code AnimNode_FootPlacement.h:277-316}): the
 * probe under each foot, in model units (Unreal's centimetres divided by a hundred).
 *
 * <p>Absent, deliberately: {@code bDisableComplexTrace} and the two trace channels. Unreal chooses
 * between a simple and a complex collision mesh and a channel to sweep on; a level of blocks has
 * one collision shape per block and nothing to choose between ({@link GroundProbe}).
 */
public final class FootPlacementTraceSettings {

    /** Unreal's {@code StartOffset}: where the probe starts, along the approach direction — negative is above the foot. */
    @Configurable(name = "es.foot_placement.start_offset", tips = "es.foot_placement.start_offset.tips")
    @ConfigNumber(
            range = {-5, 5},
            wheel = 0.05)
    public float startOffset = -0.75f;

    /** Unreal's {@code EndOffset}: where it ends — positive is below the foot. */
    @Configurable(name = "es.foot_placement.end_offset", tips = "es.foot_placement.end_offset.tips")
    @ConfigNumber(
            range = {0, 5},
            wheel = 0.05)
    public float endOffset = 1f;

    /** Unreal's {@code SweepRadius}: the probe is this wide, so it does not fall through a small gap. */
    @Configurable(name = "es.foot_placement.sweep_radius", tips = "es.foot_placement.sweep_radius.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.01)
    public float sweepRadius = 0.05f;

    /** Unreal's {@code MaxGroundPenetration}: how far the interpolated plant plane may sink below the ground. Negative is off. */
    @Configurable(
            name = "es.foot_placement.max_ground_penetration",
            tips = "es.foot_placement.max_ground_penetration.tips")
    @ConfigNumber(
            range = {-1, 2},
            wheel = 0.01)
    public float maxGroundPenetration = 0.1f;

    /** Unreal's {@code bEnabled}: off, no probe runs and the ground is the plane the mover stands on. */
    @Configurable(name = "es.foot_placement.trace_enabled", tips = "es.foot_placement.trace_enabled.tips")
    public boolean enabled = true;
}
