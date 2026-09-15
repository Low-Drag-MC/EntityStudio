package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.core.montage.AlphaBlend;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * A switch turned into a fade — Unreal's {@code FInputAlphaBoolBlend}
 * ({@code InputScaleBias.cpp:401-433}): {@code true} travels to 1 over {@link #blendInTime},
 * {@code false} to 0 over {@link #blendOutTime}, along {@link #blendOption} (or the drawn
 * {@link #customCurve} when that is {@code Custom}).
 *
 * <p>The traveller is a {@link AlphaBlend}, the same one a montage's weight rides on, and the
 * first call <b>snaps</b>: Unreal resets the blend with a zero time on initialisation, so a control
 * that starts enabled starts at full strength rather than fading in from nothing on the first frame
 * of every entity that spawns with it.
 */
public final class InputAlphaBoolBlend {

    @Configurable(name = "es.skeletal_control.blend_in_time", tips = "es.skeletal_control.blend_in_time.tips")
    @ConfigNumber(range = {0, 10}, wheel = 0.05)
    public float blendInTime = 0f;

    @Configurable(name = "es.skeletal_control.blend_out_time", tips = "es.skeletal_control.blend_out_time.tips")
    @ConfigNumber(range = {0, 10}, wheel = 0.05)
    public float blendOutTime = 0f;

    @Configurable(name = "es.skeletal_control.blend_option", tips = "es.skeletal_control.blend_option.tips")
    public AlphaBlendOption blendOption = AlphaBlendOption.DEFAULT;

    @Configurable(name = "es.skeletal_control.custom_curve", tips = "es.skeletal_control.custom_curve.tips")
    public BlendCurve customCurve = BlendCurve.LINEAR;

    /** The traveller and whether it has been started, one per graph instance. */
    public static final class State {
        final AlphaBlend blend = new AlphaBlend();
        boolean initialized;

        public void reinitialize() {
            initialized = false;
        }
    }

    /** {@code ApplyTo(bEnabled, DeltaTime)}, with the traveller handed in. */
    public float applyTo(State state, boolean enabled, float deltaSeconds) {
        float target = enabled ? 1f : 0f;
        AlphaBlend blend = state.blend;
        if (!state.initialized) {
            blend.setCustomCurve(customCurve);
            blend.setBlendOption(blendOption);
            blend.setDesiredValue(target);
            blend.setBlendTime(0f);
            blend.reset();
            state.initialized = true;
        } else if (blend.desiredValue() != target) {
            blend.setDesiredValue(target);
            blend.setBlendTime(enabled ? blendInTime : blendOutTime);
        }
        blend.update(deltaSeconds);
        return blend.blendedValue();
    }

    public void copyInto(InputAlphaBoolBlend into) {
        into.blendInTime = blendInTime;
        into.blendOutTime = blendOutTime;
        into.blendOption = blendOption;
        into.customCurve = customCurve;
    }
}
