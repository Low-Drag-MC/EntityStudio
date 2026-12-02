package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;

/**
 * The effects a project gets without authoring one — the incoming damage and healing effects a body with an ability
 * system runs when the author has not named an asset. Real {@link EffectDef}s rather than a special case in the bridge,
 * so an incoming hit has one shape whether it came from here or from a file.
 */
public final class BuiltInEffects {

    /** The ids the defaults answer to, so they are recognisable in a reading. */
    public static final String INCOMING_DAMAGE = "es:incoming_damage";

    public static final String INCOMING_HEALING = "es:incoming_healing";

    /**
     * What a hit or heal our own code did not make is, as an asset tag of that one application of the incoming effect
     * (a dynamic asset tag, whichever effect it is): every hit and heal on a body with an ability system is its incoming
     * effect applied, and everything that hears effects applied hears them — a Wait Gameplay Effect Applied with no
     * filter finishes on a regeneration tick. These are what it filters Minecraft's out by.
     *
     * <p>Under {@code effect.damage} and {@code effect.healing}: Minecraft's fall, lava or arrow is damage like any
     * other to a query that asks for damage — an immunity to {@code effect.damage} takes them too.
     */
    public static final GameplayTag VANILLA_DAMAGE = GameplayTag.of("effect.damage.vanilla");

    public static final GameplayTag VANILLA_HEALING = GameplayTag.of("effect.healing.vanilla");

    private static final EffectDef DAMAGE = EffectDef.builder(INCOMING_DAMAGE)
            .execution(IncomingDamageExecution.ID)
            .build();
    private static final EffectDef HEALING = EffectDef.builder(INCOMING_HEALING)
            .execution(IncomingHealingExecution.ID)
            .build();

    private BuiltInEffects() {}

    /** The hit's number, routed through the effect system and otherwise unchanged. */
    public static EffectDef incomingDamage() {
        return DAMAGE;
    }

    /** The same, upwards. */
    public static EffectDef incomingHealing() {
        return HEALING;
    }

    /**
     * Whether {@code def} can write {@code meta} at all — an execution might, and a modifier on it certainly does. A
     * question about the asset, not the result: a hit the armour stopped computes to zero correctly, while an effect
     * that could never produce a number is a mistake.
     */
    public static boolean produces(EffectDef def, String meta) {
        if (def == null) {
            return false;
        }
        if (!def.executions().isEmpty()) {
            return true;
        }
        for (EffectModifier modifier : def.modifiers()) {
            if (meta.equals(modifier.attribute().id())) {
                return true;
            }
        }
        return false;
    }
}
