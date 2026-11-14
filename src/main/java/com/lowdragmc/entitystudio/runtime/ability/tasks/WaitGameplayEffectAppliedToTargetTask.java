package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataFilter;
import java.util.List;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Waits until this body applies an effect to one — Unreal's {@code UAbilityTask_WaitGameplayEffectApplied_Target}: the
 * ability system's {@code OnGameplayEffectAppliedDelegateToTarget}, told on the effect's instigator, and its periodic
 * executions on the target too when asked, through the filters of {@link WaitGameplayEffectAppliedTask}. The filter and
 * {@code Target} are the body it was applied to.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitGameplayEffectAppliedToTargetTask extends WaitGameplayEffectAppliedTask {

    /**
     * What one application hands over — Unreal's {@code FGameplayEffectAppliedTargetDelegate}.
     *
     * @param target       the body it was applied to
     * @param specHandle   the application: its level, its context, its tags
     * @param activeHandle the handle it is on that body under; 0 for an instant effect
     */
    @ScriptStruct
    @ScriptClass(threadSafe = true)
    public record Applied(
            @ScriptProperty @Nullable Entity target,
            @ScriptProperty EffectSpec specHandle,
            @ScriptProperty int activeHandle) {}

    /** An effect of this body that passed the filters was applied to one. */
    @ScriptDelegate
    public final MulticastDelegate<Applied> onApplied = new MulticastDelegate<>();

    private WaitGameplayEffectAppliedToTargetTask(
            AbilityActivation run,
            @Nullable TargetDataFilter filter,
            @Nullable GameplayTagRequirements source,
            @Nullable GameplayTagRequirements target,
            @Nullable GameplayTagRequirements asset,
            @Nullable GameplayTagRequirements granted,
            @Nullable GameplayTagQuery sourceQuery,
            @Nullable GameplayTagQuery targetQuery,
            @Nullable GameplayTagQuery assetQuery,
            @Nullable GameplayTagQuery grantedQuery,
            boolean triggerOnce,
            @Nullable Entity externalOwner,
            boolean periodic) {
        super(
                run,
                filter,
                source,
                target,
                asset,
                granted,
                sourceQuery,
                targetQuery,
                assetQuery,
                grantedQuery,
                triggerOnce,
                externalOwner,
                periodic);
    }

    /**
     * Waits until this body applies an effect to one that passes every filter given — Unreal's
     * {@code WaitGameplayEffectAppliedToTarget}. On Applied fires for each, until the ability ends, or once with
     * Trigger Once.
     *
     * @param owningAbility          the ability it waits in
     * @param targetFilter           which bodies count, by the body it was applied to; none wired, every one
     * @param sourceTagRequirements  what this body held when it made the spec, with the spec's own tags
     * @param targetTagRequirements  what the other body held before the effect went on
     * @param assetTagRequirements   the effect's asset tags and the ones its application added
     * @param grantedTagRequirements the tags the effect grants and the ones its application added
     * @param triggerOnce            stop after the first
     * @param optionalExternalOwner  another body to listen for instead of this ability's
     * @param listenForPeriodicEffect each execution of a periodic effect counts too
     * @return the task
     */
    @ScriptCallable
    public static WaitGameplayEffectAppliedToTargetTask waitGameplayEffectAppliedToTarget(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            @Nullable TargetDataFilter targetFilter,
            GameplayTagRequirements sourceTagRequirements,
            GameplayTagRequirements targetTagRequirements,
            GameplayTagRequirements assetTagRequirements,
            GameplayTagRequirements grantedTagRequirements,
            boolean triggerOnce,
            @Nullable Entity optionalExternalOwner,
            boolean listenForPeriodicEffect) {
        return new WaitGameplayEffectAppliedToTargetTask(
                owningAbility,
                targetFilter,
                sourceTagRequirements,
                targetTagRequirements,
                assetTagRequirements,
                grantedTagRequirements,
                null,
                null,
                null,
                null,
                triggerOnce,
                optionalExternalOwner,
                listenForPeriodicEffect);
    }

    /**
     * Waits until this body applies an effect to a body that passes the filter, in an application whose tags match
     * every tag query given — Unreal's {@code WaitGameplayEffectAppliedToTarget_Query}. An empty query asks nothing.
     * On Applied fires for each, until the ability ends, or once with Trigger Once.
     *
     * @param owningAbility          the ability it waits in
     * @param targetFilter           which bodies count, by the body it was applied to; none wired, every one
     * @param sourceTagQuery         what this body held when it made the spec, with the spec's own tags
     * @param targetTagQuery         what the other body held before the effect went on
     * @param assetTagQuery          the effect's asset tags and the ones its application added
     * @param grantedTagQuery        the tags the effect grants and the ones its application added
     * @param triggerOnce            stop after the first
     * @param optionalExternalOwner  another body to listen for instead of this ability's
     * @param listenForPeriodicEffect each execution of a periodic effect counts too
     * @return the task
     */
    @ScriptCallable
    public static WaitGameplayEffectAppliedToTargetTask waitGameplayEffectAppliedToTargetQuery(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            @Nullable TargetDataFilter targetFilter,
            GameplayTagQuery sourceTagQuery,
            GameplayTagQuery targetTagQuery,
            GameplayTagQuery assetTagQuery,
            GameplayTagQuery grantedTagQuery,
            boolean triggerOnce,
            @Nullable Entity optionalExternalOwner,
            boolean listenForPeriodicEffect) {
        return new WaitGameplayEffectAppliedToTargetTask(
                owningAbility,
                targetFilter,
                null,
                null,
                null,
                null,
                sourceTagQuery,
                targetTagQuery,
                assetTagQuery,
                grantedTagQuery,
                triggerOnce,
                optionalExternalOwner,
                listenForPeriodicEffect);
    }

    @Override
    protected void listen(AbilitySystemComponent system, List<Subscription> bound) {
        bound.add(system.onGameplayEffectAppliedToTarget().add(this::heard));
        if (listenForPeriodicEffects) {
            bound.add(system.onPeriodicGameplayEffectExecuteOnTarget().add(this::heard));
        }
    }

    @Override
    protected void tell(AbilitySystemComponent.EffectApplied applied) {
        onApplied.broadcast(new Applied(applied.body(), applied.spec(), applied.activeHandle()));
    }
}
