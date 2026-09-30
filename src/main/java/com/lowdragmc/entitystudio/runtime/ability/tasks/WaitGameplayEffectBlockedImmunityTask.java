package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits until an immunity on the body turns an effect away</b> — Unreal's
 * {@code UAbilityTask_WaitGameplayEffectBlockedImmunity} ({@code AbilityTask_WaitGameplayEffectBlockedImmunity.cpp}):
 * each time one does, for the applications whose tags meet the requirements, until the ability ends, or once.
 *
 * <p>On the authority alone, as Unreal's registers only where the ability system is not net-simulating — "Clients
 * could mispredict" ({@code :89-99}): a predicting client's run of the ability waits on nothing.
 *
 * <p>⚠️ The target requirement asks what the body holds as the effect is turned away. Unreal's asks the spec's target
 * tags, which are captured later in the application than the immunity's check ({@code GameplayEffect.cpp:4382}) and
 * are still empty there — a requirement nothing could meet.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitGameplayEffectBlockedImmunityTask implements AbilityTask {

    /**
     * An effect an immunity turned away — Unreal's {@code FGameplayEffectBlockedDelegate}.
     *
     * @param blockedSpec                  the application that was turned away
     * @param immunityGameplayEffectHandle the handle of the effect on the body whose immunity did it
     */
    @ScriptStruct
    @ScriptClass(threadSafe = true)
    public record Blocked(@ScriptProperty EffectSpec blockedSpec, @ScriptProperty int immunityGameplayEffectHandle) {
    }

    /** An immunity on the body turned an effect away. */
    @ScriptDelegate
    public final MulticastDelegate<Blocked> blocked = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final GameplayTagRequirements sourceRequirements;
    private final GameplayTagRequirements targetRequirements;
    @Nullable
    private final Entity externalTarget;
    private final boolean onlyTriggerOnce;
    @Nullable
    private Subscription bound;

    private WaitGameplayEffectBlockedImmunityTask(AbilityActivation run, @Nullable GameplayTagRequirements source,
                                                  @Nullable GameplayTagRequirements target,
                                                  @Nullable Entity externalTarget, boolean onlyTriggerOnce) {
        this.run = run;
        this.sourceRequirements = source == null ? new GameplayTagRequirements() : source;
        this.targetRequirements = target == null ? new GameplayTagRequirements() : target;
        this.externalTarget = externalTarget;
        this.onlyTriggerOnce = onlyTriggerOnce;
    }

    /**
     * Waits until an immunity on the body turns an effect away — Unreal's {@code WaitGameplayEffectBlockedByImmunity}.
     * Blocked fires for each whose tags meet the requirements, until the ability ends, or once with Only Trigger Once.
     *
     * @param owningAbility          the ability it waits in
     * @param sourceTagRequirements  what the one applying it held when it made the spec, with the spec's own tags
     * @param targetTagRequirements  what the body holds as it is turned away
     * @param optionalExternalTarget another body to listen to instead of this ability's
     * @param onlyTriggerOnce        stop after the first
     * @return the task
     */
    @ScriptCallable
    public static WaitGameplayEffectBlockedImmunityTask waitGameplayEffectBlockedByImmunity(
            @ScriptPin(hidden = true) AbilityActivation owningAbility, GameplayTagRequirements sourceTagRequirements,
            GameplayTagRequirements targetTagRequirements, @Nullable Entity optionalExternalTarget,
            boolean onlyTriggerOnce) {
        return new WaitGameplayEffectBlockedImmunityTask(owningAbility, sourceTagRequirements, targetTagRequirements,
                optionalExternalTarget, onlyTriggerOnce);
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = externalTarget != null ? AbilitySystems.of(externalTarget) : run.system();
        if (system == null || !system.isAuthority()) {
            return;
        }
        bound = system.onImmunityBlockGameplayEffect().add(heard -> {
            EffectSpec spec = heard.blockedSpec();
            if (!sourceRequirements.met(spec.aggregatedSourceTags()) || !targetRequirements.met(system.ownedTags())) {
                return;
            }
            if (run.shouldBroadcastTaskDelegates()) {
                // a copy, as Unreal's callback hands one on (:47): the application is the caller's
                blocked.broadcast(new Blocked(spec.copy(), heard.immunity().handle()));
            }
            if (onlyTriggerOnce) {
                run.endTask(this);
            }
        });
    }

    @Override
    public void cancel() {
        if (bound != null) {
            bound.close();
            bound = null;
        }
    }
}
