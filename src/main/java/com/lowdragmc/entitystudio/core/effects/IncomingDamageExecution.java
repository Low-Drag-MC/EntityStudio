package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import java.util.List;

/**
 * The hit is worth what Minecraft said it was worth — the identity, and the default an incoming hit runs through once
 * {@code INCOMING_DAMAGE} is taken over. What it changes is which system the hit belongs to: a zombie's punch becomes a
 * gameplay effect like any other, with its tags, conditional effects and cues.
 *
 * <p>Deliberately not armour-aware: taking the number over and taking armour over are two switches, and an identity
 * that subtracted {@code es:armor} would reduce twice for everyone who left Minecraft's armour on. With {@code ARMOR}
 * taken over too, use {@link VanillaArmorExecution} (Minecraft's curve) or {@link DamageExecution} (the flat one).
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
