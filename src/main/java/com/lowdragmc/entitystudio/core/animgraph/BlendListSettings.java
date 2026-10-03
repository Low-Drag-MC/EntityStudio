package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>How a blend list fades between its poses</b> — the settings of Unreal's {@code FAnimNode_BlendListBase}
 * ({@code AnimNode_BlendListBase.h:47-69}) other than its per-pose blend times, which are pins, and its blend profile,
 * which names a table on the skeleton. One table for Blend Poses by Bool and by Int, as Unreal's base struct is one.
 *
 * <p>⚠️ Not here: Unreal's {@code TransitionType} ({@code StandardBlend} / {@code Inertialization}). An
 * inertialization request needs an Inertialization node downstream to answer it, and there is none yet; every blend
 * list here is a standard blend.
 */
public final class BlendListSettings {

    /** Unreal's {@code BlendType}, default {@code UE::Anim::DefaultBlendOption} — Hermite Cubic, not linear. */
    @Configurable(name = "es.blend_list.blend_type", tips = "es.blend_list.blend_type.tips")
    public AlphaBlendOption blendType = AlphaBlendOption.DEFAULT;

    /** Unreal's {@code CustomBlendCurve}: what a {@link AlphaBlendOption#CUSTOM} blend type follows. */
    @Configurable(name = "es.blend_list.custom_blend_curve", tips = "es.blend_list.custom_blend_curve.tips")
    public BlendCurve customBlendCurve = BlendCurve.LINEAR;

    /** Unreal's {@code ChildUpateMode}. */
    @Configurable(name = "es.blend_list.child_update_mode", tips = "es.blend_list.child_update_mode.tips")
    public BlendListChildUpdateMode childUpdateMode = BlendListChildUpdateMode.Default;
}
