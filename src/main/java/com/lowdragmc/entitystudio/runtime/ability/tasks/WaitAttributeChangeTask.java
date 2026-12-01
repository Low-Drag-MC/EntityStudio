package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.effects.ActiveEffects;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Waits until an attribute moves — Unreal's {@code UAbilityTask_WaitAttributeChange}: on its current value, which is
 * what Unreal's listens to ({@code GetGameplayAttributeValueChangeDelegate}) and what a buff raising it without
 * touching the base moves.
 *
 * <p>The two tags are asked of the effect whose execution moved it — the applier's tags it captured, and its own. A
 * change no execution made (a duration effect coming or going, a clamp) passes a {@code Without} tag and fails a
 * {@code With} one, as Unreal's does.
 *
 * <p>Unreal's {@code OnChange} hands nothing over, and nor does this: read the attribute behind it for its value.
 * Once is once: a chain that moves the attribute again inside the broadcast reaches a task already answered, where
 * Unreal's would answer again until its script recursion limit.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitAttributeChangeTask implements AbilityTask {

    /** What the new value is compared with — Unreal's {@code EWaitAttributeChangeComparison}. */
    public enum Comparison implements StringRepresentable {
        NONE("none"),
        GREATER_THAN("greater_than"),
        LESS_THAN("less_than"),
        GREATER_THAN_OR_EQUAL_TO("greater_than_or_equal_to"),
        LESS_THAN_OR_EQUAL_TO("less_than_or_equal_to"),
        NOT_EQUAL_TO("not_equal_to"),
        EXACTLY_EQUAL_TO("exactly_equal_to");

        private final String name;

        Comparison(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }

        boolean passes(float value, float against) {
            return switch (this) {
                case NONE -> true;
                case GREATER_THAN -> value > against;
                case LESS_THAN -> value < against;
                case GREATER_THAN_OR_EQUAL_TO -> value >= against;
                case LESS_THAN_OR_EQUAL_TO -> value <= against;
                case NOT_EQUAL_TO -> value != against;
                case EXACTLY_EQUAL_TO -> value == against;
            };
        }
    }

    /** The attribute moved, and passed the test. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onChange = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final AttributeRef attribute;
    private final GameplayTag withTag;
    private final GameplayTag withoutTag;
    private final Comparison comparison;
    private final float comparisonValue;
    private final boolean triggerOnce;
    private final AbilitySystemComponent watched;

    @Nullable
    private AttributeContainer.Listener listener;

    private boolean answered;

    private WaitAttributeChangeTask(
            AbilityActivation run,
            @Nullable AttributeRef attribute,
            @Nullable GameplayTag withTag,
            @Nullable GameplayTag withoutTag,
            @Nullable Comparison comparison,
            float comparisonValue,
            boolean triggerOnce,
            @Nullable Entity externalOwner) {
        this.run = run;
        this.attribute = attribute == null ? AttributeRef.EMPTY : attribute;
        this.withTag = withTag == null ? GameplayTag.NONE : withTag;
        this.withoutTag = withoutTag == null ? GameplayTag.NONE : withoutTag;
        this.comparison = comparison == null ? Comparison.NONE : comparison;
        this.comparisonValue = comparisonValue;
        this.triggerOnce = triggerOnce;
        // an owner with no ability system is no owner: Unreal's GetFocusedASC falls back to the ability's own
        AbilitySystemComponent external = externalOwner == null ? null : AbilitySystems.of(externalOwner);
        this.watched = external != null ? external : run.system();
    }

    /**
     * Waits until an attribute moves. The source tags are asked of the effect whose execution moved it: with With Src
     * Tag set, a change no execution made — a lasting effect coming on or off, a clamp — is not heard.
     *
     * @param owningAbility         the ability it waits in
     * @param attribute             the attribute
     * @param withSrcTag            only a change an effect with this source tag made; none for any
     * @param withoutSrcTag         not a change an effect with this source tag made; none for any
     * @param triggerOnce           stop after the first answer
     * @param optionalExternalOwner another body to watch; unwired, this ability's own
     * @return the task
     */
    @ScriptCallable
    public static WaitAttributeChangeTask waitForAttributeChange(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            AttributeRef attribute,
            @ScriptPin(name = "With Tag") GameplayTag withSrcTag,
            @ScriptPin(name = "Without Tag") GameplayTag withoutSrcTag,
            @ScriptPin(defaultValue = "true") boolean triggerOnce,
            @ScriptPin(name = "Optional External Target") @Nullable Entity optionalExternalOwner) {
        return new WaitAttributeChangeTask(
                owningAbility,
                attribute,
                withSrcTag,
                withoutSrcTag,
                Comparison.NONE,
                0f,
                triggerOnce,
                optionalExternalOwner);
    }

    /**
     * Waits until an attribute moves to pass a test. The source tags are asked of the effect whose execution moved it:
     * with With Tag set, a change no execution made — a lasting effect coming on or off, a clamp — is not heard.
     *
     * @param owningAbility         the ability it waits in
     * @param inAttribute           the attribute
     * @param inWithTag             only a change an effect with this source tag made; none for any
     * @param inWithoutTag          not a change an effect with this source tag made; none for any
     * @param inComparisonType      how the new value is compared
     * @param inComparisonValue     what it is compared with
     * @param triggerOnce           stop after the first answer
     * @param optionalExternalOwner another body to watch; unwired, this ability's own
     * @return the task
     */
    @ScriptCallable
    public static WaitAttributeChangeTask waitForAttributeChangeWithComparison(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            @ScriptPin(name = "Attribute") AttributeRef inAttribute,
            @ScriptPin(name = "With Tag") GameplayTag inWithTag,
            @ScriptPin(name = "Without Tag") GameplayTag inWithoutTag,
            @ScriptPin(name = "Comparison Type") Comparison inComparisonType,
            @ScriptPin(name = "Comparison Value") float inComparisonValue,
            @ScriptPin(defaultValue = "true") boolean triggerOnce,
            @ScriptPin(name = "Optional External Target") @Nullable Entity optionalExternalOwner) {
        return new WaitAttributeChangeTask(
                owningAbility,
                inAttribute,
                inWithTag,
                inWithoutTag,
                inComparisonType,
                inComparisonValue,
                triggerOnce,
                optionalExternalOwner);
    }

    @Override
    public void activate() {
        if (attribute.isEmpty()) {
            WarnOnce.warn(
                    "ability-task-no-attribute",
                    "Wait For Attribute Change was given no attribute, so it " + "watches nothing");
            return;
        }
        String id = attribute.id();
        ActiveEffects effects = watched.effects();
        listener = (owner, def, oldValue, newValue) -> {
            if (def != null && id.equals(def.id())) {
                changed(effects.currentModCallback(id), newValue);
            }
        };
        watched.attributes().addListener(listener);
    }

    /** Unreal's {@code OnAttributeChange}. */
    private void changed(@Nullable ActiveEffects.ModCallback data, float newValue) {
        if (data == null) {
            // no execution moved it: fails a With tag, passes a Without one, as Unreal's
            if (!withTag.isNone()) {
                return;
            }
        } else {
            var tags = data.spec().aggregatedSourceTags();
            if (!withTag.isNone() && !tags.hasTag(withTag) || !withoutTag.isNone() && tags.hasTag(withoutTag)) {
                return;
            }
        }
        if (!comparison.passes(newValue, comparisonValue) || answered && triggerOnce) {
            return;
        }
        answered = true;
        if (run.shouldBroadcastTaskDelegates()) {
            onChange.broadcast(null);
        }
        if (triggerOnce) {
            run.endTask(this);
        }
    }

    @Override
    public void cancel() {
        if (listener != null) {
            watched.attributes().removeListener(listener);
            listener = null;
        }
    }
}
