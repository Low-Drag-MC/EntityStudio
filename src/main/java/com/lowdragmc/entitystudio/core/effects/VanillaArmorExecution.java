package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import java.util.List;

/**
 * Minecraft's own armour curve, computed from our attributes — for a body whose {@code es:vanilla_armor} is 0: one that
 * has turned Minecraft's armour step off and wants the same curve in its formula instead. On any other body Minecraft
 * reduces every hit by this curve already, after the formula, and the armour would count twice.
 *
 * <pre>
 *   f     = 2 + toughness / 4
 *   ratio = clamp(armour − damage / f, armour × 0.2, 20) / 25
 *   dealt = damage × (1 − ratio)
 * </pre>
 *
 * <p>Transcribed from {@code CombatRules.getDamageAfterAbsorb} (1.21.1) with the constants it names
 * — {@code MAX_ARMOR 20}, {@code ARMOR_PROTECTION_DIVIDER 25}, {@code BASE_ARMOR_TOUGHNESS 2},
 * {@code MIN_ARMOR_RATIO 0.2}.
 *
 * <p>{@code es:armor} is the body's whole armour — what it wears included — so this reads the same number Minecraft's
 * own step would have.
 *
 * <p>Not reproduced: the weapon-item hook vanilla runs on the armour ratio
 * ({@code EnchantmentHelper.modifyArmorEffectiveness} — armour-piercing enchantments), which needs a level, an item and
 * the enchantment registry, none of which belong in {@code core} ({@code ENCHANTMENT_PROTECTION} is its own switch).
 */
public final class VanillaArmorExecution implements Executions.Execution {

    public static final String ID = "es:vanilla_armor_execution";

    /** {@code CombatRules.MAX_ARMOR}. */
    private static final float MAX_ARMOR = 20f;
    /** {@code CombatRules.ARMOR_PROTECTION_DIVIDER}. */
    private static final float PROTECTION_DIVIDER = 25f;
    /** {@code CombatRules.BASE_ARMOR_TOUGHNESS}. */
    private static final float BASE_TOUGHNESS = 2f;
    /** {@code CombatRules.MIN_ARMOR_RATIO} — heavy armour always keeps a fifth of its value. */
    private static final float MIN_ARMOR_RATIO = 0.2f;

    @Override
    public List<EffectParameter> parameters() {
        return List.of(new EffectParameter(DamageExecution.DAMAGE_CALLER, null, "es.parameter.missing.attack_power"));
    }

    @Override
    public List<String> transientNames() {
        return List.of(DamageExecution.MULTIPLIER);
    }

    @Override
    public void run(ExecutionContext context, ExecutionOutput output) {
        float raw =
                context.setByCaller(DamageExecution.DAMAGE_CALLER, context.captureSource(AttributeSets.ATTACK_POWER));
        float multiplier = context.transientValue(DamageExecution.MULTIPLIER, 1f);
        float damage = raw * multiplier;

        float dealt = afterArmor(
                damage,
                context.captureTarget(AttributeSets.ARMOR),
                context.captureTarget(AttributeSets.ARMOR_TOUGHNESS));
        output.add(AttributeSets.DAMAGE, dealt);
        if (dealt <= 0f) {
            output.setTriggerConditionalEffects(false);
        }
    }

    /** The curve on its own, so a test can check it against Minecraft's numbers directly. */
    public static float afterArmor(float damage, float armour, float toughness) {
        if (damage <= 0f) {
            return 0f;
        }
        float divisor = BASE_TOUGHNESS + toughness / 4f;
        float effective = clamp(armour - damage / divisor, armour * MIN_ARMOR_RATIO, MAX_ARMOR);
        return damage * (1f - effective / PROTECTION_DIVIDER);
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : Math.min(value, max);
    }
}
