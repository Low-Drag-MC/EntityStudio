package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;

/**
 * <b>Everything about an ability that is not its graph</b> — Unreal's class defaults on
 * {@code UGameplayAbility} ({@code GameplayAbility.h:474-770}).
 *
 * <p>⚠️⚠️ <b>These are the gates, and their whole point is that they are not branches.</b> An
 * ability that cannot be cast while stunned, costs stamina, goes on cooldown and interrupts whatever
 * else the body was doing says all four of those <i>here</i> — so every one of them is enforced in
 * one place, before the graph is entered, and the graph is only about what the ability does. The
 * alternative is what a script without an ability layer looks like: four checks at the top of every
 * chain that presses a key, each written slightly differently.
 *
 * <p>The tag sets are Unreal's, with its names after 5.5:
 *
 * <ul>
 *   <li>{@code assetTags} — what this ability <b>is</b>. Nothing reads them to decide whether it may
 *       run; they are what <i>other</i> abilities' {@code cancel} and {@code block} sets match
 *       against, and what a UI groups by.</li>
 *   <li>{@code activationRequirements} — what the <b>owner</b> must and must not hold for it to
 *       start. ⚠️ Unreal checks <b>blocked before required</b> and reports the blocked one first
 *       ({@code GameplayAbility.cpp:406}), because "you are stunned" is a better answer than "you
 *       are not holding a sword".</li>
 *   <li>{@code activationOwnedTags} — held by the owner <b>for as long as it runs</b>, and taken
 *       back when it ends however it ended. This is how one ability blocks another without either
 *       knowing about the other: the caster holds {@code state.casting}, and anything whose
 *       activation requirements ignore that tag cannot start.</li>
 *   <li>{@code cancelAbilitiesWithTag} — abilities <b>already running</b> that this one interrupts
 *       when it starts. ⚠️ Applied <i>before</i> this ability counts as running, or a set that
 *       matches its own asset tags would cancel itself ({@code GameplayAbility.cpp:1001}).</li>
 *   <li>{@code blockAbilitiesWithTag} — abilities that may not <b>start</b> while this one runs.
 *       Cancel is about the past, block is about the future, and an ability usually wants both.</li>
 * </ul>
 *
 * <p>And the two that are effects rather than tags, which is Unreal's real economy:
 *
 * <ul>
 *   <li>{@code costEffect} — applied to the caster on commit. Being an effect rather than a number
 *       is the whole design: a cost can be any attribute, can scale with level, and can be modified
 *       by other effects, none of which a number on this record could do.</li>
 *   <li>{@code cooldownEffect} — likewise, and the cooldown <i>is</i> the effect's duration. The
 *       ability is on cooldown exactly while the owner holds a tag that effect grants, which is why
 *       two abilities can share one cooldown by naming the same effect.</li>
 * </ul>
 *
 * @param assetTags              what this ability is
 * @param activationRequirements what the owner must and must not hold to start it
 * @param activationOwnedTags    what the owner holds while it runs
 * @param cancelAbilitiesWithTag running abilities it interrupts when it starts
 * @param blockAbilitiesWithTag  abilities that cannot start while it runs
 * @param costEffect             the effect applied to the caster on commit, or empty
 * @param cooldownEffect         the effect whose duration is the cooldown, or empty
 */
public record AbilitySettings(GameplayTagContainer assetTags,
                              GameplayTagRequirements activationRequirements,
                              GameplayTagContainer activationOwnedTags,
                              GameplayTagContainer cancelAbilitiesWithTag,
                              GameplayTagContainer blockAbilitiesWithTag,
                              String costEffect,
                              String cooldownEffect) {

    /** No gates at all — what an ability has until an author says otherwise. */
    public static final AbilitySettings NONE = new AbilitySettings(
            null, null, null, null, null, "", "");

    public AbilitySettings {
        assetTags = assetTags == null ? new GameplayTagContainer() : assetTags;
        activationRequirements = activationRequirements == null
                ? new GameplayTagRequirements() : activationRequirements;
        activationOwnedTags = activationOwnedTags == null ? new GameplayTagContainer() : activationOwnedTags;
        cancelAbilitiesWithTag = cancelAbilitiesWithTag == null
                ? new GameplayTagContainer() : cancelAbilitiesWithTag;
        blockAbilitiesWithTag = blockAbilitiesWithTag == null
                ? new GameplayTagContainer() : blockAbilitiesWithTag;
        costEffect = costEffect == null ? "" : costEffect;
        cooldownEffect = cooldownEffect == null ? "" : cooldownEffect;
    }

    public boolean hasCost() {
        return !costEffect.isEmpty();
    }

    public boolean hasCooldown() {
        return !cooldownEffect.isEmpty();
    }

    /** Whether anything here would change what happens — what a codec skips writing. */
    public boolean isEmpty() {
        return assetTags.isEmpty() && activationRequirements.isEmpty() && activationOwnedTags.isEmpty()
                && cancelAbilitiesWithTag.isEmpty() && blockAbilitiesWithTag.isEmpty()
                && !hasCost() && !hasCooldown();
    }
}
