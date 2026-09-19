package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What a calculation hands back</b> — Unreal's {@code FGameplayEffectCustomExecutionOutput}
 * ({@code GameplayEffectExecutionCalculation.h:201}).
 *
 * <p>An execution does not change anything itself; it <b>asks</b> for changes, and the engine makes
 * them by the same path an ordinary modifier takes. That is what keeps clamps, listeners and
 * replication in one place.
 */
public final class ExecutionOutput {

    /** One asked-for change — Unreal's {@code FGameplayModifierEvaluatedData}. */
    public record Modifier(AttributeRef attribute, ModOp op, float magnitude) {
        public Modifier {
            attribute = attribute == null ? AttributeRef.EMPTY : attribute;
            op = op == null ? ModOp.ADD_BASE : op;
        }
    }

    private final List<Modifier> modifiers = new ArrayList<>();
    private boolean triggerConditionalEffects = true;
    private boolean stackCountHandledManually;

    /** Asks for one change. */
    public ExecutionOutput addOutputModifier(String attributeId, ModOp op, float magnitude) {
        modifiers.add(new Modifier(AttributeRef.of(attributeId), op, magnitude));
        return this;
    }

    /** The commonest one: move an attribute's base by this much. */
    public ExecutionOutput add(String attributeId, float magnitude) {
        return addOutputModifier(attributeId, ModOp.ADD_BASE, magnitude);
    }

    public List<Modifier> modifiers() {
        return modifiers;
    }

    /**
     * Whether this execution's {@linkplain ConditionalEffect conditional effects} should follow.
     *
     * <p>⚠️ Defaults to <b>true</b>, as Unreal's does: an execution that ran without objecting is
     * an execution that succeeded. A damage calculation that decided the hit was fully blocked calls
     * this with {@code false} so that "and also set them on fire" does not happen off a hit that did
     * nothing.
     */
    public ExecutionOutput setTriggerConditionalEffects(boolean trigger) {
        this.triggerConditionalEffects = trigger;
        return this;
    }

    public boolean shouldTriggerConditionalEffects() {
        return triggerConditionalEffects;
    }

    /**
     * Says the calculation has already accounted for the stack count, so the engine must not scale
     * the output again — {@code IsStackCountHandledManually} ({@code GameplayEffect.cpp:3291}).
     *
     * <p>⚠️ The one that needs this is any non-linear formula. Three stacks of a flat +2 is +6 and
     * scaling afterwards is right; three stacks of "the higher of two numbers" is not three times
     * anything, and the engine scaling it would invent a number the calculation never computed.
     */
    public ExecutionOutput markStackCountHandledManually() {
        this.stackCountHandledManually = true;
        return this;
    }

    public boolean isStackCountHandledManually() {
        return stackCountHandledManually;
    }
}
