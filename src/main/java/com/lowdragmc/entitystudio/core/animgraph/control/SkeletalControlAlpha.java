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
 * <p>One of three recipes, chosen by {@link #alphaInputType} ({@code Update_AnyThread}, {@code .cpp:83-100}):
 *
 * <table>
 *   <tr><th>Type</th><th>Reads</th><th>Through</th></tr>
 *   <tr><td>{@code Float}</td><td>the {@code alpha} pin</td><td>{@link #alphaScaleBiasClamp}, then {@link #alphaScaleBias}</td></tr>
 *   <tr><td>{@code Bool}</td><td>the {@code enabled} pin</td><td>{@link #alphaBoolBlend}</td></tr>
 *   <tr><td>{@code Curve}</td><td>the curve named {@link #alphaCurveName}</td><td>{@link #alphaScaleBiasClamp}</td></tr>
 * </table>
 *
 * <p>and the result is clamped to {@code [0, 1]} whatever the recipe. Below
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
public final class SkeletalControlAlpha {

    @Configurable(name = "es.skeletal_control.alpha_input_type", tips = "es.skeletal_control.alpha_input_type.tips")
    public AlphaInputType alphaInputType = AlphaInputType.Float;

    /** Unreal's {@code AlphaScaleBias} — the outer modifier of a {@code Float} alpha. */
    @Configurable(name = "es.skeletal_control.alpha_scale_bias", tips = "es.skeletal_control.alpha_scale_bias.tips")
    public InputScaleBias alphaScaleBias = new InputScaleBias();

    /** Unreal's {@code AlphaBoolBlend} ("Blend Settings") — how a {@code Bool} alpha fades. */
    @Configurable(name = "es.skeletal_control.alpha_bool_blend", tips = "es.skeletal_control.alpha_bool_blend.tips")
    public InputAlphaBoolBlend alphaBoolBlend = new InputAlphaBoolBlend();

    /**
     * Unreal's {@code AlphaCurveName} — which of the pose's named curves a {@code Curve} alpha
     * reads. {@code FootIK} is the customary one for a foot.
     */
    @Configurable(name = "es.skeletal_control.alpha_curve_name", tips = "es.skeletal_control.alpha_curve_name.tips")
    public String alphaCurveName = "";

    /** Unreal's {@code AlphaScaleBiasClamp} — the inner modifier of a {@code Float} alpha and the whole of a {@code Curve} one. */
    @Configurable(name = "es.skeletal_control.alpha_scale_bias_clamp", tips = "es.skeletal_control.alpha_scale_bias_clamp.tips")
    public InputScaleBiasClamp alphaScaleBiasClamp = new InputScaleBiasClamp();

    /**
     * Unreal's {@code LODThreshold}: the last screen-size tier this control still runs at, or −1
     * for every tier. See the class note for what a tier is here.
     */
    @Configurable(name = "es.skeletal_control.lod_threshold", tips = "es.skeletal_control.lod_threshold.tips")
    @ConfigNumber(range = {-1, 8}, wheel = 1)
    public int lodThreshold = -1;

    public void copyInto(SkeletalControlAlpha into) {
        into.alphaInputType = alphaInputType;
        alphaScaleBias.copyInto(into.alphaScaleBias);
        alphaBoolBlend.copyInto(into.alphaBoolBlend);
        into.alphaCurveName = alphaCurveName;
        alphaScaleBiasClamp.copyInto(into.alphaScaleBiasClamp);
        into.lodThreshold = lodThreshold;
    }

    public SkeletalControlAlpha copy() {
        SkeletalControlAlpha copy = new SkeletalControlAlpha();
        copyInto(copy);
        return copy;
    }
}
