package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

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
    private final GameplayTagContainer assetTags = new GameplayTagContainer();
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

    /**
     * Marks what this execution does with {@code tag}: the application carries it among its asset tags
     * ({@link EffectSpec#executionTags}) while this execution's damage or heal is dealt and its landing is told — a later
     * row's formula, the effects applied on application, Wait Gameplay Effect Applied — and no longer: the next tick of
     * a periodic effect starts without it, and no copy or linked spec keeps it. A formula's way of saying what it
     * decided, which it has no other way to: a critical hit it rolled itself is {@code effect.critical}.
     *
     * <p>It marks the effect the formula belongs to: a formula in the hit body's Incoming Damage Effect marks that
     * effect's application, not the attacker's hit. The execution's cues hear it among their source tags
     * ({@code GameplayCueParameters.aggregatedSourceTags}), on every client — except a hit the player predicted, which
     * ran no formula on their own screen.
     *
     * <p>Not Unreal's: its {@code FGameplayEffectCustomExecutionOutput} hands back no tags, and a project there says the
     * same with a flag of its own on the effect context.
     */
    public ExecutionOutput addAssetTag(@Nullable GameplayTag tag) {
        if (tag != null && tag.isValid()) {
            assetTags.add(tag);
        }
        return this;
    }

    /** What {@link #addAssetTag} marked this execution with. */
    public GameplayTagContainer assetTags() {
        return assetTags;
    }

    // ---- what a calculation graph writes (doc 47) ----

    /**
     * The formula's answer. Almost always onto {@code es:damage} rather than {@code es:health}: the meta attribute is
     * what lets "how much damage" and "what damage does to this body" be two decisions, and what makes the number a
     * hit. Called several times, the amounts add up. One on an attribute the target does not have does nothing.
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

    /**
     * Says what this hit or heal was, for whoever hears it: the effect carries the tag while what the formula worked
     * out is dealt and its landing is told — the damage or heal, later rows' formulas, Wait Gameplay Effect Applied —
     * and not afterwards. A periodic effect's next tick starts without it, and the effects this row applies along with
     * it do not get it. For what only the formula knows: it rolled a critical hit, so it adds effect.critical, and
     * Damage Numbers shows the number as one. It marks the effect this formula belongs to: in the hit body's Incoming
     * Damage Effect, that effect, not the attacker's hit.
     *
     * @param tag the tag, effect.critical for a critical hit
     */
    @ScriptCallable(name = "addAssetTag", displayName = "Add Asset Tag (This Execution)")
    public void addAssetTagFromScript(GameplayTag tag) {
        addAssetTag(tag);
    }
}
