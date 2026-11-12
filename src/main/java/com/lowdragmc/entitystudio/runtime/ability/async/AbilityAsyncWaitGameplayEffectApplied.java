package com.lowdragmc.entitystudio.runtime.ability.async;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataFilter;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectAppliedToSelfTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits until an effect is applied to a body</b>, from any script — Unreal's
 * {@code UAbilityAsync_WaitGameplayEffectApplied} ({@code AbilityAsync_WaitGameplayEffectApplied.cpp}): the body's
 * {@code OnGameplayEffectAppliedDelegateToSelf}, and its periodic executions too when asked. In Unreal's order
 * ({@code :43-107}): the body that applied it through the filter; the source's tags as the spec captured them, the
 * target's, the spec's asset tags and the tags it grants, each against its requirements; a guard against the same effect
 * told again from inside its own telling; then {@code OnApplied} — and with {@code triggerOnce} the end.
 *
 * <p>Heard where applications are made: the server, and the client predicting one ({@code .h:15-19}). ⚠️ Once is once: an
 * effect the chain applies inside the broadcast reaches an action already answered, where Unreal's tells it before
 * ending.
 */
@ScriptClass(category = "es_ability_async")
public final class AbilityAsyncWaitGameplayEffectApplied extends AbilityAsync {

    /** An effect that passed the filters was applied to the body. */
    @ScriptDelegate
    public final MulticastDelegate<WaitGameplayEffectAppliedToSelfTask.Applied> onApplied = new MulticastDelegate<>();

    @Nullable
    private final TargetDataFilter filter;

    private final GameplayTagRequirements sourceRequirements;
    private final GameplayTagRequirements targetRequirements;
    private final GameplayTagRequirements assetRequirements;
    private final GameplayTagRequirements grantedRequirements;
    private final boolean triggerOnce;
    private final boolean listenForPeriodicEffects;
    private final List<Subscription> bound = new ArrayList<>(2);
    /** The effects being told right now — Unreal's {@code BroadcastingEffectStack} ({@code :74-94}). */
    private final Set<String> telling = new HashSet<>(1);

    private boolean answered;

    private AbilityAsyncWaitGameplayEffectApplied(
            ScriptTaskHost host,
            @Nullable Entity targetActor,
            @Nullable TargetDataFilter filter,
            @Nullable GameplayTagRequirements source,
            @Nullable GameplayTagRequirements target,
            @Nullable GameplayTagRequirements asset,
            @Nullable GameplayTagRequirements granted,
            boolean triggerOnce,
            boolean listenForPeriodicEffects) {
        super(host, targetActor);
        this.filter = filter;
        this.sourceRequirements = orNone(source);
        this.targetRequirements = orNone(target);
        this.assetRequirements = orNone(asset);
        this.grantedRequirements = orNone(granted);
        this.triggerOnce = triggerOnce;
        this.listenForPeriodicEffects = listenForPeriodicEffects;
    }

    private static GameplayTagRequirements orNone(@Nullable GameplayTagRequirements requirements) {
        return requirements == null ? new GameplayTagRequirements() : requirements;
    }

    /**
     * Waits until an effect is applied to a body that passes every filter given — Unreal's
     * {@code WaitGameplayEffectAppliedToActor}. On Applied fires for each until the action is ended, or once with
     * Trigger Once.
     *
     * @param host                   the run holding it
     * @param targetActor            the body to listen to; unwired, the script's own
     * @param sourceFilter           which bodies' effects count, by the body that applied it; none wired, every one
     * @param sourceTagRequirements  what the applier held when it made the spec, with the spec's own tags
     * @param targetTagRequirements  what the body held before the effect went on
     * @param assetTagRequirements   the effect's asset tags and the ones its application added
     * @param grantedTagRequirements the tags the effect grants and the ones its application added
     * @param triggerOnce            stop after the first
     * @param listenForPeriodicEffect each execution of a periodic effect counts too
     * @return the action
     */
    @ScriptCallable(keywords = {"wait gameplay effect applied", "effect applied"})
    public static AbilityAsyncWaitGameplayEffectApplied waitGameplayEffectAppliedToActor(
            @ScriptPin(hidden = true) ScriptTaskHost host,
            @ScriptPin(defaultToSelf = true) @Nullable Entity targetActor,
            @Nullable TargetDataFilter sourceFilter,
            GameplayTagRequirements sourceTagRequirements,
            GameplayTagRequirements targetTagRequirements,
            GameplayTagRequirements assetTagRequirements,
            GameplayTagRequirements grantedTagRequirements,
            boolean triggerOnce,
            boolean listenForPeriodicEffect) {
        return new AbilityAsyncWaitGameplayEffectApplied(
                host,
                targetActor,
                sourceFilter,
                sourceTagRequirements,
                targetTagRequirements,
                assetTagRequirements,
                grantedTagRequirements,
                triggerOnce,
                listenForPeriodicEffect);
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = getAbilitySystemComponent();
        if (system == null) {
            endAction();
            return;
        }
        bound.add(system.onGameplayEffectAppliedToSelf().add(this::heard));
        if (listenForPeriodicEffects) {
            bound.add(system.onPeriodicGameplayEffectExecuteOnSelf().add(this::heard));
        }
    }

    /** Unreal's {@code OnApplyGameplayEffectCallback}. */
    private void heard(AbilitySystemComponent.EffectApplied applied) {
        if (filter != null && !filter.passes(applied.body())) {
            return;
        }
        EffectSpec spec = applied.spec();
        if (!sourceRequirements.met(spec.aggregatedSourceTags())
                || !targetRequirements.met(spec.capturedTargetTags())
                || !assetRequirements.met(spec.allAssetTags())
                || !grantedRequirements.met(spec.allGrantedTags())) {
            return;
        }
        String id = spec.def().id();
        if (telling.contains(id)) {
            EntityStudio.LOGGER.error(
                    "[es] '{}' was applied again from inside its own Wait Gameplay Effect Applied To "
                            + "Actor; the inner one is not told, or it would be for ever",
                    id);
            return;
        }
        if (!shouldBroadcastDelegates()) {
            endAction();
            return;
        }
        // once is once: another effect the chain applies inside the broadcast reaches an action already answered
        if (answered && triggerOnce) {
            return;
        }
        answered = true;
        telling.add(id);
        try {
            onApplied.broadcast(
                    new WaitGameplayEffectAppliedToSelfTask.Applied(applied.body(), spec, applied.activeHandle()));
        } finally {
            telling.remove(id);
        }
        if (triggerOnce) {
            endAction();
        }
    }

    @Override
    protected void unbind(AbilitySystemComponent system) {
        bound.forEach(Subscription::close);
        bound.clear();
    }
}
