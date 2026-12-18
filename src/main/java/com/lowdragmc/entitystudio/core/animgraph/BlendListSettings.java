package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * How a blend list fades between its poses — the settings of Unreal's {@code FAnimNode_BlendListBase} other than its
 * per-pose blend times, which are pins, and its blend profile, which names a table on the skeleton. One table for Blend
 * Poses by Bool and by Int, as Unreal's base struct is one.
 *
 * <p>Not here yet: Unreal's {@code TransitionType} ({@code StandardBlend} / {@code Inertialization}). The nodes that
 * answer such a request exist (Inertialization, Dead Blending; design doc 92), but blend lists sending one is the next
 * batch's (doc 92 §9); every blend list here is a standard blend.
 */
public final class BlendListSettings {

    /** Unreal's {@code BlendType}, default {@code UE::Anim::DefaultBlendOption} — Hermite Cubic, not linear. */
    @Configurable(name = "es.blend_list.blend_type", tips = "es.blend_list.blend_type.tips")
    public AlphaBlendOption blendType = AlphaBlendOption.DEFAULT;

    /** Unreal's {@code CustomBlendCurve}: what a {@link AlphaBlendOption#CUSTOM} blend type follows. */
    @Configurable(name = "es.blend_list.custom_blend_curve", tips = "es.blend_list.custom_blend_curve.tips")
    public RichCurve customBlendCurve = new RichCurve();

    /** Unreal's {@code ChildUpateMode}. */
    @Configurable(name = "es.blend_list.child_update_mode", tips = "es.blend_list.child_update_mode.tips")
    public BlendListChildUpdateMode childUpdateMode = BlendListChildUpdateMode.Default;
}
