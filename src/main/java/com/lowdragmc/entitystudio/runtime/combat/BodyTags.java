package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Whether a body holds a tag, whichever kind of body it is: its ability system's, or for one with none the lasting
 * effects parked on it ({@link PlainBodyEffects}). What the rules every body answers to read — invulnerability, super
 * armour — so a zombie an effect made invulnerable is refused a hit as a character is.
 */
public final class BodyTags {

    private BodyTags() {}

    public static boolean has(@Nullable Entity body, @Nullable GameplayTag tag) {
        AbilitySystemComponent system = AbilitySystems.of(body);
        return system != null ? system.hasTag(tag) : PlainBodyEffects.hasTag(body, tag);
    }
}
