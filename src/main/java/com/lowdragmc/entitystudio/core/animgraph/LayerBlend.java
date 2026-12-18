package com.lowdragmc.entitystudio.core.animgraph;

/**
 * A layer's fades as compiled: {@link com.lowdragmc.entitystudio.core.animgraph.ir.IRLayerBlend} with each named blend
 * profile turned into a profile slot of the graph, resolved per skeleton at bind time like every other profile.
 *
 * @param blendInTime    seconds, or below zero when unset
 * @param blendInProfile the profile slot, or −1 for none
 */
public record LayerBlend(float blendInTime, int blendInProfile, float blendOutTime, int blendOutProfile) {

    public static final LayerBlend NONE = new LayerBlend(-1f, -1, -1f, -1);
}
