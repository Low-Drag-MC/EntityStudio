package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits for this body to start an ability</b> — Unreal's {@code UAbilityTask_WaitAbilityActivate}
 * ({@code AbilityTask_WaitAbilityActivate.cpp}): any ability of the body's, this one again included, as it starts —
 * once its owned tags are on and before what it blocks and cancels, before its body runs; a client's prediction the
 * server may yet refuse included ({@code AbilitySystemComponent.onAbilityActivated}).
 *
 * <p>Unreal's filters, in its order ({@code :53-98}): one that has triggers is skipped unless Include Triggered Abilities
 * — whether it has any, not whether one started it: an ability with a trigger that a key started is skipped too
 * ({@code IsTriggered}, {@code GameplayAbility.cpp:1930-1941}); then its asset tags — With Tag and Without Tag, or Tag
 * Requirements in place of both when it requires anything — then Query when one is written. Told only while this
 * ability runs; with Trigger Once (Unreal's default) it ends at the first that passes, told or not.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitAbilityActivateTask implements AbilityTask {

    /**
     * What {@link #onActivate} hands over — Unreal's {@code FWaitAbilityActivateDelegate}.
     *
     * @param activatedAbility the run that started
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record Activated(@ScriptProperty AbilityActivation activatedAbility) {
    }

    /** An ability started. */
    @ScriptDelegate
    public final MulticastDelegate<Activated> onActivate = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final GameplayTag withTag;
    private final GameplayTag withoutTag;
    private final GameplayTagRequirements tagRequirements;
    private final GameplayTagQuery query;
    private final boolean includeTriggeredAbilities;
    private final boolean triggerOnce;
    @Nullable
    private Runnable listening;
    private boolean answered;

    private WaitAbilityActivateTask(AbilityActivation run, @Nullable GameplayTag withTag, @Nullable GameplayTag withoutTag,
                                    @Nullable GameplayTagRequirements tagRequirements, @Nullable GameplayTagQuery query,
                                    boolean includeTriggeredAbilities, boolean triggerOnce) {
        this.run = run;
        this.withTag = withTag == null ? GameplayTag.NONE : withTag;
        this.withoutTag = withoutTag == null ? GameplayTag.NONE : withoutTag;
        this.tagRequirements = tagRequirements == null ? new GameplayTagRequirements() : tagRequirements;
        this.query = query == null ? GameplayTagQuery.EMPTY : query;
        this.includeTriggeredAbilities = includeTriggeredAbilities;
        this.triggerOnce = triggerOnce;
    }

    /**
     * Waits for an ability carrying a tag, and not another — Unreal's {@code WaitForAbilityActivate}.
     *
     * @param owningAbility             the ability it waits in
     * @param withTag                   one of its asset tags must be this, or under it; none, any
     * @param withoutTag                and none may be this, or under it; none, nothing is ruled out
     * @param includeTriggeredAbilities hear abilities that have triggers too
     * @param triggerOnce               stop after the first
     * @return the task
     */
    @ScriptCallable
    public static WaitAbilityActivateTask waitForAbilityActivate(@ScriptPin(hidden = true) AbilityActivation owningAbility,
                                                                 @Nullable GameplayTag withTag,
                                                                 @Nullable GameplayTag withoutTag,
                                                                 boolean includeTriggeredAbilities,
                                                                 @ScriptPin(defaultValue = "true") boolean triggerOnce) {
        return new WaitAbilityActivateTask(owningAbility, withTag, withoutTag, null, null, includeTriggeredAbilities,
                triggerOnce);
    }

    /**
     * Waits for an ability whose asset tags meet requirements — Unreal's {@code WaitForAbilityActivateWithTagRequirements}.
     *
     * @param owningAbility             the ability it waits in
     * @param tagRequirements           what its asset tags must hold and not hold, and a query they must match
     * @param includeTriggeredAbilities hear abilities that have triggers too
     * @param triggerOnce               stop after the first
     * @return the task
     */
    @ScriptCallable
    public static WaitAbilityActivateTask waitForAbilityActivateWithTagRequirements(
            @ScriptPin(hidden = true) AbilityActivation owningAbility, @Nullable GameplayTagRequirements tagRequirements,
            boolean includeTriggeredAbilities, @ScriptPin(defaultValue = "true") boolean triggerOnce) {
        return new WaitAbilityActivateTask(owningAbility, null, null, tagRequirements, null, includeTriggeredAbilities,
                triggerOnce);
    }

    /**
     * Waits for an ability whose asset tags match a query — Unreal's {@code WaitForAbilityActivate_Query}.
     *
     * @param owningAbility             the ability it waits in
     * @param query                     what its asset tags must match
     * @param includeTriggeredAbilities hear abilities that have triggers too
     * @param triggerOnce               stop after the first
     * @return the task
     */
    @ScriptCallable
    public static WaitAbilityActivateTask waitForAbilityActivateQuery(
            @ScriptPin(hidden = true) AbilityActivation owningAbility, @Nullable GameplayTagQuery query,
            boolean includeTriggeredAbilities, @ScriptPin(defaultValue = "true") boolean triggerOnce) {
        return new WaitAbilityActivateTask(owningAbility, null, null, null, query, includeTriggeredAbilities, triggerOnce);
    }

    @Override
    public void activate() {
        listening = run.system().onAbilityActivated(this::activated);
    }

    /**
     * Unreal's {@code OnAbilityActivate}: filtered, broadcast while this ability runs, then {@code EndTask} when only
     * once — and once is once: a start the broadcast sets off reaches a task already answered, as
     * {@code Wait Gameplay Event}'s does.
     */
    private void activated(AbilityActivation activated) {
        if (answered && triggerOnce) {
            return;
        }
        if (!includeTriggeredAbilities && activated.spec().def().settings().hasTriggers()) {
            return;
        }
        GameplayTagContainer tags = activated.spec().def().settings().assetTags();
        if (tagRequirements.isEmpty()) {
            if ((!withTag.isNone() && !tags.hasTag(withTag)) || (!withoutTag.isNone() && tags.hasTag(withoutTag))) {
                return;
            }
        } else if (!tagRequirements.met(tags)) {
            return;
        }
        if (!query.isEmpty() && !query.matches(tags)) {
            return;
        }
        answered = true;
        if (run.shouldBroadcastTaskDelegates()) {
            onActivate.broadcast(new Activated(activated));
        }
        if (triggerOnce) {
            run.endTask(this);
        }
    }

    @Override
    public void cancel() {
        if (listening != null) {
            listening.run();
            listening = null;
        }
    }
}
