package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Everything a Foot Placement node is told besides its legs — Unreal's {@code FAnimNode_FootPlacement}'s
 * own properties ({@code AnimNode_FootPlacement.h:523-560}): the two bones, the speed mode, and its
 * four settings structs, nested here the way its details panel nests them.
 *
 * <p>⚠️ {@link #ikFootRootBone} is optional here where Unreal's is required: it is the bone whose
 * plane is "the ground the animation was made on", and a rig without one (hf_man) uses the rig's
 * own origin plane — the same thing on a rig whose IK root sits at the origin, which is where every
 * rig's does.
 */
public final class FootPlacementSettings {

    /** Unreal's {@code PelvisBone}: the pelvis the legs hang from, moved to keep the feet reachable. */
    @Configurable(name = "es.foot_placement.pelvis_bone", tips = "es.foot_placement.pelvis_bone.tips")
    public BoneName pelvisBone = BoneName.EMPTY;

    /** Unreal's {@code IKFootRootBone}: the bone whose plane is the ground the animation was authored on. Optional. */
    @Configurable(name = "es.foot_placement.ik_foot_root_bone", tips = "es.foot_placement.ik_foot_root_bone.tips")
    public BoneName ikFootRootBone = BoneName.EMPTY;

    /** Unreal's {@code PlantSpeedMode}: whether each foot's speed comes from its curve or from the pose. */
    @Configurable(name = "es.foot_placement.plant_speed_mode", tips = "es.foot_placement.plant_speed_mode.tips")
    public WarpingEvaluationMode plantSpeedMode = WarpingEvaluationMode.Manual;

    /** Unreal's {@code PlantSettings}. */
    @Configurable(name = "es.foot_placement.plant_settings", tips = "es.foot_placement.plant_settings.tips")
    public FootPlacementPlantSettings plantSettings = new FootPlacementPlantSettings();

    /** Unreal's {@code InterpolationSettings}. */
    @Configurable(
            name = "es.foot_placement.interpolation_settings",
            tips = "es.foot_placement.interpolation_settings.tips")
    public FootPlacementInterpolationSettings interpolationSettings = new FootPlacementInterpolationSettings();

    /** Unreal's {@code TraceSettings}. */
    @Configurable(name = "es.foot_placement.trace_settings", tips = "es.foot_placement.trace_settings.tips")
    public FootPlacementTraceSettings traceSettings = new FootPlacementTraceSettings();

    /** Unreal's {@code PelvisSettings}. */
    @Configurable(name = "es.foot_placement.pelvis_settings", tips = "es.foot_placement.pelvis_settings.tips")
    public FootPlacementPelvisSettings pelvisSettings = new FootPlacementPelvisSettings();
}
