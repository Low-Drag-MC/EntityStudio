package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.List;

/**
 * The heal is worth what Minecraft said it was worth — {@link IncomingDamageExecution}'s twin, and the default an
 * incoming heal runs through once {@code HEALING} is taken over. Separate rather than one with a sign: they write
 * different meta attributes, and an author replacing one need not think about the other.
 */
public final class IncomingHealingExecution implements Executions.Execution {

    public static final String ID = "es:incoming_healing_execution";

    /** The Set By Caller tag the caller — Minecraft, through the bridge — passes the amount under. */
    public static final GameplayTag HEALING_CALLER = GameplayTag.of("data.healing");

    @Override
    public List<EffectParameter> parameters() {
        return List.of(EffectParameter.of(HEALING_CALLER));
    }

    @Override
    public void run(ExecutionContext context, ExecutionOutput output) {
        output.add(AttributeSets.HEALING, Math.max(0f, context.setByCaller(HEALING_CALLER, 0f)));
    }
}
