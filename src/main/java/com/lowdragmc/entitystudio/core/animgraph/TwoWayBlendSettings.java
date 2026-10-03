package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.control.AlphaSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.PinHiddenByDefault;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>A Blend node's settings</b> — Unreal's {@code FAnimNode_TwoWayBlend} ({@code AnimNode_TwoWayBlend.h:27-63}):
 * the alpha's recipe ({@link AlphaSettings}, the Settings category — the same five properties a skeletal control's
 * Alpha category has) and the two of the Option category.
 */
public final class TwoWayBlendSettings extends AlphaSettings {

    /** Unreal's {@code bResetChildOnActivation}: a pose that comes back from no weight starts again from its beginning. */
    @Configurable(name = "es.blend.reset_child_on_activation", tips = "es.blend.reset_child_on_activation.tips")
    public boolean resetChildOnActivation = false;

    /** Unreal's {@code bAlwaysUpdateChildren} ({@code PinHiddenByDefault}): the pose with no weight keeps playing unseen. */
    @Configurable(name = "es.blend.always_update_children", tips = "es.blend.always_update_children.tips")
    @PinHiddenByDefault
    public boolean alwaysUpdateChildren = false;

    @Override
    public void copyInto(AlphaSettings into) {
        super.copyInto(into);
        if (into instanceof TwoWayBlendSettings blend) {
            blend.resetChildOnActivation = resetChildOnActivation;
            blend.alwaysUpdateChildren = alwaysUpdateChildren;
        }
    }
}
