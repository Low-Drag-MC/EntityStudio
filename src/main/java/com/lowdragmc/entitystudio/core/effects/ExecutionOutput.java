package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import java.util.ArrayList;
import java.util.List;

/**
 * What a calculation hands back — Unreal's {@code FGameplayEffectCustomExecutionOutput}.
 *
 * <p>An execution does not change anything itself; it asks for changes, and the engine makes
 * them by the same path an ordinary modifier takes. That is what keeps clamps, listeners and
 * replication in one place.
 */
@ScriptClass(category = "es_calculation_graph")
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
    private boolean gameplayCuesHandledManually;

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
     * Whether this execution's {@linkplain ConditionalEffect conditional effects} should follow — true by default, unlike
     * Unreal's (see {@link #setTriggerConditionalEffectsFromScript}). A calculation that decided the hit was fully
     * blocked turns it off.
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
     * the output again — Unreal's {@code IsStackCountHandledManually}. For a non-linear
     * formula: three stacks of "the higher of two numbers" is not three times anything.
     */
    public ExecutionOutput markStackCountHandledManually() {
        this.stackCountHandledManually = true;
        return this;
    }

    public boolean isStackCountHandledManually() {
        return stackCountHandledManually;
    }

    /**
     * Says the calculation played the effect's cues itself, so the engine must not play them for this execution —
     * Unreal's {@code MarkGameplayCuesHandledManually}.
     */
    public ExecutionOutput markGameplayCuesHandledManually() {
        this.gameplayCuesHandledManually = true;
        return this;
    }

    public boolean areGameplayCuesHandledManually() {
        return gameplayCuesHandledManually;
    }

    // ---- what a calculation graph writes (doc 47) ----

    /**
     * The formula's answer. Almost always onto {@code es:damage} rather than {@code es:health}: the meta attribute is
     * what lets "how much damage" and "what damage does to this body" be two decisions, and what carries the number out
     * to Minecraft's health bar. Called several times, the amounts add up. One on an attribute the target does not have
     * does nothing.
     *
     * @param attribute the attribute, {@code es:damage} style
     * @param op        how it combines
     * @param magnitude how much
     * @implNote Unreal's {@code AddOutputModifier}.
     */
    @ScriptCallable(name = "addOutputModifier")
    public void addOutputModifierFromScript(
            AttributeRef attribute, @ScriptPin(defaultValue = "ADD_BASE") ModOp op, float magnitude) {
        if (attribute != null && !attribute.isEmpty()) {
            addOutputModifier(attribute.id(), op == null ? ModOp.ADD_BASE : op, magnitude);
        }
    }

    /**
     * Whether the effect row's "and also apply these" happens. They happen unless the formula turns them off. Turn
     * them off for a hit the formula decided does nothing — a dodge, a parry of its own: "and also set them on fire"
     * off a hit that did nothing makes it look broken.
     *
     * @param shouldTrigger whether they follow
     * @implNote Unreal's {@code MarkConditionalGameplayEffectsToTrigger}, with the opposite starting value. Unreal's
     *           {@code FGameplayEffectCustomExecutionOutput} starts with {@code bTriggerConditionalGameplayEffects}
     *           false, so an Unreal execution must call {@code MarkConditionalGameplayEffectsToTrigger} for them to
     *           apply; only a row with no calculation applies them unconditionally. Ours starts true.
     */
    @ScriptCallable(name = "setTriggerConditionalEffects")
    public void setTriggerConditionalEffectsFromScript(@ScriptPin(defaultValue = "true") boolean shouldTrigger) {
        setTriggerConditionalEffects(shouldTrigger);
    }

    /**
     * Stops the engine multiplying this formula's answer by the stack count. Right to leave alone for almost
     * everything — three stacks of a poison hurt three times as much — and wrong for anything with a curve, where the
     * formula reads Stacks off Event Calculate and decides for itself.
     *
     * @implNote Unreal's {@code MarkStackCountHandledManually}.
     */
    @ScriptCallable(name = "markStackCountHandledManually")
    public void markStackCountHandledManuallyFromScript() {
        markStackCountHandledManually();
    }

    /**
     * Stops the engine playing the effect's cues for this execution. For a formula that decides what the hit looks like
     * itself.
     *
     * @implNote Unreal's {@code MarkGameplayCuesHandledManually}.
     */
    @ScriptCallable(name = "markGameplayCuesHandledManually")
    public void markGameplayCuesHandledManuallyFromScript() {
        markGameplayCuesHandledManually();
    }
}
