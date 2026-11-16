package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * What a renderer draws in each perspective (doc 67 §6.3). Drawing only, and only on the client that draws it: what is
 * not drawn still ticks and animates, and a server never reads this.
 *
 * <p>Left as it comes, a renderer is Minecraft's own body: drawn in third person, not from inside in first.
 *
 * @implNote Unreal keeps the same switches on each primitive component ({@code bOwnerNoSee},
 *           {@code bOnlyOwnerSee}, {@code FirstPersonPrimitiveType}), keyed to whether the viewer owns the actor;
 *           here they are keyed to the perspective, which a Minecraft player switches with F5.
 */
public final class PerspectiveSettings {

    @Configurable(name = "es.perspective.third_person", tips = "es.perspective.third_person.tips")
    public ThirdPersonRender thirdPerson = ThirdPersonRender.DRAW;

    @Configurable(name = "es.perspective.first_person", tips = "es.perspective.first_person.tips")
    public FirstPersonRender firstPerson = FirstPersonRender.HIDE;

    public PerspectiveSettings set(ThirdPersonRender thirdPerson, FirstPersonRender firstPerson) {
        this.thirdPerson = thirdPerson;
        this.firstPerson = firstPerson;
        return this;
    }
}
