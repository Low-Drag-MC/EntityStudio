package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;

/**
 * <b>The damage formula that ships</b> — the one execution a project gets without writing one.
 *
 * <pre>
 *   dealt = max(0, raw × multiplier − armour)
 * </pre>
 *
 * <ul>
 *   <li><b>raw</b> — what the ability set under the tag {@code damage} ({@link #DAMAGE_CALLER}), or, if it set nothing,
 *       the attacker's {@link AttributeSets#ATTACK_POWER} <b>as it was when the spec was made</b>.
 *       Snapshotted, because a hit is as strong as the swing that threw it: a buff that expires
 *       while the arrow is in the air must not weaken the arrow.</li>
 *   <li><b>multiplier</b> — a transient ({@value #MULTIPLIER}), which is how a head shot, a crit or
 *       a combo finisher gets its ×2 without every one of them needing its own effect asset. Unset
 *       means 1.</li>
 *   <li><b>armour</b> — the victim's {@link AttributeSets#ARMOR}, read live, so a shield raised
 *       between the swing and the landing counts.</li>
 * </ul>
 *
 * <p>⚠️ The output is {@link AttributeSets#DAMAGE}, a <b>meta</b> attribute, not health — see
 * {@link AttributeSets#consumeMeta}. The indirection is what lets "how much damage" and "what
 * damage does to this body" be two separate decisions: a body with a shield attribute, or one that
 * takes damage to armour first, changes the second without touching this formula.
 *
 * <p>⚠️⚠️ <b>Fully blocked is not a hit.</b> Armour at or above the raw damage produces 0 and turns
 * the row's {@linkplain ConditionalEffect conditional effects} off — otherwise "and also set them
 * on fire" would fire off a hit that did nothing, which is the bug that makes players say the
 * armour is not working.
 *
 * <p>⚠️ Lyra's {@code LyraDamageExecution} is the shape this follows (doc 33 §4.3), and <b>Lyra is
 * not installed on this machine</b> — the formula above is ours and the citation is from
 * documentation, not from source anybody here has read.
 */
public final class DamageExecution implements Executions.Execution {

    public static final String ID = "es:damage_execution";

    /** The Set By Caller tag an ability passes the number under when it works the damage out itself. */
    public static final GameplayTag DAMAGE_CALLER = GameplayTag.of("damage");
    /** The transient a part multiplier, crit or finisher sets. */
    public static final String MULTIPLIER = "multiplier";

    @Override
    public void run(ExecutionContext context, ExecutionOutput output) {
        float raw = context.setByCaller(DAMAGE_CALLER,
                context.captureSource(AttributeSets.ATTACK_POWER));
        float multiplier = context.transientValue(MULTIPLIER, 1f);
        float armour = context.captureTarget(AttributeSets.ARMOR);

        float dealt = Math.max(0f, raw * multiplier - armour);
        output.add(AttributeSets.DAMAGE, dealt);
        if (dealt <= 0f) {
            output.setTriggerConditionalEffects(false);
        }
    }
}
