package com.lowdragmc.entitystudio.core.attributes;

import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>Every attribute set this game knows about</b> — the registry {@link AttributeSetDef}s live in,
 * whether they came from Java or from an {@code es_attribute_set} asset.
 *
 * <p>Two routes in, deliberately (doc 33 §8 Q2). Java is for the ones the framework itself reasons
 * about — an execution that does damage has to know which attribute health <i>is</i> — and for an
 * add-on that wants compile-time names. The asset is for a game's own numbers, and is the answer to
 * the loudest complaint about Unreal's version, where an attribute has to be a C++ member and adding
 * one to a shipped game is a code change.
 *
 * <p>⚠️ Ids are global. Redefining one replaces it, and the last definition wins — an asset
 * deliberately overriding a built-in's bounds is a legitimate thing to want, and refusing it would
 * mean a game could never widen {@code es:health}'s ceiling.
 */
public final class AttributeSets {

    // ---- the built-in attributes the framework itself names

    /** How much of a body is left. {@code 0} is dead; the ceiling is {@link #MAX_HEALTH}. */
    public static final String HEALTH = "es:health";
    public static final String MAX_HEALTH = "es:max_health";
    public static final String STAMINA = "es:stamina";
    public static final String MAX_STAMINA = "es:max_stamina";
    /** Blocks per second. What a mover reads when a buff is meant to make something faster. */
    public static final String MOVE_SPEED = "es:move_speed";
    /** The attacker's side of a damage execution. */
    public static final String ATTACK_POWER = "es:attack_power";
    /** The victim's side of it. */
    public static final String ARMOR = "es:armor";
    /**
     * How well the armour holds up against a <b>big</b> hit — Minecraft's second armour number, and
     * the reason a diamond set is not simply "more iron". Without it, dialling Minecraft's armour
     * down ({@link com.lowdragmc.entitystudio.core.ability.VanillaRule#ARMOR}) would replace half of
     * it and silently drop the other half.
     */
    public static final String ARMOR_TOUGHNESS = "es:armor_toughness";
    /** 0 = knocked back as normal, 1 = not moved at all. Minecraft's range, so the bridge is 1:1. */
    public static final String KNOCKBACK_RESISTANCE = "es:knockback_resistance";
    /** Attacks per second. Minecraft's own unit for this one. */
    public static final String ATTACK_SPEED = "es:attack_speed";

    /**
     * ⚠️⚠️ <b>Meta.</b> How much damage is being dealt <i>right now</i>, inside one execution —
     * never stored, never sent, never modifiable by a lasting effect. An execution writes it and the
     * set's own rule turns it into a real change to {@link #HEALTH}. It exists so that "how much
     * damage" can be computed by the same modifier machinery as everything else while never being a
     * number anything can carry around.
     */
    public static final String DAMAGE = "es:damage";
    /** The same, healing. */
    public static final String HEALING = "es:healing";
    /**
     * ⚠️⚠️ <b>Meta.</b> How far this hit shoves, in Minecraft's own knockback units (its melee is
     * {@code 0.4}).
     *
     * <p>⚠️⚠️⚠️ <b>Writing it replaces Minecraft's, it does not add to it.</b> {@code LivingEntity.hurt}
     * applies {@code 0.4} of its own to every hit that is not {@code NO_KNOCKBACK} — so an effect
     * that merely <i>added</i> some would give a "gentle shove" that was stronger than vanilla's,
     * and there would be no number at all that means "do not shove". Saying what the knockback is
     * replaces whatever the game was going to do: say nothing and vanilla's stands, say {@code 0}
     * and the hit does not move them, say {@code 1.2} and it is exactly 1.2.
     *
     * <p>⚠️ Minecraft's {@code KNOCKBACK_RESISTANCE} and our {@code es:vanilla_knockback} dial still
     * apply on top, because they belong to the <b>body being shoved</b> rather than to the hit.
     */
    public static final String KNOCKBACK = "es:knockback";

    /** The set every living thing has. */
    public static final String VITALS = "es:vitals";
    /** The set anything that fights has. */
    public static final String COMBAT = "es:combat";
    /**
     * <b>How much of each of Minecraft's own behaviours applies to this body</b> — see
     * {@link com.lowdragmc.entitystudio.core.ability.VanillaRule}, which is where the whole of that
     * idea is documented.
     *
     * <p>⚠️ Granted by default, and that costs nothing: every one of them defaults to "exactly as
     * Minecraft does it", so a body that has an ability system and says nothing behaves like a body
     * that has none. What it buys is that an effect can move any of them without the author having
     * to have predicted, when they built the prefab, that they would one day want a brittle debuff.
     */
    public static final String VANILLA =
            com.lowdragmc.entitystudio.core.ability.VanillaRule.SET;

    private static final Map<String, AttributeSetDef> DEFS = new ConcurrentHashMap<>();

    static {
        define(AttributeSetDef.of(VITALS,
                AttributeDef.of(MAX_HEALTH, 20f, 1f, Float.POSITIVE_INFINITY),
                // ⚠️ The ceiling is max health, an attribute — see installCeilings. The constant floor is
                // still here, because "health is never negative" must not depend on the other one being there.
                AttributeDef.atLeast(HEALTH, 20f, 0f).withMaxAttribute(MAX_HEALTH),
                AttributeDef.of(MAX_STAMINA, 20f, 1f, Float.POSITIVE_INFINITY),
                AttributeDef.atLeast(STAMINA, 20f, 0f).withMaxAttribute(MAX_STAMINA)));
        define(AttributeSetDef.of(COMBAT,
                AttributeDef.atLeast(ATTACK_POWER, 1f, 0f),
                AttributeDef.atLeast(ARMOR, 0f, 0f),
                AttributeDef.atLeast(ARMOR_TOUGHNESS, 0f, 0f),
                // ⚠️ Bounded at one because that is what the number means — "all of it" — and not
                // because Minecraft's attribute happens to stop there.
                AttributeDef.of(KNOCKBACK_RESISTANCE, 0f, 0f, 1f),
                AttributeDef.atLeast(ATTACK_SPEED, 4f, 0f),
                AttributeDef.atLeast(MOVE_SPEED, 4.3f, 0f),
                AttributeDef.meta(DAMAGE),
                AttributeDef.meta(HEALING),
                AttributeDef.meta(KNOCKBACK)));
        define(AttributeSetDef.of(VANILLA, VanillaRule.defs().toArray(AttributeDef[]::new)));
    }

    private AttributeSets() {
    }

    /** Registers a set, replacing any earlier one with the same id. */
    public static AttributeSetDef define(AttributeSetDef set) {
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
     * Every registered set's <b>id</b>, for the picker on the field that grants them.
     *
     * <p>⚠️ This did not exist until an ability system's {@code attributeSets} field got a picker,
     * and its absence was the whole of the problem: {@link #allAttributeIds} listed the attributes
     * for the effect editor, so the one list nobody could get was the one the granting field needs.
     * An author had to know {@code es:vitals} by heart or read the source.
     */
    public static List<String> allSetIds() {
        return List.copyOf(DEFS.keySet());
    }

    /** Whether a set is registered from Java, as opposed to being an asset. */
    public static boolean has(String id) {
        return id != null && DEFS.containsKey(id.toLowerCase(Locale.ROOT));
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
     * <p>⚠️ First match wins if two sets disagree about the same id. They should not — the id is the
     * identity — but an asset that redeclares a built-in with different bounds is exactly the
     * override this registry allows, and the container an owner actually has is the authority.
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
     * project's own set: the value bounded in {@code PreAttributeChange} and {@code PreAttributeBaseChange}
     * ({@code AttributeSet.h:213-231}), and pulled down as its ceiling moves in {@code PostAttributeChange}
     * ({@code AttributeSet.h:223}). After every set is granted, not per set: the two can arrive from different sets. A
     * ceiling the body has not got is said once and bounds nothing.
     *
     * <p>⚠️ And the other half, which is easy to leave out: when max health <b>moves</b>, health has
     * to be pulled down with it. A clamp alone only runs when health itself changes, so a character
     * whose max health buff expires would keep the health the buff let it reach until the next time
     * anything touched it. And what it starts at is brought under the ceiling at once — a set that starts mana above
     * max mana does not keep it there until something touches it.
     *
     * <p>⚠️⚠️ <b>The authority pulls the base down; a copy, only its current.</b> The base is the authority's — a copy
     * is sent what it came to ({@link AttributeContainer#setBaseFromReplication}). A copy that lowered its own base under
     * a max health its prediction lowered would keep the lower base when the server never agreed, as nothing new would
     * be sent.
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
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("attribute-ceiling-" + id + "-" + def.maxAttribute(),
                        "the attribute '{}' is to stay under '{}', which this body has not got — it is under "
                                + "nothing but its own bounds", id, def.maxAttribute());
                continue;
            }
            pairClamp(container, id, def.maxAttribute(), authority);
            bringUnder(container, id, authority);
        }
    }

    /**
     * <b>Turns the meta attributes a pass wrote into real changes</b> — Unreal's
     * {@code UAttributeSet::PostGameplayEffectExecute}, which is where Lyra's {@code HealthSet}
     * turns its {@code Damage} into a change to {@code Health}.
     *
     * <p>⚠️⚠️ <b>This is the rule this file's own javadoc has claimed since M1 and did not have.</b>
     * {@link #DAMAGE} and {@link #HEALING} were declared, granted and documented as "an execution
     * writes it and the set's own rule turns it into a real change to health" — and nothing, in the
     * whole project, ever read either of them. An effect that wrote damage changed nothing at all.
     *
     * <p>⚠️⚠️⚠️ <b>Once per execution, not once per write.</b> Hanging this off an attribute
     * listener is the obvious implementation and it is wrong: an execution that emits
     * {@code damage += 10} and then {@code damage ×= 0.5} means 5, while consuming on each write
     * means 10 and then 5 — <b>15</b>. Unreal consumes in {@code PostGameplayEffectExecute}, after
     * the whole spec has executed, for exactly this reason.
     *
     * @return whether anything was consumed — the caller uses it to tell a hit that landed from one
     *         that was entirely blocked
     */
    public static boolean consumeMeta(AttributeContainer container) {
        return consumeMeta(container, null, null);
    }

    /**
     * @param onDamage  what to do with the damage, or null to move {@link #HEALTH} directly
     * @param onHealing the same, upwards
     */
    public static boolean consumeMeta(AttributeContainer container,
                                      @Nullable java.util.function.Consumer<Float> onDamage,
                                      @Nullable java.util.function.Consumer<Float> onHealing) {
        boolean any = false;
        any |= consume(container, DAMAGE, -1f, onDamage);
        any |= consume(container, HEALING, 1f, onHealing);
        return any;
    }

    /**
     * <b>Takes the knockback scratchpad, whatever it says</b>, and empties it.
     *
     * <p>⚠️⚠️⚠️ <b>Not part of {@link #consumeMeta}, and not because it is different in kind.</b>
     * The other two are consumed when they are <i>non-zero</i>, which is right for them: nobody
     * writes "deal zero damage" and means it. For a shove, <b>zero is the whole point</b> — "this
     * stab plants them" is a thing an author must be able to say, and it is indistinguishable from
     * "said nothing" by looking at the number. So the caller, which can see whether the effect
     * mentioned it at all, decides; this only does the taking.
     *
     * @return what was written, never negative
     */
    public static float takeKnockback(AttributeContainer container) {
        if (!container.has(KNOCKBACK)) {
            return 0f;
        }
        float shove = container.base(KNOCKBACK);
        container.setBase(KNOCKBACK, 0f);
        return Math.max(0f, shove);
    }

    /**
     * Moves health by {@code sign ×} whatever is sitting in {@code meta}, and empties it.
     *
     * <p>⚠️ Emptied whether or not it moved health: a meta attribute is a scratchpad for <b>one</b>
     * execution, so a leftover would be added again by the next effect to touch this body — a
     * poison tick silently carrying the last sword hit's damage.
     */
    private static boolean consume(AttributeContainer container, String meta, float sign,
                                   @Nullable java.util.function.Consumer<Float> handler) {
        if (!container.has(meta)) {
            return false;
        }
        float amount = container.base(meta);
        if (amount == 0f) {
            return false;
        }
        container.setBase(meta, 0f);
        if (handler != null) {
            // ⚠️ Emptied FIRST, then handed over. The handler may route the number through
            // Minecraft's own damage pipeline, which can re-enter this layer; a scratchpad still
            // holding the number at that moment would be consumed twice.
            handler.accept(amount);
        } else if (container.has(HEALTH)) {
            container.setBase(HEALTH, container.base(HEALTH) + sign * amount);
        }
        return true;
    }

    private static void pairClamp(AttributeContainer container, String value, String ceiling, boolean authority) {
        if (!container.has(value) || !container.has(ceiling)) {
            return;
        }
        container.setClamp(value, (owner, def, amount) -> Math.min(amount, owner.current(ceiling)));
        container.addListener((owner, def, before, after) -> {
            if (def.id().equals(ceiling)) {
                bringUnder(owner, value, authority);
            }
        });
    }

    /**
     * {@code value} under its ceiling as it is now. ⚠️ The authority's base too, not only the current: a base left above
     * a ceiling that came down would come back with the ceiling — max health lost to a debuff and given back would give
     * the health back with it. Ours to say: the engine bounds nothing (doc 33 §38.4).
     */
    private static void bringUnder(AttributeContainer container, String value, boolean authority) {
        if (authority) {
            container.setBase(value, container.base(value));
        } else {
            container.recompute(value);
        }
    }
}
