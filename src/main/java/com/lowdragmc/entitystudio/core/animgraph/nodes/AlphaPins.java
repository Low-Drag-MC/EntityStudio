package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.AlphaSettings;

/**
 * {@link AlphaSettings}' recipe fed from a node's pins — the {@code alpha} pin, the {@code enabled} pin or the named
 * curve, whichever the input type reads and <b>only</b> that one, as Unreal's switch reads only its own property.
 * Shared by the skeletal controls and Two Way Blend.
 */
final class AlphaPins {

    private AlphaPins() {}

    /**
     * This update's alpha, unclamped; the caller clamps it to {@code [0, 1]}.
     *
     * @param previousCurves read the curve as the previous update finished it, Unreal's {@code GetCurveValue}
     *                       ({@link AnimGraphInstance#previousCurveValue}) — for a node that reads its alpha before its
     *                       poses update, whose own curves this update has not produced yet. A skeletal control reads
     *                       this update's instead, its source having just updated.
     */
    static float alpha(
            AlphaSettings settings,
            AlphaSettings.State state,
            AnimGraphInstance instance,
            ValuePin alphaPin,
            ValuePin enabledPin,
            boolean previousCurves,
            float dt) {
        return switch (settings.alphaInputType) {
            case Float -> settings.apply(state, alphaPin.eval(instance), false, 0f, dt);
            case Bool -> settings.apply(state, 0f, enabledPin.eval(instance) > 0.5f, 0f, dt);
            case Curve ->
                settings.apply(
                        state,
                        0f,
                        false,
                        previousCurves
                                ? instance.previousCurveValue(state.curveIndex)
                                : instance.curveValue(state.curveIndex),
                        dt);
        };
    }
}
