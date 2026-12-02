package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.List;

/**
 * The damage formula that ships — the one execution a project gets without writing one.
 *
 * <pre>
 *   dealt = max(0, raw × multiplier)
 * </pre>
 *
 * <ul>
 *   <li>raw — what the ability set under the tag {@code data.damage} ({@link #DAMAGE_CALLER}), or else the attacker's
 *       {@link AttributeSets#ATTACK_POWER} as it was when the spec was made: a hit is as strong as the swing that
 *       threw it.</li>
 *   <li>multiplier — a transient ({@value #MULTIPLIER}) a head shot, a crit or a finisher sets. Unset means 1.</li>
 * </ul>
 *
 * <p>No armour here: the number is what the hit is worth before the victim's defences, and Minecraft's own armour,
 * resistance and enchantments reduce it afterwards, once, as they reduce every other blow — a sword's, an arrow's, a
 * script's. A formula that took armour off as well would count it twice.
 *
 * <p>The output is {@link AttributeSets#DAMAGE}, a meta attribute, not health — see {@link AttributeSets#consumeMeta}.
 * Nothing at all is not a hit: 0 turns the row's {@linkplain ConditionalEffect conditional effects} off.
 *
 * <p>The shape follows Lyra's {@code LyraDamageExecution} (doc 33 §4.3), cited from documentation — Lyra's source is
 * not installed here.
 */
public final class DamageExecution implements Executions.Execution {

    public static final String ID = "es:damage_execution";

    /** The Set By Caller tag an ability passes the number under when it works the damage out itself. */
    public static final GameplayTag DAMAGE_CALLER = GameplayTag.of("data.damage");
    /** The transient a part multiplier, crit or finisher sets. */
    public static final String MULTIPLIER = "multiplier";

    @Override
    public List<EffectParameter> parameters() {
        return List.of(new EffectParameter(DAMAGE_CALLER, null, "es.parameter.missing.attack_power"));
    }

    @Override
    public List<String> transientNames() {
        return List.of(MULTIPLIER);
    }

    @Override
    public void run(ExecutionContext context, ExecutionOutput output) {
        float raw = context.setByCaller(DAMAGE_CALLER, context.captureSource(AttributeSets.ATTACK_POWER));
        float multiplier = context.transientValue(MULTIPLIER, 1f);

        float dealt = Math.max(0f, raw * multiplier);
        output.add(AttributeSets.DAMAGE, dealt);
        if (dealt <= 0f) {
            output.setTriggerConditionalEffects(false);
        }
    }
}
