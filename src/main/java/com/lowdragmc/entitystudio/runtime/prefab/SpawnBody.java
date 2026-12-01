package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import org.jetbrains.annotations.Nullable;

/**
 * What kind of body a prefab spawned on the server stands on ({@link ESObject#spawnPrefab}): a living one has health, can
 * be hurt and killed, and carries an attribute map an Ability System bridges to; a non-living one costs less a tick and
 * is a prop, a projectile, an effect.
 */
public enum SpawnBody {
    /** Living when the prefab has an Ability System component, else not. */
    AUTO,
    LIVING,
    NON_LIVING;

    /** Whether {@code template}, the prefab about to be spawned, stands on a living body. */
    public boolean living(@Nullable ESObject template) {
        return switch (this) {
            case LIVING -> true;
            case NON_LIVING -> false;
            case AUTO -> template != null && hasAbilitySystem(template);
        };
    }

    private static boolean hasAbilitySystem(ESObject object) {
        return object.getComponentInChildren(AbilitySystemComponent.class) != null;
    }
}
