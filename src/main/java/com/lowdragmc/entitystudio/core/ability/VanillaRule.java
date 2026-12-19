package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One of Minecraft's behaviours, as an attribute whose value is how much of it applies: 1 (the default) exactly as
 * Minecraft does it, 0 not at all, anything else scaled. Being an attribute, an effect can move it for a while (a
 * brittle debuff halving armour), and executions, scripts and the debugger read it like any other.
 *
 * <p>The unit is not always a fraction: {@link #HURT_COOLDOWN} is in ticks and defaults to 20, so {@link #defaultValue}
 * is part of the rule.
 *
 * <p>{@link #register} takes a rule from anywhere: an add-on registers one as it sets up, which puts its attribute in
 * the {@link #SET} attribute set (given to every body by default), and reads
 * {@code AbilitySystemComponent.vanillaFactor(rule)} in its own event handler. A body that loaded before the rule was
 * registered keeps the set it was given.
 *
 * @param attribute    the attribute that carries the number
 * @param defaultValue what the number means "as Minecraft does it" — 1 for a fraction, 20 for the cooldown's ticks
 * @param replicated   whether clients are sent the number: only for a rule a client reads ({@link #HURT_SOUND}, played
 *     on each client). The rest are read where the damage is worked out, on the server
 */
public record VanillaRule(String id, String attribute, float defaultValue, float min, float max, boolean replicated) {

    public VanillaRule {
        id = id == null ? "" : id.toLowerCase(Locale.ROOT);
        attribute = attribute == null ? "" : attribute.toLowerCase(Locale.ROOT);
    }

    /** A rule only the server reads. */
    public VanillaRule(String id, String attribute, float defaultValue, float min, float max) {
        this(id, attribute, defaultValue, min, max, false);
    }

    /** A plain fraction of Minecraft's behaviour: 1 as it is, 0 not at all, and no ceiling above. */
    public static VanillaRule fraction(String id, String attribute) {
        return new VanillaRule(id, attribute, 1f, 0f, Float.POSITIVE_INFINITY);
    }

    /** The declaration this rule needs on a body. */
    public AttributeDef def() {
        return new AttributeDef(attribute, defaultValue, min, max, false, replicated);
    }

    // ---- the built-ins ------------------------------------------------------------------------

    /** How much of Minecraft's armour and toughness reduction applies — both together, as one mitigation. */
    public static final VanillaRule ARMOR = fraction("es:vanilla.armor", "es:vanilla_armor");
    /** How much of Protection and friends applies. */
    public static final VanillaRule PROTECTION = fraction("es:vanilla.protection", "es:vanilla_protection");
    /** How much of the Resistance effect applies. */
    public static final VanillaRule RESISTANCE = fraction("es:vanilla.resistance", "es:vanilla_resistance");
    /** How much damage absorption hearts soak. */
    public static final VanillaRule ABSORPTION = fraction("es:vanilla.absorption", "es:vanilla_absorption");
    /** How much a raised shield blocks. */
    public static final VanillaRule SHIELD = fraction("es:vanilla.shield", "es:vanilla_shield");
    /**
     * How hard a shove moves this body. 0 is immovable, which is the opposite way round from Minecraft's own
     * {@code KNOCKBACK_RESISTANCE} — the family reads "how much applies to me".
     */
    public static final VanillaRule KNOCKBACK = fraction("es:vanilla.knockback", "es:vanilla_knockback");
    /** How much falling hurts. */
    public static final VanillaRule FALL_DAMAGE = fraction("es:vanilla.fall_damage", "es:vanilla_fall_damage");
    /**
     * How much of a heal Minecraft gives this body lands. Every heal, not only natural regeneration —
     * {@code LivingHealEvent} does not say where it came from.
     */
    public static final VanillaRule HEALING = fraction("es:vanilla.healing", "es:vanilla_healing");
    /**
     * A multiplier on every hit this body takes that our own code did not deal — a fall, lava, a mob's blow, another
     * mod's — before Minecraft's mitigations. Ours (an effect's damage, a script's) is not scaled; {@code es:damage_taken}
     * scales every hit, after them.
     */
    public static final VanillaRule DAMAGE_TAKEN = fraction("es:vanilla.damage_taken", "es:vanilla_damage_taken");
    /**
     * Ticks, not a fraction: Minecraft's hurt cooldown (20), its rate limit for its own melee. A body paced by
     * ability cooldowns and effect periods has its own rate limit, and stacking the two silently drops hits.
     */
    public static final VanillaRule HURT_COOLDOWN = new VanillaRule(
            "es:vanilla.hurt_cooldown", "es:vanilla_hurt_cooldown_ticks", 20f, 0f, Float.POSITIVE_INFINITY);
    /**
     * How loud the sound this body makes as it is struck is ({@code LivingEntity.handleDamageEvent}), on every client.
     * Replicated, as each client reads it: a client that only works it out from the effects it knows of has none of
     * them for another player's body (Mixed) or any body (Minimal), and plays the sound at full volume.
     */
    public static final VanillaRule HURT_SOUND =
            new VanillaRule("es:vanilla.hurt_sound", "es:vanilla_hurt_sound", 1f, 0f, Float.POSITIVE_INFINITY, true);
    /**
     * How much of Minecraft's own melee this body deals: a player's click (its sweep included) and a mob's blow (a
     * bee's sting included). The one rule of the family about what the body does rather than what is done to it. At 0
     * the server refuses a player's click outright, as if it had not come — no hit, no shove, no sweep — and a mob's
     * blow lands nothing. A weapon whose moves are abilities sets it for as long as it is held: an input context that
     * switches the click off does so on the client only, and the server is the one that must not take it.
     *
     * <p>Between 0 and 1 it scales the blow on a living body only. A boat, a minecart, an armour stand, an item frame
     * or an end crystal is struck as in Minecraft at anything above 0: they take a click through their own
     * {@code hurt} with no event that carries the amount (an armour stand's breaks on the second click whatever it is
     * worth), and reaching it would take a mixin on each.
     */
    public static final VanillaRule MELEE = fraction("es:vanilla.melee", "es:vanilla_melee");

    /** The set every body granted these carries. */
    public static final String SET = "es:vanilla";

    private static final Map<String, VanillaRule> RULES = new ConcurrentHashMap<>();

    /**
     * Whether the built-ins are in. They are registered before {@code AttributeSets} builds the set from them, so they do
     * not rebuild it themselves: that would start the two classes' initialisation from inside each other.
     */
    private static boolean builtInsRegistered;

    static {
        for (VanillaRule rule : List.of(
                ARMOR,
                PROTECTION,
                RESISTANCE,
                ABSORPTION,
                SHIELD,
                KNOCKBACK,
                FALL_DAMAGE,
                HEALING,
                DAMAGE_TAKEN,
                HURT_COOLDOWN,
                HURT_SOUND,
                MELEE)) {
            register(rule);
        }
        builtInsRegistered = true;
    }

    /**
     * Registers a rule, replacing any earlier one with the same id (lower-cased), and its attribute in the {@link #SET}
     * attribute set (built again with it). Register as the mod sets up, before bodies load.
     */
    public static VanillaRule register(VanillaRule rule) {
        RULES.put(rule.id(), rule);
        if (builtInsRegistered) {
            AttributeSets.register(AttributeSetDef.of(SET, defs().toArray(AttributeDef[]::new)));
        }
        return rule;
    }

    /** The declarations of every registered rule, in a stable order. */
    public static List<AttributeDef> defs() {
        List<VanillaRule> rules = new ArrayList<>(RULES.values());
        rules.sort(Comparator.comparing(VanillaRule::attribute));
        List<AttributeDef> defs = new ArrayList<>(rules.size());
        for (VanillaRule rule : rules) {
            defs.add(rule.def());
        }
        return defs;
    }
}
