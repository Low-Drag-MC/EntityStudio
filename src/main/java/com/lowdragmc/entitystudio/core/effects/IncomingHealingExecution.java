package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;

/**
 * <b>The heal is worth what Minecraft said it was worth</b> — {@link IncomingDamageExecution}'s twin,
 * and the default an incoming heal runs through once {@code HEALING} is taken over.
 *
 * <p>⚠️ The two are separate executions rather than one with a sign, because they read and write
 * different scratchpads and an author replacing one should not have to think about the other. A
 * regeneration curve and an armour curve have nothing to say to each other.
 */
public final class IncomingHealingExecution implements Executions.Execution {

    public static final String ID = "es:incoming_healing_execution";

    /** The Set By Caller tag the caller — Minecraft, through the bridge — passes the amount under. */
    public static final GameplayTag HEALING_CALLER = GameplayTag.of("healing");

    @Override
    public void run(ExecutionContext context, ExecutionOutput output) {
        output.add(AttributeSets.HEALING, Math.max(0f, context.setByCaller(HEALING_CALLER, 0f)));
    }
}
