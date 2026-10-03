package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>What every skeletal control shares</b> — the {@code Alpha} and {@code Performance} categories
 * of Unreal's {@code FAnimNode_SkeletalControlBase} ({@code AnimNode_SkeletalControlBase.h:35-61}),
 * under Unreal's property names, so a tutorial written for one of its nodes reads straight across.
 *
 * <h2>How the alpha is made</h2>
 *
 * <p>{@link AlphaSettings}' recipe — the same five properties Two Way Blend has — chosen by {@code alphaInputType}
 * ({@code Update_AnyThread}, {@code .cpp:83-100}), and the result is clamped to {@code [0, 1]} whatever the recipe.
 * Below
 * {@link com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode#RELEVANCY_EPS} the control does
 * not run at all — not its solver, not its bone lookups — and the pose passes through untouched.
 *
 * <h2>⚠️ LOD is the screen-size tier, not a mesh LOD</h2>
 *
 * <p>Unreal gates on the mesh component's LOD level. This renderer has no mesh LODs; what it has is
 * the Update Rate Optimization's tier — how big the entity is on screen, 0 for the ones filling it
 * — and that is what {@link #lodThreshold} is compared against
 * ({@link com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance#lodLevel}). Same direction,
 * same use: "run the foot IK only on characters big enough for a foot to be seen".
 *
 * <p>Nested rather than flat, because the option ids and the Inspector follow the fields:
 * {@code alphaScaleBiasClamp/clampMin} is the id, and "Alpha Scale Bias Clamp ▸ Clamp Min" is the
 * row — Unreal's details panel shows the same three struct headers.
 */
public final class SkeletalControlAlpha extends AlphaSettings {

    /**
     * Unreal's {@code LODThreshold}: the last screen-size tier this control still runs at, or −1
     * for every tier. See the class note for what a tier is here.
     */
    @Configurable(name = "es.skeletal_control.lod_threshold", tips = "es.skeletal_control.lod_threshold.tips")
    @ConfigNumber(range = {-1, 8}, wheel = 1)
    public int lodThreshold = -1;

    @Override
    public void copyInto(AlphaSettings into) {
        super.copyInto(into);
        if (into instanceof SkeletalControlAlpha control) {
            control.lodThreshold = lodThreshold;
        }
    }

    public SkeletalControlAlpha copy() {
        SkeletalControlAlpha copy = new SkeletalControlAlpha();
        copyInto(copy);
        return copy;
    }
}
