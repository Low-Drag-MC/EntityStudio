package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;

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

    /**
     * Says the calculation played the effect's cues itself, so the engine must not play them for this execution —
     * Unreal's {@code MarkGameplayCuesHandledManually} ({@code GameplayEffect.cpp:3166-3170}).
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
     * The formula's answer — Unreal's {@code AddOutputModifier}. Almost always onto {@code es:damage} rather than
     * {@code es:health}: the meta attribute is what lets "how much damage" and "what damage does to this body" be two
     * decisions, and what carries the number out to Minecraft's health bar. Called several times, the amounts add up.
     *
     * @param attribute the attribute, {@code es:damage} style
     * @param op        how it combines
     * @param magnitude how much
     */
    @ScriptCallable(name = "addOutputModifier")
    public void addOutputModifierFromScript(com.lowdragmc.entitystudio.core.attributes.AttributeRef attribute,
                                            @ScriptPin(defaultValue = "ADD_BASE") ModOp op, float magnitude) {
        if (attribute != null && !attribute.isEmpty()) {
            addOutputModifier(attribute.id(), op == null ? ModOp.ADD_BASE : op, magnitude);
        }
    }

    /**
     * Whether the effect row's "and also apply these" happens — Unreal's {@code MarkConditionalGameplayEffectsToTrigger}.
     * ⚠️⚠️ What a blocked hit has to turn off: armour at or above the damage produces nothing, and "and also set them
     * on fire" off a hit that did nothing is the bug that makes players say the armour is not working.
     *
     * @param shouldTrigger whether they follow
     */
    @ScriptCallable(name = "setTriggerConditionalEffects")
    public void setTriggerConditionalEffectsFromScript(@ScriptPin(defaultValue = "true") boolean shouldTrigger) {
        setTriggerConditionalEffects(shouldTrigger);
    }

    /**
     * Stops the engine multiplying this formula's answer by the stack count — Unreal's
     * {@code MarkStackCountHandledManually}. Right to leave alone for almost everything — three stacks of a poison hurt
     * three times as much — and wrong for anything with a curve, where the formula reads the stacks off its entry and
     * decides for itself.
     */
    @ScriptCallable(name = "markStackCountHandledManually")
    public void markStackCountHandledManuallyFromScript() {
        markStackCountHandledManually();
    }

    /**
     * Stops the engine playing the effect's cues for this execution — Unreal's {@code MarkGameplayCuesHandledManually}.
     * For a formula that decides what the hit looks like itself.
     */
    @ScriptCallable(name = "markGameplayCuesHandledManually")
    public void markGameplayCuesHandledManuallyFromScript() {
        markGameplayCuesHandledManually();
    }
}
