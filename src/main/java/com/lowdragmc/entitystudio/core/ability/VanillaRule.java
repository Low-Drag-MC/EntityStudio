package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.attributes.AttributeDef;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One of Minecraft's behaviours, as an attribute whose value is how much of it applies: 1 (the default) exactly as
 * Minecraft does it, 0 not at all, anything else scaled. Being an attribute, an effect can move it for a while (a
 * brittle debuff halving armour), and executions, scripts and the debugger read it like any other.
 *
 * <p>⚠️ The unit is not always a fraction: {@link #HURT_COOLDOWN} is in ticks and defaults to 20, so
 * {@link #defaultValue} is part of the rule.
 *
 * <p>{@link #define} takes a rule from anywhere: an add-on declares one, grants the attribute, and reads
 * {@code AbilitySystemComponent.vanillaFactor(rule)} in its own event handler.
 *
 * @param attribute    the attribute that carries the number
 * @param defaultValue what the number means "as Minecraft does it" — 1 for a fraction, 20 for the
 *                     cooldown's ticks
 */
public record VanillaRule(String id, String attribute, float defaultValue, float min, float max) {

    public VanillaRule {
        id = id == null ? "" : id.toLowerCase(Locale.ROOT);
        attribute = attribute == null ? "" : attribute.toLowerCase(Locale.ROOT);
    }

    /** A plain fraction of Minecraft's behaviour: 1 as it is, 0 not at all, and no ceiling above. */
    public static VanillaRule fraction(String id, String attribute) {
        return new VanillaRule(id, attribute, 1f, 0f, Float.POSITIVE_INFINITY);
    }

    /** The declaration this rule needs on a body. */
    public AttributeDef def() {
        return new AttributeDef(attribute, defaultValue, min, max, false, false);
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
    /** How hard a shove moves this body. ⚠️ 0 is immovable, which is the opposite way round from
     * Minecraft's own {@code KNOCKBACK_RESISTANCE} — the family reads "how much applies to me". */
    public static final VanillaRule KNOCKBACK = fraction("es:vanilla.knockback", "es:vanilla_knockback");
    /** How much falling hurts. */
    public static final VanillaRule FALL_DAMAGE = fraction("es:vanilla.fall_damage", "es:vanilla_fall_damage");
    /**
     * How much of a heal Minecraft gives this body lands. ⚠️ Every heal, not only natural regeneration —
     * {@code LivingHealEvent} does not say where it came from.
     */
    public static final VanillaRule HEALING = fraction("es:vanilla.healing", "es:vanilla_healing");
    /** A flat multiplier on every hit this body takes, after Minecraft's mitigations. */
    public static final VanillaRule DAMAGE_TAKEN = fraction("es:vanilla.damage_taken", "es:damage_taken");
    /**
     * ⚠️ Ticks, not a fraction: Minecraft's hurt cooldown (20), its rate limit for its own melee. A body paced by
     * ability cooldowns and effect periods has its own rate limit, and stacking the two silently drops hits.
     */
    public static final VanillaRule HURT_COOLDOWN =
            new VanillaRule("es:vanilla.hurt_cooldown", "es:hurt_cooldown_ticks", 20f, 0f, Float.POSITIVE_INFINITY);
    /**
     * Ours, not Minecraft's: above zero, dying cancels every running ability and removes every active effect. Off by
     * default, as a death animation that is an ability, or a curse meant to outlive the body, are real designs.
     */
    public static final VanillaRule CLEAR_ON_DEATH =
            new VanillaRule("es:clear_on_death", "es:clear_on_death", 0f, 0f, 1f);

    /**
     * How much of Minecraft's hurt tilt this body's camera shows as it is struck — by anything, a zombie's blow or a
     * fall as much as one of ours ({@code GameRenderer.bobHurt}, scaled on top of the player's own Damage Tilt option);
     * read on the client of whoever looks through the body. Above 1 tilts harder. An attacker that wants a blow to shake
     * regardless moves it with an effect on the target for a while, as any rule is moved.
     */
    public static final VanillaRule HURT_SHAKE = fraction("es:vanilla.hurt_shake", "es:vanilla_hurt_shake");
    /** How loud the sound this body makes as it is struck is ({@code LivingEntity.handleDamageEvent}), on every client. */
    public static final VanillaRule HURT_SOUND = fraction("es:vanilla.hurt_sound", "es:vanilla_hurt_sound");

    /** The set every body granted these carries. */
    public static final String SET = "es:vanilla";

    private static final Map<String, VanillaRule> RULES = new ConcurrentHashMap<>();

    static {
        for (VanillaRule rule : List.of(ARMOR, PROTECTION, RESISTANCE, ABSORPTION, SHIELD, KNOCKBACK,
                FALL_DAMAGE, HEALING, DAMAGE_TAKEN, HURT_COOLDOWN, CLEAR_ON_DEATH, HURT_SHAKE, HURT_SOUND)) {
            define(rule);
        }
    }

    /** Registers a rule, replacing any earlier one with the same id. */
    public static VanillaRule define(VanillaRule rule) {
        RULES.put(rule.id(), rule);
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
