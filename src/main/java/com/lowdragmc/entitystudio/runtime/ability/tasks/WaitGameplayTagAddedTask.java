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

/** <b>Waits until a tag is on the body</b> — Unreal's {@code UAbilityTask_WaitGameplayTagAdded}; see {@link WaitGameplayTagTask}. */
@ScriptClass(category = "es_ability_task")
public final class WaitGameplayTagAddedTask extends WaitGameplayTagTask {

    /** The tag is on the body — at once when it already was. */
    @ScriptDelegate
    public final MulticastDelegate<Void> added = new MulticastDelegate<>();

    private WaitGameplayTagAddedTask(AbilityActivation run, @Nullable GameplayTag tag, @Nullable Entity external,
                                     boolean onlyTriggerOnce) {
        super(run, tag, external, onlyTriggerOnce);
    }

    /**
     * Waits until a tag is on the body — Unreal's {@code WaitGameplayTagAdd}. At once when it already is; then, unless
     * only once, every time it comes back.
     *
     * @param owningAbility            the ability it waits in
     * @param tag                      the tag — or one under it
     * @param inOptionalExternalTarget another body to watch; unwired, this ability's own
     * @param onlyTriggerOnce          stop after the first answer
     * @return the task
     */
    @ScriptCallable
    public static WaitGameplayTagAddedTask waitGameplayTagAdd(@ScriptPin(hidden = true) AbilityActivation owningAbility,
                                                              GameplayTag tag, @Nullable Entity inOptionalExternalTarget,
                                                              boolean onlyTriggerOnce) {
        return new WaitGameplayTagAddedTask(owningAbility, tag, inOptionalExternalTarget, onlyTriggerOnce);
    }

    @Override
    boolean waitsForPresent() {
        return true;
    }

    @Override
    void broadcast() {
        added.broadcast(null);
    }
}
