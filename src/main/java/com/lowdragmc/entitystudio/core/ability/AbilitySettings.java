package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Everything about an ability that is not its graph — Unreal's class defaults on {@code UGameplayAbility}. These are
 * the gates, enforced in one place before the graph is entered.
 *
 * <p>The tag sets are Unreal's, with its names after 5.5:
 *
 * <ul>
 *   <li>{@code assetTags} — what this ability is. Nothing reads them to decide whether it may run; other abilities'
 *       {@code cancel} and {@code block} sets match against them.</li>
 *   <li>{@code activationRequirements} — what the owner must and must not hold for it to start. Unreal checks
 *       blocked before required and reports the blocked one first ({@code DoesAbilitySatisfyTagRequirements}).</li>
 *   <li>{@code activationOwnedTags} — held by the owner for as long as it runs, and taken back however it ends.</li>
 *   <li>{@code cancelAbilitiesWithTag} — abilities already running that this one interrupts when it starts. Applied
 *       before this ability counts as running, or a set matching its own asset tags would cancel itself (as in
 *       Unreal's {@code PreActivate}).</li>
 *   <li>{@code blockAbilitiesWithTag} — abilities that may not start while this one runs.</li>
 *   <li>{@code sourceRequirements} / {@code targetRequirements} — what the event that starts it says its instigator
 *       and target held: Unreal's {@code SourceRequired/BlockedTags} and {@code TargetRequired/BlockedTags}. Asked
 *       only of an activation an event started — a trigger, or an activation handed an event, as in
 *       {@code DoesAbilitySatisfyTagRequirements}; an ability activated by name skips them.</li>
 * </ul>
 *
 * <p>{@code cost} is applied to the caster on commit. {@code cooldownEffect}'s duration is the cooldown: the ability is
 * on cooldown while the owner holds a tag that effect grants, so two abilities can share one cooldown.
 *
 * @param assetTags              what this ability is
 * @param activationRequirements what the owner must and must not hold to start it
 * @param activationOwnedTags    what the owner holds while it runs
 * @param cancelAbilitiesWithTag running abilities it interrupts when it starts
 * @param blockAbilitiesWithTag  abilities that cannot start while it runs
 * @param cost                   the effect applied to the caster on commit and the numbers it is given (how much), or
 *                               empty; its check that the body can pay is made with the same numbers
 * @param cooldownEffect         the effect whose duration is the cooldown, or empty
 * @param additionalCosts        further effects paid alongside {@code cost}, each with its own numbers
 * @param net                    what it runs on, where it runs and what a client may ask of it — Unreal's Advanced
 *                               category, {@link AbilityNetSettings}
 * @param sourceRequirements     what an event's instigator must and must not have held, by the event's own
 *                               {@code instigatorTags}
 * @param targetRequirements     what its target must and must not have held, by its {@code targetTags}
 * @param bufferSeconds          ours: how long a start refused because what it would cancel is outside the windows that
 *                               let it ({@link InterruptWindows}) waits for one to open, then starts — 0 refuses it
 *                               outright. Only that refusal waits: one for a cooldown, a cost or a tag is final. A
 *                               player's press waits on both sides: their client sends it at once, the server holds it
 *                               and each starts it as its own play reaches the window (the client predicting it); a
 *                               newer press that waits too replaces it
 * @param comboGraph             ours (doc 57 §11): the combo graph the ability runs — its moves, the ways from one to
 *                               the next — or empty for none. It answers to every input the graph's links take, as if
 *                               each were a trigger: a press starts it from the graph's entry, or tells the run that is
 *                               going
 * @param cooldownTags           what the ability cools down by, besides what {@code cooldownEffect} grants — granted by
 *                               the cooldown's application, so one cooldown effect serves every ability: the dynamic
 *                               cooldown Lyra-era projects override {@code GetCooldownTags} and {@code ApplyCooldown}
 *                               for, as two fields (es-builtin-res sheet)
 * @param cooldownSeconds        how long the cooldown lasts, passed to the cooldown effect as its {@code data.duration};
 *                               0 leaves the effect's own duration. With either set and no {@code cooldownEffect}, the
 *                               built-in {@code es:cooldown} is used
 */
public record AbilitySettings(
        GameplayTagContainer assetTags,
        GameplayTagRequirements activationRequirements,
        GameplayTagContainer activationOwnedTags,
        GameplayTagContainer cancelAbilitiesWithTag,
        GameplayTagContainer blockAbilitiesWithTag,
        EffectEntry cost,
        String cooldownEffect,
        List<EffectEntry> additionalCosts,
        List<AbilityTrigger> triggers,
        AbilityNetSettings net,
        GameplayTagRequirements sourceRequirements,
        GameplayTagRequirements targetRequirements,
        float bufferSeconds,
        String comboGraph,
        GameplayTagContainer cooldownTags,
        float cooldownSeconds) {

    /** The built-in cooldown a {@link #cooldownSeconds} or {@link #cooldownTags} with no effect of its own is put on with. */
    public static final String BUILT_IN_COOLDOWN = "es:cooldown";

    /** Everything but the cooldown's tags and seconds — none. */
    public AbilitySettings(
            GameplayTagContainer assetTags,
            GameplayTagRequirements activationRequirements,
            GameplayTagContainer activationOwnedTags,
            GameplayTagContainer cancelAbilitiesWithTag,
            GameplayTagContainer blockAbilitiesWithTag,
            String costEffect,
            String cooldownEffect,
            List<String> additionalCosts,
            List<AbilityTrigger> triggers,
            AbilityNetSettings net,
            GameplayTagRequirements sourceRequirements,
            GameplayTagRequirements targetRequirements,
            float bufferSeconds,
            String comboGraph) {
        this(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                EffectEntry.of(costEffect),
                cooldownEffect,
                EffectEntry.of(additionalCosts),
                triggers,
                net,
                sourceRequirements,
                targetRequirements,
                bufferSeconds,
                comboGraph,
                null,
                0f);
    }

    /** Longer than this, a press is not waiting for a window; it is a queue nobody asked for. */
    public static final float MAX_BUFFER_SECONDS = 5f;

    /** No gates at all — what an ability has until an author says otherwise. */
    public static final AbilitySettings NONE = new AbilitySettings(null, null, null, null, null, "", "", null, null);

    /** Everything but the combo graph — none. */
    public AbilitySettings(
            GameplayTagContainer assetTags,
            GameplayTagRequirements activationRequirements,
            GameplayTagContainer activationOwnedTags,
            GameplayTagContainer cancelAbilitiesWithTag,
            GameplayTagContainer blockAbilitiesWithTag,
            String costEffect,
            String cooldownEffect,
            List<String> additionalCosts,
            List<AbilityTrigger> triggers,
            AbilityNetSettings net,
            GameplayTagRequirements sourceRequirements,
            GameplayTagRequirements targetRequirements,
            float bufferSeconds) {
        this(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                costEffect,
                cooldownEffect,
                additionalCosts,
                triggers,
                net,
                sourceRequirements,
                targetRequirements,
                bufferSeconds,
                "");
    }

    /** Everything but the network half, which is then Unreal's default. */
    public AbilitySettings(
            GameplayTagContainer assetTags,
            GameplayTagRequirements activationRequirements,
            GameplayTagContainer activationOwnedTags,
            GameplayTagContainer cancelAbilitiesWithTag,
            GameplayTagContainer blockAbilitiesWithTag,
            String costEffect,
            String cooldownEffect,
            List<String> additionalCosts,
            List<AbilityTrigger> triggers) {
        this(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                costEffect,
                cooldownEffect,
                additionalCosts,
                triggers,
                AbilityNetSettings.DEFAULT);
    }

    /** Everything but what an event's two sides must hold, which is then nothing. */
    public AbilitySettings(
            GameplayTagContainer assetTags,
            GameplayTagRequirements activationRequirements,
            GameplayTagContainer activationOwnedTags,
            GameplayTagContainer cancelAbilitiesWithTag,
            GameplayTagContainer blockAbilitiesWithTag,
            String costEffect,
            String cooldownEffect,
            List<String> additionalCosts,
            List<AbilityTrigger> triggers,
            AbilityNetSettings net) {
        this(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                costEffect,
                cooldownEffect,
                additionalCosts,
                triggers,
                net,
                null,
                null);
    }

    /** Everything but how long a refused start waits, which is then not at all. */
    public AbilitySettings(
            GameplayTagContainer assetTags,
            GameplayTagRequirements activationRequirements,
            GameplayTagContainer activationOwnedTags,
            GameplayTagContainer cancelAbilitiesWithTag,
            GameplayTagContainer blockAbilitiesWithTag,
            String costEffect,
            String cooldownEffect,
            List<String> additionalCosts,
            List<AbilityTrigger> triggers,
            AbilityNetSettings net,
            GameplayTagRequirements sourceRequirements,
            GameplayTagRequirements targetRequirements) {
        this(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                costEffect,
                cooldownEffect,
                additionalCosts,
                triggers,
                net,
                sourceRequirements,
                targetRequirements,
                0f);
    }

    /** The tags, one cost and a cooldown, and nothing else. */
    public static AbilitySettings of(
            GameplayTagContainer assetTags,
            GameplayTagRequirements activationRequirements,
            GameplayTagContainer activationOwnedTags,
            GameplayTagContainer cancelAbilitiesWithTag,
            GameplayTagContainer blockAbilitiesWithTag,
            String costEffect,
            String cooldownEffect) {
        return new AbilitySettings(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                costEffect,
                cooldownEffect,
                null,
                null);
    }

    /** An ability that is nothing but what it answers to — the shape a triggered ability has. */
    public static AbilitySettings triggeredBy(AbilityTrigger... triggers) {
        return new AbilitySettings(null, null, null, null, null, "", "", null, List.of(triggers));
    }

    /** This settings with {@code triggers} in place of its own. */
    public AbilitySettings withTriggers(List<AbilityTrigger> replacement) {
        return new AbilitySettings(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                cost,
                cooldownEffect,
                additionalCosts,
                replacement,
                net,
                sourceRequirements,
                targetRequirements,
                bufferSeconds,
                comboGraph,
                cooldownTags,
                cooldownSeconds);
    }

    /** This settings with {@code replacement} as its network half. */
    public AbilitySettings withNet(AbilityNetSettings replacement) {
        return new AbilitySettings(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                cost,
                cooldownEffect,
                additionalCosts,
                triggers,
                replacement,
                sourceRequirements,
                targetRequirements,
                bufferSeconds,
                comboGraph,
                cooldownTags,
                cooldownSeconds);
    }

    /** This settings with {@code replacement} as what a starting event's instigator must hold. */
    public AbilitySettings withSourceRequirements(@Nullable GameplayTagRequirements replacement) {
        return new AbilitySettings(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                cost,
                cooldownEffect,
                additionalCosts,
                triggers,
                net,
                replacement,
                targetRequirements,
                bufferSeconds,
                comboGraph,
                cooldownTags,
                cooldownSeconds);
    }

    /** This settings with {@code replacement} as what a starting event's target must hold. */
    public AbilitySettings withTargetRequirements(@Nullable GameplayTagRequirements replacement) {
        return new AbilitySettings(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                cost,
                cooldownEffect,
                additionalCosts,
                triggers,
                net,
                sourceRequirements,
                replacement,
                bufferSeconds,
                comboGraph,
                cooldownTags,
                cooldownSeconds);
    }

    /** This settings waiting {@code seconds} for a window when refused for being outside one — see {@link #bufferSeconds}. */
    public AbilitySettings withBufferSeconds(float seconds) {
        return new AbilitySettings(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                cost,
                cooldownEffect,
                additionalCosts,
                triggers,
                net,
                sourceRequirements,
                targetRequirements,
                seconds,
                comboGraph,
                cooldownTags,
                cooldownSeconds);
    }

    /** This settings running the combo graph {@code ref} — see {@link #comboGraph}; empty for none. */
    public AbilitySettings withComboGraph(@Nullable String ref) {
        return new AbilitySettings(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                cost,
                cooldownEffect,
                additionalCosts,
                triggers,
                net,
                sourceRequirements,
                targetRequirements,
                bufferSeconds,
                ref,
                cooldownTags,
                cooldownSeconds);
    }

    /**
     * This settings cooling down for {@code seconds} by {@code tags} — see {@link #cooldownSeconds} and
     * {@link #cooldownTags}: with no {@code cooldownEffect}, the built-in one carries them.
     */
    public AbilitySettings withCooldown(@Nullable GameplayTagContainer tags, float seconds) {
        return new AbilitySettings(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                cost,
                cooldownEffect,
                additionalCosts,
                triggers,
                net,
                sourceRequirements,
                targetRequirements,
                bufferSeconds,
                comboGraph,
                tags,
                seconds);
    }

    /** This settings paying {@code replacement} on commit — an effect and the numbers it is given (its amount). */
    public AbilitySettings withCost(@Nullable EffectEntry replacement) {
        return new AbilitySettings(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                replacement,
                cooldownEffect,
                additionalCosts,
                triggers,
                net,
                sourceRequirements,
                targetRequirements,
                bufferSeconds,
                comboGraph,
                cooldownTags,
                cooldownSeconds);
    }

    /** This settings paying {@code replacement} besides its cost — see {@link #additionalCosts}. */
    public AbilitySettings withAdditionalCosts(@Nullable List<EffectEntry> replacement) {
        return new AbilitySettings(
                assetTags,
                activationRequirements,
                activationOwnedTags,
                cancelAbilitiesWithTag,
                blockAbilitiesWithTag,
                cost,
                cooldownEffect,
                replacement,
                triggers,
                net,
                sourceRequirements,
                targetRequirements,
                bufferSeconds,
                comboGraph,
                cooldownTags,
                cooldownSeconds);
    }

    /** The cost's effect, empty for none. */
    public String costEffect() {
        return cost.effect();
    }

    /** The cooldown effect it is put on with: its own, else the built-in one when it sets a duration or tags. */
    public String cooldownEffectRef() {
        return cooldownEffectRef(cooldownEffect, cooldownSeconds, cooldownTags);
    }

    /** The same rule for anything that cools down by an effect of its own or by seconds and tags — a combo move too. */
    public static String cooldownEffectRef(String own, float seconds, GameplayTagContainer tags) {
        if (!own.isEmpty()) {
            return own;
        }
        return seconds > 0f || !tags.isEmpty() ? BUILT_IN_COOLDOWN : "";
    }

    /** Whether it runs a combo graph. */
    public boolean hasComboGraph() {
        return !comboGraph.isEmpty();
    }

    /** Whether a start refused for being outside every window that lets it waits for one. */
    public boolean buffers() {
        return bufferSeconds > 0f;
    }

    public AbilitySettings {
        assetTags = assetTags == null ? new GameplayTagContainer() : assetTags;
        activationRequirements =
                activationRequirements == null ? new GameplayTagRequirements() : activationRequirements;
        activationOwnedTags = activationOwnedTags == null ? new GameplayTagContainer() : activationOwnedTags;
        cancelAbilitiesWithTag = cancelAbilitiesWithTag == null ? new GameplayTagContainer() : cancelAbilitiesWithTag;
        blockAbilitiesWithTag = blockAbilitiesWithTag == null ? new GameplayTagContainer() : blockAbilitiesWithTag;
        cost = cost == null ? EffectEntry.EMPTY : cost;
        cooldownEffect = cooldownEffect == null ? "" : cooldownEffect;
        additionalCosts = additionalCosts == null ? List.of() : List.copyOf(additionalCosts);
        net = net == null ? AbilityNetSettings.DEFAULT : net;
        sourceRequirements = sourceRequirements == null ? new GameplayTagRequirements() : sourceRequirements;
        targetRequirements = targetRequirements == null ? new GameplayTagRequirements() : targetRequirements;
        // a NaN or a negative waits for nothing
        bufferSeconds = bufferSeconds > 0f ? Math.min(bufferSeconds, MAX_BUFFER_SECONDS) : 0f;
        comboGraph = comboGraph == null ? "" : comboGraph;
        cooldownTags = cooldownTags == null ? new GameplayTagContainer() : cooldownTags;
        // a NaN or a negative is no duration of its own
        cooldownSeconds = cooldownSeconds > 0f ? cooldownSeconds : 0f;
        // Unset rows (an editor list's new, unfilled row) are dropped here rather than defended against downstream.
        if (triggers == null || triggers.isEmpty()) {
            triggers = List.of();
        } else {
            List<AbilityTrigger> set = new ArrayList<>(triggers.size());
            for (AbilityTrigger trigger : triggers) {
                if (trigger != null && trigger.isSet()) {
                    set.add(trigger);
                }
            }
            triggers = List.copyOf(set);
        }
    }

    /** Whether anything starts this ability without being asked — see {@link AbilityTrigger}. */
    public boolean hasTriggers() {
        return !triggers.isEmpty();
    }

    public boolean hasCost() {
        return !cost.isEmpty();
    }

    public boolean hasCooldown() {
        return !cooldownEffectRef().isEmpty();
    }

    /** Whether anything here would change what happens — what a codec skips writing. */
    public boolean isEmpty() {
        return assetTags.isEmpty()
                && activationRequirements.isEmpty()
                && activationOwnedTags.isEmpty()
                && cancelAbilitiesWithTag.isEmpty()
                && blockAbilitiesWithTag.isEmpty()
                && !hasCost()
                && !hasCooldown()
                && additionalCosts.isEmpty()
                && triggers.isEmpty()
                && net.isDefault()
                && sourceRequirements.isEmpty()
                && targetRequirements.isEmpty()
                && bufferSeconds == 0f
                && comboGraph.isEmpty()
                && cooldownTags.isEmpty()
                && cooldownSeconds == 0f;
    }
}
