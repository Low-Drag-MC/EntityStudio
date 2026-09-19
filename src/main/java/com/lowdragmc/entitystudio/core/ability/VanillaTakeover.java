package com.lowdragmc.entitystudio.core.ability;

import java.util.List;
import java.util.Locale;

/**
 * <b>Which of Minecraft's own behaviours this body's ability system owns.</b>
 *
 * <h2>Why this is a list of switches and not one</h2>
 *
 * <p>Unreal has nothing to take over: in a GAS project the ability system <i>is</i> the only
 * system, and every mitigation a hit passes through is a line in somebody's execution. Minecraft is
 * not that. Armour, protection enchantments, the Resistance effect, absorption, the half-second of
 * invulnerability after a hit, shields — all of them are things the game is <b>already doing</b>,
 * and all of them are things the player recognises.
 *
 * <p>So "take it over" cannot mean "work it out again": that reduces the same hit twice, and the
 * result looks like a balance problem rather than a bug. It has to be a decision <b>per behaviour</b>
 * — Minecraft keeps doing this one, we do that one and Minecraft's copy of it is switched off. This
 * is the shape {@code InputContextDef.suppress} already uses for the same reason (doc 32 §8.4): the
 * vocabulary is the individual behaviours, because that is the granularity an author actually wants.
 *
 * <p>⚠️⚠️⚠️ <b>Nothing is taken over by default.</b> A body that switched everything on the moment
 * it got an ability system would silently stop respecting every enchantment, potion and shield in
 * the game, and the symptom — numbers that are a bit off — is the hardest kind to trace. The author
 * ticks what they want.
 *
 * <p>⚠️ Each constant says what it <i>replaces</i>, not just what it turns off. Turning armour off
 * and putting nothing in its place is a legal thing to declare and a bad thing to do by accident,
 * so the documentation of each is written as the trade.
 */
public enum VanillaTakeover {

    /**
     * <b>Every hit this body takes is worked out by a gameplay effect.</b> Minecraft hands us the
     * raw amount and its damage source; the effect's execution decides what it is worth, and that
     * number is what the health bar loses.
     *
     * <p>⚠️ This one only redirects <i>the number</i>. Which of the mitigations below still apply
     * is each of their own switch — so "my formula, plus Minecraft's armour on top" is a thing an
     * author can ask for, and is what they get if they only tick this.
     */
    INCOMING_DAMAGE,

    /**
     * Minecraft's armour and toughness stop reducing damage — {@code es:armor} and
     * {@code es:armor_toughness} are expected to, inside the execution.
     *
     * <p>⚠️⚠️ Both halves, on purpose: toughness is not decoration, it is what makes a diamond set
     * behave differently from iron against a big hit. A switch that took over only {@code ARMOR}
     * would quietly delete that difference.
     */
    ARMOR,

    /** Protection enchantments stop reducing damage. The author's formula is expected to. */
    ENCHANTMENT_PROTECTION,

    /** The Resistance effect stops reducing damage. An effect of ours is expected to. */
    MOB_EFFECT_RESISTANCE,

    /** Absorption hearts stop soaking damage. An effect of ours is expected to. */
    ABSORPTION,

    /**
     * <b>The half-second of invulnerability after a hit goes away.</b>
     *
     * <p>⚠️⚠️⚠️ Minecraft's twenty ticks are the rate limit for <i>Minecraft's melee</i> — they stop
     * a sword being spammed. A gameplay ability already has its own: a cooldown, an effect's period,
     * an attack window's re-hit time. Leaving both on means a poison ticking faster than twice a
     * second is <b>silently</b> halved, with {@code hurt()} returning false and nothing reporting it.
     */
    HURT_COOLDOWN,

    /** Shields stop blocking. A blocking ability of the author's is expected to. */
    SHIELD,

    /** Every heal this body receives is worked out by a gameplay effect, as {@link #INCOMING_DAMAGE}. */
    HEALING,

    /** Knockback strength is scaled by {@code es:knockback_resistance} rather than Minecraft's. */
    KNOCKBACK,

    /** Falling hurts through the damage pipeline above rather than through Minecraft's own formula. */
    FALL_DAMAGE,

    /**
     * Dying cancels every running ability, removes every active effect and grants
     * {@code state.dead}.
     *
     * <p>⚠️ Not automatic for the same reason as the rest: a body whose abilities are meant to
     * outlive it (a death animation that is an ability, a curse that persists) is a real design, and
     * silently tearing it down would be unexplainable.
     */
    DEATH_CLEANUP,

    /** {@code es:max_health} drives Minecraft's max health. */
    MAX_HEALTH,
    /** {@code es:move_speed} drives Minecraft's movement speed. ⚠️ Ours is per second, its is per tick. */
    MOVE_SPEED,
    /** {@code es:attack_power} drives Minecraft's attack damage — what a vanilla swing is worth. */
    ATTACK_POWER,
    /** {@code es:armor} and {@code es:armor_toughness} drive Minecraft's armour <i>numbers</i>. */
    ARMOR_ATTRIBUTE,
    /** {@code es:knockback_resistance} drives Minecraft's. */
    KNOCKBACK_RESISTANCE_ATTRIBUTE,
    /** {@code es:attack_speed} drives Minecraft's. */
    ATTACK_SPEED_ATTRIBUTE;

    /**
     * ⚠️ By name, and degrading rather than throwing: these are stored in an asset, and a save that
     * mentions a switch this build has not got should cost the switch, not the prefab.
     *
     * @return null when nothing is called that
     */
    public static VanillaTakeover byName(String name) {
        if (name == null) {
            return null;
        }
        for (VanillaTakeover value : values()) {
            if (value.name().equalsIgnoreCase(name.trim())) {
                return value;
            }
        }
        return null;
    }

    /** The lower-case spelling stored in an asset and shown in the inspector. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Every key, for a picker. */
    public static List<String> keys() {
        return java.util.Arrays.stream(values()).map(VanillaTakeover::key).toList();
    }
}
