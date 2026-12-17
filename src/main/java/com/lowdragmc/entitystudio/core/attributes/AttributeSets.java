package com.lowdragmc.entitystudio.core.attributes;

import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * The attribute sets defined in Java — the built-ins, and an add-on's own.
 *
 * <p>One of two routes in (doc 33 §8 Q2): Java for the sets the framework itself reasons about (an execution that does
 * damage has to know which attribute health is) and for compile-time names; an {@code es_attribute_set} asset,
 * resolved through a tree's library behind this registry ({@code GameplayAssets}), for a game's own numbers without a
 * code change.
 *
 * <p>Ids are global; redefining one replaces it.
 */
public final class AttributeSets {

    // ---- the built-in attributes the framework itself names

    /**
     * How much of a body is left. {@code 0} is dead; the ceiling is {@link #MAX_HEALTH}. A modifier writing it is not a
     * hit and skips the damage sequence (armour, {@link #DAMAGE_TAKEN}, the incoming effect, invulnerability,
     * absorption), as Unreal's direct write to a health attribute does; {@link #DAMAGE} is the hit.
     */
    public static final String HEALTH = "es:health";

    public static final String MAX_HEALTH = "es:max_health";
    public static final String STAMINA = "es:stamina";
    public static final String MAX_STAMINA = "es:max_stamina";
    /**
     * Stamina back each second while the built-in {@code es:stamina_regen} is on the body — the framework itself puts
     * no regeneration on anything; a project applies that effect to the bodies it wants regenerating.
     */
    public static final String STAMINA_REGEN = "es:stamina_regen";
    /**
     * Seconds stamina waits before coming back after it was spent — how long the built-in
     * {@code es:stamina_regen_pause} holds, which a spending effect puts on as a follow-up.
     */
    public static final String STAMINA_REGEN_DELAY = "es:stamina_regen_delay";

    public static final String MANA = "es:mana";
    public static final String MAX_MANA = "es:max_mana";
    /** Mana back each second while the built-in {@code es:mana_regen} is on the body, as {@link #STAMINA_REGEN} is. */
    public static final String MANA_REGEN = "es:mana_regen";
    /** Seconds mana waits before coming back after it was spent — how long {@code es:mana_regen_pause} holds. */
    public static final String MANA_REGEN_DELAY = "es:mana_regen_delay";
    /**
     * A multiplier on how fast the body moves: 1 is its own speed, 0.7 a slow of 30 %, 1.2 a haste. One number for both
     * kinds of body — scaling its mover's speeds (a speed modifier its ability system keeps queued, Unreal Mover's own
     * way to change the terms a mode moves under) and, for a body Minecraft moves, Minecraft's movement speed. A scale
     * rather than blocks per second: a body's speeds are its movement modes' own, several of them, and Minecraft's
     * attribute has no unit that maps to blocks per second.
     */
    public static final String MOVE_SPEED = "es:move_speed";
    /**
     * A multiplier on how high the body jumps: 1 its own jump, 2 twice as high, 0 no jump. The same two kinds of body
     * as {@link #MOVE_SPEED} — its mover's jump speed and, for a body Minecraft moves, Minecraft's jump strength — each
     * given the speed that rises that much higher, not the height scale itself ({@code JumpHeights}).
     */
    public static final String JUMP_HEIGHT_SCALE = "es:jump_height_scale";
    /** The attacker's side of a damage execution. */
    public static final String ATTACK_POWER = "es:attack_power";
    /**
     * The body's whole armour, on a living body the same number as Minecraft's: what it wears, its kind's own and
     * another mod's are taken into the base, what the sets give is on top, and the effects' modifiers on that
     * ({@code VanillaAttributeBridge.Unit.TOTAL}). Minecraft's armour step reduces every hit by it; the built-in damage
     * formula does not subtract it.
     */
    public static final String ARMOR = "es:armor";
    /**
     * How well the armour holds up against a big hit — Minecraft's second armour number, the whole of it as
     * {@link #ARMOR} is. Without it, dialling Minecraft's armour down
     * ({@link com.lowdragmc.entitystudio.core.ability.VanillaRule#ARMOR}) would replace half of it and silently drop the
     * other half.
     */
    public static final String ARMOR_TOUGHNESS = "es:armor_toughness";
    /** 0 = knocked back as normal, 1 = not moved at all. Minecraft's range, so the bridge is 1:1. */
    public static final String KNOCKBACK_RESISTANCE = "es:knockback_resistance";
    /** Attacks per second. Minecraft's own unit for this one. */
    public static final String ATTACK_SPEED = "es:attack_speed";
    /**
     * A multiplier on every hit the body takes — an effect's, a script's, Minecraft's — after armour, resistance and
     * enchantments and before absorption hearts: 1.5 takes half as much again, 0 nothing. Where a vulnerability or a
     * damage reduction goes, as it scales what got through the armour rather than what the armour works on.
     */
    public static final String DAMAGE_TAKEN = "es:damage_taken";

    /**
     * Meta: how much damage is being dealt inside one execution — never stored, never sent, never modifiable by a
     * lasting effect. An execution writes it and {@link #consumeMeta} turns it into a change to {@link #HEALTH}, so
     * "how much damage" goes through the same modifier machinery as everything else.
     */
    public static final String DAMAGE = "es:damage";
    /** The same, healing. */
    public static final String HEALING = "es:healing";

    /** How much a blow can be taken before the body's poise is broken — the ceiling of {@link #POISE}. */
    public static final String MAX_POISE = "es:max_poise";
    /**
     * What is left of it, worn by the built-in {@code es:poise_damage}. At 0 the body's poise is broken: the framework
     * puts its ability system's Poise Break Effect on it, the built-in {@code es:poise_broken} unless another is named —
     * the one rule poise has in code, as a death is health's — and the rest is effects: full again as that ends, back by
     * {@code es:poise_regen} while that is on.
     */
    public static final String POISE = "es:poise";
    /** Poise back each second while the built-in {@code es:poise_regen} is on the body. */
    public static final String POISE_REGEN = "es:poise_regen";
    /** Seconds poise waits before coming back after it was worn — how long {@code es:poise_regen_pause} holds. */
    public static final String POISE_REGEN_DELAY = "es:poise_regen_delay";

    /**
     * How full the body is, Minecraft's hunger: on a player the same number as its food level, both ways
     * ({@code VanillaAttributeBridge#reconcileHunger}); a plain number on any other body. A player's food level is its
     * whole points.
     */
    public static final String FOOD = "es:food";
    /**
     * The ceiling of {@link #FOOD}. A player's never goes above Minecraft's 20 whatever this says: Minecraft does not
     * read it.
     */
    public static final String MAX_FOOD = "es:max_food";
    /**
     * What is spent before {@link #FOOD} is, never above it — on a player its saturation, both ways, as {@link #FOOD}
     * is.
     */
    public static final String SATURATION = "es:saturation";

    /** The set every living thing has: its health. */
    public static final String VITALS = "es:vitals";
    /** The set anything that fights has. */
    public static final String COMBAT = "es:combat";
    /**
     * Stamina ({@link #STAMINA}) — granted by no default, as not every body runs on it: a project whose bodies spend
     * stamina grants it to those that do.
     */
    public static final String STAMINA_SET = "es:stamina";
    /** Mana ({@link #MANA}) — granted by no default, as stamina is not. */
    public static final String MANA_SET = "es:mana";
    /**
     * Poise ({@link #POISE}) — granted by no default: a project that wants its bodies worn down to a break grants it,
     * and one that does not never meets it.
     */
    public static final String POISE_SET = "es:poise";
    /**
     * Hunger ({@link #FOOD}) — granted by no default: a player has Minecraft's own hunger without it, which its HUD's
     * hunger bar reads; granted, effects and scripts can read and write it.
     */
    public static final String HUNGER_SET = "es:hunger";
    /**
     * How much of each of Minecraft's own behaviours applies to this body — see
     * {@link com.lowdragmc.entitystudio.core.ability.VanillaRule}.
     *
     * <p>Granted by default at no cost: every one defaults to "exactly as Minecraft does it", and an effect can then
     * move any of them without the prefab having planned for it.
     */
    public static final String VANILLA = VanillaRule.SET;

    private static final Map<String, AttributeSetDef> DEFS = new ConcurrentHashMap<>();

    static {
        register(AttributeSetDef.of(
                VITALS,
                AttributeDef.of(MAX_HEALTH, 20f, 1f, Float.POSITIVE_INFINITY),
                // The ceiling is max health (see installCeilings); the constant floor stays so that "health is never
                // negative" does not depend on max health being there.
                AttributeDef.atLeast(HEALTH, 20f, 0f).withMaxAttribute(MAX_HEALTH)));
        register(AttributeSetDef.of(
                STAMINA_SET,
                AttributeDef.of(MAX_STAMINA, 20f, 1f, Float.POSITIVE_INFINITY),
                AttributeDef.atLeast(STAMINA, 20f, 0f).withMaxAttribute(MAX_STAMINA),
                AttributeDef.atLeast(STAMINA_REGEN, 4f, 0f),
                AttributeDef.atLeast(STAMINA_REGEN_DELAY, 1f, 0f)));
        register(AttributeSetDef.of(
                MANA_SET,
                AttributeDef.of(MAX_MANA, 100f, 1f, Float.POSITIVE_INFINITY),
                AttributeDef.atLeast(MANA, 100f, 0f).withMaxAttribute(MAX_MANA),
                AttributeDef.atLeast(MANA_REGEN, 5f, 0f),
                AttributeDef.atLeast(MANA_REGEN_DELAY, 1f, 0f)));
        register(AttributeSetDef.of(
                COMBAT,
                AttributeDef.atLeast(ATTACK_POWER, 1f, 0f),
                AttributeDef.atLeast(ARMOR, 0f, 0f),
                AttributeDef.atLeast(ARMOR_TOUGHNESS, 0f, 0f),
                // Bounded at one because that is what the number means — "all of it".
                AttributeDef.of(KNOCKBACK_RESISTANCE, 0f, 0f, 1f),
                AttributeDef.atLeast(ATTACK_SPEED, 4f, 0f),
                AttributeDef.atLeast(MOVE_SPEED, 1f, 0f),
                AttributeDef.atLeast(JUMP_HEIGHT_SCALE, 1f, 0f),
                AttributeDef.atLeast(DAMAGE_TAKEN, 1f, 0f),
                AttributeDef.meta(DAMAGE),
                AttributeDef.meta(HEALING)));
        register(AttributeSetDef.of(
                POISE_SET,
                AttributeDef.atLeast(MAX_POISE, 100f, 0f),
                AttributeDef.atLeast(POISE, 100f, 0f).withMaxAttribute(MAX_POISE),
                AttributeDef.atLeast(POISE_REGEN, 20f, 0f),
                AttributeDef.atLeast(POISE_REGEN_DELAY, 3f, 0f)));
        register(AttributeSetDef.of(
                HUNGER_SET,
                AttributeDef.of(MAX_FOOD, 20f, 1f, Float.POSITIVE_INFINITY),
                AttributeDef.atLeast(FOOD, 20f, 0f).withMaxAttribute(MAX_FOOD),
                // Minecraft's own start and bound: 5, and never above the food level
                AttributeDef.atLeast(SATURATION, 5f, 0f).withMaxAttribute(FOOD)));
        register(AttributeSetDef.of(VANILLA, VanillaRule.defs().toArray(AttributeDef[]::new)));
    }

    private AttributeSets() {}

    /**
     * Registers a set, replacing any earlier one with the same id; the id is lower-cased. (Ability sets keep the first
     * registration instead.)
     */
    public static AttributeSetDef register(AttributeSetDef set) {
        DEFS.put(set.id(), set);
        return set;
    }

    @Nullable
    public static AttributeSetDef get(String id) {
        return DEFS.get(id == null ? "" : id.toLowerCase(Locale.ROOT));
    }

    /** Every registered set, for a picker. */
    public static List<AttributeSetDef> all() {
        return List.copyOf(DEFS.values());
    }

    /**
     * The lang key of an attribute's name in the editor — {@code es:max_health} under {@code es.attribute.es.max_health};
     * its description is the same key plus {@code .desc}. A mod names its own attributes by writing these two keys; an
     * attribute without them is shown by its id.
     */
    public static String nameKey(String attributeId) {
        return "es.attribute."
                + (attributeId == null
                        ? ""
                        : attributeId.toLowerCase(Locale.ROOT).replace(':', '.'));
    }

    /** Every attribute id any registered set declares, for the attribute picker. */
    public static List<String> allAttributeIds() {
        List<String> ids = new ArrayList<>();
        for (AttributeSetDef set : DEFS.values()) {
            for (AttributeDef def : set.defs()) {
                if (!ids.contains(def.id())) {
                    ids.add(def.id());
                }
            }
        }
        ids.sort(String::compareTo);
        return ids;
    }

    /**
     * The definition of {@code attributeId} from whichever registered set declares it.
     *
     * <p>First match wins if two sets disagree about the same id; the container an owner actually has is the
     * authority.
     */
    @Nullable
    public static AttributeDef findAttribute(String attributeId) {
        for (AttributeSetDef set : DEFS.values()) {
            AttributeDef def = set.find(attributeId);
            if (def != null) {
                return def;
            }
        }
        return null;
    }

    /**
     * Installs every ceiling that is another attribute ({@link AttributeDef#maxAttribute}) — health never above max
     * health, stamina never above max stamina, and whatever a set an author made says. Unreal leaves all of it to a
     * project's own set: the value bounded in {@code PreAttributeChange} and {@code PreAttributeBaseChange}, and pulled
     * down as its ceiling moves in {@code PostAttributeChange}. Call after every set is granted, not per set: the two
     * can arrive from different sets. A ceiling the body has not got is warned once and bounds nothing.
     *
     * <p>Besides the clamp, the value is pulled down whenever its ceiling moves (a clamp alone only runs when the value
     * itself changes), and brought under the ceiling at once on install.
     *
     * <p>The authority pulls the base down; a copy only its current. A copy's base is sent to it
     * ({@link AttributeContainer#setFromReplication}); lowering it under a predicted ceiling would stick when the
     * server never agreed, as nothing new would be sent.
     *
     * @param authority whether the bases are this container's own — the server's, or a body nobody sends anything to —
     *                  rather than sent to it
     */
    public static void installCeilings(AttributeContainer container, boolean authority) {
        for (String id : container.ids()) {
            AttributeDef def = container.def(id);
            if (def == null || !def.hasMaxAttribute()) {
                continue;
            }
            if (!container.has(def.maxAttribute())) {
                WarnOnce.warn(
                        "attribute-ceiling-" + id + "-" + def.maxAttribute(),
                        "the attribute '{}' is to stay under '{}', which this body has not got — it is under "
                                + "nothing but its own bounds",
                        id,
                        def.maxAttribute());
                continue;
            }
            pairClamp(container, id, def.maxAttribute(), authority);
            bringUnder(container, id, authority);
        }
    }

    /**
     * Turns the meta attributes a pass wrote into real changes — Unreal's
     * {@code UAttributeSet::PostGameplayEffectExecute}, where Lyra's {@code HealthSet} turns its {@code Damage} into a
     * change to {@code Health}.
     *
     * <p>Once per execution, not once per write (so not from an attribute listener): {@code damage += 10} then
     * {@code damage ×= 0.5} means 5, not 10 + 5.
     *
     * @param onDamage  what to do with the damage, or null to move {@link #HEALTH} directly
     * @param onHealing the same, upwards
     * @return whether anything was consumed — the caller uses it to tell a hit that landed from one
     *         that was entirely blocked
     */
    public static boolean consumeMeta(
            AttributeContainer container, @Nullable Consumer<Float> onDamage, @Nullable Consumer<Float> onHealing) {
        boolean any = false;
        any |= consume(container, DAMAGE, -1f, onDamage);
        any |= consume(container, HEALING, 1f, onHealing);
        return any;
    }

    /**
     * Moves health by {@code sign ×} whatever is sitting in {@code meta}, and empties it.
     *
     * <p>Emptied whether or not it moved health: a meta attribute is a scratchpad for one execution, and a leftover
     * would be applied again by the next effect to touch this body.
     */
    private static boolean consume(
            AttributeContainer container, String meta, float sign, @Nullable Consumer<Float> handler) {
        if (!container.has(meta)) {
            return false;
        }
        float amount = container.base(meta);
        if (amount == 0f) {
            return false;
        }
        container.setBase(meta, 0f);
        if (handler != null) {
            // Emptied before handing over: the handler may re-enter this layer through Minecraft's damage pipeline,
            // and a scratchpad still holding the number would be consumed twice.
            handler.accept(amount);
        } else if (container.has(HEALTH)) {
            container.setBase(HEALTH, container.base(HEALTH) + sign * amount);
        }
        return true;
    }

    /**
     * Installed again whenever attributes are granted ({@code AbilitySystemComponent.grantAttributeSet}), so it replaces
     * its own earlier listener rather than adding one per grant. A ceiling taken away again bounds nothing, as one never
     * there does.
     */
    private static void pairClamp(AttributeContainer container, String value, String ceiling, boolean authority) {
        if (!container.has(value) || !container.has(ceiling)) {
            return;
        }
        container.setClamp(
                value, (owner, def, amount) -> owner.has(ceiling) ? Math.min(amount, owner.current(ceiling)) : amount);
        CeilingFollower follower = new CeilingFollower(value, ceiling, authority);
        container.removeListener(follower);
        container.addListener(follower);
    }

    /** Pulls {@code value} down when {@code ceiling} moves. A record, so an equal one installed again replaces it. */
    private record CeilingFollower(String value, String ceiling, boolean authority)
            implements AttributeContainer.Listener {
        @Override
        public void onAttributeChanged(AttributeContainer owner, AttributeDef def, float before, float after) {
            if (def.id().equals(ceiling) && owner.has(value)) {
                bringUnder(owner, value, authority);
            }
        }
    }

    /**
     * {@code value} under its ceiling as it is now. The authority's base too, not only the current: a base left above
     * a lowered ceiling would come back when the ceiling does (doc 33 §38.4).
     */
    private static void bringUnder(AttributeContainer container, String value, boolean authority) {
        if (authority) {
            container.setBase(value, container.base(value));
        } else {
            container.recompute(value);
        }
    }
}
