package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>How a node's alpha is made</b> — the five properties Unreal repeats, under the same names, on every node with
 * an alpha to drive: the skeletal controls ({@code FAnimNode_SkeletalControlBase}, {@code AnimNode_SkeletalControlBase.h:35-56})
 * and Two Way Blend ({@code FAnimNode_TwoWayBlend}, {@code AnimNode_TwoWayBlend.h:27-63}). Unreal writes them out on
 * each; here they are one table both extend, so the recipe and its Inspector rows are written once.
 *
 * <p>One of three recipes, chosen by {@link #alphaInputType} (both nodes' {@code Update_AnyThread}):
 *
 * <table>
 *   <tr><th>Type</th><th>Reads</th><th>Through</th></tr>
 *   <tr><td>{@code Float}</td><td>the {@code alpha} pin</td><td>{@link #alphaScaleBiasClamp}, then {@link #alphaScaleBias}</td></tr>
 *   <tr><td>{@code Bool}</td><td>the {@code enabled} pin</td><td>{@link #alphaBoolBlend}</td></tr>
 *   <tr><td>{@code Curve}</td><td>the curve named {@link #alphaCurveName}</td><td>{@link #alphaScaleBiasClamp}</td></tr>
 * </table>
 *
 * <p>and the caller clamps the result to {@code [0, 1]}, as both of Unreal's do.
 */
public class AlphaSettings {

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

    /** What the recipe remembers between updates, one per graph instance: the clamp's smoothing and the fade. */
    public static final class State {
        final InputScaleBiasClamp.State clamp = new InputScaleBiasClamp.State();
        final InputAlphaBoolBlend.State bool = new InputAlphaBoolBlend.State();
        /** Where {@link #alphaCurveName} lives in the instance's curve table, or -1. */
        public int curveIndex = -1;

        /** Unreal's {@code AlphaBoolBlend.Reinitialize()} and {@code AlphaScaleBiasClamp.Reinitialize()}. */
        public void reinitialize() {
            clamp.reinitialize();
            bool.reinitialize();
        }
    }

    /**
     * This update's alpha, <b>unclamped</b> — Unreal's switch on {@code AlphaInputType}.
     *
     * @param alpha   the {@code alpha} pin, read only by {@code Float}
     * @param enabled the {@code enabled} pin, read only by {@code Bool}
     * @param curve   the named curve's value, read only by {@code Curve}
     */
    public float apply(State state, float alpha, boolean enabled, float curve, float deltaSeconds) {
        return switch (alphaInputType) {
            case Float -> alphaScaleBias.applyTo(alphaScaleBiasClamp.applyTo(state.clamp, alpha, deltaSeconds));
            case Bool -> alphaBoolBlend.applyTo(state.bool, enabled, deltaSeconds);
            case Curve -> alphaScaleBiasClamp.applyTo(state.clamp, curve, deltaSeconds);
        };
    }

    /** Whether the recipe reads a curve, and so wants {@link #alphaCurveName} interned. */
    public boolean readsCurve() {
        return alphaInputType == AlphaInputType.Curve && !alphaCurveName.isEmpty();
    }

    public void copyInto(AlphaSettings into) {
        into.alphaInputType = alphaInputType;
        alphaScaleBias.copyInto(into.alphaScaleBias);
        alphaBoolBlend.copyInto(into.alphaBoolBlend);
        into.alphaCurveName = alphaCurveName;
        alphaScaleBiasClamp.copyInto(into.alphaScaleBiasClamp);
    }
}
