package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import java.util.List;

/**
 * The hit is worth what it arrived as — the identity, and the default of an ability system's Incoming Damage Effect,
 * which every hit on the body runs through. What it changes is which system the hit belongs to: a zombie's punch becomes
 * a gameplay effect like any other, with its tags, conditional effects and cues.
 *
 * <p>Not armour-aware: the incoming effect runs after Minecraft's armour, resistance and enchantments have reduced the
 * hit, so taking {@code es:armor} off here would count it twice.
 */
public final class IncomingDamageExecution implements Executions.Execution {

    public static final String ID = "es:incoming_damage_execution";

    @Override
    public List<EffectParameter> parameters() {
        return List.of(EffectParameter.of(DamageExecution.DAMAGE_CALLER));
    }

    @Override
    public List<String> transientNames() {
        return List.of(DamageExecution.MULTIPLIER);
    }

    @Override
    public void run(ExecutionContext context, ExecutionOutput output) {
        float raw = context.setByCaller(DamageExecution.DAMAGE_CALLER, 0f);
        float dealt = Math.max(0f, raw * context.transientValue(DamageExecution.MULTIPLIER, 1f));
        output.add(AttributeSets.DAMAGE, dealt);
        if (dealt <= 0f) {
            output.setTriggerConditionalEffects(false);
        }
    }
}
