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
 * <b>Waits until a body has a tag</b>, from any script — Unreal's {@code UAbilityAsync_WaitGameplayTagAdded}: at once when
 * it already has it, then each time it comes on again, unless {@code onlyTriggerOnce} (see {@link AbilityAsyncWaitGameplayTag}).
 */
@ScriptClass(category = "es_ability_async")
public final class AbilityAsyncWaitGameplayTagAdded extends AbilityAsyncWaitGameplayTag {

    /** The tag is on the body. */
    @ScriptDelegate
    public final MulticastDelegate<Void> added = new MulticastDelegate<>();

    private AbilityAsyncWaitGameplayTagAdded(ScriptTaskHost host, @Nullable Entity targetActor, @Nullable GameplayTag tag,
                                             boolean onlyTriggerOnce) {
        super(host, targetActor, tag, onlyTriggerOnce);
    }

    /**
     * Waits until a body has a tag — Unreal's {@code WaitGameplayTagAddToActor}. Answers at once when it already has it.
     *
     * @param host            the run holding it
     * @param targetActor     the body to watch; unwired, the script's own
     * @param tag             the tag
     * @param onlyTriggerOnce stop after the first answer
     * @return the action
     */
    @ScriptCallable(keywords = {"wait gameplay tag added", "tag added"})
    public static AbilityAsyncWaitGameplayTagAdded waitGameplayTagAddToActor(
            @ScriptPin(hidden = true) ScriptTaskHost host, @ScriptPin(defaultToSelf = true) @Nullable Entity targetActor,
            GameplayTag tag, boolean onlyTriggerOnce) {
        return new AbilityAsyncWaitGameplayTagAdded(host, targetActor, tag, onlyTriggerOnce);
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
