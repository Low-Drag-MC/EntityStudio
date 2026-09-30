package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;

/**
 * <b>The effects a project gets without authoring one</b> — the defaults the vanilla takeover uses
 * when the author has not named an asset.
 *
 * <p>⚠️ Real {@link EffectDef}s rather than a special case in the bridge, so that "what happens to
 * an incoming hit" has exactly one shape whether it came from here or from a file. The built-in one
 * shows up in the debugger, carries tags, can bring conditional effects along — everything an
 * authored one can do, because it <i>is</i> one.
 */
public final class BuiltInEffects {

    /** The ids the defaults answer to, so they are recognisable in a reading. */
    public static final String INCOMING_DAMAGE = "es:incoming_damage";
    public static final String INCOMING_HEALING = "es:incoming_healing";

    /**
     * What the two <b>are</b>, as asset tags: every one of Minecraft's own hits and heals on a body with an ability
     * system is one of these applied, and everything that hears effects applied hears them — a Wait Gameplay Effect
     * Applied with no filter finishes on a regeneration tick. These are what it filters them out by.
     */
    public static final GameplayTag VANILLA_DAMAGE = GameplayTag.of("effect.vanilla.damage");
    public static final GameplayTag VANILLA_HEALING = GameplayTag.of("effect.vanilla.healing");

    private static final EffectDef DAMAGE = EffectDef.builder(INCOMING_DAMAGE)
            .execution(IncomingDamageExecution.ID)
            .component(new EffectComponents.AssetTags(GameplayTagContainer.of(VANILLA_DAMAGE)))
            .build();
    private static final EffectDef HEALING = EffectDef.builder(INCOMING_HEALING)
            .execution(IncomingHealingExecution.ID)
            .component(new EffectComponents.AssetTags(GameplayTagContainer.of(VANILLA_HEALING)))
            .build();

    private BuiltInEffects() {
    }

    /** Minecraft's number, routed through the effect system and otherwise unchanged. */
    public static EffectDef incomingDamage() {
        return DAMAGE;
    }

    /** The same, upwards. */
    public static EffectDef incomingHealing() {
        return HEALING;
    }

    /**
     * Whether {@code def} can write {@code meta} at all — an execution might, and a modifier on it
     * certainly does.
     *
     * <p>⚠️ Deliberately a question about the <b>asset</b> and not about the result of running it.
     * A hit that computes to zero because the armour stopped it is a correct answer; an effect that
     * could never have produced a number is a mistake, and the two must not be confused — which
     * they would be by anything that only watched the output.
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
