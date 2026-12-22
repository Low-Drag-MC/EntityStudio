package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The tags a body holds, whichever kind of body it is, on the server and on a client: its ability system's, or for one
 * with none those of the lasting effects on it ({@link PlainBodyEffects}; a client's copy, {@link PlainBodyCopies}).
 * What everything that asks an entity for its tags reads — a zombie an effect made invulnerable is refused a hit as a
 * character is.
 *
 * <p>Minecraft's own states ({@code state.burning}) an ability system holds always, and a body with none only while an
 * effect is on it: watching every mob in the world for them is not worth it.
 */
public final class BodyTags {

    private BodyTags() {}

    /** Whether {@code body} holds {@code tag}, or one under it. */
    public static boolean has(@Nullable Entity body, @Nullable GameplayTag tag) {
        if (body == null || tag == null) {
            return false;
        }
        // its counts answer without a walk of the tags
        AbilitySystemComponent system = AbilitySystems.of(body);
        return system != null ? system.hasTag(tag) : plain(body).hasTag(tag);
    }

    /** Every tag {@code body} holds: a set nobody can change, empty for one that holds none. */
    public static GameplayTagContainer of(@Nullable Entity body) {
        return view(body).frozenCopy();
    }

    /** {@link #of} to ask at once and not keep: it changes as the body's tags do. */
    public static GameplayTagContainer view(@Nullable Entity body) {
        if (body == null) {
            return GameplayTagContainer.EMPTY;
        }
        AbilitySystemComponent system = AbilitySystems.of(body);
        return system != null ? system.ownedTags() : plain(body);
    }

    private static GameplayTagContainer plain(Entity body) {
        if (body.level().isClientSide()) {
            return PlainBodyCopies.tags(body);
        }
        PlainBodyTarget parked = PlainBodyEffects.of(body);
        return parked == null ? GameplayTagContainer.EMPTY : parked.ownedTags();
    }
}
