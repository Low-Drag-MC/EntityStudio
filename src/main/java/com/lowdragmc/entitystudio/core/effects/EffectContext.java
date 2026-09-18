package com.lowdragmc.entitystudio.core.effects;

import org.jetbrains.annotations.Nullable;

/**
 * <b>Where an effect came from</b> — Unreal's {@code FGameplayEffectContext}
 * ({@code GameplayEffectTypes.h:422}).
 *
 * <p>Not decoration. Half of what a game does with an effect needs to know who caused it: aggro,
 * "slain by", a thorns effect that hits back, a cue that plays at the point of impact, a damage
 * number that has to be shown in the attacker's colour. Unreal learned this the hard way — its
 * context grew from nothing to a dozen fields — and the reason it is a record here rather than
 * three arguments is that it gets passed through every layer unchanged.
 *
 * <p>⚠️ <b>{@code instigator} and {@code causer} are different on purpose.</b> The instigator is who
 * is responsible — the player who fired; the causer is what actually did it — the arrow. Aggro
 * belongs to the first, the impact effect to the second, and a game that conflates them credits
 * kills to arrows.
 *
 * <p>⚠️ The {@code hit} is doc 32's own {@code Hit}, not a copy of it: the targeting layer already
 * has the shape and an effect asking "where was I hit" is asking that layer's question.
 *
 * @param instigatorId the network id of whoever is responsible, or {@code 0}
 * @param causerId     the network id of what physically did it, or {@code 0}
 * @param abilityId    the ability that applied it, or empty
 * @param hit          where it landed, or null
 */
public record EffectContext(int instigatorId, int causerId, String abilityId,
                            @Nullable com.lowdragmc.entitystudio.runtime.combat.Hit hit) {

    /** No context — a script that applied an effect to itself with nothing to say about why. */
    public static final EffectContext NONE = new EffectContext(0, 0, "", null);

    public EffectContext {
        abilityId = abilityId == null ? "" : abilityId;
    }

    /** Ids rather than entities, because a context is stored on an active effect and outlives a frame. */
    public static EffectContext from(@Nullable net.minecraft.world.entity.Entity instigator,
                                     @Nullable net.minecraft.world.entity.Entity causer) {
        return new EffectContext(instigator == null ? 0 : instigator.getId(),
                causer == null ? 0 : causer.getId(), "", null);
    }

    public EffectContext withAbility(String id) {
        return new EffectContext(instigatorId, causerId, id, hit);
    }

    public EffectContext withHit(@Nullable com.lowdragmc.entitystudio.runtime.combat.Hit newHit) {
        return new EffectContext(instigatorId, causerId, abilityId, newHit);
    }

    /**
     * ⚠️ Looked up rather than held: an entity reference kept on an active effect for a minute is a
     * reference to something that may have died, unloaded or been replaced, and this layer is not
     * the right owner of that problem ({@code entitystudio-lifecycle-ownership} says why).
     */
    @Nullable
    public net.minecraft.world.entity.Entity instigator(@Nullable net.minecraft.world.level.Level level) {
        return level == null || instigatorId == 0 ? null : level.getEntity(instigatorId);
    }

    @Nullable
    public net.minecraft.world.entity.Entity causer(@Nullable net.minecraft.world.level.Level level) {
        return level == null || causerId == 0 ? null : level.getEntity(causerId);
    }
}
