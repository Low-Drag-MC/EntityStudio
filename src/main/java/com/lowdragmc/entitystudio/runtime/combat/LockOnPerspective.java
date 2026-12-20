package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * What a target lock draws in each perspective, as a renderer's Perspective says what it draws. Drawing only: the lock
 * locks, switches and faces the same in both. Scripts and the wire write it through the lock's setters, which send it to
 * the player.
 */
public final class LockOnPerspective {

    @Configurable(name = "es.perspective.third_person", tips = "es.lock_on.perspective.third_person.tips")
    LockOnMarkers thirdPerson = LockOnMarkers.BOTH;

    @Configurable(name = "es.perspective.first_person", tips = "es.lock_on.perspective.first_person.tips")
    LockOnMarkers firstPerson = LockOnMarkers.BOTH;
}
