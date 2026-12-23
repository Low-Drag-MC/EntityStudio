package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.fx.FirstPersonEffect;
import com.lowdragmc.entitystudio.runtime.prefab.ThirdPersonRender;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * What an effect shows in each perspective (doc 67 §6.3), as a renderer's {@code PerspectiveSettings} says what it
 * draws: left as it comes, it is seen in third person and not from inside the body in first.
 */
public final class EffectPerspectiveSettings {

    @Configurable(name = "es.perspective.third_person", tips = "es.fx_player.third_person.tips")
    public ThirdPersonRender thirdPerson = ThirdPersonRender.DRAW;

    @Configurable(name = "es.perspective.first_person", tips = "es.fx_player.first_person.tips")
    public FirstPersonEffect firstPerson = FirstPersonEffect.HIDE;

    /** Whether the effect is shown, with its body looked out of in first person or not. */
    public boolean shown(boolean lookedOutOf) {
        return lookedOutOf ? firstPerson == FirstPersonEffect.WORLD : thirdPerson == ThirdPersonRender.DRAW;
    }
}
