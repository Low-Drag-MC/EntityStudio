package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits until a body's tags match a query — or stop matching</b> — Unreal's {@code UAbilityTask_WaitGameplayTagQuery}
 * ({@code AbilityTask_WaitGameplayTagQuery.cpp:9-139}): {@code Triggered} each time the answer crosses into the
 * condition, and at once when it is already there as the task starts. An empty query never triggers.
 *
 * <p>⚠️ {@code Triggered} is told whether or not the ability still lets its tasks broadcast, as Unreal's is
 * ({@code :80}). Another body with no ability system leaves nothing to watch, with no falling back to this ability's own
 * — Unreal's ({@code :108-120}), unlike Wait Gameplay Tag Count Change.
 *
 * <p>⚠️ Not Unreal's, two of its defects: ① Unreal matches the query against a copy it builds from each tag's count, its
 * children's included ({@code :19-29, 37-46}), so "has exactly {@code a}" is met by {@code a.b} alone; this asks the
 * body's own tags — and so hears a change of count that crosses no zero as well, which only an exact term can answer to;
 * a crossing of zero it hears among the tag's new-or-removed waits, where Unreal tells it. ② Triggered at once and
 * only once, Unreal never unbinds ({@code :90}); this does. And one more difference: Unreal looks at its copy of the tags
 * only once it has bound ({@code :31-33, 48-51}), so a tag the first {@code Triggered} chain takes off and puts back is
 * missed there; it is heard here. ⚠️ On a client's copy, whose count is the larger of its own and the one it was told,
 * a tag predicted on beside one told can come without its count moving, and is not heard.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitGameplayTagQueryTask implements AbilityTask {

    /** Which way the query has to cross — Unreal's {@code EWaitGameplayTagQueryTriggerCondition}. */
    public enum TriggerCondition implements StringRepresentable {
        /** When it comes to match. */
        WHEN_TRUE("when_true"),
        /** When it stops matching. */
        WHEN_FALSE("when_false");

        private final String name;

        TriggerCondition(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /** The query crossed into the condition. */
    @ScriptDelegate
    public final MulticastDelegate<Void> triggered = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final GameplayTagQuery tagQuery;

    @Nullable
    private final AbilitySystemComponent watched;

    private final TriggerCondition condition;
    private final boolean onlyTriggerOnce;
    private final List<AbilitySystemComponent.TagRegistration> registrations = new ArrayList<>(1);
    private boolean queryState;

    private WaitGameplayTagQueryTask(
            AbilityActivation run,
            @Nullable GameplayTagQuery tagQuery,
            @Nullable Entity external,
            @Nullable TriggerCondition condition,
            boolean onlyTriggerOnce) {
        this.run = run;
        this.tagQuery = tagQuery == null ? GameplayTagQuery.EMPTY : tagQuery;
        this.watched = external != null ? AbilitySystems.of(external) : run.system();
        this.condition = condition == null ? TriggerCondition.WHEN_TRUE : condition;
        this.onlyTriggerOnce = onlyTriggerOnce;
    }

    /**
     * Waits until a body's tags match a query, or stop matching — Unreal's {@code WaitGameplayTagQuery}.
     *
     * @param owningAbility            the ability it waits in
     * @param tagQuery                 the query
     * @param inOptionalExternalTarget another body to watch; unwired, this ability's own
     * @param triggerCondition         whether it waits for the query to come to match, or to stop
     * @param onlyTriggerOnce          stop after the first time
     * @return the task
     */
    @ScriptCallable
    public static WaitGameplayTagQueryTask waitGameplayTagQuery(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            GameplayTagQuery tagQuery,
            @Nullable Entity inOptionalExternalTarget,
            @ScriptPin(defaultValue = "when_true") TriggerCondition triggerCondition,
            boolean onlyTriggerOnce) {
        return new WaitGameplayTagQueryTask(
                owningAbility, tagQuery, inOptionalExternalTarget, triggerCondition, onlyTriggerOnce);
    }

    @Override
    public void activate() {
        if (watched == null) {
            return;
        }
        // the opposite of the condition, so one already met triggers at once (:17)
        queryState = condition != TriggerCondition.WHEN_TRUE;
        for (GameplayTag tag : new LinkedHashSet<>(tagQuery.tags())) {
            // Unreal's list, new or removed (:27): what decides where this is told among the tag's other waits
            registrations.add(
                    watched.addTagListener(tag, EventType.NEW_OR_REMOVED, (changed, newCount, oldCount) -> evaluate()));
            // ⚠️ and the changes of count that cross no zero, which only an exact term can answer to: a count takes in
            // the
            // tag's children, so "exactly a" can come or go while a's count stays above zero (a.b held all along)
            registrations.add(watched.addTagListener(tag, EventType.ANY_COUNT_CHANGE, (changed, newCount, oldCount) -> {
                if ((newCount > 0) == (oldCount > 0)) {
                    evaluate();
                }
            }));
        }
        evaluate();
    }

    /** Unreal's {@code EvaluateTagQuery} ({@code :54-85}). */
    private void evaluate() {
        if (tagQuery.isEmpty() || watched == null) {
            return;
        }
        boolean matches = watched.matches(tagQuery);
        boolean changed = matches != queryState;
        queryState = matches;
        if (changed && matches == (condition == TriggerCondition.WHEN_TRUE)) {
            triggered.broadcast(null);
            if (onlyTriggerOnce) {
                run.endTask(this);
            }
        }
    }

    @Override
    public void cancel() {
        if (watched != null) {
            for (AbilitySystemComponent.TagRegistration registration : registrations) {
                watched.removeTagListener(registration);
            }
        }
        registrations.clear();
    }
}
