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
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Says whether an attribute passes a test, and again each time that changes</b> — Unreal's
 * {@code UAbilityTask_WaitAttributeChangeThreshold} ({@code AbilityTask_WaitAttributeChangeThreshold.cpp:22-108}): as it
 * starts, {@code On Change} always — the value now and whether it passes — and after that only when the answer flips,
 * on the attribute's <b>current</b> value. Trigger once ends it at the first flip, not at the answer it starts with.
 *
 * <p>The test is Wait Attribute Change's ({@link WaitAttributeChangeTask.Comparison}), as Unreal's two share theirs;
 * {@code None} always passes. Another body with no ability system is no body: this ability's own is watched, as
 * Unreal's {@code GetFocusedASC} falls back.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitAttributeChangeThresholdTask implements AbilityTask {

    /**
     * What {@link #onChange} hands over — Unreal's {@code FWaitAttributeChangeThresholdDelegate}.
     *
     * @param matchesComparison whether the value passes the test
     * @param currentValue      the attribute's current value
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record Change(@ScriptProperty boolean matchesComparison, @ScriptProperty float currentValue) {
    }

    /** The value as it starts, and each time whether it passes flips. */
    @ScriptDelegate
    public final MulticastDelegate<Change> onChange = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final AttributeRef attribute;
    private final WaitAttributeChangeTask.Comparison comparison;
    private final float comparisonValue;
    private final boolean triggerOnce;
    @Nullable
    private final AbilitySystemComponent watched;
    @Nullable
    private AttributeContainer.Listener listener;
    private boolean matchedLast;

    private WaitAttributeChangeThresholdTask(AbilityActivation run, @Nullable AttributeRef attribute,
                                             @Nullable WaitAttributeChangeTask.Comparison comparison,
                                             float comparisonValue, boolean triggerOnce,
                                             @Nullable Entity externalOwner) {
        this.run = run;
        this.attribute = attribute == null ? AttributeRef.EMPTY : attribute;
        this.comparison = comparison == null ? WaitAttributeChangeTask.Comparison.NONE : comparison;
        this.comparisonValue = comparisonValue;
        this.triggerOnce = triggerOnce;
        AbilitySystemComponent external = externalOwner == null ? null : AbilitySystems.of(externalOwner);
        this.watched = external != null ? external : run.system();
    }

    /**
     * Says whether an attribute passes a test, and again each time that changes — Unreal's
     * {@code WaitForAttributeChangeThreshold}.
     *
     * @param owningAbility         the ability it waits in
     * @param attribute             the attribute
     * @param comparisonType        how its value is compared
     * @param comparisonValue       what it is compared with
     * @param triggerOnce           stop at the first time the answer flips
     * @param optionalExternalOwner another body to watch; unwired, this ability's own
     * @return the task
     */
    @ScriptCallable
    public static WaitAttributeChangeThresholdTask waitForAttributeChangeThreshold(
            @ScriptPin(hidden = true) AbilityActivation owningAbility, AttributeRef attribute,
            WaitAttributeChangeTask.Comparison comparisonType, float comparisonValue, boolean triggerOnce,
            @Nullable Entity optionalExternalOwner) {
        return new WaitAttributeChangeThresholdTask(owningAbility, attribute, comparisonType, comparisonValue,
                triggerOnce, optionalExternalOwner);
    }

    @Override
    public void activate() {
        if (watched == null) {
            return;
        }
        if (attribute.isEmpty()) {
            // Unreal reads nothing as 0 and answers that once (AbilitySystemComponent.cpp:483-496); said here too
            WarnOnce.warn("ability-task-no-attribute-threshold", "[es] Wait For Attribute Change Threshold was given no "
                    + "attribute, so it answers once, for 0, and watches nothing");
        }
        float current = watched.attributes().current(attribute);
        matchedLast = comparison.passes(current, comparisonValue);
        if (run.shouldBroadcastTaskDelegates()) {
            onChange.broadcast(new Change(matchedLast, current));
        }
        // ⚠️ not once the answer's chain ended the ability, and this with it: Unreal binds anyway, to an object on its
        // way out (:38-43)
        if (attribute.isEmpty() || !run.hasTask(this)) {
            return;
        }
        String id = attribute.id();
        listener = (owner, def, oldValue, newValue) -> {
            if (def != null && id.equals(def.id())) {
                changed(newValue);
            }
        };
        watched.attributes().addListener(listener);
    }

    /** Unreal's {@code OnAttributeChange} ({@code :47-64}). */
    private void changed(float newValue) {
        boolean passed = comparison.passes(newValue, comparisonValue);
        if (passed == matchedLast) {
            return;
        }
        matchedLast = passed;
        if (run.shouldBroadcastTaskDelegates()) {
            onChange.broadcast(new Change(passed, newValue));
        }
        if (triggerOnce) {
            run.endTask(this);
        }
    }

    @Override
    public void cancel() {
        if (watched != null && listener != null) {
            watched.attributes().removeListener(listener);
            listener = null;
        }
    }
}
