package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits until a tag leaves the body</b> — Unreal's {@code UAbilityTask_WaitGameplayTagRemoved}; see
 * {@link WaitGameplayTagTask}.
 *
 * <p>⚠️ An answer can be <b>stale</b>, as Unreal's can: one removal tells every waiter in turn with the count it had when
 * it happened ({@code GatherTagChangeDelegates} captures it, {@code GameplayEffectTypes.cpp:875}), so a waiter told after
 * another waiter has put the tag back is still told it is gone. A graph that must not act on that asks {@code Has Tag}
 * again behind the pin — and a wait that keeps listening is still there for the removal that is real.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitGameplayTagRemovedTask extends WaitGameplayTagTask {

    /** The tag is off the body — at once when it already was. */
    @ScriptDelegate
    public final MulticastDelegate<Void> removed = new MulticastDelegate<>();

    private WaitGameplayTagRemovedTask(AbilityActivation run, @Nullable GameplayTag tag, @Nullable Entity external,
                                       boolean onlyTriggerOnce) {
        super(run, tag, external, onlyTriggerOnce);
    }

    /**
     * Waits until a tag leaves the body — Unreal's {@code WaitGameplayTagRemove}. At once when it is not there; then,
     * unless only once, every time it leaves again.
     *
     * @param owningAbility            the ability it waits in
     * @param tag                      the tag — or one under it
     * @param inOptionalExternalTarget another body to watch; unwired, this ability's own
     * @param onlyTriggerOnce          stop after the first answer
     * @return the task
     */
    @ScriptCallable
    public static WaitGameplayTagRemovedTask waitGameplayTagRemove(
            @ScriptPin(hidden = true) AbilityActivation owningAbility, GameplayTag tag,
            @Nullable Entity inOptionalExternalTarget, boolean onlyTriggerOnce) {
        return new WaitGameplayTagRemovedTask(owningAbility, tag, inOptionalExternalTarget, onlyTriggerOnce);
    }

    @Override
    boolean waitsForPresent() {
        return false;
    }

    @Override
    void broadcast() {
        removed.broadcast(null);
    }
}
