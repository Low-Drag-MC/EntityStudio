package com.lowdragmc.entitystudio.core.attributes;

import com.mojang.serialization.Codec;

import java.util.Locale;

/**
 * <b>How a modifier combines with the others on the same attribute</b> — Unreal's
 * {@code EGameplayModOp} ({@code GameplayEffectTypes.h:112-149}).
 *
 * <p>There are <b>six</b>, not the four the older documentation describes; {@code MultiplyCompound}
 * and {@code AddFinal} arrived later and the old names ({@code Additive}, {@code Multiplicitive},
 * {@code Division}) are still what the engine's own comments say.
 *
 * <p>⚠️⚠️ <b>Same-op modifiers add, they do not compose</b> — except {@link #MULTIPLY_COMPOUND},
 * which is the one that composes, and which exists because the other one does not. Two +50% speed
 * buffs give ×2.0, not ×2.25; Unreal's README puts it as "10% + 30% is 40%, not 43%". An author who
 * wants the compounding answer asks for it by name. This is the single most surprising thing about
 * the whole layer and it is a deliberate design, not an accident of the formula.
 *
 * <p>⚠️ Persisted by <b>name</b>, not by ordinal. Unreal's values are wire format and it is stuck
 * with {@code Override = 3} sitting between two multiplies — its own header says
 * {@code "!!! Override is 3 !!!"} because the enum was reordered after assets had been saved. A
 * name costs a few bytes and cannot be reordered into a different meaning.
 */
public enum ModOp {

    /** {@code base + Σ} — the plain one. Unreal's {@code AddBase}, formerly {@code Additive}. */
    ADD_BASE,
    /** {@code × Σ(1 + m)} — several of these add their fractions before multiplying. Unreal's {@code MultiplyAdditive}. */
    MULTIPLY_ADDITIVE,
    /** {@code ÷ Σ(1 + m)}. ⚠️ A divisor that lands on zero is replaced by 1 and warned about, as Unreal does. */
    DIVIDE_ADDITIVE,
    /** Wins outright: the first qualifying override short-circuits the whole evaluation. */
    OVERRIDE,
    /** {@code × Π(1 + m)} — these compose with each other, which the additive multiply does not. */
    MULTIPLY_COMPOUND,
    /** {@code + Σ}, but after every multiply — a flat bonus no percentage can scale. Unreal's {@code AddFinal}. */
    ADD_FINAL;

    public static final Codec<ModOp> CODEC = Codec.STRING.xmap(ModOp::byName, ModOp::name);

    /**
     * The op with this name, or {@link #ADD_BASE} for anything unknown.
     *
     * <p>⚠️ Unknown reads as the plain add rather than throwing, for the reason an unregistered tag
     * still counts: a file written by a build that had an op this one does not must keep the rest of
     * its modifier, and a modifier that adds is the least surprising thing to degrade to.
     */
    public static ModOp byName(String name) {
        if (name != null) {
            for (ModOp op : values()) {
                if (op.name().equalsIgnoreCase(name)) {
                    return op;
                }
            }
        }
        return ADD_BASE;
    }

    /** The lower-case name, for a lang key or a log line. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * What an empty pile of this op evaluates to, and the amount each modifier has subtracted from
     * it before being summed — Unreal's {@code GetModifierBiasByModifierOp}
     * ({@code GameplayEffectTypes.cpp:123}), whose table is {@code {0, 1, 1, 0, 0, 0}}.
     *
     * <p>The sum is {@code bias + Σ(magnitude − bias)}, which is why a modifier's magnitude is the
     * <i>multiplier</i> ({@code 1.5}) and not the fraction ({@code 0.5}): two of them give
     * {@code 1 + 0.5 + 0.5 = 2.0}, the {@code 50% + 50% = ×2.0} rule.
     *
     * <p>⚠️⚠️ <b>{@link #MULTIPLY_COMPOUND}'s bias is 0, not 1</b>, even though it is a multiply.
     * It never goes through that sum — it is a plain {@code Π magnitude} — so the table gives it the
     * add's bias. It still matters: stack count is applied as {@code bias + (magnitude − bias) ^ n}
     * for it and {@code bias + (magnitude − bias) × n} for every other op but {@link #OVERRIDE}
     * ({@code ComputeStackedModifierMagnitude}, {@code :129-154}), so a 1 here would make a stacked
     * compound multiply come out wrong.
     */
    public float bias() {
        return switch (this) {
            case MULTIPLY_ADDITIVE, DIVIDE_ADDITIVE -> 1f;
            default -> 0f;
        };
    }
}
