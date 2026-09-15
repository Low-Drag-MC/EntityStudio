package com.lowdragmc.entitystudio.core.animgraph.control;

/** Unreal's {@code EPelvisHeightMode} ({@code AnimNode_FootPlacement.h:335-348}): which legs decide how far the pelvis drops. */
public enum PelvisHeightMode {
    /** Every leg, planted or not — Unreal's default, good for ground that is flat or nearly so. */
    AllLegs,
    /** Only the planted feet, so the weight-bearing leg sets the height. */
    AllPlantedFeet,
    /** Uphill the front foot while it is planted; downhill both, preferring the lower. */
    FrontPlantedFeetUphill_FrontFeetDownhill
}
