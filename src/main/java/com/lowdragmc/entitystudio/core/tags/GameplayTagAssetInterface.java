package com.lowdragmc.entitystudio.core.tags;

/**
 * <b>Something that owns gameplay tags</b> — Unreal's {@code IGameplayTagAssetInterface} ({@code GameplayTagAssetInterface.h}):
 * what a grant's source object answers when an effect its ability makes asks it for its tags
 * ({@code UGameplayAbility::ApplyAbilityTagsToGameplayEffectSpec}, {@code GameplayAbility.cpp:1392-1399}). An ability
 * system is one, as Unreal's is; a mod's own object — a weapon, a pickup — implements it to have a say.
 *
 * <p>⚠️ An entity is not one, as Unreal's {@code AActor} is not: what a body holds is asked of its ability system.
 */
public interface GameplayTagAssetInterface {

    /**
     * Puts the tags this owns into {@code into} — Unreal's {@code GetOwnedGameplayTags}.
     *
     * @param into where they go; added to, not cleared
     */
    void getOwnedGameplayTags(GameplayTagContainer into);
}
