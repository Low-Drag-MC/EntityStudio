package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.effects.ActiveEffectEvents;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits on an active effect's stack count</b> — Unreal's {@code UAbilityTask_WaitGameplayEffectStackChange}
 * ({@code AbilityTask_WaitGameplayEffectStackChange.cpp}): {@code On Change} every time it moves, for as long as the
 * ability runs. It does not end when the effect comes off, as Unreal's does not ({@code :63-69}).
 *
 * <p>A handle that names nothing at all is {@code Invalid Handle} at once ({@code :25-33}). ⚠️ One whose effect is
 * already gone waits on nothing and never answers, as Unreal's does ({@code :35-45}) — said once here, which Unreal
 * does not.
 *
 * <p>⚠️ Ours takes the body the effect is on, as {@link WaitGameplayEffectRemovedTask} does.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitGameplayEffectStackChangeTask implements AbilityTask {

    /** The effect's stack count moved — to what, from what. */
    @ScriptDelegate
    public final MulticastDelegate<ActiveEffectEvents.StackChange> onChange = new MulticastDelegate<>();

    /** The handle named no effect that could be waited on — an instant effect's, or a refused application's. */
    @ScriptDelegate
    public final MulticastDelegate<ActiveEffectEvents.StackChange> invalidHandle = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final int handle;

    @Nullable
    private final Entity body;

    @Nullable
    private Subscription bound;

    private WaitGameplayEffectStackChangeTask(AbilityActivation run, int handle, @Nullable Entity body) {
        this.run = run;
        this.handle = handle;
        this.body = body;
    }

    /**
     * Waits on the stack count of the effect under a handle — Unreal's {@code WaitForGameplayEffectStackChange}: On
     * Change each time it moves, until the ability ends.
     *
     * @param owningAbility         the ability it waits in
     * @param handle                the active effect, as Apply Gameplay Effect handed it back
     * @param optionalExternalOwner the body the effect is on; unwired, this ability's
     * @return the task
     */
    @ScriptCallable
    public static WaitGameplayEffectStackChangeTask waitForGameplayEffectStackChange(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            int handle,
            @Nullable Entity optionalExternalOwner) {
        return new WaitGameplayEffectStackChangeTask(owningAbility, handle, optionalExternalOwner);
    }

    @Override
    public void activate() {
        if (handle <= 0) {
            if (run.shouldBroadcastTaskDelegates()) {
                invalidHandle.broadcast(new ActiveEffectEvents.StackChange(handle, 0, 0));
            }
            run.endTask(this);
            return;
        }
        AbilitySystemComponent system = body != null ? AbilitySystems.of(body) : run.system();
        ActiveEffectEvents events = system == null ? null : system.activeEffectEvents(handle);
        if (events == null) {
            WarnOnce.warn(
                    "wait-stack-change-gone:" + run.spec().def().id(),
                    "[es] '{}' waits on the stacks of an "
                            + "effect that is no longer on the body; it will never answer",
                    run.spec().def().id());
            return;
        }
        bound = events.onStackChanged.add(change -> {
            if (run.shouldBroadcastTaskDelegates()) {
                onChange.broadcast(change);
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
