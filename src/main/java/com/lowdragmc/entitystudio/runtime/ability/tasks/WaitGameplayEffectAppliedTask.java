package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataFilter;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * <b>Waits until an effect is applied</b> — Unreal's {@code UAbilityTask_WaitGameplayEffectApplied}
 * ({@code AbilityTask_WaitGameplayEffectApplied.cpp}), the half its {@code _Self} and {@code _Target} share: who
 * listens, and the filters every application has to pass before the task says anything.
 *
 * <p>In Unreal's order ({@code :23-113}): the other body through the {@link TargetDataFilter}; then the source's tags
 * — what the applier held when the spec was made, and the spec's own — the target's as captured before the effect
 * went on, the spec's asset tags and the tags it grants, each against its requirements and then against its query;
 * then a guard against the same effect told again from inside its own telling; then the delegate, while the ability
 * runs; and, with {@code triggerOnce}, the end — whether or not the delegate was told.
 *
 * <p>Listens on the owning ability's body, or on {@code optionalExternalOwner}'s; with no ability system there, it
 * waits on nothing, as Unreal's does ({@code :15-21}).
 */
public abstract class WaitGameplayEffectAppliedTask implements AbilityTask {

    protected final AbilityActivation run;
    @Nullable
    private final TargetDataFilter filter;
    private final GameplayTagRequirements sourceRequirements;
    private final GameplayTagRequirements targetRequirements;
    private final GameplayTagRequirements assetRequirements;
    private final GameplayTagRequirements grantedRequirements;
    private final GameplayTagQuery sourceQuery;
    private final GameplayTagQuery targetQuery;
    private final GameplayTagQuery assetQuery;
    private final GameplayTagQuery grantedQuery;
    private final boolean triggerOnce;
    @Nullable
    private final Entity externalOwner;
    protected final boolean listenForPeriodicEffects;
    private final List<Subscription> bound = new ArrayList<>(2);
    /**
     * The effects being told right now — Unreal's recursion guard ({@code :88-100}): a listener that applies the same
     * effect again would be told again from inside its own telling, for ever.
     */
    private final Set<String> telling = new HashSet<>(1);

    protected WaitGameplayEffectAppliedTask(AbilityActivation run, @Nullable TargetDataFilter filter,
                                            @Nullable GameplayTagRequirements sourceRequirements,
                                            @Nullable GameplayTagRequirements targetRequirements,
                                            @Nullable GameplayTagRequirements assetRequirements,
                                            @Nullable GameplayTagRequirements grantedRequirements,
                                            @Nullable GameplayTagQuery sourceQuery, @Nullable GameplayTagQuery targetQuery,
                                            @Nullable GameplayTagQuery assetQuery, @Nullable GameplayTagQuery grantedQuery,
                                            boolean triggerOnce, @Nullable Entity externalOwner,
                                            boolean listenForPeriodicEffects) {
        this.run = run;
        this.filter = filter;
        this.sourceRequirements = orNone(sourceRequirements);
        this.targetRequirements = orNone(targetRequirements);
        this.assetRequirements = orNone(assetRequirements);
        this.grantedRequirements = orNone(grantedRequirements);
        this.sourceQuery = orEmpty(sourceQuery);
        this.targetQuery = orEmpty(targetQuery);
        this.assetQuery = orEmpty(assetQuery);
        this.grantedQuery = orEmpty(grantedQuery);
        this.triggerOnce = triggerOnce;
        this.externalOwner = externalOwner;
        this.listenForPeriodicEffects = listenForPeriodicEffects;
    }

    private static GameplayTagRequirements orNone(@Nullable GameplayTagRequirements requirements) {
        return requirements == null ? new GameplayTagRequirements() : requirements;
    }

    private static GameplayTagQuery orEmpty(@Nullable GameplayTagQuery query) {
        return query == null ? GameplayTagQuery.EMPTY : query;
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = externalOwner != null ? AbilitySystems.of(externalOwner) : run.system();
        if (system != null) {
            listen(system, bound);
        }
    }

    /** Adds the listeners this task hears applications through to {@code bound}. */
    protected abstract void listen(AbilitySystemComponent system, List<Subscription> bound);

    /** Tells the task's delegate of one application that passed. */
    protected abstract void tell(AbilitySystemComponent.EffectApplied applied);

    /** One application, as the ability system told it: the filters, then the delegate — see the class note. */
    protected final void heard(AbilitySystemComponent.EffectApplied applied) {
        if (filter != null && !filter.passes(applied.body())) {
            return;
        }
        EffectSpec spec = applied.spec();
        GameplayTagContainer source = spec.aggregatedSourceTags();
        GameplayTagContainer target = spec.capturedTargetTags();
        GameplayTagContainer asset = spec.allAssetTags();
        GameplayTagContainer granted = spec.allGrantedTags();
        if (!sourceRequirements.met(source) || !targetRequirements.met(target) || !assetRequirements.met(asset)
                || !grantedRequirements.met(granted)) {
            return;
        }
        if (!sourceQuery.isEmpty() && !sourceQuery.matches(source) || !targetQuery.isEmpty() && !targetQuery.matches(target)
                || !assetQuery.isEmpty() && !assetQuery.matches(asset)
                || !grantedQuery.isEmpty() && !grantedQuery.matches(granted)) {
            return;
        }
        String id = spec.def().id();
        if (!telling.add(id)) {
            EntityStudio.LOGGER.error("[es] '{}' was applied again from inside its own Wait Gameplay Effect Applied; "
                    + "the inner one is not told, or it would be for ever", id);
            return;
        }
        try {
            if (run.shouldBroadcastTaskDelegates()) {
                tell(applied);
            }
        } finally {
            telling.remove(id);
        }
        // ⚠️ Whether or not it was told — Unreal's EndTask comes after the broadcast's own gate (:109-112)
        if (triggerOnce) {
            run.endTask(this);
        }
    }

    @Override
    public void cancel() {
        bound.forEach(Subscription::close);
        bound.clear();
    }
}
