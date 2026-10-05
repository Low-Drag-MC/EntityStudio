package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import org.jetbrains.annotations.Nullable;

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
 *   <li>{@code sourceRequirements} / {@code targetRequirements} — what the <b>event</b> that starts it says
 *       its instigator and its target held: Unreal's {@code SourceRequired/BlockedTags} and
 *       {@code TargetRequired/BlockedTags}. ⚠️ Asked only of an activation an event started — a trigger,
 *       or an activation handed an event — because only an event says who caused it and to whom
 *       ({@code GameplayAbility.cpp:409-427}); an ability activated by name skips them.</li>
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
 * @param additionalCosts        further effects paid alongside the cost — see the field note
 * @param net                    what it runs on, where it runs and what a client may ask of it — Unreal's Advanced
 *                               category, {@link AbilityNetSettings}
 * @param sourceRequirements     what an event's instigator must and must not have held, by the event's own
 *                               {@code instigatorTags}
 * @param targetRequirements     what its target must and must not have held, by its {@code targetTags}
 */
public record AbilitySettings(GameplayTagContainer assetTags,
                              GameplayTagRequirements activationRequirements,
                              GameplayTagContainer activationOwnedTags,
                              GameplayTagContainer cancelAbilitiesWithTag,
                              GameplayTagContainer blockAbilitiesWithTag,
                              String costEffect,
                              String cooldownEffect,
                              java.util.List<String> additionalCosts,
                              java.util.List<AbilityTrigger> triggers,
                              AbilityNetSettings net,
                              GameplayTagRequirements sourceRequirements,
                              GameplayTagRequirements targetRequirements) {

    /** No gates at all — what an ability has until an author says otherwise. */
    public static final AbilitySettings NONE = new AbilitySettings(
            null, null, null, null, null, "", "", null, null);

    /** Everything but the network half, which is then Unreal's default. */
    public AbilitySettings(GameplayTagContainer assetTags, GameplayTagRequirements activationRequirements,
                           GameplayTagContainer activationOwnedTags, GameplayTagContainer cancelAbilitiesWithTag,
                           GameplayTagContainer blockAbilitiesWithTag, String costEffect, String cooldownEffect,
                           java.util.List<String> additionalCosts, java.util.List<AbilityTrigger> triggers) {
        this(assetTags, activationRequirements, activationOwnedTags, cancelAbilitiesWithTag, blockAbilitiesWithTag,
                costEffect, cooldownEffect, additionalCosts, triggers, AbilityNetSettings.DEFAULT);
    }

    /** Everything but what an event's two sides must hold, which is then nothing. */
    public AbilitySettings(GameplayTagContainer assetTags, GameplayTagRequirements activationRequirements,
                           GameplayTagContainer activationOwnedTags, GameplayTagContainer cancelAbilitiesWithTag,
                           GameplayTagContainer blockAbilitiesWithTag, String costEffect, String cooldownEffect,
                           java.util.List<String> additionalCosts, java.util.List<AbilityTrigger> triggers,
                           AbilityNetSettings net) {
        this(assetTags, activationRequirements, activationOwnedTags, cancelAbilitiesWithTag, blockAbilitiesWithTag,
                costEffect, cooldownEffect, additionalCosts, triggers, net, null, null);
    }

    /** The six-argument form, for an ability with one cost and no extras. */
    public static AbilitySettings of(GameplayTagContainer assetTags,
                                     GameplayTagRequirements activationRequirements,
                                     GameplayTagContainer activationOwnedTags,
                                     GameplayTagContainer cancelAbilitiesWithTag,
                                     GameplayTagContainer blockAbilitiesWithTag,
                                     String costEffect, String cooldownEffect) {
        return new AbilitySettings(assetTags, activationRequirements, activationOwnedTags,
                cancelAbilitiesWithTag, blockAbilitiesWithTag, costEffect, cooldownEffect, null, null);
    }

    /** An ability that is nothing but what it answers to — the shape a triggered ability has. */
    public static AbilitySettings triggeredBy(AbilityTrigger... triggers) {
        return new AbilitySettings(null, null, null, null, null, "", "", null,
                java.util.List.of(triggers));
    }

    /** This settings with {@code triggers} in place of its own. */
    public AbilitySettings withTriggers(java.util.List<AbilityTrigger> replacement) {
        return new AbilitySettings(assetTags, activationRequirements, activationOwnedTags,
                cancelAbilitiesWithTag, blockAbilitiesWithTag, costEffect, cooldownEffect,
                additionalCosts, replacement, net, sourceRequirements, targetRequirements);
    }

    /** This settings with {@code replacement} as its network half. */
    public AbilitySettings withNet(AbilityNetSettings replacement) {
        return new AbilitySettings(assetTags, activationRequirements, activationOwnedTags,
                cancelAbilitiesWithTag, blockAbilitiesWithTag, costEffect, cooldownEffect,
                additionalCosts, triggers, replacement, sourceRequirements, targetRequirements);
    }

    /** This settings with {@code replacement} as what a starting event's instigator must hold. */
    public AbilitySettings withSourceRequirements(@Nullable GameplayTagRequirements replacement) {
        return new AbilitySettings(assetTags, activationRequirements, activationOwnedTags,
                cancelAbilitiesWithTag, blockAbilitiesWithTag, costEffect, cooldownEffect,
                additionalCosts, triggers, net, replacement, targetRequirements);
    }

    /** This settings with {@code replacement} as what a starting event's target must hold. */
    public AbilitySettings withTargetRequirements(@Nullable GameplayTagRequirements replacement) {
        return new AbilitySettings(assetTags, activationRequirements, activationOwnedTags,
                cancelAbilitiesWithTag, blockAbilitiesWithTag, costEffect, cooldownEffect,
                additionalCosts, triggers, net, sourceRequirements, replacement);
    }

    /**
     * Every effect this ability pays on commit: the cost and the extras, in that order.
     *
     * <p>⚠️ One list rather than a special case, because the check and the payment are the same two
     * loops either way — and Unreal's single {@code CostGameplayEffectClass} is the thing every
     * project that ships one immediately outgrows (an item, a charge, a durability point).
     */
    public java.util.List<String> allCosts() {
        if (additionalCosts.isEmpty()) {
            return hasCost() ? java.util.List.of(costEffect) : java.util.List.of();
        }
        java.util.List<String> all = new java.util.ArrayList<>(additionalCosts.size() + 1);
        if (hasCost()) {
            all.add(costEffect);
        }
        for (String extra : additionalCosts) {
            if (!extra.isEmpty()) {
                all.add(extra);
            }
        }
        return all;
    }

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
        additionalCosts = additionalCosts == null ? java.util.List.of() : java.util.List.copyOf(additionalCosts);
        net = net == null ? AbilityNetSettings.DEFAULT : net;
        sourceRequirements = sourceRequirements == null ? new GameplayTagRequirements() : sourceRequirements;
        targetRequirements = targetRequirements == null ? new GameplayTagRequirements() : targetRequirements;
        // ⚠️ Unset rows are dropped here rather than defended against everywhere downstream: an
        // editor list starts a new row empty, and a trigger that names no tag is a row an author has
        // not filled in yet, not an ability that answers to nothing.
        if (triggers == null || triggers.isEmpty()) {
            triggers = java.util.List.of();
        } else {
            java.util.List<AbilityTrigger> set = new java.util.ArrayList<>(triggers.size());
            for (AbilityTrigger trigger : triggers) {
                if (trigger != null && trigger.isSet()) {
                    set.add(trigger);
                }
            }
            triggers = java.util.List.copyOf(set);
        }
    }

    /** Whether anything starts this ability without being asked — see {@link AbilityTrigger}. */
    public boolean hasTriggers() {
        return !triggers.isEmpty();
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
                && !hasCost() && !hasCooldown() && additionalCosts.isEmpty() && triggers.isEmpty()
                && net.isDefault() && sourceRequirements.isEmpty() && targetRequirements.isEmpty();
    }
}
