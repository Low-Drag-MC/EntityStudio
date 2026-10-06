package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Says whether one attribute over another passes a test, and again each time that changes</b> — Unreal's
 * {@code UAbilityTask_WaitAttributeChangeRatioThreshold} ({@code AbilityTask_WaitAttributeChangeRatioThreshold.cpp:30-144}):
 * health over max health under a quarter. As it starts, {@code On Change} always — the ratio now, 0 when the
 * denominator is 0, and whether it passes — and after that only when the answer flips.
 *
 * <p>A change to either is looked at a tick later, as Unreal's 0.001 second timer puts it off: a max health that moves
 * before the health it caps is not taken for a crossing ({@code .h:52-53}). With the denominator at 0 the answer stays
 * what it was — at first, that it does not pass ({@code :100-105}).
 */
@ScriptClass(category = "es_ability_task")
public final class WaitAttributeChangeRatioThresholdTask implements AbilityTask {

    /**
     * What {@link #onChange} hands over — Unreal's {@code FWaitAttributeChangeRatioThresholdDelegate}.
     *
     * @param matchesComparison whether the ratio passes the test
     * @param currentRatio      the numerator over the denominator; 0 when the denominator is 0
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record RatioChange(@ScriptProperty boolean matchesComparison, @ScriptProperty float currentRatio) {
    }

    /** The ratio as it starts, and each time whether it passes flips. */
    @ScriptDelegate
    public final MulticastDelegate<RatioChange> onChange = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final AttributeRef numerator;
    private final AttributeRef denominator;
    private final WaitAttributeChangeTask.Comparison comparison;
    private final float comparisonValue;
    private final boolean triggerOnce;
    @Nullable
    private final AbilitySystemComponent watched;
    @Nullable
    private AttributeContainer.Listener listener;
    @Nullable
    private ESTimers.Handle check;
    private boolean matchedLast;
    private float lastNumerator = 1f;
    private float lastDenominator = 1f;

    private WaitAttributeChangeRatioThresholdTask(AbilityActivation run, @Nullable AttributeRef numerator,
                                                  @Nullable AttributeRef denominator,
                                                  @Nullable WaitAttributeChangeTask.Comparison comparison,
                                                  float comparisonValue, boolean triggerOnce,
                                                  @Nullable Entity externalOwner) {
        this.run = run;
        this.numerator = numerator == null ? AttributeRef.EMPTY : numerator;
        this.denominator = denominator == null ? AttributeRef.EMPTY : denominator;
        this.comparison = comparison == null ? WaitAttributeChangeTask.Comparison.NONE : comparison;
        this.comparisonValue = comparisonValue;
        this.triggerOnce = triggerOnce;
        AbilitySystemComponent external = externalOwner == null ? null : AbilitySystems.of(externalOwner);
        this.watched = external != null ? external : run.system();
    }

    /**
     * Says whether one attribute over another passes a test, and again each time that changes — Unreal's
     * {@code WaitForAttributeChangeRatioThreshold}.
     *
     * @param owningAbility         the ability it waits in
     * @param attributeNumerator    the attribute on top
     * @param attributeDenominator  the attribute it is divided by
     * @param comparisonType        how the ratio is compared
     * @param comparisonValue       what it is compared with
     * @param triggerOnce           stop at the first time the answer flips
     * @param optionalExternalOwner another body to watch; unwired, this ability's own
     * @return the task
     */
    @ScriptCallable
    public static WaitAttributeChangeRatioThresholdTask waitForAttributeChangeRatioThreshold(
            @ScriptPin(hidden = true) AbilityActivation owningAbility, AttributeRef attributeNumerator,
            AttributeRef attributeDenominator, WaitAttributeChangeTask.Comparison comparisonType, float comparisonValue,
            boolean triggerOnce, @Nullable Entity optionalExternalOwner) {
        return new WaitAttributeChangeRatioThresholdTask(owningAbility, attributeNumerator, attributeDenominator,
                comparisonType, comparisonValue, triggerOnce, optionalExternalOwner);
    }

    @Override
    public void activate() {
        if (watched == null) {
            return;
        }
        lastNumerator = watched.attributes().current(numerator);
        lastDenominator = watched.attributes().current(denominator);
        matchedLast = passes(lastNumerator, lastDenominator);
        if (run.shouldBroadcastTaskDelegates()) {
            onChange.broadcast(new RatioChange(matchedLast, ratio()));
        }
        if (!run.hasTask(this)) {
            return;
        }
        String top = numerator.id();
        String bottom = denominator.id();
        listener = (owner, def, oldValue, newValue) -> {
            if (def == null) {
                return;
            }
            // the same attribute twice is both, as Unreal binds it twice
            boolean either = false;
            if (top.equals(def.id())) {
                lastNumerator = newValue;
                either = true;
            }
            if (bottom.equals(def.id())) {
                lastDenominator = newValue;
                either = true;
            }
            if (either) {
                changed();
            }
        };
        watched.attributes().addListener(listener);
    }

    /** Unreal's {@code OnAttributeChange} ({@code :58-67}): looked at a tick later, once however many changes came. */
    private void changed() {
        ESTimers timers = run.timers();
        if (check == null && timers != null) {
            check = timers.setForNextTick(run, this::ratioChanged);
        }
    }

    /** Unreal's {@code OnRatioChange} ({@code :69-86}). */
    private void ratioChanged() {
        check = null;
        boolean passed = passes(lastNumerator, lastDenominator);
        if (passed == matchedLast) {
            return;
        }
        matchedLast = passed;
        if (run.shouldBroadcastTaskDelegates()) {
            onChange.broadcast(new RatioChange(passed, ratio()));
        }
        if (triggerOnce) {
            run.endTask(this);
        }
    }

    private float ratio() {
        return lastDenominator != 0f ? lastNumerator / lastDenominator : 0f;
    }

    /** Unreal's {@code DoesValuePassComparison} ({@code :100-133}): with nothing to divide by, the answer stays. */
    private boolean passes(float top, float bottom) {
        return bottom == 0f ? matchedLast : comparison.passes(top / bottom, comparisonValue);
    }

    @Override
    public void cancel() {
        if (watched != null && listener != null) {
            watched.attributes().removeListener(listener);
            listener = null;
        }
        ESTimers timers = run.timers();
        if (check != null && timers != null) {
            timers.clear(check);
        }
        check = null;
    }
}
