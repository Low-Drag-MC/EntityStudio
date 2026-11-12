package com.lowdragmc.entitystudio.runtime.ability.async;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagQueryTask.TriggerCondition;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits until a body's tags match a query — or stop matching</b>, from any script — Unreal's
 * {@code UAbilityAsync_WaitGameplayTagQuery} ({@code AbilityAsync_WaitGameplayTagQuery.cpp}): {@code Triggered} each time
 * the answer crosses into the condition, and at once when it is already there as the action starts. An empty query
 * ends the action as it starts ({@code :75-78}).
 *
 * <p>⚠️ Not Unreal's, as {@code Wait Gameplay Tag Query} here is not either: the query is matched against the body's own
 * tags, where Unreal's builds a copy from each tag's count, its children's included ({@code :80-102}) — so "has exactly
 * {@code a}" is not met by {@code a.b} alone — and so a change of count that crosses no zero is heard as well. And what
 * the chain of a {@code Triggered} told as it starts does to the tags is heard here; Unreal's looks at its copy only once
 * it has finished binding ({@code bRegisteredCallbacks}, {@code :41-48, 93-96}), so a tag that chain takes off and puts
 * back is missed there.
 */
@ScriptClass(category = "es_ability_async")
public final class AbilityAsyncWaitGameplayTagQuery extends AbilityAsync {

    /** The query crossed into the condition. */
    @ScriptDelegate
    public final MulticastDelegate<Void> triggered = new MulticastDelegate<>();

    private final GameplayTagQuery tagQuery;
    private final TriggerCondition condition;
    private final boolean onlyTriggerOnce;
    private final List<AbilitySystemComponent.TagRegistration> registrations = new ArrayList<>(1);
    private boolean queryState;
    private boolean answered;

    private AbilityAsyncWaitGameplayTagQuery(
            ScriptTaskHost host,
            @Nullable Entity targetActor,
            @Nullable GameplayTagQuery tagQuery,
            @Nullable TriggerCondition condition,
            boolean onlyTriggerOnce) {
        super(host, targetActor);
        this.tagQuery = tagQuery == null ? GameplayTagQuery.EMPTY : tagQuery;
        this.condition = condition == null ? TriggerCondition.WHEN_TRUE : condition;
        this.onlyTriggerOnce = onlyTriggerOnce;
    }

    /**
     * Waits until a body's tags match a query, or stop matching — Unreal's {@code WaitGameplayTagQueryOnActor}. Triggers
     * at once when the condition already holds.
     *
     * @param host             the run holding it
     * @param targetActor      the body to watch; unwired, the script's own
     * @param tagQuery         the query
     * @param triggerCondition whether it waits for the query to come to match, or to stop
     * @param onlyTriggerOnce  stop after the first time
     * @return the action
     */
    @ScriptCallable(keywords = {"wait gameplay tag query", "tag query"})
    public static AbilityAsyncWaitGameplayTagQuery waitGameplayTagQueryOnActor(
            @ScriptPin(hidden = true) ScriptTaskHost host,
            @ScriptPin(defaultToSelf = true) @Nullable Entity targetActor,
            GameplayTagQuery tagQuery,
            @ScriptPin(defaultValue = "when_true") TriggerCondition triggerCondition,
            boolean onlyTriggerOnce) {
        return new AbilityAsyncWaitGameplayTagQuery(host, targetActor, tagQuery, triggerCondition, onlyTriggerOnce);
    }

    /** Unreal's: and only while the query asks something ({@code :75-78}). */
    @Override
    public boolean shouldBroadcastDelegates() {
        return !tagQuery.isEmpty() && super.shouldBroadcastDelegates();
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = shouldBroadcastDelegates() ? getAbilitySystemComponent() : null;
        if (system == null) {
            endAction();
            return;
        }
        // the opposite of the condition, so one already met triggers at once (:32)
        queryState = condition != TriggerCondition.WHEN_TRUE;
        for (GameplayTag tag : new LinkedHashSet<>(tagQuery.tags())) {
            registrations.add(
                    system.addTagListener(tag, EventType.NEW_OR_REMOVED, (heard, newCount, oldCount) -> changed()));
            // ⚠️ and the changes of count that cross no zero, which only an exact term can answer to: a count takes in
            // the
            // tag's children, so "exactly a" can come or go while a's count stays above zero (a.b held all along)
            registrations.add(system.addTagListener(tag, EventType.ANY_COUNT_CHANGE, (heard, newCount, oldCount) -> {
                if ((newCount > 0) == (oldCount > 0)) {
                    changed();
                }
            }));
        }
        evaluate(system);
    }

    /** Unreal's {@code UpdateTargetTags}: told, or ended once its ability system is gone ({@code :87-102}). */
    private void changed() {
        AbilitySystemComponent system = shouldBroadcastDelegates() ? getAbilitySystemComponent() : null;
        if (system == null) {
            endAction();
            return;
        }
        evaluate(system);
    }

    /** Unreal's {@code EvaluateTagQuery} ({@code :104-136}). */
    private void evaluate(AbilitySystemComponent system) {
        boolean matches = system.matches(tagQuery);
        boolean changed = matches != queryState;
        queryState = matches;
        if (changed && matches == (condition == TriggerCondition.WHEN_TRUE)) {
            // once is once: a chain that crosses back and forth inside the broadcast reaches an action already answered
            if (answered && onlyTriggerOnce) {
                return;
            }
            answered = true;
            triggered.broadcast(null);
            if (onlyTriggerOnce) {
                endAction();
            }
        }
    }

    @Override
    protected void unbind(AbilitySystemComponent system) {
        for (AbilitySystemComponent.TagRegistration registration : registrations) {
            system.removeTagListener(registration);
        }
        registrations.clear();
    }
}
