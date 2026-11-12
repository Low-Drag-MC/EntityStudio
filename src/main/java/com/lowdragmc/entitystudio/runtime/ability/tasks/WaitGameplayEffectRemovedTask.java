package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.effects.ActiveEffectEvents;
import com.lowdragmc.entitystudio.core.effects.EffectRemovalInfo;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits until an active effect comes off</b> — Unreal's {@code UAbilityTask_WaitGameplayEffectRemoved}
 * ({@code AbilityTask_WaitGameplayEffectRemoved.cpp}): once, with how it came off.
 *
 * <p>Unreal's three answers ({@code :28-54}): a handle that names nothing at all — an instant effect's, a refused
 * one's — is {@code Invalid Handle} at once; one whose effect is already gone is {@code On Removed} at once, with an
 * empty removal info; otherwise {@code On Removed} when it comes off.
 *
 * <p>⚠️ Ours takes the body the effect is on: a handle here names an effect on one body, where Unreal's knows its own
 * ability system. Unwired, the ability's own body.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitGameplayEffectRemovedTask implements AbilityTask {

    /** The effect came off — how, in the removal info: premature or run out, how many stacks, where it came from. */
    @ScriptDelegate
    public final MulticastDelegate<EffectRemovalInfo> onRemoved = new MulticastDelegate<>();

    /** The handle named no effect that could be waited on — an instant effect's, or a refused application's. */
    @ScriptDelegate
    public final MulticastDelegate<EffectRemovalInfo> invalidHandle = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final int handle;

    @Nullable
    private final Entity body;

    @Nullable
    private Subscription bound;

    private WaitGameplayEffectRemovedTask(AbilityActivation run, int handle, @Nullable Entity body) {
        this.run = run;
        this.handle = handle;
        this.body = body;
    }

    /**
     * Waits until the effect under a handle comes off — Unreal's {@code WaitForGameplayEffectRemoved}. Once: On Removed,
     * or Invalid Handle for a handle that names nothing to wait on.
     *
     * @param owningAbility         the ability it waits in
     * @param handle                the active effect, as Apply Gameplay Effect handed it back
     * @param optionalExternalOwner the body the effect is on; unwired, this ability's
     * @return the task
     */
    @ScriptCallable
    public static WaitGameplayEffectRemovedTask waitForGameplayEffectRemoved(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            int handle,
            @Nullable Entity optionalExternalOwner) {
        return new WaitGameplayEffectRemovedTask(owningAbility, handle, optionalExternalOwner);
    }

    @Override
    public void activate() {
        if (handle <= 0) {
            if (run.shouldBroadcastTaskDelegates()) {
                invalidHandle.broadcast(EffectRemovalInfo.NONE);
            }
            run.endTask(this);
            return;
        }
        AbilitySystemComponent system = body != null ? AbilitySystems.of(body) : run.system();
        ActiveEffectEvents events = system == null ? null : system.activeEffectEvents(handle);
        if (events == null) {
            // gone already — Unreal tells On Removed with an empty info rather than wait for ever (:50-54)
            if (run.shouldBroadcastTaskDelegates()) {
                onRemoved.broadcast(EffectRemovalInfo.NONE);
            }
            run.endTask(this);
            return;
        }
        bound = events.onEffectRemoved.add(info -> {
            if (run.shouldBroadcastTaskDelegates()) {
                onRemoved.broadcast(info);
            }
            run.endTask(this);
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
