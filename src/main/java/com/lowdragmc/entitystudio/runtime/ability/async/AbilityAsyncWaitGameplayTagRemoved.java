package com.lowdragmc.entitystudio.runtime.ability.async;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits until a body no longer has a tag</b>, from any script — Unreal's {@code UAbilityAsync_WaitGameplayTagRemoved}:
 * at once when it has not got it, then each time it goes again, unless {@code onlyTriggerOnce} (see
 * {@link AbilityAsyncWaitGameplayTag}). What waits out a skill: its tag on while it runs, and this told as it goes — or at
 * once, when the skill never started.
 */
@ScriptClass(category = "es_ability_async")
public final class AbilityAsyncWaitGameplayTagRemoved extends AbilityAsyncWaitGameplayTag {

    /** The tag is off the body. */
    @ScriptDelegate
    public final MulticastDelegate<Void> removed = new MulticastDelegate<>();

    private AbilityAsyncWaitGameplayTagRemoved(ScriptTaskHost host, @Nullable Entity targetActor,
                                               @Nullable GameplayTag tag, boolean onlyTriggerOnce) {
        super(host, targetActor, tag, onlyTriggerOnce);
    }

    /**
     * Waits until a body no longer has a tag — Unreal's {@code WaitGameplayTagRemoveFromActor}. Answers at once when it
     * has not got it.
     *
     * @param host            the run holding it
     * @param targetActor     the body to watch; unwired, the script's own
     * @param tag             the tag
     * @param onlyTriggerOnce stop after the first answer
     * @return the action
     */
    @ScriptCallable(keywords = {"wait gameplay tag removed", "tag removed"})
    public static AbilityAsyncWaitGameplayTagRemoved waitGameplayTagRemoveFromActor(
            @ScriptPin(hidden = true) ScriptTaskHost host, @ScriptPin(defaultToSelf = true) @Nullable Entity targetActor,
            GameplayTag tag, boolean onlyTriggerOnce) {
        return new AbilityAsyncWaitGameplayTagRemoved(host, targetActor, tag, onlyTriggerOnce);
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
