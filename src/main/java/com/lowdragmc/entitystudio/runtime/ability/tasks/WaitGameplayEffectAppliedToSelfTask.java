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
 * Waits until an effect is applied to this body — Unreal's {@code UAbilityTask_WaitGameplayEffectApplied_Self}: the
 * ability system's {@code OnGameplayEffectAppliedDelegateToSelf}, and its periodic executions too when asked, through
 * the filters of {@link WaitGameplayEffectAppliedTask}. The filter and {@code Source} are the body that applied it.
 *
 * <p>Heard where applications are made: the server, and the client predicting one.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitGameplayEffectAppliedToSelfTask extends WaitGameplayEffectAppliedTask {

    /**
     * What one application hands over — Unreal's {@code FGameplayEffectAppliedSelfDelegate}.
     *
     * @param source       the body whose effect it is — its instigator's, or nothing when it had none
     * @param specHandle   the application: its level, its context, its tags
     * @param activeHandle the handle it is on the body under; 0 for an instant effect, which is over once it lands
     */
    @ScriptStruct
    @ScriptClass(threadSafe = true)
    public record Applied(
            @ScriptProperty @Nullable Entity source,
            @ScriptProperty EffectSpec specHandle,
            @ScriptProperty int activeHandle) {}

    /** An effect that passed the filters was applied to the body. */
    @ScriptDelegate
    public final MulticastDelegate<Applied> onApplied = new MulticastDelegate<>();

    private WaitGameplayEffectAppliedToSelfTask(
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
     * Waits until an effect is applied to this body that passes every filter given — Unreal's
     * {@code WaitGameplayEffectAppliedToSelf}. On Applied fires for each, until the ability ends, or once with
     * Trigger Once.
     *
     * @param owningAbility          the ability it waits in
     * @param sourceFilter           which bodies' effects count, by the body that applied it; none wired, every one
     * @param sourceTagRequirements  what the applier held when it made the spec, with the spec's own tags
     * @param targetTagRequirements  what this body held before the effect went on
     * @param assetTagRequirements   the effect's asset tags and the ones its application added
     * @param grantedTagRequirements the tags the effect grants and the ones its application added
     * @param triggerOnce            stop after the first
     * @param optionalExternalOwner  another body to listen to instead of this ability's
     * @param listenForPeriodicEffect each execution of a periodic effect counts too
     * @return the task
     */
    @ScriptCallable
    public static WaitGameplayEffectAppliedToSelfTask waitGameplayEffectAppliedToSelf(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            @Nullable TargetDataFilter sourceFilter,
            GameplayTagRequirements sourceTagRequirements,
            GameplayTagRequirements targetTagRequirements,
            GameplayTagRequirements assetTagRequirements,
            GameplayTagRequirements grantedTagRequirements,
            boolean triggerOnce,
            @Nullable Entity optionalExternalOwner,
            boolean listenForPeriodicEffect) {
        return new WaitGameplayEffectAppliedToSelfTask(
                owningAbility,
                sourceFilter,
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
     * Waits until an effect is applied to this body that passes the filter and matches every tag query given — Unreal's
     * {@code WaitGameplayEffectAppliedToSelf_Query}. An empty query asks nothing. On Applied fires for each, until the
     * ability ends, or once with Trigger Once.
     *
     * @param owningAbility          the ability it waits in
     * @param sourceFilter           which bodies' effects count, by the body that applied it; none wired, every one
     * @param sourceTagQuery         what the applier held when it made the spec, with the spec's own tags
     * @param targetTagQuery         what this body held before the effect went on
     * @param assetTagQuery          the effect's asset tags and the ones its application added
     * @param grantedTagQuery        the tags the effect grants and the ones its application added
     * @param triggerOnce            stop after the first
     * @param optionalExternalOwner  another body to listen to instead of this ability's
     * @param listenForPeriodicEffect each execution of a periodic effect counts too
     * @return the task
     */
    @ScriptCallable
    public static WaitGameplayEffectAppliedToSelfTask waitGameplayEffectAppliedToSelfQuery(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            @Nullable TargetDataFilter sourceFilter,
            GameplayTagQuery sourceTagQuery,
            GameplayTagQuery targetTagQuery,
            GameplayTagQuery assetTagQuery,
            GameplayTagQuery grantedTagQuery,
            boolean triggerOnce,
            @Nullable Entity optionalExternalOwner,
            boolean listenForPeriodicEffect) {
        return new WaitGameplayEffectAppliedToSelfTask(
                owningAbility,
                sourceFilter,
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
        bound.add(system.onGameplayEffectAppliedToSelf().add(this::heard));
        if (listenForPeriodicEffects) {
            bound.add(system.onPeriodicGameplayEffectExecuteOnSelf().add(this::heard));
        }
    }

    @Override
    protected void tell(AbilitySystemComponent.EffectApplied applied) {
        onApplied.broadcast(new Applied(applied.body(), applied.spec(), applied.activeHandle()));
    }
}
