package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;

/**
 * <b>The hit is worth what Minecraft said it was worth</b> — the identity, and the default an
 * incoming hit runs through once {@code INCOMING_DAMAGE} is taken over.
 *
 * <p>It looks like it does nothing, and the number it produces is indeed the number it was given.
 * What it changes is <b>which system the hit belongs to</b>: from here on a zombie's punch is a
 * gameplay effect like any other, so the effect's tags are granted, its conditional effects fire,
 * its cues play, and an author who wants to change the arithmetic has one row to edit instead of a
 * mixin to write.
 *
 * <p>⚠️ Deliberately <b>not</b> armour-aware. Taking the number over and taking armour over are two
 * switches, and the common case of ticking only the first is "route my hits through the effect
 * system, leave the balance alone". An identity that quietly subtracted {@code es:armor} would
 * reduce twice for everyone who left Minecraft's armour on.
 *
 * <p>⇒ If you turn {@code ARMOR} on as well, put something in its place: {@link VanillaArmorExecution}
 * is Minecraft's own curve driven by our numbers, and {@link DamageExecution} is the flat one.
 */
public final class IncomingDamageExecution implements Executions.Execution {

    public static final String ID = "es:incoming_damage_execution";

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
