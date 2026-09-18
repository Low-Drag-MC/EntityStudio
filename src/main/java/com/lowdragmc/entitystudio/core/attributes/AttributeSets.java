package com.lowdragmc.entitystudio.core.attributes;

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
     * ⚠️⚠️ <b>Meta.</b> How much damage is being dealt <i>right now</i>, inside one execution —
     * never stored, never sent, never modifiable by a lasting effect. An execution writes it and the
     * set's own rule turns it into a real change to {@link #HEALTH}. It exists so that "how much
     * damage" can be computed by the same modifier machinery as everything else while never being a
     * number anything can carry around.
     */
    public static final String DAMAGE = "es:damage";
    /** The same, healing. */
    public static final String HEALING = "es:healing";

    /** The set every living thing has. */
    public static final String VITALS = "es:vitals";
    /** The set anything that fights has. */
    public static final String COMBAT = "es:combat";

    private static final Map<String, AttributeSetDef> DEFS = new ConcurrentHashMap<>();

    static {
        define(AttributeSetDef.of(VITALS,
                AttributeDef.of(MAX_HEALTH, 20f, 1f, Float.POSITIVE_INFINITY),
                // ⚠️ The ceiling is max health, which a constant bound cannot say — see the clamp
                // installed by installVitalsClamps. The constant floor is still here, because
                // "health is never negative" must not depend on anyone remembering the hook.
                AttributeDef.atLeast(HEALTH, 20f, 0f),
                AttributeDef.of(MAX_STAMINA, 20f, 1f, Float.POSITIVE_INFINITY),
                AttributeDef.atLeast(STAMINA, 20f, 0f)));
        define(AttributeSetDef.of(COMBAT,
                AttributeDef.atLeast(ATTACK_POWER, 1f, 0f),
                AttributeDef.atLeast(ARMOR, 0f, 0f),
                AttributeDef.atLeast(MOVE_SPEED, 4.3f, 0f),
                AttributeDef.meta(DAMAGE),
                AttributeDef.meta(HEALING)));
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
     * Installs the bounds the built-in vitals need and no constant can express: health never above
     * max health, stamina never above max stamina.
     *
     * <p>⚠️ And the other half, which is easy to leave out: when max health <b>moves</b>, health has
     * to be pulled down with it. A clamp alone only runs when health itself changes, so a character
     * whose max health buff expires would keep the health the buff let it reach until the next time
     * anything touched it.
     */
    public static void installVitalsClamps(AttributeContainer container) {
        pairClamp(container, HEALTH, MAX_HEALTH);
        pairClamp(container, STAMINA, MAX_STAMINA);
    }

    private static void pairClamp(AttributeContainer container, String value, String ceiling) {
        if (!container.has(value) || !container.has(ceiling)) {
            return;
        }
        container.setClamp(value, (owner, def, amount) -> Math.min(amount, owner.current(ceiling)));
        container.addListener((owner, def, before, after) -> {
            if (def.id().equals(ceiling)) {
                owner.recompute(value);
            }
        });
    }
}
