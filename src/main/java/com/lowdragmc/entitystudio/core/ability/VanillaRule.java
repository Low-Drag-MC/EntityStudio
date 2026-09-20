package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.attributes.AttributeDef;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>One of Minecraft's behaviours, as a number the ability system owns.</b>
 *
 * <h2>Why this is an attribute and not a switch</h2>
 *
 * <p>The first cut of this was a list of booleans — "this body's armour is ours, Minecraft's is
 * off". That answers "does it apply" and nothing else, and it is the wrong question by exactly one
 * step: what an author wants is a <b>brittle debuff that halves your armour for ten seconds</b>, a
 * <b>stance that plants you against knockback while it is held</b>, a <b>curse that makes potions
 * do nothing to you</b>. None of those is a switch; all of them are a number that something else
 * moves, for a while, and then stops moving.
 *
 * <p>So each of Minecraft's behaviours gets <b>an attribute whose value is how much of it applies</b>:
 *
 * <ul>
 *   <li><b>1</b> — exactly as Minecraft does it. The default, so a body that has an ability system
 *       and says nothing behaves like a body that has none.</li>
 *   <li><b>0</b> — it does not happen. This is the old switch, as the degenerate case.</li>
 *   <li>anything else — half, double, negative if the author is feeling brave.</li>
 * </ul>
 *
 * <p>⭐ <b>And then everything else is free.</b> It is an attribute, so a gameplay effect modifies
 * it with the same six operators as anything else; a stack of three halves it three times if the
 * author said {@code MULTIPLY_COMPOUND}; an execution reads it; the script graph's
 * {@code Get Attribute} reads it; the attribute debugger lists it and can explain which effect made
 * it what it is. None of that had to be built for this — it is what being an attribute <i>is</i>.
 *
 * <h2>⚠️ The unit is not always a fraction</h2>
 *
 * <p>{@link #HURT_COOLDOWN} is in <b>ticks</b> and defaults to 20, because that is what the thing it
 * names is. Calling it a fraction of twenty would make "no cooldown" and "one tick of cooldown"
 * differ by 0.05 and read as a rounding accident. {@link #defaultValue} is therefore part of the
 * rule rather than assumed to be one.
 *
 * <h2>Extending this</h2>
 *
 * <p>{@link #define} takes a rule from anywhere. An add-on that wants "how much do my custom traps
 * hurt this body" declares one, grants the attribute, and reads
 * {@code AbilitySystemComponent.vanillaFactor(rule)} inside its own event handler — it does not
 * need anything from this package beyond the two calls, and it gets the effect layer, the editor
 * and the debugger for nothing.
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

    /**
     * How much of Minecraft's armour and toughness reduction applies.
     *
     * <p>⚠️ Both halves together, because they are one mitigation: toughness is what makes a diamond
     * set behave differently from iron against a big hit, and a rule that scaled only the first
     * would quietly delete that difference.
     */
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
     * How much of a heal Minecraft gives this body lands.
     *
     * <p>⚠️ <b>Every</b> heal, not only natural regeneration — {@code LivingHealEvent} does not say
     * where it came from, and pretending otherwise would be a rule that is right about food and
     * silently wrong about golden apples. Set it to zero and this body does not heal by itself,
     * which is the thing people actually want from it.
     */
    public static final VanillaRule HEALING = fraction("es:vanilla.healing", "es:vanilla_healing");
    /** A flat multiplier on every hit this body takes, after Minecraft's mitigations. */
    public static final VanillaRule DAMAGE_TAKEN = fraction("es:vanilla.damage_taken", "es:damage_taken");
    /**
     * ⚠️ <b>Ticks</b>, not a fraction. Minecraft's twenty are its rate limit for its own melee; a
     * body paced by ability cooldowns and effect periods has its own, and two stacked means half of
     * the second one silently does nothing.
     */
    public static final VanillaRule HURT_COOLDOWN =
            new VanillaRule("es:vanilla.hurt_cooldown", "es:hurt_cooldown_ticks", 20f, 0f, Float.POSITIVE_INFINITY);
    /**
     * ⚠️ <b>Ours, not Minecraft's</b>, and so the odd one out: above zero, dying cancels every
     * running ability and removes every active effect. Default <b>off</b>, because a death animation
     * that is itself an ability, or a curse meant to outlive the body, are real designs and tearing
     * them down silently would be unexplainable.
     */
    public static final VanillaRule CLEAR_ON_DEATH =
            new VanillaRule("es:clear_on_death", "es:clear_on_death", 0f, 0f, 1f);

    /** The set every body granted these carries. */
    public static final String SET = "es:vanilla";

    private static final Map<String, VanillaRule> RULES = new ConcurrentHashMap<>();

    static {
        for (VanillaRule rule : List.of(ARMOR, PROTECTION, RESISTANCE, ABSORPTION, SHIELD, KNOCKBACK,
                FALL_DAMAGE, HEALING, DAMAGE_TAKEN, HURT_COOLDOWN, CLEAR_ON_DEATH)) {
            define(rule);
        }
    }

    /** Registers a rule, replacing any earlier one with the same id. */
    public static VanillaRule define(VanillaRule rule) {
        RULES.put(rule.id(), rule);
        return rule;
    }

    /** Every registered rule, for the set that grants them and for a picker. */
    public static List<VanillaRule> all() {
        return List.copyOf(RULES.values());
    }

    /** The declarations of every registered rule, in a stable order. */
    public static List<AttributeDef> defs() {
        List<VanillaRule> rules = new ArrayList<>(RULES.values());
        rules.sort((a, b) -> a.attribute().compareTo(b.attribute()));
        List<AttributeDef> defs = new ArrayList<>(rules.size());
        for (VanillaRule rule : rules) {
            defs.add(rule.def());
        }
        return defs;
    }
}
